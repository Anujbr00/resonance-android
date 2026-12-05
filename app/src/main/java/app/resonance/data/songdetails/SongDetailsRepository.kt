package app.resonance.data.songdetails

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

interface SongDetailsCache {
    fun get(key: String): SongDetails?
    fun put(key: String, details: SongDetails)
}

class SharedPreferencesSongDetailsCache(
    context: Context,
    private val maxEntries: Int = 200,
    private val ttlMs: Long = TimeUnit.DAYS.toMillis(30),
    private val nowMs: () -> Long = System::currentTimeMillis
) : SongDetailsCache {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    override fun get(key: String): SongDetails? = synchronized(lock) {
        val raw = prefs.getString(key, null) ?: return null
        val parsed = runCatching { JSONObject(raw) }.getOrNull()?.let(SongDetails::fromJson)
        if (parsed == null) {
            prefs.edit().remove(key).apply()
            return null
        }
        val age = nowMs() - parsed.fetchedAtMs
        if (parsed.fetchedAtMs <= 0L || age < 0L || age > ttlMs) {
            prefs.edit().remove(key).apply()
            return null
        }
        return parsed
    }

    override fun put(key: String, details: SongDetails) {
        synchronized(lock) {
            val editor = prefs.edit().putString(key, details.toJson().toString())
            val allKeys = prefs.all.keys
            if (allKeys.size >= maxEntries) {
                val oldestKey = allKeys
                    .filter { it != key }
                    .minByOrNull { candidate ->
                        runCatching {
                            prefs.getString(candidate, null)?.let { JSONObject(it).optLong("fetched_at_ms", 0L) }
                        }.getOrNull() ?: 0L
                    }
                if (oldestKey != null) editor.remove(oldestKey)
            }
            editor.apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "resonance_song_details_cache_v6"
    }
}

/**
 * Single privacy-respecting repository for third-party song metadata & streaming link lookups.
 * Sends only track title, artist, or ISRC — never account tokens, passwords, or listening history.
 */
class SongDetailsRepository(
    private val cache: SongDetailsCache,
    private val gateway: SongMetadataGateway,
    private val isOnlineLookupEnabled: () -> Boolean,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private val inFlight = ConcurrentHashMap<String, MutableStateFlow<SongDetails>>()

    fun observeSongDetails(seed: SongSeed): Flow<SongDetails> {
        val primaryKey = seed.cacheKey
        val fallbackKey = SongDetailsKeys.forTrack(isrc = null, artist = seed.artist, title = seed.title)

        val cached = cache.get(primaryKey) ?: if (primaryKey != fallbackKey) cache.get(fallbackKey) else null
        if (cached != null) {
            val merged = mergeSeed(cached, seed).copy(
                loadState = if (cached.hasCompleteMetadata) SongDetailsLoadState.COMPLETE else SongDetailsLoadState.PARTIAL,
                statusMessage = null
            )
            return flow { emit(merged) }
        }

        if (!isOnlineLookupEnabled()) {
            val base = SongDetails.fromSeed(seed, SongDetailsLoadState.PARTIAL).copy(
                statusMessage = "Online song lookup is off in Profile"
            )
            return flow { emit(base) }
        }

        val stateFlow = inFlight.getOrPut(primaryKey) {
            val initial = SongDetails.fromSeed(seed, SongDetailsLoadState.LOADING)
            MutableStateFlow(initial).also { flowState ->
                scope.launch {
                    try {
                        runLookupPipeline(
                            seed = seed,
                            primaryKey = primaryKey,
                            fallbackKey = fallbackKey,
                            initial = initial,
                            flowState = flowState
                        )
                    } finally {
                        inFlight.remove(primaryKey)
                    }
                }
            }
        }

        return stateFlow.transformWhile { snapshot ->
            emit(snapshot)
            snapshot.loadState == SongDetailsLoadState.LOADING
        }
    }

    private suspend fun runLookupPipeline(
        seed: SongSeed,
        primaryKey: String,
        fallbackKey: String,
        initial: SongDetails,
        flowState: MutableStateFlow<SongDetails>
    ) = coroutineScope {
        val stateMutex = Mutex()
        var current = initial
        var anyAttemptSucceeded = false
        var anyOffline = false
        var anyError = false

        suspend fun updateState(transform: (SongDetails) -> SongDetails) {
            stateMutex.withLock {
                current = transform(current)
                flowState.value = current
            }
        }

        // Stage 1: run Deezer and iTunes catalog fallback concurrently (~200-400 ms).
        val deezerDeferred = async { gateway.fetchDeezer(seed.isrc, seed.artist, seed.title) }
        val catalogDeferred = async {
            if (seed.releaseYear == null || seed.genre.isNullOrBlank() || seed.coverUrl.isNullOrBlank() || seed.links.isEmpty()) {
                gateway.fetchCatalogFallback(seed.artist, seed.title)
            } else null
        }

        val deezerOutcome = deezerDeferred.await()
        val deezer = deezerOutcome.value
        if (deezer != null) {
            anyAttemptSucceeded = true
            updateState {
                it.copy(
                    coverUrl = it.coverUrl ?: deezer.coverUrl,
                    releaseYear = it.releaseYear ?: deezer.releaseYear,
                    genre = it.genre ?: deezer.genre,
                    isrc = it.isrc ?: deezer.isrc,
                    deezerUrl = deezer.trackUrl,
                    loadState = SongDetailsLoadState.LOADING
                )
            }
        } else {
            if (deezerOutcome.offline) anyOffline = true
            if (deezerOutcome.errorMessage != null) anyError = true
        }

        val catalogOutcome = catalogDeferred.await()
        val catalog = catalogOutcome?.value
        if (catalog != null) {
            anyAttemptSucceeded = true
            updateState { state ->
                val updatedLinks = state.exactLinks.toMutableMap()
                catalog.appleMusicUrl
                    ?.takeIf(StreamingLinkBuilder::isValidHttpUrl)
                    ?.let { updatedLinks.putIfAbsent(StreamingService.APPLE_MUSIC, it) }
                state.copy(
                    coverUrl = state.coverUrl ?: catalog.coverUrl,
                    releaseYear = state.releaseYear ?: catalog.releaseYear,
                    genre = state.genre ?: catalog.genre,
                    exactLinks = updatedLinks,
                    loadState = SongDetailsLoadState.LOADING
                )
            }
        } else if (catalogOutcome != null) {
            if (catalogOutcome.offline) anyOffline = true
            if (catalogOutcome.errorMessage != null) anyError = true
        }

        // Stage 2: run Odesli, MusicBrainz, and Wikidata genre fallback concurrently and stream each as it arrives.
        val bridgeUrl = current.deezerUrl ?: current.exactLinks.values.firstOrNull()
        val odesliJob = if (bridgeUrl != null) {
            launch {
                val odesliOutcome = gateway.fetchOdesliLinks(bridgeUrl)
                val odesliLinks = odesliOutcome.value
                if (odesliLinks != null && odesliLinks.isNotEmpty()) {
                    anyAttemptSucceeded = true
                    updateState { state ->
                        state.copy(
                            exactLinks = odesliLinks + state.exactLinks,
                            loadState = SongDetailsLoadState.LOADING
                        )
                    }
                } else {
                    if (odesliOutcome.offline) anyOffline = true
                    if (odesliOutcome.errorMessage != null) anyError = true
                }
            }
        } else null

        val wikidataGenreJob = if (current.genre.isNullOrBlank()) {
            launch {
                val wdOutcome = gateway.fetchWikidataGenre(seed.artist, seed.title)
                val wdGenre = wdOutcome.value
                if (!wdGenre.isNullOrBlank()) {
                    anyAttemptSucceeded = true
                    updateState { state ->
                        state.copy(
                            genre = state.genre ?: wdGenre,
                            loadState = SongDetailsLoadState.LOADING
                        )
                    }
                } else {
                    if (wdOutcome.offline) anyOffline = true
                    if (wdOutcome.errorMessage != null) anyError = true
                }
            }
        } else null

        val mbJob = launch {
            val mbOutcome = gateway.fetchMusicBrainz(current.isrc, seed.artist, seed.title)
            val mb = mbOutcome.value
            if (mb != null) {
                anyAttemptSucceeded = true
                updateState { state ->
                    state.copy(
                        releaseYear = state.releaseYear ?: mb.releaseYear,
                        genre = state.genre ?: mb.genre,
                        artistSummary = state.artistSummary ?: mb.artistSummary,
                        loadState = SongDetailsLoadState.LOADING
                    )
                }
            } else {
                if (mbOutcome.offline) anyOffline = true
                if (mbOutcome.errorMessage != null) anyError = true
            }
        }

        odesliJob?.join()
        wikidataGenreJob?.join()
        mbJob.join()

        val finalState = when {
            anyAttemptSucceeded || current.hasAnyMetadata -> {
                if (current.hasCompleteMetadata) SongDetailsLoadState.COMPLETE
                else SongDetailsLoadState.PARTIAL
            }
            anyOffline -> SongDetailsLoadState.OFFLINE
            anyError -> SongDetailsLoadState.ERROR
            else -> SongDetailsLoadState.NOT_FOUND
        }

        val statusMessage = when (finalState) {
            SongDetailsLoadState.OFFLINE -> "You're offline. Showing available details and search links."
            SongDetailsLoadState.ERROR -> "Couldn't reach song lookup services. Showing search links."
            SongDetailsLoadState.NOT_FOUND -> "No extra details found. Use search links below."
            else -> null
        }

        val completed = current.copy(
            cacheKey = SongDetailsKeys.forTrack(current.isrc, seed.artist, seed.title),
            loadState = finalState,
            statusMessage = statusMessage,
            fetchedAtMs = nowMs()
        )

        if (finalState != SongDetailsLoadState.OFFLINE &&
            finalState != SongDetailsLoadState.ERROR &&
            (!completed.genre.isNullOrBlank() || !anyError)
        ) {
            cache.put(primaryKey, completed)
            if (completed.cacheKey != primaryKey) {
                cache.put(completed.cacheKey, completed)
            }
            if (fallbackKey != primaryKey) {
                cache.put(fallbackKey, completed)
            }
        }

        flowState.value = completed
    }

    private fun mergeSeed(cached: SongDetails, seed: SongSeed): SongDetails =
        cached.copy(
            album = cached.album ?: seed.album,
            isrc = cached.isrc ?: seed.isrc,
            coverUrl = cached.coverUrl ?: seed.coverUrl,
            releaseYear = cached.releaseYear ?: seed.releaseYear,
            genre = cached.genre ?: seed.genre,
            exactLinks = cached.exactLinks + seed.links.filterValues(StreamingLinkBuilder::isValidHttpUrl)
        )

    companion object {
        @Volatile
        private var instance: SongDetailsRepository? = null

        fun shared(
            context: Context,
            isOnlineLookupEnabled: () -> Boolean
        ): SongDetailsRepository {
            return instance ?: synchronized(this) {
                instance ?: SongDetailsRepository(
                    cache = SharedPreferencesSongDetailsCache(context.applicationContext),
                    gateway = HttpSongMetadataGateway(),
                    isOnlineLookupEnabled = isOnlineLookupEnabled
                ).also { instance = it }
            }
        }
    }
}

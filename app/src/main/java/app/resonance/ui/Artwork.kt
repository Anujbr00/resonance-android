package app.resonance.ui

import app.resonance.data.ResonanceApi
import app.resonance.data.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A track identity used by the persisted artwork URL index. */
data class ArtworkTarget(
    val artist: String,
    val track: String,
    val album: String?
) {
    val key: String get() = artworkKey(artist, track)
}

fun artworkKey(artist: String, track: String): String = "$artist|||$track"

/**
 * Looks up a cached cover without caring about the casing or incidental
 * whitespace different API payloads use for the same artist and track.
 */
fun Map<String, String>.artworkUrlFor(artist: String, track: String): String? {
    if (artist.isBlank() || track.isBlank()) return null
    val key = artworkKey(artist.trim(), track.trim())
    this[key]?.let { return it }
    return entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
}

/**
 * Reads an artwork URL the API already attached to a payload, so a cover can
 * render immediately while the shared artwork cache is still being filled.
 */
fun JSONObject.directArtworkUrl(): String? {
    val keys = arrayOf(
        "artwork",
        "artwork_url",
        "cover",
        "cover_url",
        "image",
        "image_url",
        "artist_image",
        "thumbnail"
    )
    keys.forEach { key ->
        val value = optString(key).trim()
        if (value.startsWith("http", ignoreCase = true) ||
            value.startsWith("data:image/", ignoreCase = true)
        ) {
            return value
        }
    }
    listOf("now_playing", "data", "track", "album").forEach { key ->
        optJSONObject(key)?.directArtworkUrl()?.let { return it }
    }
    return null
}

fun JSONObject.toArtworkTarget(): ArtworkTarget? {
    val artist = optString("artist").takeIf { it.isNotBlank() } ?: return null
    val track = optString("track").takeIf { it.isNotBlank() } ?: return null
    val album = optString("album").takeIf { it.isNotBlank() && it != "null" }
    return ArtworkTarget(artist, track, album)
}

/**
 * Resolves missing cover URLs for a list of listens, sharing the per-account
 * URL cache with the rest of the app. Network work is bounded and concurrent.
 */
suspend fun resolveArtwork(
    store: SecureStore,
    account: String,
    targets: List<ArtworkTarget>,
    maxFetches: Int = 24
): Map<String, String> = withContext(Dispatchers.IO) {
    val token = store.token() ?: return@withContext emptyMap()
    val cached = store.cachedArtworkUrls(account)
    val missing = targets
        .distinctBy { it.key }
        .filterNot { cached.containsKey(it.key) }
        .take(maxFetches.coerceAtLeast(0))
    if (missing.isEmpty()) return@withContext emptyMap()

    val loaded = coroutineScope {
        val semaphore = Semaphore(4)
        missing.map { target ->
            async {
                semaphore.withPermit {
                    runCatching {
                        ResonanceApi().artwork(token, target.artist, target.track, target.album)
                    }.getOrNull()
                        ?.takeIf { it.startsWith("http", ignoreCase = true) }
                        ?.let { target.key to it }
                }
            }
        }.awaitAll().filterNotNull().toMap()
    }
    if (loaded.isNotEmpty()) store.saveArtworkUrls(account, loaded)
    loaded
}

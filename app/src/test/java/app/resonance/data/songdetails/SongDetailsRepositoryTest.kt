package app.resonance.data.songdetails

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongDetailsRepositoryTest {

    private class FakeCache : SongDetailsCache {
        private val map = mutableMapOf<String, SongDetails>()
        var getCount = 0
        var putCount = 0

        override fun get(key: String): SongDetails? {
            getCount++
            return map[key]
        }

        override fun put(key: String, details: SongDetails) {
            putCount++
            map[key] = details
        }
    }

    private class FakeGateway : SongMetadataGateway {
        var deezerCalls = 0
        var mbCalls = 0
        var odesliCalls = 0
        var lastDeezerIsrc: String? = null
        var lastMbIsrc: String? = null

        var deezerResult: GatewayOutcome<DeezerTrackResult> = GatewayOutcome(notFound = true)
        var mbResult: GatewayOutcome<MusicBrainzResult> = GatewayOutcome(notFound = true)
        var catalogResult: GatewayOutcome<CatalogFallbackResult> = GatewayOutcome(notFound = true)
        var odesliResult: GatewayOutcome<Map<StreamingService, String>> = GatewayOutcome(notFound = true)
        var wikidataGenreResult: GatewayOutcome<String> = GatewayOutcome(notFound = true)
        var wikidataCalls = 0

        override suspend fun fetchDeezer(
            isrc: String?,
            artist: String,
            track: String
        ): GatewayOutcome<DeezerTrackResult> {
            deezerCalls++
            lastDeezerIsrc = isrc
            return deezerResult
        }

        override suspend fun fetchMusicBrainz(
            isrc: String?,
            artist: String,
            track: String
        ): GatewayOutcome<MusicBrainzResult> {
            mbCalls++
            lastMbIsrc = isrc
            return mbResult
        }

        override suspend fun fetchOdesliLinks(trackUrl: String): GatewayOutcome<Map<StreamingService, String>> {
            odesliCalls++
            return odesliResult
        }

        override suspend fun fetchCatalogFallback(
            artist: String,
            track: String
        ): GatewayOutcome<CatalogFallbackResult> = catalogResult

        override suspend fun fetchWikidataGenre(artist: String, track: String): GatewayOutcome<String> {
            wikidataCalls++
            return wikidataGenreResult
        }
    }

    @Test
    fun cacheHitSkipsAllNetworkCalls() = runBlocking {
        val cache = FakeCache()
        val gateway = FakeGateway()
        val repo = SongDetailsRepository(
            cache = cache,
            gateway = gateway,
            isOnlineLookupEnabled = { true },
            nowMs = { 10_000L }
        )

        val seed = SongSeed(title = "Nude", artist = "Radiohead", isrc = "GBAYE0701234")
        cache.put(
            seed.cacheKey,
            SongDetails(
                cacheKey = seed.cacheKey,
                title = "Nude",
                artist = "Radiohead",
                isrc = "GBAYE0701234",
                coverUrl = "https://cdn.example/cover.jpg",
                releaseYear = 2007,
                genre = "Alternative Rock",
                artistSummary = "English rock band.",
                exactLinks = mapOf(StreamingService.SPOTIFY to "https://open.spotify.com/track/nude"),
                loadState = SongDetailsLoadState.COMPLETE,
                fetchedAtMs = 9_000L
            )
        )

        val emissions = repo.observeSongDetails(seed).toList()
        assertEquals(1, emissions.size)
        assertEquals(2007, emissions.first().releaseYear)
        assertEquals(0, gateway.deezerCalls)
        assertEquals(0, gateway.mbCalls)
        assertEquals(0, gateway.odesliCalls)
    }

    @Test
    fun cacheMissResolvesThenSecondTapMakesZeroNetworkCalls() = runBlocking {
        val cache = FakeCache()
        val gateway = FakeGateway().apply {
            deezerResult = GatewayOutcome(
                value = DeezerTrackResult(
                    trackUrl = "https://www.deezer.com/track/99",
                    coverUrl = "https://cdn.example/art.jpg",
                    releaseYear = 2007,
                    isrc = "GBAYE0701234",
                    artistName = "Radiohead"
                )
            )
            mbResult = GatewayOutcome(
                value = MusicBrainzResult(
                    releaseYear = 2007,
                    genre = "Art Rock",
                    artistSummary = "Radiohead — Group from GB, active since 1985."
                )
            )
            odesliResult = GatewayOutcome(
                value = mapOf(StreamingService.SPOTIFY to "https://open.spotify.com/track/abc")
            )
        }
        val repo = SongDetailsRepository(
            cache = cache,
            gateway = gateway,
            isOnlineLookupEnabled = { true },
            nowMs = { 50_000L }
        )

        val seedWithoutIsrc = SongSeed(title = "Nude", artist = "Radiohead", isrc = null)
        val firstEmissions = repo.observeSongDetails(seedWithoutIsrc).toList()
        val finalResult = firstEmissions.last()

        assertEquals(SongDetailsLoadState.COMPLETE, finalResult.loadState)
        assertEquals("https://cdn.example/art.jpg", finalResult.coverUrl)
        assertEquals("Art Rock", finalResult.genre)
        assertEquals("GBAYE0701234", finalResult.isrc)
        assertEquals("https://open.spotify.com/track/abc", finalResult.exactLinks[StreamingService.SPOTIFY])
        assertNull(gateway.lastDeezerIsrc)
        assertEquals("GBAYE0701234", gateway.lastMbIsrc)
        assertEquals(1, gateway.deezerCalls)
        assertEquals(1, gateway.mbCalls)
        assertEquals(1, gateway.odesliCalls)

        // Second tap hits cache with zero network calls.
        val secondEmissions = repo.observeSongDetails(seedWithoutIsrc).toList()
        assertEquals(1, secondEmissions.size)
        assertEquals(1, gateway.deezerCalls)
        assertEquals(1, gateway.mbCalls)
        assertEquals(1, gateway.odesliCalls)
    }

    @Test
    fun partialAndOdesliFailureStillReturnAvailableDataWithoutCrashing() = runBlocking {
        val cache = FakeCache()
        val gateway = FakeGateway().apply {
            deezerResult = GatewayOutcome(
                value = DeezerTrackResult(
                    trackUrl = "https://www.deezer.com/track/10",
                    coverUrl = "https://cdn.example/cover.jpg",
                    releaseYear = 2013,
                    isrc = null,
                    artistName = "Daft Punk"
                )
            )
            mbResult = GatewayOutcome(errorMessage = "HTTP 503")
            odesliResult = GatewayOutcome(errorMessage = "HTTP 429")
        }
        val repo = SongDetailsRepository(
            cache = cache,
            gateway = gateway,
            isOnlineLookupEnabled = { true },
            nowMs = { 20_000L }
        )

        val seed = SongSeed(title = "Instant Crush", artist = "Daft Punk")
        val finalResult = repo.observeSongDetails(seed).toList().last()
        assertEquals(SongDetailsLoadState.PARTIAL, finalResult.loadState)
        assertEquals("https://cdn.example/cover.jpg", finalResult.coverUrl)
        assertEquals(2013, finalResult.releaseYear)
        assertTrue(finalResult.exactLinks.isEmpty())
    }

    @Test
    fun offlineFailureReturnsOfflineStateAndDoesNotCache() = runBlocking {
        val cache = FakeCache()
        val gateway = FakeGateway().apply {
            deezerResult = GatewayOutcome(offline = true, errorMessage = "No network")
            mbResult = GatewayOutcome(offline = true, errorMessage = "No network")
        }
        val repo = SongDetailsRepository(
            cache = cache,
            gateway = gateway,
            isOnlineLookupEnabled = { true },
            nowMs = { 20_000L }
        )

        val seed = SongSeed(title = "Song", artist = "Artist", releaseYear = 2020)
        val finalResult = repo.observeSongDetails(seed).toList().last()
        // Seed had releaseYear=2020 so hasAnyMetadata is true -> PARTIAL; test pure-minimal offline separately:
        assertNotNull(finalResult.releaseYear)

        val minimalSeed = SongSeed(title = "Song 2", artist = "Artist 2")
        val putsBeforeOffline = cache.putCount
        val offlineResult = repo.observeSongDetails(minimalSeed).toList().last()
        assertEquals(SongDetailsLoadState.OFFLINE, offlineResult.loadState)
        assertEquals(putsBeforeOffline, cache.putCount)
        assertNull(cache.get(minimalSeed.cacheKey))
    }

    @Test
    fun onlineToggleOffSkipsExternalCalls() = runBlocking {
        val cache = FakeCache()
        val gateway = FakeGateway()
        val repo = SongDetailsRepository(
            cache = cache,
            gateway = gateway,
            isOnlineLookupEnabled = { false }
        )

        val result = repo.observeSongDetails(SongSeed(title = "Track", artist = "Artist")).toList()
        assertEquals(1, result.size)
        assertEquals(SongDetailsLoadState.PARTIAL, result.first().loadState)
        assertEquals(0, gateway.deezerCalls)
        assertEquals(0, gateway.mbCalls)
        assertEquals(0, gateway.odesliCalls)
    }

    @Test
    fun musicBrainzRateLimiterSpacesCallsByAtLeastOneSecond() = runBlocking {
        var clockMs = 1_000L
        val delays = mutableListOf<Long>()
        val limiter = MusicBrainzRateLimiter(
            minIntervalMs = 1_050L,
            nowMs = { clockMs },
            delayMs = { wait ->
                delays += wait
                clockMs += wait
            }
        )

        limiter.acquire() // t=1000, allowed immediately, next=2050
        clockMs = 1_200L
        limiter.acquire() // waits 850ms -> t=2050, next=3100
        clockMs = 2_300L
        limiter.acquire() // waits 800ms -> t=3100

        assertEquals(listOf(850L, 800L), delays)
    }

    @Test
    fun catalogFallbackPopulatesReleaseYearGenreAndOdesliBridgeWhenDeezerAndMbMiss() = runBlocking {
        val cache = FakeCache()
        val gateway = FakeGateway().apply {
            catalogResult = GatewayOutcome(
                value = CatalogFallbackResult(
                    coverUrl = "https://is1-ssl.mzstatic.com/art.jpg",
                    releaseYear = 2013,
                    genre = "Pop",
                    appleMusicUrl = "https://music.apple.com/us/album/instant-crush/617154241?i=617154362"
                )
            )
            odesliResult = GatewayOutcome(
                value = mapOf(
                    StreamingService.SPOTIFY to "https://open.spotify.com/track/instant",
                    StreamingService.APPLE_MUSIC to "https://music.apple.com/us/album/instant-crush/617154241?i=617154362"
                )
            )
        }
        val repo = SongDetailsRepository(
            cache = cache,
            gateway = gateway,
            isOnlineLookupEnabled = { true },
            nowMs = { 70_000L }
        )

        val result = repo.observeSongDetails(SongSeed(title = "Instant Crush", artist = "Daft Punk")).toList().last()
        assertEquals(2013, result.releaseYear)
        assertEquals("Pop", result.genre)
        assertEquals("https://is1-ssl.mzstatic.com/art.jpg", result.coverUrl)
        assertEquals("https://open.spotify.com/track/instant", result.exactLinks[StreamingService.SPOTIFY])
        assertEquals(1, gateway.odesliCalls)
    }

    @Test
    fun wikidataFallbackFillsGenreWhenStage1AndMusicBrainzReturnNone() = runBlocking {
        val cache = FakeCache()
        val gateway = FakeGateway().apply {
            catalogResult = GatewayOutcome(
                value = CatalogFallbackResult(
                    coverUrl = "https://is1-ssl.mzstatic.com/art.jpg",
                    releaseYear = 2010,
                    genre = null
                )
            )
            mbResult = GatewayOutcome(
                value = MusicBrainzResult(releaseYear = 2010, genre = null, artistSummary = "Sunidhi Chauhan — Person from IN.")
            )
            wikidataGenreResult = GatewayOutcome(value = "Folk-pop")
        }
        val repo = SongDetailsRepository(
            cache = cache,
            gateway = gateway,
            isOnlineLookupEnabled = { true },
            nowMs = { 80_000L }
        )

        val result = repo.observeSongDetails(SongSeed(title = "Sheila Ki Jawani", artist = "Vishal-Shekhar")).toList().last()
        assertEquals("Folk-pop", result.genre)
        assertEquals(1, gateway.wikidataCalls)
        assertTrue(cache.putCount > 0)
    }

    @Test
    fun doesNotCacheMissingGenreWhenUpstreamErrored() = runBlocking {
        val cache = FakeCache()
        val gateway = FakeGateway().apply {
            catalogResult = GatewayOutcome(
                value = CatalogFallbackResult(
                    coverUrl = "https://is1-ssl.mzstatic.com/art.jpg",
                    releaseYear = 2013,
                    genre = null
                )
            )
            mbResult = GatewayOutcome(errorMessage = "Upstream HTTP 503")
            wikidataGenreResult = GatewayOutcome(notFound = true)
        }
        val repo = SongDetailsRepository(
            cache = cache,
            gateway = gateway,
            isOnlineLookupEnabled = { true },
            nowMs = { 90_000L }
        )

        val result = repo.observeSongDetails(SongSeed(title = "Tum Hi Ho", artist = "Arijit Singh")).toList().last()
        assertEquals(SongDetailsLoadState.PARTIAL, result.loadState)
        assertNull(result.genre)
        assertEquals(0, cache.putCount)
    }
}

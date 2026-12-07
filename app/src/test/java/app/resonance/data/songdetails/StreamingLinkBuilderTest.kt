package app.resonance.data.songdetails

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingLinkBuilderTest {
    @Test
    fun encodesSpecialCharactersAndNonLatinTitlesInFallbackLinks() {
        val spotify = StreamingLinkBuilder.searchFallbackUrl(
            service = StreamingService.SPOTIFY,
            artist = "宇多田ヒカル & Friends",
            track = "First Love / 100%?"
        )
        assertNotNullUrl(spotify)
        assertTrue(spotify!!.startsWith("https://open.spotify.com/search/"))
        assertFalse(spotify.contains(" "))
        assertFalse(spotify.contains("&Friends"))
        assertFalse(spotify.contains("?"))

        val apple = StreamingLinkBuilder.searchFallbackUrl(
            service = StreamingService.APPLE_MUSIC,
            artist = "Café Tacvba",
            track = "Eres"
        )
        assertTrue(apple!!.startsWith("https://music.apple.com/search?term="))
        assertTrue(apple.contains("Caf%C3%A9"))
    }

    @Test
    fun everyServiceHasAReachableSearchFallback() {
        val expectedPrefixes = mapOf(
            StreamingService.SPOTIFY to "https://open.spotify.com/search/",
            StreamingService.YOUTUBE_MUSIC to "https://music.youtube.com/search?q=",
            StreamingService.APPLE_MUSIC to "https://music.apple.com/search?term=",
            StreamingService.TIDAL to "https://tidal.com/search?q=",
            StreamingService.AMAZON_MUSIC to "https://music.amazon.com/search/",
            StreamingService.QOBUZ to "https://www.qobuz.com/us-en/search?q=",
            StreamingService.JIOSAAVN to "https://www.jiosaavn.com/search?q="
        )
        expectedPrefixes.forEach { (service, prefix) ->
            val url = StreamingLinkBuilder.searchFallbackUrl(
                service = service,
                artist = "Daft Punk",
                track = "Veridis Quo"
            )
            assertNotNullUrl(url)
            assertTrue("$service should start with $prefix", url!!.startsWith(prefix))
            assertFalse(url.contains(" "))
        }
    }

    @Test
    fun resolvesExactLinksWithFallbackForMissingServicesAndOrdersPreferredFirst() {
        val links = StreamingLinkBuilder.resolveLinks(
            exactLinks = mapOf(
                StreamingService.SPOTIFY to "https://open.spotify.com/track/123",
                StreamingService.TIDAL to "https://listen.tidal.com/track/456"
            ),
            artist = "Radiohead",
            track = "Nude",
            preferredService = StreamingService.TIDAL,
            installedServices = setOf(StreamingService.SPOTIFY, StreamingService.TIDAL)
        )

        assertEquals(StreamingService.entries.size, links.size)
        assertEquals(StreamingService.TIDAL, links.first().service)
        assertTrue(links.first().isExact)
        assertEquals("https://listen.tidal.com/track/456", links.first().url)

        val spotify = links.first { it.service == StreamingService.SPOTIFY }
        assertTrue(spotify.isExact)

        val youtubeMusic = links.first { it.service == StreamingService.YOUTUBE_MUSIC }
        assertFalse(youtubeMusic.isExact)
        assertTrue(youtubeMusic.url.startsWith("https://music.youtube.com/search?q="))
    }

    @Test
    fun automaticPreferredUsesFirstInstalledServiceInTableOrder() {
        val preferred = StreamingLinkBuilder.defaultPreferredService(
            setOf(StreamingService.QOBUZ, StreamingService.APPLE_MUSIC)
        )
        assertEquals(StreamingService.APPLE_MUSIC, preferred)

        val links = StreamingLinkBuilder.resolveLinks(
            exactLinks = emptyMap(),
            artist = "Daft Punk",
            track = "Veridis Quo",
            preferredService = null,
            installedServices = setOf(StreamingService.QOBUZ, StreamingService.APPLE_MUSIC)
        )
        assertEquals(StreamingService.APPLE_MUSIC, links.first().service)
        assertFalse(links.first().isExact)
    }

    @Test
    fun returnsEmptyListWhenArtistAndTrackAreBlank() {
        assertNull(StreamingLinkBuilder.searchFallbackUrl(StreamingService.SPOTIFY, " ", ""))
        val links = StreamingLinkBuilder.resolveLinks(
            exactLinks = emptyMap(),
            artist = "",
            track = "",
            preferredService = null,
            installedServices = emptySet()
        )
        assertTrue(links.isEmpty())
    }

    private fun assertNotNullUrl(url: String?) {
        assertTrue("Expected non-null HTTP URL", StreamingLinkBuilder.isValidHttpUrl(url))
    }
}

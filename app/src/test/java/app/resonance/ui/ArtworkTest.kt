package app.resonance.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtworkTest {
    @Test
    fun lookupMatchesArtistAndTrackIgnoringCaseAndWhitespace() {
        val cache = mapOf("Earth, Wind & Fire|||Let's Groove" to "https://example.test/cover.jpg")

        assertEquals(
            "https://example.test/cover.jpg",
            cache.artworkUrlFor(" earth, wind & fire ", "LET'S GROOVE")
        )
    }

    @Test
    fun lookupRejectsBlankTrackIdentities() {
        val cache = mapOf("Artist|||Track" to "https://example.test/cover.jpg")

        assertNull(cache.artworkUrlFor("", "Track"))
        assertNull(cache.artworkUrlFor("Artist", " "))
    }
}

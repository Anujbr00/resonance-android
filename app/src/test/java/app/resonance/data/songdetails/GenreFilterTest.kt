package app.resonance.data.songdetails

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GenreFilterTest {
    @Test
    fun rejectsNonGenreUmbrellaAndSoundtrackLabels() {
        assertNull(GenreFilter.clean("Bollywood"))
        assertNull(GenreFilter.clean("bollywood"))
        assertNull(GenreFilter.clean("Soundtrack"))
        assertNull(GenreFilter.clean("Original Motion Picture Soundtrack"))
        assertNull(GenreFilter.clean("Movie Soundtrack"))
        assertNull(GenreFilter.clean("Films/Games"))
        assertNull(GenreFilter.clean("Filmi"))
        assertNull(GenreFilter.clean("Indian film music"))
        assertNull(GenreFilter.clean("Regional Indian"))
        assertNull(GenreFilter.clean("Pakistani"))
        assertNull(GenreFilter.clean("2010s"))
        assertNull(GenreFilter.clean("atif", artist = "Atif Aslam", track = "Tera Hone Laga Hoon"))
        assertNull(GenreFilter.clean("atif aslam", artist = "Atif Aslam", track = "Tera Hone Laga Hoon"))
        assertNull(GenreFilter.clean("mb_artist_credit"))
        assertNull(GenreFilter.clean("film composer"))
        assertNull(GenreFilter.clean("hindi film music"))
        assertNull(GenreFilter.clean("world music"))
    }

    @Test
    fun keepsAndFormatsMusicalGenresAndMoods() {
        assertEquals("Pop", GenreFilter.clean("pop"))
        assertEquals("Indian Pop", GenreFilter.clean("indian pop"))
        assertEquals("Pakistani Pop", GenreFilter.clean("pakistani pop", artist = "Atif Aslam", track = "Tera Hone Laga Hoon"))
        assertEquals("Folk-pop", GenreFilter.clean("folk-pop"))
        assertEquals("Qawwali", GenreFilter.clean("qawwali"))
        assertEquals("Rock", GenreFilter.clean("rock"))
        assertEquals("Sad", GenreFilter.clean("sad"))
        assertEquals("Soul", GenreFilter.clean("soul", artist = "Train", track = "Hey, Soul Sister"))
        assertEquals("Dance", GenreFilter.clean("dance"))
        assertEquals(
            "Folk-pop",
            GenreFilter.pickFirstMusicalGenre(listOf("Indian film music", "folk-pop", "item number"))
        )
    }

    @Test
    fun pickFirstMusicalGenreSkipsBollywoodAndSoundtrackInOrderedCandidates() {
        val picked = GenreFilter.pickFirstMusicalGenre(
            candidates = listOf("Bollywood", "Soundtrack", "indian pop"),
            artist = "Arijit Singh",
            track = "Kesariya"
        )
        assertEquals("Indian Pop", picked)
    }
}

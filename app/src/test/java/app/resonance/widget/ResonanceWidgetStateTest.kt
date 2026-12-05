package app.resonance.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResonanceWidgetStateTest {
    @Test
    fun signedOutShowsSignInPrompt() {
        val state = ResonanceWidgetState.resolveFromValues(
            period = "month",
            username = null,
            totalPlays = null,
            minutes = null,
            totalArtists = null,
            streakDays = null,
            topArtistName = null,
            topArtistPlays = null,
            topTrackTitle = null,
            topTrackArtist = null
        )
        assertFalse(state.showStatsGrid)
        assertEquals("Sign in to Resonance", state.emptyTitle)
        assertEquals("MONTH ▾", state.periodLabel)
        assertNull(state.streakBadge)
    }

    @Test
    fun activeStatsFormatCountsListeningTimeStreakAndTopPicks() {
        val state = ResonanceWidgetState.resolveFromValues(
            period = "week",
            username = "aizen",
            totalPlays = 1248L,
            minutes = 255L,
            totalArtists = 42L,
            streakDays = 7L,
            topArtistName = "Pritam",
            topArtistPlays = 38L,
            topTrackTitle = "Kesariya",
            topTrackArtist = "Arijit Singh"
        )
        assertTrue(state.showStatsGrid)
        assertEquals("WEEK ▾", state.periodLabel)
        assertEquals("7d streak", state.streakBadge)
        assertEquals("1,248", state.playsText)
        assertEquals("4h 15m", state.listeningText)
        assertEquals("42", state.artistsText)
        assertEquals("#1 Artist: Pritam (38 plays)", state.topArtistLine)
        assertEquals("#1 Track: Kesariya · Arijit Singh", state.topTrackLine)
    }

    @Test
    fun periodCyclesThroughAllSupportedWindows() {
        assertEquals("week", ResonanceWidgetState.nextPeriod("day"))
        assertEquals("month", ResonanceWidgetState.nextPeriod("week"))
        assertEquals("year", ResonanceWidgetState.nextPeriod("month"))
        assertEquals("all", ResonanceWidgetState.nextPeriod("year"))
        assertEquals("day", ResonanceWidgetState.nextPeriod("all"))
    }
}

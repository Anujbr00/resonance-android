package app.resonance.scrobble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackProgressTest {
    @Test
    fun pausedTimeDoesNotCountTowardThreshold() {
        val progress = PlaybackProgress()
        progress.start(1_000L)
        progress.pause(31_000L)

        assertEquals(30_000L, progress.totalAt(90_000L))
        assertFalse(progress.hasReachedThreshold(60_000L, 90_000L))

        progress.start(90_000L)
        assertTrue(progress.hasReachedThreshold(60_000L, 120_000L))
        progress.pause(120_000L)
        assertTrue(progress.hasReachedThreshold(60_000L, 200_000L))
    }

    @Test
    fun recoveredProgressUsesMediaPositionToExcludeTimeServiceWasPaused() {
        assertEquals(
            7_000L,
            PlaybackProgress.recoveredPlaybackMs(
                checkpointElapsedMs = 10_000L,
                checkpointPositionMs = 42_000L,
                nowElapsedMs = 50_000L,
                positionMs = 49_000L
            )
        )
    }

    @Test
    fun recoveredProgressDoesNotCountBackwardSeekOrElapsedBeyondPosition() {
        assertEquals(
            0L,
            PlaybackProgress.recoveredPlaybackMs(10_000L, 42_000L, 50_000L, 30_000L)
        )
        assertEquals(
            40_000L,
            PlaybackProgress.recoveredPlaybackMs(10_000L, 42_000L, 50_000L, 100_000L)
        )
    }

    @Test
    fun thresholdUsesConfiguredPercentWithoutCap() {
        assertEquals(150_000L, ScrobbleThreshold.forDuration(300_000L, 50))
        assertEquals(300_000L, ScrobbleThreshold.forDuration(300_000L, 100))
        assertEquals(5_000_000L, ScrobbleThreshold.forDuration(10_000_000L, 50))
        assertEquals(4 * 60 * 1_000L, ScrobbleThreshold.forDuration(null, 80))
    }

    @Test
    fun thresholdClampsPreferenceAndNeverRoundsPositiveDurationsToZero() {
        assertEquals(1L, ScrobbleThreshold.forDuration(1L, 0))
        assertEquals(1L, ScrobbleThreshold.forDuration(1L, 100))
        assertEquals(10_000L, ScrobbleThreshold.forDuration(10_000L, 200))
    }
}

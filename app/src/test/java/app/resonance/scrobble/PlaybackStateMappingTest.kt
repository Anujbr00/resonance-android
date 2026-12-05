package app.resonance.scrobble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStateMappingTest {
    @Test
    fun playingShowsNowPlayingAndRunsTimer() {
        val result = PlaybackStateMapper.map(PlaybackStateCodes.PLAYING)
        assertTrue(result.showNowPlaying)
        assertEquals(ScrobbleTimerState.RUNNING, result.timerState)
    }

    @Test
    fun pausedAndBufferingClearNowPlayingAndPauseTimer() {
        val paused = PlaybackStateMapper.map(PlaybackStateCodes.PAUSED)
        assertFalse(paused.showNowPlaying)
        assertEquals(ScrobbleTimerState.PAUSED, paused.timerState)

        val buffering = PlaybackStateMapper.map(PlaybackStateCodes.BUFFERING)
        assertFalse(buffering.showNowPlaying)
        assertEquals(ScrobbleTimerState.PAUSED, buffering.timerState)
    }

    @Test
    fun stoppedNoneAndErrorClearNowPlayingAndStopTimer() {
        for (code in listOf(
            PlaybackStateCodes.STOPPED,
            PlaybackStateCodes.NONE,
            PlaybackStateCodes.ERROR
        )) {
            val result = PlaybackStateMapper.map(code)
            assertFalse("Expected now playing cleared for state $code", result.showNowPlaying)
            assertEquals("Expected timer stopped for state $code", ScrobbleTimerState.STOPPED, result.timerState)
        }
    }

    @Test
    fun transientStatesNeverShowNowPlaying() {
        for (code in listOf(
            PlaybackStateCodes.CONNECTING,
            PlaybackStateCodes.FAST_FORWARDING,
            PlaybackStateCodes.REWINDING,
            PlaybackStateCodes.SKIPPING_TO_PREVIOUS,
            PlaybackStateCodes.SKIPPING_TO_NEXT,
            PlaybackStateCodes.SKIPPING_TO_QUEUE_ITEM
        )) {
            val result = PlaybackStateMapper.map(code)
            assertFalse(result.showNowPlaying)
            assertEquals(ScrobbleTimerState.PAUSED, result.timerState)
        }
    }

    @Test
    fun watchdogEstimatesEndWithSpeedAndGrace() {
        val deadline = PlaybackWatchdog.estimateEndElapsedMs(
            positionMs = 170_000L,
            playbackSpeed = 2.0f,
            lastPositionUpdateElapsedMs = 50_000L,
            durationMs = 180_000L,
            fallbackNowElapsedMs = 50_000L,
            graceMs = 3_000L
        )
        // 10_000 ms remaining track time at 2x speed = 5_000 ms real time + 3_000 ms grace.
        assertEquals(58_000L, deadline)

        assertFalse(
            PlaybackWatchdog.isExpired(
                playbackState = PlaybackStateCodes.PLAYING,
                positionMs = 170_000L,
                playbackSpeed = 2.0f,
                lastPositionUpdateElapsedMs = 50_000L,
                durationMs = 180_000L,
                nowElapsedMs = 57_999L,
                graceMs = 3_000L
            )
        )
        assertTrue(
            PlaybackWatchdog.isExpired(
                playbackState = PlaybackStateCodes.PLAYING,
                positionMs = 170_000L,
                playbackSpeed = 2.0f,
                lastPositionUpdateElapsedMs = 50_000L,
                durationMs = 180_000L,
                nowElapsedMs = 58_000L,
                graceMs = 3_000L
            )
        )
    }

    @Test
    fun watchdogReturnsNullWhenDurationUnknown() {
        assertNull(
            PlaybackWatchdog.estimateEndElapsedMs(
                positionMs = 10_000L,
                playbackSpeed = 1.0f,
                lastPositionUpdateElapsedMs = 1_000L,
                durationMs = null,
                fallbackNowElapsedMs = 1_000L
            )
        )
    }

    @Test
    fun quirksRegistryStartsEmpty() {
        assertTrue(MediaPlayerQuirks.entries.isEmpty())
        assertNull(MediaPlayerQuirks.forPackage("com.spotify.music"))
    }
}

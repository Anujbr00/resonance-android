package app.resonance.scrobble

/**
 * Pure-Kotlin mirror of Android's [android.media.session.PlaybackState] integer constants
 * so state mapping and session selection can be unit-tested on the JVM without Android mocks.
 */
internal object PlaybackStateCodes {
    const val NONE = 0
    const val STOPPED = 1
    const val PAUSED = 2
    const val PLAYING = 3
    const val FAST_FORWARDING = 4
    const val REWINDING = 5
    const val BUFFERING = 6
    const val ERROR = 7
    const val CONNECTING = 8
    const val SKIPPING_TO_PREVIOUS = 9
    const val SKIPPING_TO_NEXT = 10
    const val SKIPPING_TO_QUEUE_ITEM = 11
}

internal enum class ScrobbleTimerState {
    RUNNING,
    PAUSED,
    STOPPED
}

internal data class PlaybackDisposition(
    val showNowPlaying: Boolean,
    val timerState: ScrobbleTimerState
)

internal object PlaybackStateMapper {
    fun map(playbackState: Int): PlaybackDisposition = when (playbackState) {
        PlaybackStateCodes.PLAYING -> PlaybackDisposition(
            showNowPlaying = true,
            timerState = ScrobbleTimerState.RUNNING
        )
        PlaybackStateCodes.PAUSED,
        PlaybackStateCodes.BUFFERING,
        PlaybackStateCodes.FAST_FORWARDING,
        PlaybackStateCodes.REWINDING,
        PlaybackStateCodes.CONNECTING,
        PlaybackStateCodes.SKIPPING_TO_PREVIOUS,
        PlaybackStateCodes.SKIPPING_TO_NEXT,
        PlaybackStateCodes.SKIPPING_TO_QUEUE_ITEM -> PlaybackDisposition(
            showNowPlaying = false,
            timerState = ScrobbleTimerState.PAUSED
        )
        PlaybackStateCodes.STOPPED,
        PlaybackStateCodes.NONE,
        PlaybackStateCodes.ERROR -> PlaybackDisposition(
            showNowPlaying = false,
            timerState = ScrobbleTimerState.STOPPED
        )
        else -> PlaybackDisposition(
            showNowPlaying = false,
            timerState = ScrobbleTimerState.STOPPED
        )
    }
}

internal data class PlayerQuirk(
    val disableWatchdog: Boolean = false,
    val watchdogGraceMs: Long? = null
)

/**
 * Isolated per-package quirks for players that report media session state badly.
 * Starts empty; add entries only with reproduced device evidence.
 */
internal object MediaPlayerQuirks {
    val entries: Map<String, PlayerQuirk> = emptyMap()

    fun forPackage(packageName: String): PlayerQuirk? = entries[packageName]
}

internal object PlaybackWatchdog {
    const val DEFAULT_GRACE_MS = 3_000L

    fun estimatedPositionMs(
        playbackState: Int,
        positionMs: Long,
        playbackSpeed: Float,
        lastPositionUpdateElapsedMs: Long,
        nowElapsedMs: Long
    ): Long {
        val base = positionMs.coerceAtLeast(0L)
        if (playbackState != PlaybackStateCodes.PLAYING || lastPositionUpdateElapsedMs <= 0L) {
            return base
        }
        val speed = if (playbackSpeed > 0f) playbackSpeed else 1.0f
        val elapsed = (nowElapsedMs - lastPositionUpdateElapsedMs).coerceAtLeast(0L)
        return (base + (elapsed * speed).toLong()).coerceAtLeast(0L)
    }

    fun estimateEndElapsedMs(
        positionMs: Long,
        playbackSpeed: Float,
        lastPositionUpdateElapsedMs: Long,
        durationMs: Long?,
        fallbackNowElapsedMs: Long,
        graceMs: Long = DEFAULT_GRACE_MS
    ): Long? {
        val duration = durationMs?.takeIf { it > 0L } ?: return null
        val speed = if (playbackSpeed > 0f) playbackSpeed else 1.0f
        val anchorElapsed = if (lastPositionUpdateElapsedMs > 0L) {
            lastPositionUpdateElapsedMs
        } else {
            fallbackNowElapsedMs
        }
        val basePosition = positionMs.coerceAtLeast(0L)
        val remainingTrackMs = (duration - basePosition).coerceAtLeast(0L)
        val remainingWallMs = (remainingTrackMs / speed).toLong().coerceAtLeast(0L)
        return anchorElapsed + remainingWallMs + graceMs.coerceAtLeast(0L)
    }

    fun isExpired(
        playbackState: Int,
        positionMs: Long,
        playbackSpeed: Float,
        lastPositionUpdateElapsedMs: Long,
        durationMs: Long?,
        nowElapsedMs: Long,
        graceMs: Long = DEFAULT_GRACE_MS
    ): Boolean {
        if (playbackState != PlaybackStateCodes.PLAYING) return false
        val deadline = estimateEndElapsedMs(
            positionMs = positionMs,
            playbackSpeed = playbackSpeed,
            lastPositionUpdateElapsedMs = lastPositionUpdateElapsedMs,
            durationMs = durationMs,
            fallbackNowElapsedMs = nowElapsedMs,
            graceMs = graceMs
        ) ?: return false
        return nowElapsedMs >= deadline
    }
}

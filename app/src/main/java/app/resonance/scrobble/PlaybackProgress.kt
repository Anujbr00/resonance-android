package app.resonance.scrobble

internal class PlaybackProgress(
    var accumulatedMs: Long = 0L,
    var playingSinceElapsedMs: Long? = null
) {
    fun start(nowElapsedMs: Long) {
        if (playingSinceElapsedMs == null) playingSinceElapsedMs = nowElapsedMs
    }

    fun pause(nowElapsedMs: Long) {
        playingSinceElapsedMs?.let { started ->
            accumulatedMs += (nowElapsedMs - started).coerceAtLeast(0L)
        }
        playingSinceElapsedMs = null
    }

    fun checkpoint(nowElapsedMs: Long) {
        playingSinceElapsedMs?.let { started ->
            accumulatedMs += (nowElapsedMs - started).coerceAtLeast(0L)
            playingSinceElapsedMs = nowElapsedMs
        }
    }

    fun totalAt(nowElapsedMs: Long): Long =
        accumulatedMs + (playingSinceElapsedMs?.let { (nowElapsedMs - it).coerceAtLeast(0L) } ?: 0L)

    fun hasReachedThreshold(thresholdMs: Long, nowElapsedMs: Long): Boolean =
        totalAt(nowElapsedMs) >= thresholdMs

    companion object {
        fun recoveredPlaybackMs(
            checkpointElapsedMs: Long,
            checkpointPositionMs: Long,
            nowElapsedMs: Long,
            positionMs: Long
        ): Long {
            if (checkpointElapsedMs <= 0L || checkpointPositionMs < 0L || positionMs < checkpointPositionMs) {
                return 0L
            }
            val elapsed = (nowElapsedMs - checkpointElapsedMs).coerceAtLeast(0L)
            val positionDelta = positionMs - checkpointPositionMs
            return minOf(elapsed, positionDelta)
        }
    }
}

internal object ScrobbleThreshold {
    const val DEFAULT_PERCENT = 50
    const val MIN_PERCENT = 10
    const val MAX_PERCENT = 100
    const val UNKNOWN_DURATION_MS = 4 * 60 * 1_000L

    fun forDuration(durationMs: Long?, percent: Int): Long {
        val duration = durationMs?.takeIf { it > 0L } ?: return UNKNOWN_DURATION_MS
        val safePercent = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        return ((duration / 100L) * safePercent + (duration % 100L) * safePercent / 100L)
            .coerceAtLeast(1L)
    }
}

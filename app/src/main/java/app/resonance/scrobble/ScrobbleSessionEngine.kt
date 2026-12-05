package app.resonance.scrobble

import java.util.concurrent.TimeUnit

internal data class SavedTrackerState(
    val key: String,
    val firstSeenWallMs: Long,
    val queued: Boolean,
    val accumulatedMs: Long,
    val checkpointElapsedMs: Long,
    val positionMs: Long
)

internal interface SessionEngineHost {
    fun isPackageAllowed(packageName: String): Boolean
    fun thresholdPercent(): Int
    fun restoreCheckpoint(key: String): SavedTrackerState?
    fun saveCheckpoint(state: SavedTrackerState)
    fun clearCheckpoint()
    fun onShowNowPlaying(active: ActivePlayingSession, trackChanged: Boolean)
    fun onClearNowPlaying()
    fun onEnqueueEligible(
        artist: String,
        track: String,
        album: String?,
        listenedAtWallMs: Long,
        source: String,
        durationMs: Long?
    ): Boolean

    fun schedulePositionPoll(delayMs: Long)
    fun cancelPositionPoll()
    fun scheduleThresholdCheck(delayMs: Long)
    fun cancelThresholdCheck()
    fun scheduleWatchdog(delayMs: Long)
    fun cancelWatchdog()
}

/**
 * Coordinates active media sessions, playback state transitions, accumulated scrobble progress,
 * and track-end watchdog expiry in pure Kotlin so the full flow can be unit-tested.
 */
internal class ScrobbleSessionEngine(
    private val host: SessionEngineHost,
    private val elapsedMs: () -> Long,
    private val wallMs: () -> Long
) {
    private val progress = PlaybackProgress()
    private var currentKey: String? = null
    private var thresholdMs = TimeUnit.MINUTES.toMillis(4)
    private var currentThresholdPercent = ScrobbleThreshold.DEFAULT_PERCENT
    private var queued = false
    private var firstSeenWallTimeMs = 0L
    private var currentArtist = ""
    private var currentTitle = ""
    private var currentAlbum: String? = null
    private var currentDurationMs: Long? = null
    private var currentSource = ""
    private var lastPlaybackPositionMs = -1L
    private var lastEvaluation = SessionEvaluation(null, ScrobbleTimerState.STOPPED)

    private val coordinator = MediaSessionCoordinator { evaluation ->
        handleEvaluation(evaluation)
    }.apply {
        currentElapsedMsProvider = elapsedMs
    }

    fun registeredCallbackCount(): Int = coordinator.registeredCallbackCount()
    fun currentTimerState(): ScrobbleTimerState = lastEvaluation.timerState
    fun currentAccumulatedMs(): Long = progress.totalAt(elapsedMs())
    fun isShowingNowPlaying(): Boolean = lastEvaluation.activePlaying != null

    fun onActiveSessionsChanged(handles: List<MediaSessionHandle>) {
        coordinator.updateSessions(
            handles = handles,
            isPackageAllowed = host::isPackageAllowed,
            nowElapsedMs = elapsedMs()
        )
    }

    fun onPositionPollTick() {
        if (lastEvaluation.activePlaying == null) return
        coordinator.evaluate(nowElapsedMs = elapsedMs())
    }

    fun onThresholdCheckTick() {
        val now = elapsedMs()
        val evaluation = coordinator.evaluate(nowElapsedMs = now)
        if (evaluation.activePlaying == null) return

        if (!progress.hasReachedThreshold(thresholdMs, now)) {
            rescheduleThresholdCheck(now)
            return
        }
        if (!enqueueCurrentTrackIfEligible(now)) {
            host.scheduleThresholdCheck(QUEUE_RETRY_INTERVAL_MS)
        }
    }

    fun onWatchdogTick() {
        coordinator.evaluate(nowElapsedMs = elapsedMs())
    }

    fun onDisconnect() {
        coordinator.disconnect()
    }

    private fun handleEvaluation(evaluation: SessionEvaluation) {
        lastEvaluation = evaluation
        val now = elapsedMs()
        val active = evaluation.activePlaying
        if (active == null) {
            when (evaluation.timerState) {
                ScrobbleTimerState.PAUSED -> pauseTracker(now)
                ScrobbleTimerState.STOPPED,
                ScrobbleTimerState.RUNNING -> stopTracker(now)
            }
            return
        }

        val snapshot = active.snapshot
        val key = snapshot.trackKey
        val position = active.estimatedPositionMs
        val selectedThresholdPercent = host.thresholdPercent()
        val trackChanged = key != currentKey

        if (trackChanged) {
            if (currentKey != null) {
                progress.pause(now)
                enqueueCurrentTrackIfEligible(now)
            }
            currentArtist = snapshot.artist
            currentTitle = snapshot.title
            currentAlbum = snapshot.album
            currentDurationMs = snapshot.durationMs
            currentSource = snapshot.packageName
            currentThresholdPercent = selectedThresholdPercent
            thresholdMs = ScrobbleThreshold.forDuration(snapshot.durationMs, currentThresholdPercent)

            val restored = if (currentKey == null) restoreFromCheckpoint(key, position, now) else false
            if (!restored) {
                currentKey = key
                progress.accumulatedMs = 0L
                progress.playingSinceElapsedMs = null
                queued = false
                lastPlaybackPositionMs = -1L
                firstSeenWallTimeMs = wallMs()
            }
        } else if (selectedThresholdPercent != currentThresholdPercent) {
            currentThresholdPercent = selectedThresholdPercent
            thresholdMs = ScrobbleThreshold.forDuration(snapshot.durationMs, currentThresholdPercent)
        }

        detectPlaybackWrap(position, snapshot.durationMs, now)
        if (position >= 0L) lastPlaybackPositionMs = position

        if (!queued && progress.playingSinceElapsedMs == null) {
            progress.start(now)
        }
        persistCheckpoint(position, now)
        host.onShowNowPlaying(active, trackChanged)
        rescheduleThresholdCheck(now)
        host.schedulePositionPoll(POSITION_POLL_INTERVAL_MS)

        val deadline = active.watchdogDeadlineElapsedMs
        if (deadline != null) {
            host.scheduleWatchdog((deadline - now).coerceAtLeast(1L))
        } else {
            host.cancelWatchdog()
        }
    }

    private fun restoreFromCheckpoint(key: String, position: Long, nowElapsedMs: Long): Boolean {
        val saved = host.restoreCheckpoint(key) ?: return false
        currentKey = key
        firstSeenWallTimeMs = saved.firstSeenWallMs
        queued = saved.queued
        progress.accumulatedMs = saved.accumulatedMs.coerceAtLeast(0L) +
            PlaybackProgress.recoveredPlaybackMs(
                checkpointElapsedMs = saved.checkpointElapsedMs,
                checkpointPositionMs = saved.positionMs,
                nowElapsedMs = nowElapsedMs,
                positionMs = position
            )
        progress.playingSinceElapsedMs = null
        if (!queued) progress.start(nowElapsedMs)
        lastPlaybackPositionMs = saved.positionMs
        return true
    }

    private fun detectPlaybackWrap(position: Long, duration: Long?, nowElapsedMs: Long) {
        val previous = lastPlaybackPositionMs
        val nearTrackEnd = duration != null && previous >= (duration - WRAP_END_WINDOW_MS).coerceAtLeast(0L)
        val wrappedToStart = previous >= 0L && position <= WRAP_START_WINDOW_MS && nearTrackEnd
        if (!wrappedToStart) return

        // Flush the completed cycle before starting the new repeat cycle.
        progress.pause(nowElapsedMs)
        enqueueCurrentTrackIfEligible(nowElapsedMs)
        progress.accumulatedMs = 0L
        progress.playingSinceElapsedMs = null
        progress.start(nowElapsedMs)
        queued = false
        firstSeenWallTimeMs = wallMs()
    }

    private fun pauseTracker(nowElapsedMs: Long) {
        progress.pause(nowElapsedMs)
        host.cancelPositionPoll()
        host.cancelThresholdCheck()
        host.cancelWatchdog()
        if (currentKey != null) {
            enqueueCurrentTrackIfEligible(nowElapsedMs)
            persistCheckpoint(lastPlaybackPositionMs, nowElapsedMs)
        }
        host.onClearNowPlaying()
    }

    private fun stopTracker(nowElapsedMs: Long) {
        progress.pause(nowElapsedMs)
        host.cancelPositionPoll()
        host.cancelThresholdCheck()
        host.cancelWatchdog()
        if (currentKey != null) {
            enqueueCurrentTrackIfEligible(nowElapsedMs)
        }
        currentKey = null
        progress.accumulatedMs = 0L
        progress.playingSinceElapsedMs = null
        queued = false
        firstSeenWallTimeMs = 0L
        currentArtist = ""
        currentTitle = ""
        currentAlbum = null
        currentDurationMs = null
        currentSource = ""
        lastPlaybackPositionMs = -1L
        host.clearCheckpoint()
        host.onClearNowPlaying()
    }

    private fun persistCheckpoint(position: Long, nowElapsedMs: Long) {
        val key = currentKey ?: return
        progress.checkpoint(nowElapsedMs)
        host.saveCheckpoint(
            SavedTrackerState(
                key = key,
                firstSeenWallMs = firstSeenWallTimeMs,
                queued = queued,
                accumulatedMs = progress.accumulatedMs,
                checkpointElapsedMs = nowElapsedMs,
                positionMs = position
            )
        )
    }

    private fun rescheduleThresholdCheck(nowElapsedMs: Long) {
        if (queued) {
            host.cancelThresholdCheck()
            return
        }
        val remaining = (thresholdMs - progress.totalAt(nowElapsedMs)).coerceAtLeast(0L)
        host.scheduleThresholdCheck(remaining)
    }

    private fun enqueueCurrentTrackIfEligible(nowElapsedMs: Long): Boolean {
        if (queued || currentKey == null || !progress.hasReachedThreshold(thresholdMs, nowElapsedMs)) {
            return queued
        }
        val success = host.onEnqueueEligible(
            artist = currentArtist,
            track = currentTitle,
            album = currentAlbum,
            listenedAtWallMs = firstSeenWallTimeMs,
            source = currentSource,
            durationMs = currentDurationMs
        )
        if (!success) return false
        queued = true
        persistCheckpoint(lastPlaybackPositionMs, nowElapsedMs)
        return true
    }

    companion object {
        const val POSITION_POLL_INTERVAL_MS = 1_000L
        private const val QUEUE_RETRY_INTERVAL_MS = 1_000L
        private const val WRAP_END_WINDOW_MS = 12_000L
        private const val WRAP_START_WINDOW_MS = 5_000L
    }
}

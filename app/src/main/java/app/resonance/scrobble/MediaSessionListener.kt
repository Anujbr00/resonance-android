package app.resonance.scrobble

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.resonance.data.ScrobbleWorker
import app.resonance.data.SecureStore
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Observes Android media sessions exposed by other apps. Does not control playback.
 * Uses accumulated playing time so time spent paused does not count toward the threshold.
 */
class MediaSessionListener : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var currentKey: String? = null
    private var accumulatedPlayingMs = 0L
    private var playingSinceElapsedMs: Long? = null
    private var thresholdMs = TimeUnit.MINUTES.toMillis(4)
    private var queued = false
    private var firstSeenWallTimeMs = 0L
    private var currentArtist = ""
    private var currentTitle = ""
    private var currentAlbum: String? = null
    private var currentDurationMs: Long? = null
    private var currentSource = ""
    private var lastPlaybackPositionMs = -1L

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { observe(controller) }
        override fun onPlaybackStateChanged(state: PlaybackState?) { observe(controller) }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        refreshSessions()
    }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { refreshSessions() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { refreshSessions() }

    private fun refreshSessions() {
        val manager = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(this, MediaSessionListener::class.java)
        val sessions = try { manager.getActiveSessions(component) } catch (_: SecurityException) { emptyList() }
        val playing = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        if (playing?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = playing
            controller?.registerCallback(callback)
            observe(playing)
        }
    }

    private fun observe(active: MediaController?) {
        if (active == null) return
        val metadata = active.metadata ?: return
        val state = active.playbackState ?: return
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
        if (title.isBlank() || artist.isBlank()) return

        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0L }
        val key = "${active.packageName}|$artist|$title|$duration"
        if (key != currentKey) {
            currentKey = key
            accumulatedPlayingMs = 0L
            playingSinceElapsedMs = null
            queued = false
            lastPlaybackPositionMs = -1L
            firstSeenWallTimeMs = System.currentTimeMillis()
            currentArtist = artist
            currentTitle = title
            currentAlbum = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM)
            currentDurationMs = duration
            currentSource = active.packageName
            thresholdMs = duration?.let { minOf(TimeUnit.MINUTES.toMillis(4), it / 2) }
                ?: TimeUnit.MINUTES.toMillis(4)
        }

        // Same metadata can remain active when a player repeats a track.
        // A playback-position wrap marks a new listen cycle.
        val position = state.position
        val previousPosition = lastPlaybackPositionMs
        val nearTrackEnd = duration != null && previousPosition >= (duration - 8_000L).coerceAtLeast(0L)
        val wrappedToStart = previousPosition >= 0L && position in 0L..5_000L && nearTrackEnd
        if (wrappedToStart) {
            accumulatedPlayingMs = 0L
            playingSinceElapsedMs = null
            queued = false
            firstSeenWallTimeMs = System.currentTimeMillis()
        }
        if (position >= 0L) lastPlaybackPositionMs = position

        if (state.state == PlaybackState.STATE_PLAYING) {
            if (playingSinceElapsedMs == null && !queued) playingSinceElapsedMs = SystemClock.elapsedRealtime()
            scheduleThresholdCheck()
        } else {
            accumulateAndPause()
        }
    }

    private fun accumulateAndPause() {
        playingSinceElapsedMs?.let { started ->
            accumulatedPlayingMs += (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
        }
        playingSinceElapsedMs = null
        handler.removeCallbacks(thresholdCheck)
    }

    private fun scheduleThresholdCheck() {
        handler.removeCallbacks(thresholdCheck)
        val currentSegment = playingSinceElapsedMs?.let { SystemClock.elapsedRealtime() - it } ?: 0L
        val remaining = (thresholdMs - accumulatedPlayingMs - currentSegment).coerceAtLeast(0L)
        handler.postDelayed(thresholdCheck, remaining)
    }

    private val thresholdCheck = Runnable {
        val active = controller
        if (queued || active?.playbackState?.state != PlaybackState.STATE_PLAYING) return@Runnable
        val playingSince = playingSinceElapsedMs ?: return@Runnable
        val total = accumulatedPlayingMs + (SystemClock.elapsedRealtime() - playingSince)
        if (total < thresholdMs) {
            scheduleThresholdCheck()
            return@Runnable
        }
        val store = SecureStore(applicationContext)
        if (store.token().isNullOrBlank() || store.username().isNullOrBlank()) return@Runnable
        val listenedAt = Instant.ofEpochMilli(firstSeenWallTimeMs).toString()
        store.enqueue(currentArtist, currentTitle, currentAlbum, listenedAt, currentSource, currentDurationMs)
        queued = true
        val request = OneTimeWorkRequestBuilder<ScrobbleWorker>()
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(applicationContext)
            .enqueueUniqueWork("resonance-scrobble-queue", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        controller?.unregisterCallback(callback)
        super.onDestroy()
    }
}

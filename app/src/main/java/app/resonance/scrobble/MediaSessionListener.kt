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
import android.util.Log
import app.resonance.data.ResonanceApi
import app.resonance.data.ScrobbleWork
import app.resonance.data.SecureStore
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors

/**
 * Observes Android media sessions exposed by other apps. Does not control playback.
 * Polls estimated media position while playing so repeat-one and single-item queue
 * loops can be detected even when the player reuses the same metadata/session.
 */
class MediaSessionListener : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val store: SecureStore by lazy(LazyThreadSafetyMode.NONE) {
        SecureStore(applicationContext)
    }
    private var controller: MediaController? = null
    private var currentKey: String? = null
    private val progress = PlaybackProgress()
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
    private var lastCheckpointElapsedMs = 0L
    private var lastCheckpointPositionMs = -1L
    private var currentArtwork = ""
    private var lastPublishedKey: String? = null
    private var lastPublishedAtMs = 0L
    private var remotePresenceActive = false
    private val presenceExecutor = Executors.newSingleThreadExecutor()

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { observe(controller) }
        override fun onPlaybackStateChanged(state: PlaybackState?) { observe(controller) }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        refreshSessions()
        scheduleSessionRefresh()
        enqueuePendingQueue()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) { refreshSessions() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { refreshSessions() }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        handler.removeCallbacks(sessionRefresh)
        handler.removeCallbacks(positionPoll)
        accumulateAndPause()
    }

    private fun enqueuePendingQueue() {
        val username = store.username() ?: return
        if (!store.token().isNullOrBlank() && store.pendingCount() > 0) {
            ScrobbleWork.enqueue(applicationContext, username)
        }
    }

    private fun scheduleSessionRefresh() {
        handler.removeCallbacks(sessionRefresh)
        handler.postDelayed(sessionRefresh, SESSION_REFRESH_INTERVAL_MS)
    }

    private val sessionRefresh: Runnable = Runnable {
        refreshSessions()
        scheduleSessionRefresh()
    }

    private fun refreshSessions() {
        val manager = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(this, MediaSessionListener::class.java)
        val sessions = try {
            manager.getActiveSessions(component)
        } catch (e: SecurityException) {
            Log.e(TAG, "Notification access no longer permits media-session discovery", e)
            emptyList()
        }
        val allowedSessions = sessions.filter { store.isMediaSourceAllowed(it.packageName) }
        val active = allowedSessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: allowedSessions.firstOrNull { it.sessionToken == controller?.sessionToken }
        if (active?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            if (active == null) {
                controller = null
                handler.removeCallbacks(positionPoll)
                clearNowPlaying()
                accumulateAndPause()
            } else {
                if (currentKey != null) accumulateAndPause()
                controller = active
                controller?.registerCallback(callback)
                observe(active)
            }
        } else if (active != null) {
            observe(active)
        }
    }

    private fun estimatedPosition(state: PlaybackState): Long {
        val base = state.position.coerceAtLeast(0L)
        if (state.state != PlaybackState.STATE_PLAYING || state.lastPositionUpdateTime <= 0L) return base
        val elapsed = (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0L)
        return (base + (elapsed * state.playbackSpeed).toLong()).coerceAtLeast(0L)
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
        val position = estimatedPosition(state)
        val selectedThresholdPercent = store.scrobbleThresholdPercent()
        if (key != currentKey) {
            if (currentKey != null) accumulateAndPause()
            currentArtist = artist
            currentTitle = title
            currentAlbum = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM)
            currentDurationMs = duration
            currentSource = active.packageName
            currentArtwork = resolveArtwork(metadata)
            currentThresholdPercent = selectedThresholdPercent
            thresholdMs = ScrobbleThreshold.forDuration(duration, currentThresholdPercent)
            if (!restoreTracker(key, position, state.state == PlaybackState.STATE_PLAYING)) {
                currentKey = key
                progress.accumulatedMs = 0L
                progress.playingSinceElapsedMs = null
                queued = false
                lastPlaybackPositionMs = -1L
                lastCheckpointElapsedMs = 0L
                lastCheckpointPositionMs = -1L
                firstSeenWallTimeMs = System.currentTimeMillis()
            }
        } else if (selectedThresholdPercent != currentThresholdPercent) {
            currentThresholdPercent = selectedThresholdPercent
            thresholdMs = ScrobbleThreshold.forDuration(duration, currentThresholdPercent)
            scheduleThresholdCheck()
        }

        detectPlaybackWrap(position, duration)
        if (position >= 0L) lastPlaybackPositionMs = position
        writeNowPlaying(active, metadata, position, state.state == PlaybackState.STATE_PLAYING)

        if (state.state == PlaybackState.STATE_PLAYING) {
            if (!queued) resumeProgress(position)
            persistTracker(position)
            scheduleThresholdCheck()
            schedulePositionPoll()
        } else {
            accumulateAndPause()
            handler.removeCallbacks(positionPoll)
        }
    }

    private fun detectPlaybackWrap(position: Long, duration: Long?) {
        val previous = lastPlaybackPositionMs
        val nearTrackEnd = duration != null && previous >= (duration - 12_000L).coerceAtLeast(0L)
        val wrappedToStart = previous >= 0L && position <= 5_000L && nearTrackEnd
        if (!wrappedToStart) return

        // The same song began another playback cycle. Do not key this cycle by metadata;
        // listened_at differentiates it in the pending queue.
        progress.accumulatedMs = 0L
        progress.playingSinceElapsedMs = null
        if (controller?.playbackState?.state == PlaybackState.STATE_PLAYING) {
            progress.start(SystemClock.elapsedRealtime())
        }
        queued = false
        firstSeenWallTimeMs = System.currentTimeMillis()
        scheduleThresholdCheck()
    }

    private fun schedulePositionPoll() {
        handler.removeCallbacks(positionPoll)
        handler.postDelayed(positionPoll, 1_000L)
    }

    private val positionPoll = Runnable {
        val active = controller ?: return@Runnable
        val state = active.playbackState
        if (state?.state == PlaybackState.STATE_PLAYING) observe(active)
    }

    private fun resolveArtwork(metadata: MediaMetadata): String {
        val bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (bitmap != null) {
            return runCatching {
                val file = java.io.File(cacheDir, "now-playing-artwork.jpg")
                file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
                file.absolutePath
            }.getOrDefault("")
        }
        return metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            ?: ""
    }

    private fun publishPresence(isPlaying: Boolean) {
        val enabled = store.shareNowPlaying()
        val token = store.token()
        val username = store.username()
        if (!enabled || !isPlaying || token.isNullOrBlank() || username.isNullOrBlank()) {
            if (remotePresenceActive && !token.isNullOrBlank() && !username.isNullOrBlank()) {
                val oldArtist = currentArtist
                val oldTrack = currentTitle
                val oldAlbum = currentAlbum
                remotePresenceActive = false
                presenceExecutor.execute {
                    runCatching { ResonanceApi().setNowPlaying(token, username, oldArtist, oldTrack, oldAlbum, 1) }
                }
            }
            return
        }
        val key = "$username|$currentArtist|$currentTitle"
        val now = System.currentTimeMillis()
        if (key == lastPublishedKey && now - lastPublishedAtMs < 60_000L) return
        lastPublishedKey = key
        lastPublishedAtMs = now
        remotePresenceActive = true
        val artist = currentArtist
        val track = currentTitle
        val album = currentAlbum
        presenceExecutor.execute {
            runCatching { ResonanceApi().setNowPlaying(token, username, artist, track, album, 180) }
        }
    }

    private fun writeNowPlaying(
        active: MediaController,
        metadata: MediaMetadata,
        position: Long,
        isPlaying: Boolean
    ) {
        val prefs = getSharedPreferences(NOW_PLAYING_PREFS, MODE_PRIVATE)
        prefs.edit().putString("snapshot", JSONObject()
            .put("artist", currentArtist)
            .put("track", currentTitle)
            .put("album", currentAlbum ?: JSONObject.NULL)
            .put("artwork", currentArtwork)
            .put("duration_ms", currentDurationMs ?: JSONObject.NULL)
            .put("position_ms", position)
            .put("is_playing", isPlaying)
            .put("source", active.packageName)
            .put("updated_at", System.currentTimeMillis())
            .toString()).apply()
        publishPresence(isPlaying)
    }

    private fun clearNowPlaying() {
        publishPresence(false)
        getSharedPreferences(NOW_PLAYING_PREFS, MODE_PRIVATE).edit().remove("snapshot").apply()
    }

    private fun restoreTracker(key: String, position: Long, isPlaying: Boolean): Boolean {
        val prefs = getSharedPreferences(NOW_PLAYING_PREFS, MODE_PRIVATE)
        val raw = prefs.getString("tracker", null) ?: return false
        val saved = try {
            JSONObject(raw)
        } catch (e: JSONException) {
            Log.e(TAG, "Discarding unreadable playback checkpoint", e)
            prefs.edit().remove("tracker").apply()
            return false
        }
        if (saved.optString("key") != key) return false

        val now = SystemClock.elapsedRealtime()
        val checkpointElapsed = saved.optLong("checkpoint_elapsed_ms")
        val checkpointPosition = saved.optLong("position_ms", -1L)
        currentKey = key
        firstSeenWallTimeMs = saved.optLong("first_seen_wall_ms", System.currentTimeMillis())
        queued = saved.optBoolean("queued", false)
        progress.accumulatedMs = saved.optLong("accumulated_ms", 0L).coerceAtLeast(0L)
        progress.accumulatedMs += PlaybackProgress.recoveredPlaybackMs(
            checkpointElapsed,
            checkpointPosition,
            now,
            position
        )
        progress.playingSinceElapsedMs = null
        if (isPlaying && !queued) progress.start(now)
        lastPlaybackPositionMs = checkpointPosition
        lastCheckpointElapsedMs = now
        lastCheckpointPositionMs = position
        return true
    }

    private fun resumeProgress(position: Long) {
        if (progress.playingSinceElapsedMs != null) return
        val now = SystemClock.elapsedRealtime()
        progress.accumulatedMs += PlaybackProgress.recoveredPlaybackMs(
            lastCheckpointElapsedMs,
            lastCheckpointPositionMs,
            now,
            position
        )
        progress.start(now)
    }

    private fun persistTracker(position: Long) {
        val key = currentKey ?: return
        val now = SystemClock.elapsedRealtime()
        progress.checkpoint(now)
        val value = JSONObject()
            .put("key", key)
            .put("first_seen_wall_ms", firstSeenWallTimeMs)
            .put("queued", queued)
            .put("accumulated_ms", progress.accumulatedMs)
            .put("checkpoint_elapsed_ms", now)
            .put("position_ms", position)
        lastCheckpointElapsedMs = now
        lastCheckpointPositionMs = position
        getSharedPreferences(NOW_PLAYING_PREFS, MODE_PRIVATE)
            .edit()
            .putString("tracker", value.toString())
            .apply()
    }

    private fun accumulateAndPause() {
        progress.pause(SystemClock.elapsedRealtime())
        handler.removeCallbacks(thresholdCheck)
        enqueueCurrentTrackIfEligible()
        persistTracker(lastPlaybackPositionMs)
    }

    private fun scheduleThresholdCheck() {
        handler.removeCallbacks(thresholdCheck)
        val remaining = (
            thresholdMs - progress.totalAt(SystemClock.elapsedRealtime())
        ).coerceAtLeast(0L)
        handler.postDelayed(thresholdCheck, remaining)
    }

    private val thresholdCheck: Runnable = Runnable {
        val active = controller
        if (active?.playbackState?.state != PlaybackState.STATE_PLAYING) {
            accumulateAndPause()
            return@Runnable
        }
        if (!progress.hasReachedThreshold(thresholdMs, SystemClock.elapsedRealtime())) {
            scheduleThresholdCheck()
            return@Runnable
        }
        if (!enqueueCurrentTrackIfEligible()) {
            handler.postDelayed(thresholdCheck, QUEUE_RETRY_INTERVAL_MS)
        }
    }

    private fun enqueueCurrentTrackIfEligible(): Boolean {
        if (queued || currentKey == null ||
            !progress.hasReachedThreshold(thresholdMs, SystemClock.elapsedRealtime())
        ) return queued

        if (store.token().isNullOrBlank()) return false
        val username = store.username() ?: return false
        val listenedAt = Instant.ofEpochMilli(firstSeenWallTimeMs).toString()
        if (!store.enqueue(
                currentArtist,
                currentTitle,
                currentAlbum,
                listenedAt,
                currentSource,
                currentDurationMs
            )
        ) {
            Log.e(TAG, "Could not persist an eligible listen to the local queue")
            return false
        }
        queued = true
        persistTracker(lastPlaybackPositionMs)
        ScrobbleWork.enqueue(applicationContext, username)
        return true
    }

    override fun onDestroy() {
        accumulateAndPause()
        handler.removeCallbacksAndMessages(null)
        controller?.unregisterCallback(callback)
        super.onDestroy()
    }

    companion object {
        const val NOW_PLAYING_PREFS = "resonance_now_playing"
        private const val TAG = "MediaSessionListener"
        private const val SESSION_REFRESH_INTERVAL_MS = 5_000L
        private const val QUEUE_RETRY_INTERVAL_MS = 1_000L
    }
}

package app.resonance.discord

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import org.json.JSONObject
import kotlin.math.abs

/** The track metadata needed to render a Discord listening activity. */
internal data class DiscordPlayback(
    val packageName: String,
    val title: String,
    val artist: String,
    val album: String?,
    val artworkUrl: String?,
    val positionMs: Long,
    val durationMs: Long?,
    val trackKey: String
)

internal fun isValidDiscordApplicationId(value: String?): Boolean {
    if (value == null || value.length !in 15..21) return false
    if (!value.all { it in '0'..'9' }) return false
    return value.toLongOrNull()?.let { it > 0L } == true
}

/**
 * True when a fresh activity frame is worth sending. Discord keeps rendering the previous
 * timestamps, so unchanged tracks only need a correction when playback seeks or wraps.
 */
internal fun shouldPublishDiscordActivity(
    playback: DiscordPlayback,
    lastTrackKey: String?,
    lastArtworkUrl: String?,
    lastPositionMs: Long,
    lastPublishedAtMs: Long,
    nowMs: Long,
    force: Boolean = false
): Boolean {
    if (force || playback.trackKey != lastTrackKey) return true
    if (playback.artworkUrl != lastArtworkUrl) return true
    val elapsedMs = (nowMs - lastPublishedAtMs).coerceAtLeast(0L)
    val expectedPositionMs = lastPositionMs + elapsedMs
    return abs(playback.positionMs - expectedPositionMs) > POSITION_DRIFT_MS
}

private const val POSITION_DRIFT_MS = 4_000L

internal object DiscordActivityPayload {
    private const val MAX_TEXT_LENGTH = 128
    private const val MAX_ARTWORK_URL_LENGTH = 300

    fun setActivity(playback: DiscordPlayback, nowMs: Long, pid: Int): String {
        val durationMs = playback.durationMs?.takeIf { it > 0L }
        val positionMs = playback.positionMs.coerceAtLeast(0L).let { position ->
            if (durationMs != null) position.coerceAtMost(durationMs) else position
        }
        val startMs = (nowMs - positionMs).coerceAtLeast(0L)

        val activity = JSONObject()
            .put("name", "Resonance")
            .put("type", 2) // ActivityType.LISTENING
            .put("status_display_type", 2) // Show the track title in Discord member lists.
            .put("details", playback.title.take(MAX_TEXT_LENGTH))
            .put("state", playback.artist.take(MAX_TEXT_LENGTH))

        val timestamps = JSONObject().put("start", startMs)
        if (durationMs != null) timestamps.put("end", startMs + durationMs)
        activity.put("timestamps", timestamps)

        val artworkUrl = playback.artworkUrl
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
            ?.takeIf { it.length <= MAX_ARTWORK_URL_LENGTH }
        if (artworkUrl != null) {
            val largeText = playback.album?.takeIf { it.isNotBlank() } ?: playback.artist
            activity.put(
                "assets",
                JSONObject()
                    .put("large_image", artworkUrl)
                    .put("large_text", largeText.take(MAX_TEXT_LENGTH))
            )
        }

        return JSONObject()
            .put("cmd", "SET_ACTIVITY")
            .put(
                "args",
                JSONObject()
                    .put("pid", pid)
                    .put("activity", activity)
            )
            .toString()
    }

    fun clearActivity(pid: Int): String = JSONObject()
        .put("cmd", "SET_ACTIVITY")
        .put(
            "args",
            JSONObject()
                .put("pid", pid)
                .put("activity", JSONObject.NULL)
        )
        .toString()
}

/**
 * Owns the Discord IPC connection and mirrors the currently detected playback onto the
 * signed-in Discord profile. Presence is only published while the notification listener
 * reports an allowed media app as playing.
 */
@SuppressLint("StaticFieldLeak") // The client keeps only the application context.
internal object DiscordPresence {
    private const val TAG = "DiscordRpc"
    private const val RETRY_DELAY_MS = 30_000L

    private val handler = Handler(Looper.getMainLooper())

    private var client: DiscordIpcClient? = null
    private var connectedApplicationId: Long? = null
    private var generation = 0
    private var latestPlayback: DiscordPlayback? = null
    private var lastTrackKey: String? = null
    private var lastArtworkUrl: String? = null
    private var lastPositionMs = 0L
    private var lastPublishedAtMs = 0L
    private var nextConnectAttemptAtMs = 0L

    fun isDiscordInstalled(context: Context): Boolean =
        DiscordIpcClient.isDiscordInstalled(context)

    fun update(context: Context, applicationId: Long?, playback: DiscordPlayback) {
        onMain {
            if (applicationId == null || applicationId <= 0L) {
                stop()
                return@onMain
            }
            latestPlayback = playback
            if (!ensureConnected(context, applicationId)) return@onMain
            publishIfNeeded(playback)
        }
    }

    /** Keeps the connection alive but removes the activity, e.g. when playback pauses. */
    fun clear() {
        onMain {
            latestPlayback = null
            lastTrackKey = null
            lastArtworkUrl = null
            lastPositionMs = 0L
            lastPublishedAtMs = 0L
            client?.setActivity(DiscordActivityPayload.clearActivity(Process.myPid()))
        }
    }

    fun onSettingsChanged(context: Context, enabled: Boolean, applicationId: Long?) {
        onMain {
            if (!enabled || applicationId == null || applicationId <= 0L) {
                stop()
                return@onMain
            }
            nextConnectAttemptAtMs = 0L
            ensureConnected(context, applicationId)
            latestPlayback?.let { publishIfNeeded(it, force = true) }
        }
    }

    fun onDetectionStopped() {
        onMain { stop() }
    }

    private fun publishIfNeeded(playback: DiscordPlayback, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!shouldPublishDiscordActivity(
                playback = playback,
                lastTrackKey = lastTrackKey,
                lastArtworkUrl = lastArtworkUrl,
                lastPositionMs = lastPositionMs,
                lastPublishedAtMs = lastPublishedAtMs,
                nowMs = now,
                force = force
            )
        ) {
            return
        }
        val ipc = client ?: return
        if (!ipc.isReady()) return
        ipc.setActivity(DiscordActivityPayload.setActivity(playback, now, Process.myPid()))
        lastTrackKey = playback.trackKey
        lastArtworkUrl = playback.artworkUrl
        lastPositionMs = playback.positionMs
        lastPublishedAtMs = now
    }

    private fun ensureConnected(context: Context, applicationId: Long): Boolean {
        val existing = client
        if (existing != null && connectedApplicationId == applicationId) return true
        if (existing != null) disconnectCurrent()

        val now = System.currentTimeMillis()
        if (now < nextConnectAttemptAtMs) return false

        connectedApplicationId = applicationId
        lastTrackKey = null
        lastArtworkUrl = null
        val ipc = newClient(context)
        client = ipc
        ipc.connect(applicationId)
        return true
    }

    private fun newClient(context: Context): DiscordIpcClient {
        val clientGeneration = ++generation
        return DiscordIpcClient(
            context,
            object : DiscordIpcClient.Listener {
                override fun onReady() {
                    if (clientGeneration != generation) return
                    lastTrackKey = null
                    lastArtworkUrl = null
                    latestPlayback?.let { publishIfNeeded(it, force = true) }
                }

                override fun onUnavailable(reason: String) {
                    if (clientGeneration != generation) return
                    Log.w(TAG, "Discord RPC unavailable: $reason")
                    client = null
                    connectedApplicationId = null
                    lastTrackKey = null
                    lastArtworkUrl = null
                    nextConnectAttemptAtMs = System.currentTimeMillis() + RETRY_DELAY_MS
                }

                override fun onClosed(code: Int, reason: String?) {
                    if (clientGeneration != generation) return
                    Log.w(TAG, "Discord RPC closed ($code): ${reason.orEmpty()}")
                    client = null
                    connectedApplicationId = null
                    lastTrackKey = null
                    lastArtworkUrl = null
                    nextConnectAttemptAtMs = System.currentTimeMillis() + RETRY_DELAY_MS
                }
            }
        )
    }

    private fun disconnectCurrent() {
        generation++
        client?.disconnect()
        client = null
        connectedApplicationId = null
    }

    private fun stop() {
        latestPlayback = null
        lastTrackKey = null
        lastArtworkUrl = null
        lastPositionMs = 0L
        lastPublishedAtMs = 0L
        nextConnectAttemptAtMs = 0L
        client?.setActivity(DiscordActivityPayload.clearActivity(Process.myPid()))
        disconnectCurrent()
    }

    private inline fun onMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            handler.post { block() }
        }
    }
}

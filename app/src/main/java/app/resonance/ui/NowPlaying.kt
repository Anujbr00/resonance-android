package app.resonance.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.resonance.scrobble.MediaSessionListener
import kotlinx.coroutines.delay
import org.json.JSONObject

data class NowPlaying(
    val artist: String,
    val track: String,
    val album: String?,
    val artwork: String?,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long?,
    val source: String,
    val updatedAt: Long
) {
    val key: String get() = "$artist|||$track"
}

fun JSONObject.toNowPlaying(): NowPlaying? {
    val artist = optString("artist").takeIf { it.isNotBlank() } ?: return null
    val track = optString("track").takeIf { it.isNotBlank() } ?: return null
    return NowPlaying(
        artist = artist,
        track = track,
        album = optString("album").takeIf { it.isNotBlank() && it != "null" },
        artwork = optString("artwork").takeIf { it.isNotBlank() && it != "null" },
        isPlaying = optBoolean("is_playing", false),
        positionMs = optLong("position_ms", 0L).coerceAtLeast(0L),
        durationMs = optLong("duration_ms", 0L).takeIf { it > 0L },
        source = optString("source"),
        updatedAt = optLong("updated_at", 0L)
    )
}

/** Polls the snapshot MediaSessionListener writes while another app is playing. */
@Composable
fun rememberNowPlaying(): NowPlaying? {
    val context = LocalContext.current
    var nowPlaying by remember { mutableStateOf<NowPlaying?>(null) }
    LaunchedEffect(context) {
        while (true) {
            val raw = context.getSharedPreferences(
                MediaSessionListener.NOW_PLAYING_PREFS,
                Context.MODE_PRIVATE
            ).getString("snapshot", null)
            val parsed = raw?.let { runCatching { JSONObject(it) }.getOrNull() }?.toNowPlaying()
            val age = parsed?.updatedAt?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE
            nowPlaying = parsed?.takeIf { age in 0..10_000L }
            delay(1_000L)
        }
    }
    return nowPlaying
}

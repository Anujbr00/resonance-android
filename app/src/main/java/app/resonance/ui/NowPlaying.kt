package app.resonance.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
    val isPlaying = optBoolean("is_playing", false)
    if (!isPlaying) return null
    val artist = optString("artist").takeIf { it.isNotBlank() } ?: return null
    val track = optString("track").takeIf { it.isNotBlank() } ?: return null
    return NowPlaying(
        artist = artist,
        track = track,
        album = optString("album").takeIf { it.isNotBlank() && it != "null" },
        artwork = optString("artwork").takeIf { it.isNotBlank() && it != "null" },
        isPlaying = true,
        positionMs = optLong("position_ms", 0L).coerceAtLeast(0L),
        durationMs = optLong("duration_ms", 0L).takeIf { it > 0L },
        source = optString("source"),
        updatedAt = optLong("updated_at", 0L)
    )
}

private fun readFreshNowPlaying(prefs: SharedPreferences): NowPlaying? {
    val raw = prefs.getString("snapshot", null) ?: return null
    val parsed = runCatching { JSONObject(raw) }.getOrNull()?.toNowPlaying() ?: return null
    val age = System.currentTimeMillis() - parsed.updatedAt
    return parsed.takeIf { age in 0..10_000L }
}

/** Observes the snapshot MediaSessionListener writes while another app is playing. */
@Composable
fun rememberNowPlaying(): NowPlaying? {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences(MediaSessionListener.NOW_PLAYING_PREFS, Context.MODE_PRIVATE)
    }
    var nowPlaying by remember(prefs) { mutableStateOf(readFreshNowPlaying(prefs)) }

    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == null || key == "snapshot") {
                nowPlaying = readFreshNowPlaying(shared)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        nowPlaying = readFreshNowPlaying(prefs)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    // Expire stale snapshots if the listener process died without clearing preferences.
    LaunchedEffect(prefs, nowPlaying != null) {
        while (nowPlaying != null) {
            delay(1_000L)
            nowPlaying = readFreshNowPlaying(prefs)
        }
    }

    return nowPlaying
}

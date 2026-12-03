package app.resonance.data

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.IOException

class ScrobbleWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val store = SecureStore(applicationContext)
        val token = store.token() ?: return Result.failure()
        val username = store.username() ?: return Result.failure()
        val queue = store.pending()
        if (queue.length() == 0) return Result.success()

        val api = ResonanceApi()
        for (i in 0 until queue.length()) {
            val item: JSONObject = queue.getJSONObject(i)
            val id = item.getString("id")
            try {
                api.scrobble(
                    token, username, item.getString("artist"), item.getString("track"),
                    item.optString("album").takeUnless { it.isBlank() || it == "null" },
                    item.getString("listened_at"),
                    item.optLong("duration_ms").takeIf { it > 0L }
                )
                if (!store.remove(id)) {
                    Log.e(TAG, "Listen succeeded remotely but queue removal could not be persisted")
                    return Result.retry()
                }
            } catch (_: IOException) {
                return Result.retry()
            } catch (e: ResonanceApi.ApiException) {
                when {
                    // Session problems affect the whole queue; keep everything and
                    // let the next sign-in re-schedule work.
                    e.statusCode == 401 || e.statusCode == 403 -> return Result.failure()
                    // Transient server pressure.
                    e.statusCode == 408 || e.statusCode == 425 ||
                        e.statusCode == 429 || e.statusCode >= 500 -> return Result.retry()
                    // Keep rejected listens instead of silently turning an API error into data loss.
                    else -> Log.e(TAG, "Server rejected a queued listen with HTTP ${e.statusCode}")
                }
            }
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "ScrobbleWorker"
    }
}

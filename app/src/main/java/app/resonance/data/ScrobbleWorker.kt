package app.resonance.data

import android.content.Context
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
            try {
                api.scrobble(token, username, item.getString("artist"), item.getString("track"),
                    item.optString("album").takeUnless { it.isBlank() || it == "null" },
                    item.getString("listened_at"))
                store.remove(item.getString("id"))
            } catch (_: IOException) {
                return Result.retry()
            } catch (e: IllegalStateException) {
                return if (e.message?.contains("(5") == true || e.message?.contains("(429") == true)
                    Result.retry() else Result.failure()
            }
        }
        return Result.success()
    }
}

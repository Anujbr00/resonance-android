package app.resonance.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder

/** Native Resonance API client. Keep request/response schemas aligned with the live API docs. */
class ResonanceApi(
    private val baseUrl: String = "https://resonance.env.pm",
    private val client: OkHttpClient = OkHttpClient()
) {
    data class Session(val token: String, val username: String, val displayName: String?)

    fun login(username: String, password: String): Session {
        val json = JSONObject().put("username", username).put("password", password)
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/api/v1/session/login")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            check(response.isSuccessful) { "Resonance login failed (${response.code}): $body" }
            val obj = JSONObject(body)
            val user = obj.getJSONObject("user")
            return Session(
                token = obj.getString("token"),
                username = user.getString("username"),
                displayName = user.optString("display_name").takeIf { it.isNotBlank() }
            )
        }
    }

    fun scrobble(token: String, username: String, artist: String, track: String, album: String?, listenedAt: String) {
        val json = JSONObject()
            .put("artist", artist)
            .put("track", track)
            .put("listened_at", listenedAt)
        if (!album.isNullOrBlank()) json.put("album", album)
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/api/v1/users/${username.encodePathSegment()}/listens")
            .header("Authorization", "Bearer $token")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            check(response.isSuccessful) { "Scrobble failed (${response.code}): $body" }
        }
    }

    fun recentListens(token: String, username: String): JSONObject {
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/api/v1/users/${username.encodePathSegment()}/listens?limit=30")
            .header("Authorization", "Bearer $token")
            .get().build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            check(response.isSuccessful) { "History request failed (${response.code}): $body" }
            return JSONObject(body)
        }
    }

    private fun String.encodePathSegment(): String =
        URLEncoder.encode(this, Charsets.UTF_8.name()).replace("+", "%20")
}

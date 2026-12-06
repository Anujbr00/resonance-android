package app.resonance.data

import okhttp3.MediaType.Companion.toMediaType
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import app.resonance.BuildConfig
import app.resonance.data.ResonanceServer

/** Native Resonance REST API client. */
class ResonanceApi(
    private val baseUrl: String = ResonanceServer.baseUrl,
    private val client: OkHttpClient = sharedClient
) {
    data class Session(
        val token: String,
        val username: String,
        val displayName: String?,
        val avatar: String?
    )

    data class Profile(
        val username: String,
        val displayName: String?,
        val avatar: String?,
        val createdAt: Long?,
        val isAdmin: Boolean,
        val scrobbleCount: Long?,
        val privacyProfile: String?,
        val privacyHistory: String?,
        val privacyNowPlaying: String?
    )

    fun login(username: String, password: String): Session {
        val json = JSONObject().put("username", username).put("password", password)
        val request = Request.Builder()
            .url(endpoint("/api/v1/session/login"))
            .post(json.toString().toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, problemMessage(body))
            val obj = JSONObject(body)
            val user = obj.getJSONObject("user")
            return Session(
                token = obj.getString("token"),
                username = user.getString("username"),
                displayName = user.optString("display_name").cleanValue(),
                avatar = user.optString("avatar").cleanImageValue()
            )
        }
    }

    /** Public profile header: identity, avatar and headline counts. */
    fun profile(token: String, username: String): Profile {
        val json = getJson(token, "/api/v1/users/${username.encodePathSegment()}/profile")
        return Profile(
            username = json.optString("username").ifBlank { username },
            displayName = json.optString("display_name").cleanValue(),
            avatar = json.optString("avatar").cleanImageValue(),
            createdAt = json.optLong("created_at", 0L).takeIf { it > 0L },
            isAdmin = json.optBoolean("is_admin", false),
            scrobbleCount = if (json.has("scrobble_count")) json.optLong("scrobble_count", 0L) else null,
            privacyProfile = json.optString("privacy_profile").cleanValue(),
            privacyHistory = json.optString("privacy_history").cleanValue(),
            privacyNowPlaying = json.optString("privacy_nowplaying").cleanValue()
        )
    }

    /** Current playback visible to this authenticated profile viewer. */
    fun nowPlaying(token: String, username: String): JSONObject? {
        return try {
            getJson(token, "/api/v1/users/${username.encodePathSegment()}/nowplaying")
        } catch (error: ApiException) {
            if (error.statusCode == 404) null else throw error
        }
    }

    fun searchUsers(token: String, query: String, limit: Int = 10): JSONObject =
        getJson(
            token,
            "/api/v1/users/search?q=${query.encodeQuery()}&limit=${limit.coerceIn(1, 20)}"
        )

    fun followers(token: String, username: String): JSONObject =
        getJson(token, "/api/v1/users/${username.encodePathSegment()}/followers")

    fun friends(token: String, username: String): JSONObject =
        getJson(token, "/api/v1/users/${username.encodePathSegment()}/friends")

    fun friendFeed(token: String, username: String, limit: Int = 50): JSONObject =
        getJson(
            token,
            "/api/v1/users/${username.encodePathSegment()}/feed?limit=${limit.coerceIn(1, 200)}"
        )

    fun compareTaste(token: String, username: String, otherUsername: String): JSONObject =
        getJson(
            token,
            "/api/v1/users/${username.encodePathSegment()}/compare?with=${otherUsername.encodeQuery()}"
        )

    fun follow(token: String, username: String) {
        postJson(token, "/api/v1/follow", JSONObject().put("username", username))
    }

    fun unfollow(token: String, username: String) {
        postJson(token, "/api/v1/unfollow", JSONObject().put("username", username))
    }

    fun logout(token: String, username: String) {
        val request = Request.Builder()
            .url(endpoint("/api/v1/session/logout"))
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 401) {
                throw ApiException(response.code, "Could not revoke session")
            }
        }
    }

    private fun postJson(token: String, path: String, json: JSONObject) {
        val request = Request.Builder()
            .url(endpoint(path))
            .header("Authorization", "Bearer $token")
            .post(json.toString().toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, problemMessage(body))
        }
    }

    fun scrobble(
        token: String, username: String, artist: String, track: String,
        album: String?, listenedAt: String, durationMs: Long? = null
    ) {
        val json = JSONObject()
            .put("artist", artist)
            .put("track", track)
            .put("listened_at", listenedAt)
        if (!album.isNullOrBlank()) json.put("album", album)
        if (durationMs != null && durationMs > 0) json.put("duration_ms", durationMs)
        val request = Request.Builder()
            .url(endpoint("/api/v1/users/${username.encodePathSegment()}/listens"))
            .header("Authorization", "Bearer $token")
            .post(json.toString().toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, problemMessage(body))
        }
    }

    fun recentListens(
        token: String,
        username: String,
        limit: Int = 30,
        cursor: String? = null
    ): JSONObject = requestRecentListens(username, limit, cursor, token)

    /** Fetches only public history by intentionally omitting caller credentials. */
    fun publicRecentListens(
        username: String,
        limit: Int = 30,
        cursor: String? = null
    ): JSONObject = requestRecentListens(username, limit, cursor, token = null)

    private fun requestRecentListens(
        username: String,
        limit: Int,
        cursor: String?,
        token: String?
    ): JSONObject {
        val query = buildString {
            append("limit=").append(limit.coerceIn(1, 200))
            if (!cursor.isNullOrBlank()) append("&cursor=").append(cursor.encodeQuery())
        }
        val request = Request.Builder()
            .url(endpoint("/api/v1/users/${username.encodePathSegment()}/listens?$query"))
            .get()
            .apply {
                if (!token.isNullOrBlank()) {
                    header("Authorization", "Bearer $token")
                }
            }
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, problemMessage(body))
            return JSONObject(body)
        }
    }

    /** Period recap with totals, top artists/tracks/albums and listening activity. */
    fun wrapped(token: String, username: String, period: String = "month"): JSONObject {
        val safePeriod = period.takeIf { it in setOf("day", "week", "month", "year", "all") } ?: "month"
        return getJson(token, "/api/v1/users/${username.encodePathSegment()}/wrapped?period=$safePeriod")
    }

    /** Top artists, tracks, albums, or daily activity from the native stats API. */
    fun userStats(token: String, username: String, kind: String): JSONObject {
        require(kind in setOf("artists", "tracks", "albums", "activity")) { "Unsupported stats category" }
        return getJson(token, "/api/v1/users/${username.encodePathSegment()}/stats/$kind")
    }

    /** Audra v2 track recommendations. */
    fun recommendations(
        token: String,
        username: String,
        limit: Int = 30,
        offset: Int = 0,
        refresh: Boolean = false
    ): JSONObject {
        val query = buildString {
            append("limit=").append(limit.coerceIn(1, 100))
            append("&offset=").append(offset.coerceAtLeast(0))
            append("&refresh=").append(refresh)
        }
        val request = Request.Builder()
            .url(endpoint("/api/v1/users/${username.encodePathSegment()}/recommendations?$query"))
            .header("Authorization", "Bearer $token")
            .header("Cache-Control", "no-cache")
            .get().build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, problemMessage(body))
            return JSONObject(body)
        }
    }

    /** Publishes live playback presence to the account's website/profile. */
    fun setNowPlaying(
        token: String, username: String, artist: String, track: String,
        album: String?, expiresIn: Int = 180
    ) {
        val json = JSONObject()
            .put("artist", artist)
            .put("track", track)
            .put("expires_in", expiresIn.coerceIn(1, 86_400))
        if (!album.isNullOrBlank()) json.put("album", album)
        val request = Request.Builder()
            .url(endpoint("/api/v1/users/${username.encodePathSegment()}/nowplaying"))
            .header("Authorization", "Bearer $token")
            .post(json.toString().toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, problemMessage(body))
        }
    }

    /** Resolves cover art from Resonance metadata, then falls back to the public iTunes catalogue. */
    fun artwork(token: String, artist: String, track: String?, album: String?): String? {
        val query = buildList {
            add("artist=" + artist.encodeQuery())
            if (!track.isNullOrBlank()) add("track=" + track.encodeQuery())
            if (!album.isNullOrBlank()) add("album=" + album.encodeQuery())
        }.joinToString("&")
        val fromResonance = runCatching {
            val result = getJson(token, "/api/v1/metadata/artwork?$query")
            val nested = result.optJSONObject("data") ?: result.optJSONObject("artwork")
            sequenceOf(
                result.opt("cover"),
                result.opt("artist_image"),
                result.opt("artwork"),
                nested?.opt("cover"),
                nested?.opt("artist_image"),
                nested?.opt("artwork"),
                result.opt("cover_url"),
                result.opt("artwork_url"),
                result.opt("url"),
                result.opt("image")
            ).firstNotNullOfOrNull(::imageUrl)
        }.getOrNull()
        if (!fromResonance.isNullOrBlank()) return fromResonance
        return runCatching {
            if (track.isNullOrBlank()) return@runCatching null
            val term = (artist + " " + track).encodeQuery()
            val request = Request.Builder()
                .url("https://itunes.apple.com/search?term=$term&entity=song&limit=8")
                .get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val results = JSONObject(response.body?.string().orEmpty()).optJSONArray("results") ?: return@use null
                val wantedArtist = artist.normalizedForMatch()
                val wantedTrack = track.normalizedForMatch()
                var best: String? = null
                var closest: String? = null
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val foundArtist = item.optString("artistName").normalizedForMatch()
                    val foundTrack = item.optString("trackName").normalizedForMatch()
                    val image = item.optString("artworkUrl100").takeIf { it.startsWith("http") } ?: continue
                    val artworkUrl = image.replace(Regex("/\\d+x\\d+bb"), "/600x600bb")
                    if (foundArtist == wantedArtist && foundTrack == wantedTrack) {
                        best = artworkUrl
                        break
                    }
                    // Covers often differ only by "Remastered", a featured
                    // artist or punctuation. Keep one close match as a fallback
                    // so a scrobble does not lose its cover over that suffix.
                    if (closest == null &&
                        artistMatches(foundArtist, wantedArtist) &&
                        trackMatches(foundTrack, wantedTrack)
                    ) {
                        closest = artworkUrl
                    }
                }
                best ?: closest
            }
        }.getOrNull()
    }

    /** Handles both plain URL strings and the `{ "url": ... }` objects the API returns. */
    private fun imageUrl(value: Any?): String? = when (value) {
        is String -> value.trim().takeIf { it.startsWith("http", true) && it != "null" }
        is JSONObject -> sequenceOf("url", "src", "image", "cover_url", "artwork_url")
            .firstNotNullOfOrNull { key -> imageUrl(value.opt(key)) }
        else -> null
    }

    private fun String.cleanValue(): String? =
        takeIf { it.isNotBlank() && it != "null" }

    private fun String.cleanImageValue(): String? =
        takeIf { it.startsWith("data:image/") || it.startsWith("http", true) }

    private fun String.normalizedForMatch(): String =
        lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

    private fun artistMatches(found: String, wanted: String): Boolean =
        found == wanted ||
            (found.length >= 4 && wanted.length >= 4 &&
                (found.contains(wanted) || wanted.contains(found)))

    private fun trackMatches(found: String, wanted: String): Boolean =
        found == wanted ||
            (found.length >= 4 && wanted.length >= 4 &&
                (found.contains(wanted) || wanted.contains(found)))

    private fun getJson(token: String, path: String): JSONObject {
        val request = Request.Builder()
            .url(endpoint(path))
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, problemMessage(body))
            return JSONObject(body)
        }
    }

    /** Deletes a listen owned by the authenticated user. */
    fun deleteListen(token: String, username: String, listenId: String) {
        val request = Request.Builder()
            .url(endpoint("/api/v1/users/${username.encodePathSegment()}/listens/${listenId.encodePathSegment()}"))
            .header("Authorization", "Bearer $token")
            .delete()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException(response.code, problemMessage(body))
        }
    }

    private fun endpoint(path: String) = baseUrl.trimEnd('/') + path
    private fun String.encodeQuery(): String = URLEncoder.encode(this, Charsets.UTF_8.name())
    private fun String.encodePathSegment(): String =
        URLEncoder.encode(this, Charsets.UTF_8.name()).replace("+", "%20")

    private fun problemMessage(body: String): String = runCatching {
        val json = JSONObject(body)
        json.optString("detail").ifBlank { json.optString("title") }.ifBlank { body }
    }.getOrDefault(body).take(240)

    class ApiException(val statusCode: Int, message: String) : Exception(message)

    companion object {
        // Reuse the connection pool across API calls so TLS and TCP connections stay warm.
        private val sharedClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .writeTimeout(9, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}

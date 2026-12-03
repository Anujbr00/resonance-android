package app.resonance.data

import java.io.IOException
import java.math.BigInteger
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

data class AppUpdate(val version: String, val releasePageUrl: String)

sealed interface AppUpdateStatus {
    data object Idle : AppUpdateStatus
    data object Checking : AppUpdateStatus
    data object UpToDate : AppUpdateStatus
    data object Failed : AppUpdateStatus
    data class Available(val update: AppUpdate) : AppUpdateStatus
}

object GitHubUpdateChecker {
    private const val RELEASE_API_URL =
        "https://api.github.com/repos/knucklegroup/resonance-android/releases/latest"
    private const val RELEASE_PAGE_PREFIX =
        "/knucklegroup/resonance-android/releases/tag/"
    private val versionPattern = Regex("^v?(\\d+(?:\\.\\d+){2,})$")
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    @Throws(IOException::class, JSONException::class)
    fun latestUpdate(currentVersion: String): AppUpdate? {
        val request = Request.Builder()
            .url(RELEASE_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Resonance-Android")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("GitHub release check returned HTTP ${response.code}")
            }
            val payload = JSONObject(response.body?.string().orEmpty())
            val tag = payload.optString("tag_name")
            val releasePageUrl = payload.optString("html_url")
            if (tag.isBlank() || !isOfficialReleasePage(releasePageUrl)) {
                throw IOException("GitHub returned invalid release metadata")
            }
            if (!isNewerVersion(tag, currentVersion)) return null
            return AppUpdate(tag.removePrefix("v"), releasePageUrl)
        }
    }

    internal fun isNewerVersion(latest: String, current: String): Boolean {
        val latestParts = versionParts(latest)
        val currentParts = versionParts(current)
        for (index in 0 until maxOf(latestParts.size, currentParts.size)) {
            val latestPart = latestParts.getOrElse(index) { BigInteger.ZERO }
            val currentPart = currentParts.getOrElse(index) { BigInteger.ZERO }
            if (latestPart != currentPart) return latestPart > currentPart
        }
        return false
    }

    private fun versionParts(version: String): List<BigInteger> {
        val versionNumber = versionPattern.matchEntire(version)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Invalid release version: $version")
        return versionNumber.split('.').map { part ->
            part.toBigIntegerOrNull()
                ?: throw IllegalArgumentException("Invalid release version: $version")
        }
    }

    internal fun isOfficialReleasePage(value: String): Boolean {
        val uri = try {
            URI(value)
        } catch (_: URISyntaxException) {
            return false
        }
        return uri.scheme == "https" &&
            uri.host == "github.com" &&
            uri.userInfo == null &&
            uri.port == -1 &&
            uri.path.startsWith(RELEASE_PAGE_PREFIX) &&
            uri.path.length > RELEASE_PAGE_PREFIX.length
    }
}

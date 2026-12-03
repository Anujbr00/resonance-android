package app.resonance.data

import android.net.Uri
import app.resonance.BuildConfig

/**
 * Runtime address of the Resonance instance. The official service is the
 * default, but every API call reads this value so self-hosted instances work
 * without a rebuild.
 */
object ResonanceServer {
    const val OFFICIAL = "https://resonance.env.pm"

    val defaultBaseUrl: String = BuildConfig.API_BASE_URL
        .trim()
        .trimEnd('/')
        .ifBlank { OFFICIAL }

    @Volatile
    var baseUrl: String = defaultBaseUrl

    /**
     * Accepts a bare host (`resonance.example.com`), an http(s) URL or a URL
     * with a path prefix. Returns null when the value cannot be an instance.
     */
    fun normalize(raw: String): String? {
        var value = raw.trim()
        if (value.isEmpty()) return OFFICIAL
        if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) {
            value = "https://$value"
        }
        value = value.substringBefore('?').substringBefore('#').trimEnd('/')
        val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (!BuildConfig.DEBUG && scheme == "http") return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (!host.matches(Regex("^[A-Za-z0-9.-]+$"))) return null
        return value
    }

    fun hostLabel(url: String = baseUrl): String =
        runCatching { Uri.parse(url).authority }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: url

    fun isOfficial(url: String = baseUrl): Boolean =
        url.trimEnd('/').equals(OFFICIAL, ignoreCase = true)
}

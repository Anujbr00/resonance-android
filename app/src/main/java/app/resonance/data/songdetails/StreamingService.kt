package app.resonance.data.songdetails

import java.net.URLEncoder

enum class StreamingService(
    val key: String,
    val displayName: String,
    val packageName: String,
    val odesliKey: String
) {
    SPOTIFY(
        key = "spotify",
        displayName = "Spotify",
        packageName = "com.spotify.music",
        odesliKey = "spotify"
    ),
    YOUTUBE_MUSIC(
        key = "youtube_music",
        displayName = "YouTube Music",
        packageName = "com.google.android.apps.youtube.music",
        odesliKey = "youtubeMusic"
    ),
    APPLE_MUSIC(
        key = "apple_music",
        displayName = "Apple Music",
        packageName = "com.apple.android.music",
        odesliKey = "appleMusic"
    ),
    TIDAL(
        key = "tidal",
        displayName = "Tidal",
        packageName = "com.aspiro.tidal",
        odesliKey = "tidal"
    ),
    AMAZON_MUSIC(
        key = "amazon_music",
        displayName = "Amazon Music",
        packageName = "com.amazon.mp3",
        odesliKey = "amazonMusic"
    ),
    QOBUZ(
        key = "qobuz",
        displayName = "Qobuz",
        packageName = "com.qobuz.music",
        odesliKey = "qobuz"
    ),
    JIOSAAVN(
        key = "jiosaavn",
        displayName = "JioSaavn",
        packageName = "com.jio.media.jiobeats",
        odesliKey = "jiosaavn"
    );

    companion object {
        fun fromKey(key: String?): StreamingService? =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) }

        fun fromOdesliKey(odesliKey: String): StreamingService? =
            entries.firstOrNull { it.odesliKey.equals(odesliKey, ignoreCase = true) }
    }
}

data class StreamingLink(
    val service: StreamingService,
    val url: String,
    val isExact: Boolean
)

object StreamingLinkBuilder {
    fun encodeQuery(raw: String): String =
        URLEncoder.encode(raw.trim(), Charsets.UTF_8.name()).replace("+", "%20")

    fun searchFallbackUrl(
        service: StreamingService,
        artist: String,
        track: String
    ): String? {
        val rawQuery = listOf(artist.trim(), track.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (rawQuery.isBlank()) return null
        val encoded = encodeQuery(rawQuery)
        return when (service) {
            StreamingService.SPOTIFY -> "https://open.spotify.com/search/$encoded"
            StreamingService.YOUTUBE_MUSIC -> "https://music.youtube.com/search?q=$encoded"
            StreamingService.APPLE_MUSIC -> "https://music.apple.com/search?term=$encoded"
            StreamingService.TIDAL -> "https://tidal.com/search?q=$encoded"
            StreamingService.AMAZON_MUSIC -> "https://music.amazon.com/search/$encoded"
            StreamingService.QOBUZ -> "https://www.qobuz.com/us-en/search?q=$encoded"
            StreamingService.JIOSAAVN -> "https://www.jiosaavn.com/search?q=$encoded"
        }
    }

    fun isValidHttpUrl(url: String?): Boolean {
        val trimmed = url?.trim() ?: return false
        return trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
    }

    fun defaultPreferredService(installedServices: Set<StreamingService>): StreamingService? =
        StreamingService.entries.firstOrNull { it in installedServices }

    fun resolveLinks(
        exactLinks: Map<StreamingService, String>,
        artist: String,
        track: String,
        preferredService: StreamingService?,
        installedServices: Set<StreamingService>
    ): List<StreamingLink> {
        val effectivePreferred = preferredService ?: defaultPreferredService(installedServices)
        val orderedServices = buildList {
            if (effectivePreferred != null) add(effectivePreferred)
            StreamingService.entries.forEach { service ->
                if (service != effectivePreferred) add(service)
            }
        }
        return orderedServices.mapNotNull { service ->
            val exact = exactLinks[service]?.takeIf(::isValidHttpUrl)?.trim()
            if (exact != null) {
                StreamingLink(service = service, url = exact, isExact = true)
            } else {
                searchFallbackUrl(service, artist, track)?.let { fallback ->
                    StreamingLink(service = service, url = fallback, isExact = false)
                }
            }
        }
    }
}

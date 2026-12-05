package app.resonance.data.songdetails

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal object GenreFilter {
    private val nonMusicalLabels = setOf(
        "bollywood",
        "tollywood",
        "kollywood",
        "mollywood",
        "sandalwood",
        "filmi",
        "film",
        "film composer",
        "film music",
        "film score",
        "films/games",
        "hindi film music",
        "indian film music",
        "soundtrack",
        "soundtracks",
        "movie soundtrack",
        "original soundtrack",
        "original motion picture soundtrack",
        "motion picture soundtrack",
        "background score",
        "ost",
        "score",
        "indian",
        "regional indian",
        "desi",
        "world",
        "world music",
        "worldwide",
        "hindi",
        "tamil",
        "telugu",
        "punjabi",
        "marathi",
        "bengali",
        "malayalam",
        "kannada",
        "pakistani",
        "american",
        "british",
        "canadian",
        "australian",
        "korean",
        "japanese",
        "playback",
        "playback singer",
        "singer",
        "vocalist",
        "composer",
        "music director",
        "lyricist",
        "songwriter",
        "musician",
        "male vocalists",
        "female vocalists",
        "seen live",
        "favorite",
        "favorites",
        "favourites",
        "compilation",
        "various artists"
    )

    private val decadeOrYearRegex = Regex("^\\d{2,4}s?$")

    fun clean(raw: String?, artist: String = "", track: String = ""): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        val normalized = trimmed.lowercase(Locale.ROOT)
        if (normalized.startsWith("mb_")) return null
        if (normalized in nonMusicalLabels) return null
        if (decadeOrYearRegex.matches(normalized)) return null
        if (normalized.contains("soundtrack") ||
            normalized.contains("motion picture") ||
            normalized.contains("film music")
        ) return null
        if (matchesArtistOrTrackTag(normalized, artist, track)) return null
        return formatGenre(trimmed)
    }

    fun pickFirstMusicalGenre(
        candidates: Iterable<String?>,
        artist: String = "",
        track: String = ""
    ): String? {
        for (candidate in candidates) {
            clean(candidate, artist = artist, track = track)?.let { return it }
        }
        return null
    }

    fun pickTopMusicalGenre(
        obj: JSONObject,
        artist: String = "",
        track: String = ""
    ): String? {
        pickFromArray(obj.optJSONArray("genres"), artist = "", track = "")?.let { return it }
        return pickFromArray(obj.optJSONArray("tags"), artist = artist, track = track)
    }

    private fun pickFromArray(
        array: JSONArray?,
        artist: String,
        track: String
    ): String? {
        if (array == null || array.length() == 0) return null
        var bestName: String? = null
        var bestCount = Int.MIN_VALUE
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val cleaned = clean(item.optString("name"), artist = artist, track = track) ?: continue
            val count = item.optInt("count", 0)
            if (count > bestCount) {
                bestCount = count
                bestName = cleaned
            }
        }
        return bestName
    }

    private fun matchesArtistOrTrackTag(normalizedTag: String, artist: String, track: String): Boolean {
        if (artist.isBlank() && track.isBlank()) return false
        val tagWords = SongDetailsKeys.normalize(normalizedTag)
        if (tagWords.isBlank()) return true
        val normArtist = SongDetailsKeys.normalize(artist)
        val normTrack = SongDetailsKeys.normalize(track)
        if (tagWords == normArtist || tagWords == normTrack) return true
        val artistTokens = normArtist.split(' ').filter { it.length >= 3 }
        return tagWords in artistTokens
    }

    private fun formatGenre(raw: String): String =
        raw.split(Regex("\\s+")).joinToString(" ") { word ->
            word.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
            }
        }
}

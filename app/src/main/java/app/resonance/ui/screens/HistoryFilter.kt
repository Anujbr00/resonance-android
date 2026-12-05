package app.resonance.ui.screens

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

enum class HistoryDateFilter(val key: String, val label: String) {
    ALL("all", "All"),
    TODAY("today", "Today"),
    LAST_7_DAYS("7d", "7 days"),
    LAST_30_DAYS("30d", "30 days");

    companion object {
        fun fromKey(key: String?): HistoryDateFilter =
            entries.firstOrNull { it.key == key } ?: ALL
    }
}

internal data class HistoryFilterItem(
    val track: String,
    val artist: String,
    val album: String?,
    val listenedAt: String
)

internal fun <T> filterHistoryEntries(
    items: List<T>,
    query: String,
    dateFilter: HistoryDateFilter,
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    extractor: (T) -> HistoryFilterItem
): List<T> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty() && dateFilter == HistoryDateFilter.ALL) return items

    val cutoffDate = when (dateFilter) {
        HistoryDateFilter.ALL -> null
        HistoryDateFilter.TODAY -> today
        HistoryDateFilter.LAST_7_DAYS -> today.minusDays(6)
        HistoryDateFilter.LAST_30_DAYS -> today.minusDays(29)
    }

    return items.filter { raw ->
        val item = extractor(raw)
        val matchesText = if (needle.isEmpty()) {
            true
        } else {
            item.track.lowercase().contains(needle) ||
                item.artist.lowercase().contains(needle) ||
                item.album.orEmpty().lowercase().contains(needle)
        }
        if (!matchesText) return@filter false

        if (cutoffDate == null) return@filter true
        val listenDate = parseListenLocalDate(item.listenedAt, zoneId) ?: return@filter false
        !listenDate.isBefore(cutoffDate)
    }
}

internal fun filterHistoryListens(
    items: List<JSONObject>,
    query: String,
    dateFilter: HistoryDateFilter,
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault()
): List<JSONObject> = filterHistoryEntries(
    items = items,
    query = query,
    dateFilter = dateFilter,
    today = today,
    zoneId = zoneId
) { item ->
    HistoryFilterItem(
        track = item.optString("track"),
        artist = item.optString("artist"),
        album = item.optString("album").takeUnless { it == "null" },
        listenedAt = item.optString("listened_at")
    )
}

private fun parseListenLocalDate(raw: String, zoneId: ZoneId): LocalDate? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed == "null") return null
    return runCatching { OffsetDateTime.parse(trimmed).atZoneSameInstant(zoneId).toLocalDate() }
        .getOrElse {
            runCatching { Instant.parse(trimmed).atZone(zoneId).toLocalDate() }.getOrNull()
        }
}

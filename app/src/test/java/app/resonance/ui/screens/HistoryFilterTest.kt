package app.resonance.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HistoryFilterTest {
    private val today = LocalDate.of(2026, 12, 5)

    private fun listen(
        track: String,
        artist: String,
        album: String? = null,
        listenedAt: String = "2026-12-05T10:00:00Z"
    ) = HistoryFilterItem(
        track = track,
        artist = artist,
        album = album,
        listenedAt = listenedAt
    )

    @Test
    fun filtersByTrackArtistOrAlbumCaseInsensitively() {
        val items = listOf(
            listen("Nude", "Radiohead", "In Rainbows"),
            listen("Veridis Quo", "Daft Punk", "Discovery"),
            listen("Starlight", "Muse", "Black Holes")
        )

        val byTrack = filterHistoryEntries(items, "veridis", HistoryDateFilter.ALL, today, ZoneOffset.UTC) { it }
        assertEquals(listOf("Veridis Quo"), byTrack.map { it.track })

        val byArtist = filterHistoryEntries(items, "RADIO", HistoryDateFilter.ALL, today, ZoneOffset.UTC) { it }
        assertEquals(listOf("Nude"), byArtist.map { it.track })

        val byAlbum = filterHistoryEntries(items, "rainbows", HistoryDateFilter.ALL, today, ZoneOffset.UTC) { it }
        assertEquals(listOf("Nude"), byAlbum.map { it.track })
    }

    @Test
    fun filtersByDateRange() {
        val items = listOf(
            listen("Today Song", "A", listenedAt = "2026-12-05T08:00:00Z"),
            listen("Five Days Ago", "B", listenedAt = "2026-11-30T12:00:00Z"),
            listen("Twenty Days Ago", "C", listenedAt = "2026-11-15T12:00:00Z"),
            listen("Older Song", "D", listenedAt = "2026-10-01T12:00:00Z")
        )

        assertEquals(
            listOf("Today Song"),
            filterHistoryEntries(items, "", HistoryDateFilter.TODAY, today, ZoneOffset.UTC) { it }
                .map { it.track }
        )
        assertEquals(
            listOf("Today Song", "Five Days Ago"),
            filterHistoryEntries(items, "", HistoryDateFilter.LAST_7_DAYS, today, ZoneOffset.UTC) { it }
                .map { it.track }
        )
        assertEquals(
            listOf("Today Song", "Five Days Ago", "Twenty Days Ago"),
            filterHistoryEntries(items, "", HistoryDateFilter.LAST_30_DAYS, today, ZoneOffset.UTC) { it }
                .map { it.track }
        )
    }

    @Test
    fun combinesTextAndDateFilters() {
        val items = listOf(
            listen("Track 1", "Radiohead", listenedAt = "2026-12-05T08:00:00Z"),
            listen("Track 2", "Radiohead", listenedAt = "2026-10-01T08:00:00Z")
        )

        val result = filterHistoryEntries(items, "radiohead", HistoryDateFilter.TODAY, today, ZoneOffset.UTC) { it }
        assertEquals(listOf("Track 1"), result.map { it.track })
    }
}

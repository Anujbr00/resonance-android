package app.resonance.discord

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscordPresenceTest {
    private fun playback(positionMs: Long, artworkUrl: String? = null): DiscordPlayback = DiscordPlayback(
        packageName = "com.spotify.music",
        title = "Track",
        artist = "Artist",
        album = "Album",
        artworkUrl = artworkUrl,
        positionMs = positionMs,
        durationMs = 240_000L,
        trackKey = "com.spotify.music|Artist|Track|240000"
    )

    @Test
    fun acceptsOnlySnowflakeApplicationIds() {
        assertTrue(isValidDiscordApplicationId("1578792091247579369"))
        assertFalse(isValidDiscordApplicationId(null))
        assertFalse(isValidDiscordApplicationId(""))
        assertFalse(isValidDiscordApplicationId("not-a-snowflake"))
        assertFalse(isValidDiscordApplicationId("1234"))
        assertFalse(isValidDiscordApplicationId("000000000000000000"))
    }

    @Test
    fun publishesTheFirstTrack() {
        assertTrue(
            shouldPublishDiscordActivity(
                playback = playback(positionMs = 12_000L),
                lastTrackKey = null,
                lastArtworkUrl = null,
                lastPositionMs = 0L,
                lastPublishedAtMs = 0L,
                nowMs = 1_000L
            )
        )
    }

    @Test
    fun skipsAnUnchangedTrackThatIsProgressingNormally() {
        assertFalse(
            shouldPublishDiscordActivity(
                playback = playback(positionMs = 40_000L),
                lastTrackKey = playback(0L).trackKey,
                lastArtworkUrl = null,
                lastPositionMs = 30_000L,
                lastPublishedAtMs = 1_000L,
                nowMs = 11_000L
            )
        )
    }

    @Test
    fun republishesWhenTheUserSeeks() {
        assertTrue(
            shouldPublishDiscordActivity(
                playback = playback(positionMs = 90_000L),
                lastTrackKey = playback(0L).trackKey,
                lastArtworkUrl = null,
                lastPositionMs = 30_000L,
                lastPublishedAtMs = 1_000L,
                nowMs = 11_000L
            )
        )
    }

    @Test
    fun republishesWhenTheTrackWrapsBackToTheStart() {
        assertTrue(
            shouldPublishDiscordActivity(
                playback = playback(positionMs = 500L),
                lastTrackKey = playback(0L).trackKey,
                lastArtworkUrl = null,
                lastPositionMs = 239_000L,
                lastPublishedAtMs = 1_000L,
                nowMs = 11_000L
            )
        )
    }

    @Test
    fun republishesWhenArtworkBecomesAvailable() {
        assertTrue(
            shouldPublishDiscordActivity(
                playback = playback(positionMs = 40_000L, artworkUrl = "https://cdn.example/cover.jpg"),
                lastTrackKey = playback(0L).trackKey,
                lastArtworkUrl = null,
                lastPositionMs = 30_000L,
                lastPublishedAtMs = 1_000L,
                nowMs = 11_000L
            )
        )
    }

    @Test
    fun forcedUpdatesAlwaysPublish() {
        assertTrue(
            shouldPublishDiscordActivity(
                playback = playback(positionMs = 40_000L),
                lastTrackKey = playback(0L).trackKey,
                lastArtworkUrl = null,
                lastPositionMs = 40_000L,
                lastPublishedAtMs = 1_000L,
                nowMs = 1_000L,
                force = true
            )
        )
    }
}

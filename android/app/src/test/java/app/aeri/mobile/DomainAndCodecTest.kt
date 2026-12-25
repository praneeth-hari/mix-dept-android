package app.aeri.mobile

import app.aeri.mobile.data.ListeningHistoryEntity
import app.aeri.mobile.data.PlaylistCodec
import app.aeri.mobile.data.TrackFrequency
import app.aeri.mobile.domain.RecommendationEngine
import app.aeri.mobile.domain.StatsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DomainAndCodecTest {

    @Test
    fun `stats calculator computes totals, rankings, and streaks`() {
        val zone = ZoneOffset.UTC
        val day0 = LocalDate.of(2026, 12, 23).atStartOfDay(zone).toInstant().toEpochMilli()
        val day1 = LocalDate.of(2026, 12, 24).atStartOfDay(zone).toInstant().toEpochMilli()
        val day2 = LocalDate.of(2026, 12, 25).atStartOfDay(zone).toInstant().toEpochMilli()

        val tracks = mapOf(
            "t1" to Track("t1", "Song A", "Artist 1", "Album X", 180),
            "t2" to Track("t2", "Song B", "Artist 2", "Album Y", 200)
        )
        val history = listOf(
            ListeningHistoryEntity(1, "t1", day0 + 1000, 60_000),
            ListeningHistoryEntity(2, "t1", day1 + 1000, 120_000),
            ListeningHistoryEntity(3, "t2", day2 + 1000, 90_000)
        )

        val stats = StatsCalculator.computeStats(history, tracks, nowMs = day2 + 5000, zoneId = zone)
        assertEquals(270_000L, stats.totalListeningMs)
        assertEquals(3, stats.totalPlays)
        assertEquals(2, stats.uniqueTracks)
        assertEquals(3, stats.currentStreakDays)
        assertEquals(3, stats.longestStreakDays)
        assertEquals("Song A", stats.topTracks.first().name)
        assertEquals("Artist 1", stats.topArtists.first().name)
        assertEquals("Album X", stats.topAlbums.first().name)
    }

    @Test
    fun `recommendation engine respects discovery vs familiar bias`() {
        val t1 = Track("1", "Familiar Hit", "Artist A")
        val t2 = Track("2", "Fresh Find", "Artist B")
        val t3 = Track("3", "Mid Track", "Artist C")
        val freq = listOf(
            TrackFrequency(t1, playCount = 20, totalMs = 1_000_000),
            TrackFrequency(t3, playCount = 5, totalMs = 200_000)
        )

        val discoveryMixes = RecommendationEngine.buildPersonalizedMixes(
            favorites = listOf(t1, t2, t3),
            frequentlyPlayed = freq,
            recentlyPlayed = listOf(t2),
            discoveryBias = 1.0f
        )
        val blendDiscovery = discoveryMixes.first { it.id == "daily_blend" }
        assertEquals("2", blendDiscovery.tracks.first().id)

        val comfortMixes = RecommendationEngine.buildPersonalizedMixes(
            favorites = listOf(t1, t2, t3),
            frequentlyPlayed = freq,
            recentlyPlayed = listOf(t2),
            discoveryBias = 0.0f
        )
        val blendComfort = comfortMixes.first { it.id == "daily_blend" }
        assertEquals("1", blendComfort.tracks.first().id)
    }

    @Test
    fun `playlist codec round-trips m3u8 and json`() {
        val tracks = listOf(
            Track("vid12345", "Midnight City", "M83", "Hurry Up", 243),
            Track("vid67890", "Starlight", "Muse", "Black Holes", 240)
        )

        val m3u = PlaylistCodec.exportM3u8("Roadtrip", tracks)
        val (m3uName, m3uTracks) = PlaylistCodec.importM3u8OrJson(m3u)
        assertEquals("Roadtrip", m3uName)
        assertEquals(2, m3uTracks.size)
        assertEquals("vid12345", m3uTracks[0].id)
        assertEquals("M83", m3uTracks[0].artist)
        assertEquals("Midnight City", m3uTracks[0].title)

        val json = PlaylistCodec.exportJson("Night", "Chill vibes", tracks)
        val (jsonName, jsonTracks) = PlaylistCodec.importM3u8OrJson(json)
        assertEquals("Night", jsonName)
        assertEquals(2, jsonTracks.size)
        assertTrue(jsonTracks.any { it.id == "vid67890" })
    }
}

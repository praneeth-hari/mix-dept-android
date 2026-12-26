package app.aeri.mobile.domain

import app.aeri.mobile.Track
import app.aeri.mobile.data.ListeningHistoryEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class RankedItem(
    val name: String,
    val subtitle: String,
    val playCount: Int,
    val totalMs: Long,
    val thumbUrl: String = "",
    val track: Track? = null
)

/** The first credited artist, which is what rankings group by. */
val Track.leadArtist: String?
    get() = (artists.firstOrNull()?.name ?: artist).takeIf { it.isNotBlank() }

data class ListeningStats(
    val totalListeningMs: Long = 0L,
    val totalPlays: Int = 0,
    val uniqueTracks: Int = 0,
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val topTracks: List<RankedItem> = emptyList(),
    val topArtists: List<RankedItem> = emptyList(),
    val topAlbums: List<RankedItem> = emptyList(),
    val last30DaysMs: Long = 0L
)

object StatsCalculator {
    fun computeStats(
        history: List<ListeningHistoryEntity>,
        tracksById: Map<String, Track>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ListeningStats {
        if (history.isEmpty()) return ListeningStats()

        var totalMs = 0L
        var last30Ms = 0L
        var countedPlays = 0
        val thirtyDaysAgo = nowMs - 30L * 24L * 3600L * 1000L

        val trackAgg = mutableMapOf<String, Pair<Int, Long>>()
        val artistAgg = mutableMapOf<String, Pair<Int, Long>>()
        val albumAgg = mutableMapOf<String, Pair<Int, Long>>()
        val activeDays = sortedSetOf<LocalDate>()

        for (entry in history) {
            totalMs += entry.durationPlayedMs
            if (entry.playedAtMs >= thirtyDaysAgo) {
                last30Ms += entry.durationPlayedMs
            }
            val day = Instant.ofEpochMilli(entry.playedAtMs).atZone(zoneId).toLocalDate()
            activeDays.add(day)

            // Listening time includes unfinished tracks; rankings only use counted plays.
            if (!entry.counted) continue
            countedPlays += 1

            val track = tracksById[entry.trackId]
            val tCur = trackAgg[entry.trackId] ?: (0 to 0L)
            trackAgg[entry.trackId] = (tCur.first + 1) to (tCur.second + entry.durationPlayedMs)

            if (track != null) {
                val artist = track.leadArtist ?: "Unknown Artist"
                val aCur = artistAgg[artist] ?: (0 to 0L)
                artistAgg[artist] = (aCur.first + 1) to (aCur.second + entry.durationPlayedMs)

                val album = track.album?.takeIf { it.isNotBlank() }
                if (album != null) {
                    val alCur = albumAgg[album] ?: (0 to 0L)
                    albumAgg[album] = (alCur.first + 1) to (alCur.second + entry.durationPlayedMs)
                }
            }
        }

        val (currentStreak, longestStreak) = computeStreaks(activeDays, nowMs, zoneId)

        val topTracks = trackAgg.entries
            .sortedWith(compareByDescending<Map.Entry<String, Pair<Int, Long>>> { it.value.first }.thenByDescending { it.value.second })
            .take(10)
            .map { (id, agg) ->
                val t = tracksById[id]
                RankedItem(
                    name = t?.title ?: id,
                    subtitle = t?.artist ?: "",
                    playCount = agg.first,
                    totalMs = agg.second,
                    thumbUrl = t?.thumbUrl ?: "",
                    track = t
                )
            }

        val topArtists = artistAgg.entries
            .sortedWith(compareByDescending<Map.Entry<String, Pair<Int, Long>>> { it.value.first }.thenByDescending { it.value.second })
            .take(10)
            .map { (artist, agg) ->
                RankedItem(artist, "${agg.first} plays", agg.first, agg.second)
            }

        val topAlbums = albumAgg.entries
            .sortedWith(compareByDescending<Map.Entry<String, Pair<Int, Long>>> { it.value.first }.thenByDescending { it.value.second })
            .take(10)
            .map { (album, agg) ->
                RankedItem(
                    album,
                    "${agg.first} plays",
                    agg.first,
                    agg.second,
                    thumbUrl = tracksById.values.firstOrNull { it.album == album }?.thumbUrl ?: ""
                )
            }

        return ListeningStats(
            totalListeningMs = totalMs,
            totalPlays = countedPlays,
            uniqueTracks = trackAgg.size,
            currentStreakDays = currentStreak,
            longestStreakDays = longestStreak,
            topTracks = topTracks,
            topArtists = topArtists,
            topAlbums = topAlbums,
            last30DaysMs = last30Ms
        )
    }

    private fun computeStreaks(
        days: Collection<LocalDate>,
        nowMs: Long,
        zoneId: ZoneId
    ): Pair<Int, Int> {
        if (days.isEmpty()) return 0 to 0
        val sorted = days.distinct().sorted()
        var longest = 1
        var run = 1
        for (i in 1 until sorted.size) {
            if (sorted[i - 1].plusDays(1) == sorted[i]) {
                run += 1
                if (run > longest) longest = run
            } else {
                run = 1
            }
        }

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val lastDay = sorted.last()
        val current = if (lastDay == today || lastDay == today.minusDays(1)) {
            var cur = 1
            for (i in sorted.size - 1 downTo 1) {
                if (sorted[i - 1].plusDays(1) == sorted[i]) cur += 1 else break
            }
            cur
        } else {
            0
        }
        return current to longest
    }
}

package app.aeri.mobile.domain

import app.aeri.mobile.Track
import app.aeri.mobile.data.ListeningHistoryEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

sealed interface RecapPeriod {
    val start: LocalDate
    val endExclusive: LocalDate
    fun label(locale: Locale = Locale.getDefault()): String

    data class Month(val month: YearMonth) : RecapPeriod {
        override val start: LocalDate get() = month.atDay(1)
        override val endExclusive: LocalDate get() = month.plusMonths(1).atDay(1)
        override fun label(locale: Locale) =
            "${month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)} ${month.year}"
    }

    data class Year(val year: Int) : RecapPeriod {
        override val start: LocalDate get() = LocalDate.of(year, 1, 1)
        override val endExclusive: LocalDate get() = LocalDate.of(year + 1, 1, 1)
        override fun label(locale: Locale) = year.toString()
    }
}

data class Recap(
    val period: RecapPeriod,
    val stats: ListeningStats,
    val activeDays: Int,
    val busiestWeekday: DayOfWeek?,
    val busiestHour: Int?,
    /** Artists heard in this period and never before it. */
    val newArtists: Int
) {
    val minutes: Long get() = stats.totalListeningMs / 60_000L
}

object RecapBuilder {
    fun build(
        history: List<ListeningHistoryEntity>,
        tracksById: Map<String, Track>,
        period: RecapPeriod,
        zone: ZoneId = ZoneId.systemDefault()
    ): Recap? {
        val from = period.start.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = period.endExclusive.atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = history.filter { it.playedAtMs in from until until }
        if (rows.none { it.counted }) return null

        val times = rows.map { Instant.ofEpochMilli(it.playedAtMs).atZone(zone) to it.durationPlayedMs }
        fun <K> busiest(key: (java.time.ZonedDateTime) -> K): K? =
            times.groupBy({ key(it.first) }, { it.second }).maxByOrNull { it.value.sum() }?.key

        fun artists(of: List<ListeningHistoryEntity>) =
            of.filter { it.counted }.mapNotNull { tracksById[it.trackId]?.leadArtist }.toSet()

        return Recap(
            period = period,
            stats = StatsCalculator.computeStats(rows, tracksById, nowMs = until - 1, zoneId = zone),
            activeDays = times.map { it.first.toLocalDate() }.distinct().size,
            busiestWeekday = busiest { it.dayOfWeek },
            busiestHour = busiest { it.hour },
            newArtists = (artists(rows) - artists(history.filter { it.playedAtMs < from })).size
        )
    }

    /** Every month and year that has at least one counted play, newest first. */
    fun availablePeriods(
        history: List<ListeningHistoryEntity>,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<RecapPeriod> {
        val months = history.filter { it.counted }
            .map { YearMonth.from(Instant.ofEpochMilli(it.playedAtMs).atZone(zone)) }
            .distinct()
            .sortedDescending()
        val years = months.map { it.year }.distinct().map { RecapPeriod.Year(it) }
        return years + months.map { RecapPeriod.Month(it) }
    }
}

package app.softfog.tbdm.ui.history

import app.softfog.tbdm.data.JournalEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Files, bytes and speed of a set of journal entries (D-062). */
data class Totals(val files: Int, val bytes: Long, val fetched: Long, val seconds: Long) {
    /** Average speed over the time spent downloading: bytes fetched / seconds. */
    val avgBytesPerSecond: Long get() = if (seconds > 0) fetched / seconds else 0

    companion object {
        fun of(entries: List<JournalEntity>) =
            Totals(entries.size, entries.sumOf { it.size }, entries.sumOf { it.bytesFetched }, entries.sumOf { it.seconds })
    }
}

/** The dashboard's period selector (D-062): the log under it shows the same period. */
sealed interface Period {
    val label: String

    data class LastDays(val days: Int) : Period { override val label get() = "$days days" }
    data object ThisMonth : Period { override val label get() = "This month" }
    data class Month(val month: YearMonth) : Period { override val label get() = month.toString() }

    /** First and last day (local dates, inclusive), the last never after [today]. */
    fun days(today: LocalDate): Pair<LocalDate, LocalDate> = when (this) {
        is LastDays -> today.minusDays(days - 1L) to today
        ThisMonth -> today.withDayOfMonth(1) to today
        is Month -> month.atDay(1) to minOf(month.atEndOfMonth(), today)
    }
}

data class WeekGroup(val start: LocalDate, val totals: Totals, val entries: List<JournalEntity>)
data class MonthGroup(val month: YearMonth, val totals: Totals, val weeks: List<WeekGroup>)
data class YearGroup(val year: Int, val totals: Totals, val months: List<MonthGroup>)

/** The log: the last 7 days in full, older entries under Year > Month > Week (D-062). */
data class LogSections(val recent: List<JournalEntity>, val older: List<YearGroup>)

object HistoryModel {
    fun localDate(iso: String, zone: ZoneId): LocalDate? = runCatching { Instant.parse(iso).atZone(zone).toLocalDate() }.getOrNull()

    /** Entries finished within [period], newest first. */
    fun inPeriod(entries: List<JournalEntity>, period: Period, today: LocalDate, zone: ZoneId): List<JournalEntity> {
        val (from, to) = period.days(today)
        return entries.filter { e -> localDate(e.finishedAt, zone)?.let { it in from..to } == true }.sortedByDescending { it.finishedAt }
    }

    /** Bytes per day for every day of [period], oldest first, days without downloads as 0. */
    fun daily(entries: List<JournalEntity>, period: Period, today: LocalDate, zone: ZoneId): List<Pair<LocalDate, Long>> {
        val (from, to) = period.days(today)
        val byDay = entries.groupBy { localDate(it.finishedAt, zone) }.mapValues { (_, v) -> v.sumOf { it.size } }
        return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map { it to (byDay[it] ?: 0L) }.toList()
    }

    /** Months that have downloads, newest first: the choices for "a chosen month". */
    fun months(entries: List<JournalEntity>, zone: ZoneId): List<YearMonth> =
        entries.mapNotNull { localDate(it.finishedAt, zone)?.let(YearMonth::from) }.distinct().sortedDescending()

    /** Splits [entries] (any order) into the last 7 days and older groups; weeks start on Monday. */
    fun sections(entries: List<JournalEntity>, today: LocalDate, zone: ZoneId): LogSections {
        val sorted = entries.sortedByDescending { it.finishedAt }
        val cutoff = today.minusDays(6)
        val (recent, older) = sorted.partition { e -> localDate(e.finishedAt, zone)?.let { it >= cutoff } != false }
        val years = older.groupBy { localDate(it.finishedAt, zone)!!.year }.toSortedMap(compareByDescending { it })
            .map { (year, ys) ->
                val months = ys.groupBy { YearMonth.from(localDate(it.finishedAt, zone)!!) }.toSortedMap(compareByDescending { it })
                    .map { (month, ms) ->
                        val weeks = ms.groupBy { localDate(it.finishedAt, zone)!!.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
                            .toSortedMap(compareByDescending { it })
                            .map { (start, ws) -> WeekGroup(start, Totals.of(ws), ws) }
                        MonthGroup(month, Totals.of(ms), weeks)
                    }
                YearGroup(year, Totals.of(ys), months)
            }
        return LogSections(recent, years)
    }
}

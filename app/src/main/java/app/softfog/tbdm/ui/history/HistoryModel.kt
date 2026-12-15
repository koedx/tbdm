package app.softfog.tbdm.ui.history

import app.softfog.tbdm.data.JournalEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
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

/**
 * The usage chart's scale (D-128): how long one period is and what one bar stands for.
 * Day = 24 hourly bars, Week = 7 daily bars (Monday first), Month = daily bars, Year = 12 monthly bars.
 */
enum class Scale(val label: String) {
    Day("Day"), Week("Week"), Month("Month"), Year("Year");

    /** The scale one bar of this scale opens as (long press): Year's month → Month, a day → Day. */
    val finer: Scale? get() = when (this) { Year -> Month; Month, Week -> Day; Day -> null }
}

/** One period on a scale, from [start] (inclusive) to [end] (exclusive), local time. */
data class Window(val scale: Scale, val start: LocalDate) {
    val end: LocalDate get() = when (scale) {
        Scale.Day -> start.plusDays(1)
        Scale.Week -> start.plusWeeks(1)
        Scale.Month -> start.plusMonths(1)
        Scale.Year -> start.plusYears(1)
    }

    fun step(by: Int): Window = copy(start = when (scale) {
        Scale.Day -> start.plusDays(by.toLong())
        Scale.Week -> start.plusWeeks(by.toLong())
        Scale.Month -> start.plusMonths(by.toLong())
        Scale.Year -> start.plusYears(by.toLong())
    })

    /** The bars: each one's first moment and the next bar's, local time. */
    fun slices(): List<Slice> {
        val from = start.atStartOfDay()
        return when (scale) {
            Scale.Day -> (0 until 24).map { Slice(it, from.plusHours(it.toLong()), from.plusHours(it + 1L)) }
            Scale.Week, Scale.Month -> generateSequence(start) { it.plusDays(1) }.takeWhile { it < end }
                .mapIndexed { i, d -> Slice(i, d.atStartOfDay(), d.plusDays(1).atStartOfDay()) }.toList()
            Scale.Year -> (0 until 12).map { Slice(it, from.plusMonths(it.toLong()), from.plusMonths(it + 1L)) }
        }
    }

    companion object {
        /** The period of [scale] that holds [day]. */
        fun of(scale: Scale, day: LocalDate) = Window(scale, when (scale) {
            Scale.Day -> day
            Scale.Week -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            Scale.Month -> day.withDayOfMonth(1)
            Scale.Year -> day.withDayOfYear(1)
        })
    }
}

/** One bar: its index in the period and its local time range [from, to). */
data class Slice(val index: Int, val from: LocalDateTime, val to: LocalDateTime)

/** A bar's height and what it holds. */
data class Bar(val slice: Slice, val bytes: Long, val files: Int)

/** How the log under the chart groups its entries: one header per hour, day or month. */
enum class Grain { Hour, Day, Month }

/** A header in the log, newest first, with the entries under it (newest first). */
data class LogGroup(val start: LocalDateTime, val grain: Grain, val totals: Totals, val entries: List<JournalEntity>)

/**
 * The History usage chart (D-128), plain Kotlin so it is unit-tested. A download counts, whole,
 * in the hour, day and month it finished (local time), so every bar, total and log line agrees.
 */
object HistoryModel {
    fun localTime(iso: String, zone: ZoneId): LocalDateTime? = runCatching { LocalDateTime.ofInstant(Instant.parse(iso), zone) }.getOrNull()

    /** Entries that finished in [from, to), newest first. */
    fun between(entries: List<JournalEntity>, from: LocalDateTime, to: LocalDateTime, zone: ZoneId): List<JournalEntity> =
        entries.filter { e -> localTime(e.finishedAt, zone)?.let { it >= from && it < to } == true }.sortedByDescending { it.finishedAt }

    fun inWindow(entries: List<JournalEntity>, w: Window, zone: ZoneId) = between(entries, w.start.atStartOfDay(), w.end.atStartOfDay(), zone)

    /** One bar per slice of [w], oldest first, empty slices as 0. */
    fun bars(entries: List<JournalEntity>, w: Window, zone: ZoneId): List<Bar> {
        val slices = w.slices()
        val bytes = LongArray(slices.size)
        val files = IntArray(slices.size)
        for (e in entries) {
            val t = localTime(e.finishedAt, zone) ?: continue
            val i = slices.indexOfFirst { t >= it.from && t < it.to }
            if (i >= 0) { bytes[i] += e.size; files[i]++ }
        }
        return slices.map { Bar(it, bytes[it.index], files[it.index]) }
    }

    /**
     * The log's grouping for what is shown: a whole Day (or one hour) by hour, a Week or Month (or
     * one day of them) by day, a whole Year by month, one month of a Year by day.
     */
    fun grain(scale: Scale, selected: Boolean): Grain = when (scale) {
        Scale.Day -> Grain.Hour
        Scale.Week, Scale.Month -> if (selected) Grain.Hour else Grain.Day
        Scale.Year -> if (selected) Grain.Day else Grain.Month
    }

    /** [entries] (any order) under headers of [grain], newest first. */
    fun groups(entries: List<JournalEntity>, grain: Grain, zone: ZoneId): List<LogGroup> =
        entries.mapNotNull { e -> localTime(e.finishedAt, zone)?.let { t -> truncate(t, grain) to e } }
            .groupBy({ it.first }, { it.second })
            .toSortedMap(compareByDescending { it })
            .map { (start, es) -> LogGroup(start, grain, Totals.of(es), es.sortedByDescending { it.finishedAt }) }

    private fun truncate(t: LocalDateTime, grain: Grain): LocalDateTime = when (grain) {
        Grain.Hour -> t.truncatedTo(ChronoUnit.HOURS)
        Grain.Day -> t.truncatedTo(ChronoUnit.DAYS)
        Grain.Month -> t.toLocalDate().withDayOfMonth(1).atStartOfDay()
    }

    /** The first day with a download, so ‹ stops at the period that holds it. */
    fun firstDay(entries: List<JournalEntity>, zone: ZoneId): LocalDate? =
        entries.mapNotNull { localTime(it.finishedAt, zone)?.toLocalDate() }.minOrNull()

    /** Whether ‹ and › lead anywhere: back while an older download exists, forward up to today's period. */
    fun canStep(w: Window, by: Int, first: LocalDate?, today: LocalDate): Boolean =
        if (by > 0) w.end <= today.let { Window.of(w.scale, it).start }
        else first != null && first < w.start
}

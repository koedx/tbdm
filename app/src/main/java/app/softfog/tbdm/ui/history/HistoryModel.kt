package app.softfog.tbdm.ui.history

import app.softfog.tbdm.data.JournalEntity
import app.softfog.tbdm.data.SessionEntity
import app.softfog.tbdm.data.SessionOutcome
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Files, bytes and speed of a set of log roots (D-062, D-141): [files] finished, [bytes] their
 * sizes, [fetched] and [seconds] over every session of them, so the average covers each one.
 */
data class Totals(val files: Int, val bytes: Long, val fetched: Long, val seconds: Long) {
    /** Average speed over the time spent downloading: bytes fetched / seconds. */
    val avgBytesPerSecond: Long get() = if (seconds > 0) fetched / seconds else 0

    companion object {
        fun of(roots: List<Root>) = Totals(
            roots.count { it.entry != null }, roots.sumOf { it.entry?.size ?: 0 },
            roots.sumOf { it.fetched }, roots.sumOf { it.seconds },
        )
    }
}

/**
 * One file's line in the History log (D-141): its journal entry once it finished ([entry] null
 * while it hasn't), with the download sessions that led to it, oldest first. A file finished
 * before sessions were recorded (schema 11) has none: its entry holds its final session.
 */
data class Root(val entry: JournalEntity?, val sessions: List<SessionEntity>) {
    val torrentId: Long get() = entry?.torrentId ?: sessions.first().torrentId
    val fileId: Long get() = entry?.fileId ?: sessions.first().fileId
    val account: String? get() = entry?.account ?: sessions.firstOrNull()?.account
    val path: String get() = entry?.path ?: sessions.last().path
    val size: Long get() = entry?.size ?: sessions.last().size
    /** When it finished, or for an unfinished file when its last session ended: where it sits in the log. */
    val at: String get() = entry?.finishedAt ?: sessions.maxOf { it.endedAt }
    val startedAt: String get() = sessions.firstOrNull()?.startedAt ?: entry!!.startedAt
    val fetched: Long get() = if (sessions.isEmpty()) entry!!.bytesFetched else sessions.sumOf { it.fetched }
    val seconds: Long get() = if (sessions.isEmpty()) entry!!.seconds else sessions.sumOf { it.seconds }
    val peak: Long get() = maxOf(entry?.peakBytesPerSecond ?: 0, sessions.maxOfOrNull { it.peakBytesPerSecond } ?: 0)
    /** Bytes on disk at the last session's end, for an unfinished file. */
    val onDisk: Long get() = sessions.lastOrNull()?.endBytes ?: 0
    val key: String get() = entry?.let { "e${it.id}" } ?: "s${sessions.first().id}"
}

/**
 * A run of sessions shown as one line under a root (D-141): sessions less than [HistoryModel.COALESCE_MS]
 * apart are one line unless the first was paused (by the user, an update or the app stopping),
 * which is worth seeing.
 */
data class Run(val startedAt: String, val endedAt: String, val fetched: Long, val seconds: Long, val peak: Long, val outcome: String, val sessions: Int) {
    val avgBytesPerSecond: Long get() = if (seconds > 0) fetched / seconds else 0
}

/** What a root's sessions show: the runs worth a line, and the tiny tries folded into one count. */
data class Runs(val shown: List<Run>, val folded: Int, val foldedBytes: Long)

/** Bytes fetched over [from, to] (UTC); a point ([from] == [to]) where the time isn't known. */
data class Piece(val from: Instant, val to: Instant, val bytes: Long)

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
data class LogGroup(val start: LocalDateTime, val grain: Grain, val totals: Totals, val entries: List<Root>)

/**
 * The History usage chart and log (D-128, D-141), plain Kotlin so it is unit-tested. A bar holds
 * the bytes fetched in its hour, day or month: each download session's bytes spread evenly over
 * its time (a session is one steady download). A file that finished before sessions were
 * recorded counts its final session over its time and the rest at the moment it finished. The
 * log lists files under the hour, day or month they finished (unfinished ones: their last session).
 */
object HistoryModel {
    /** Sessions closer than this merge into one log line, unless the first was paused. */
    const val COALESCE_MS = 120_000L
    /** Runs that fetched less than this fold into "+ N short tries". */
    const val FOLD_BYTES = 1L shl 20

    fun localTime(iso: String, zone: ZoneId): LocalDateTime? = runCatching { LocalDateTime.ofInstant(Instant.parse(iso), zone) }.getOrNull()
    private fun instant(iso: String): Instant? = runCatching { Instant.parse(iso) }.getOrNull()

    /**
     * Hangs each session under the journal entry its file finished with: the first entry of that
     * file (same account) that finished at or after the session started. Sessions after a file's
     * last entry make an unfinished root. Newest first.
     */
    fun roots(entries: List<JournalEntity>, sessions: List<SessionEntity>): List<Root> {
        val byFile = entries.groupBy { Triple(it.account, it.torrentId, it.fileId) }.mapValues { (_, l) -> l.sortedBy { it.finishedAt } }
        val under = HashMap<Long, MutableList<SessionEntity>>()
        val open = HashMap<Triple<String?, Long, Long>, MutableList<SessionEntity>>()
        for (s in sessions) {
            val k = Triple(s.account, s.torrentId, s.fileId)
            val e = byFile[k]?.firstOrNull { it.finishedAt >= s.startedAt }
            if (e != null) under.getOrPut(e.id) { ArrayList() }.add(s) else open.getOrPut(k) { ArrayList() }.add(s)
        }
        val done = entries.map { e -> Root(e, under[e.id].orEmpty().sortedBy { it.startedAt }) }
        val unfinished = open.values.map { l -> Root(null, l.sortedBy { it.startedAt }) }
        return (done + unfinished).sortedWith(compareByDescending<Root> { it.at }.thenByDescending { it.key })
    }

    /** Where the bytes of [roots] were fetched, for the chart. */
    fun usage(roots: List<Root>): List<Piece> = roots.flatMap { r ->
        val e = r.entry
        val parts = if (r.sessions.isNotEmpty()) r.sessions.mapNotNull { s ->
            val a = instant(s.startedAt) ?: return@mapNotNull null
            val b = instant(s.endedAt) ?: a
            Piece(a, maxOf(a, b), s.fetched)
        } else if (e != null) listOfNotNull(instant(e.startedAt)?.let { a -> Piece(a, maxOf(a, instant(e.finishedAt) ?: a), e.bytesFetched) })
        else emptyList()
        // What no session recorded (fetched before schema 11) counts when the file finished.
        val rest = if (e != null) e.size - parts.sumOf { it.bytes } else 0
        val end = e?.let { instant(it.finishedAt) }
        if (rest > 0 && end != null) parts + Piece(end, end, rest) else parts
    }

    /** The bytes of [pieces] in [from, to) (UTC): a share of each piece by its overlap. */
    fun bytesIn(pieces: List<Piece>, from: Instant, to: Instant): Long {
        var sum = 0.0
        for (p in pieces) {
            if (p.from == p.to) { if (p.from >= from && p.from < to) sum += p.bytes; continue }
            val a = maxOf(p.from, from); val b = minOf(p.to, to)
            if (b > a) sum += p.bytes.toDouble() * java.time.Duration.between(a, b).toMillis() / java.time.Duration.between(p.from, p.to).toMillis()
        }
        return Math.round(sum)
    }

    fun bytesIn(pieces: List<Piece>, from: LocalDateTime, to: LocalDateTime, zone: ZoneId): Long =
        bytesIn(pieces, from.atZone(zone).toInstant(), to.atZone(zone).toInstant())

    /** Roots that sit (finished, or last ran) in [from, to), newest first. */
    fun between(roots: List<Root>, from: LocalDateTime, to: LocalDateTime, zone: ZoneId): List<Root> =
        roots.filter { r -> localTime(r.at, zone)?.let { it >= from && it < to } == true }.sortedByDescending { it.at }

    fun inWindow(roots: List<Root>, w: Window, zone: ZoneId) = between(roots, w.start.atStartOfDay(), w.end.atStartOfDay(), zone)

    /** One bar per slice of [w], oldest first, empty slices as 0: bytes fetched then, files finished then. */
    fun bars(roots: List<Root>, pieces: List<Piece>, w: Window, zone: ZoneId): List<Bar> = w.slices().map { sl ->
        Bar(sl, bytesIn(pieces, sl.from, sl.to, zone), between(roots, sl.from, sl.to, zone).count { it.entry != null })
    }

    /**
     * The lines under a root (D-141): sessions merged while the gap is under [COALESCE_MS] and
     * the earlier one wasn't paused; runs under [FOLD_BYTES] folded, unless it is the only one.
     */
    fun runs(sessions: List<SessionEntity>): Runs {
        val merged = ArrayList<Run>()
        for (s in sessions.sortedBy { it.startedAt }) {
            val last = merged.lastOrNull()
            val gap = if (last == null) null else runCatching { java.time.Duration.between(Instant.parse(last.endedAt), Instant.parse(s.startedAt)).toMillis() }.getOrNull()
            if (last != null && gap != null && gap < COALESCE_MS && last.outcome != SessionOutcome.PAUSED) {
                merged[merged.lastIndex] = Run(last.startedAt, s.endedAt, last.fetched + s.fetched, last.seconds + s.seconds, maxOf(last.peak, s.peakBytesPerSecond), s.outcome, last.sessions + 1)
            } else merged += Run(s.startedAt, s.endedAt, s.fetched, s.seconds, s.peakBytesPerSecond, s.outcome, 1)
        }
        if (merged.size <= 1) return Runs(merged, 0, 0)
        val (small, big) = merged.partition { it.fetched < FOLD_BYTES }
        if (big.isEmpty()) return Runs(merged, 0, 0)
        return Runs(big, small.size, small.sumOf { it.fetched })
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

    /** [roots] (any order) under headers of [grain], newest first. */
    fun groups(roots: List<Root>, grain: Grain, zone: ZoneId): List<LogGroup> =
        roots.mapNotNull { r -> localTime(r.at, zone)?.let { t -> truncate(t, grain) to r } }
            .groupBy({ it.first }, { it.second })
            .toSortedMap(compareByDescending { it })
            .map { (start, rs) -> LogGroup(start, grain, Totals.of(rs), rs.sortedByDescending { it.at }) }

    private fun truncate(t: LocalDateTime, grain: Grain): LocalDateTime = when (grain) {
        Grain.Hour -> t.truncatedTo(ChronoUnit.HOURS)
        Grain.Day -> t.truncatedTo(ChronoUnit.DAYS)
        Grain.Month -> t.toLocalDate().withDayOfMonth(1).atStartOfDay()
    }

    /** The first day with a download or session, so ‹ stops at the period that holds it. */
    fun firstDay(roots: List<Root>, zone: ZoneId): LocalDate? =
        roots.mapNotNull { localTime(it.startedAt, zone)?.toLocalDate() }.minOrNull()

    /** Whether ‹ and › lead anywhere: back while an older download exists, forward up to today's period. */
    fun canStep(w: Window, by: Int, first: LocalDate?, today: LocalDate): Boolean =
        if (by > 0) w.end <= today.let { Window.of(w.scale, it).start }
        else first != null && first < w.start
}

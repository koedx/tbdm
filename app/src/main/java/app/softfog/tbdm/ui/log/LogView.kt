package app.softfog.tbdm.ui.log

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How the Diagnostics log viewer lays out the stored log (D-140, spec 13-diagnostics.md). The file
 * keeps `2026-12-19T06:52:18.123Z I Run …` (UTC, milliseconds) for Copy and Share; the viewer shows
 * a pinned local date header per day and only the local time of day on each line. Pure, so it is
 * unit-tested.
 */
object LogView {
    /** One stored line: its time and level when it is an entry; a stack trace line is a [continuation]. */
    data class Line(val raw: String, val at: Instant?, val level: Char?, val rest: String) {
        val continuation: Boolean get() = at == null
    }

    sealed interface Row {
        /** A local day's header, pinned while its lines scroll. */
        data class Day(val date: LocalDate) : Row
        /** A line with its local time of day ("06:52:18"), blank for a continuation. */
        data class Entry(val line: Line, val time: String) : Row
    }

    fun parse(raw: String): Line {
        if (raw.startsWith(" ")) return Line(raw, null, null, raw)
        val end = raw.indexOf(' ')
        val at = if (end > 0) runCatching { Instant.parse(raw.substring(0, end)) }.getOrNull() else null
        if (at == null) return Line(raw, null, null, raw)
        val after = raw.substring(end + 1)
        val level = after.firstOrNull()?.takeIf { after.length == 1 || after[1] == ' ' }
        return Line(raw, at, level, if (level != null) after.drop(2) else after)
    }

    /** [lines] (oldest first) as rows, a day header wherever the local date changes. */
    fun rows(lines: List<String>, zone: ZoneId, is24Hour: Boolean, locale: Locale = Locale.getDefault()): List<Row> {
        val fmt = DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm:ss" else "h:mm:ss a", locale).withZone(zone)
        var day: LocalDate? = null
        val out = ArrayList<Row>(lines.size + 8)
        for (raw in lines) {
            val l = parse(raw)
            if (l.at != null) {
                val d = l.at.atZone(zone).toLocalDate()
                if (d != day) { out += Row.Day(d); day = d }
            }
            out += Row.Entry(l, l.at?.let(fmt::format) ?: "")
        }
        return out
    }

    /** "Sat, Dec 19" (with the year when it isn't [today]'s). */
    fun dayLabel(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofPattern(if (date.year == today.year) "EEE, MMM d" else "EEE, MMM d, yyyy", locale).format(date)
}

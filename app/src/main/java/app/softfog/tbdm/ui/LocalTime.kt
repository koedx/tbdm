package app.softfog.tbdm.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Times the user reads are shown in the device's time zone and locale (D-045). What the app
 * stores and writes to files stays UTC with a Z suffix; only the display converts.
 */
object LocalTime {
    fun dateTime(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).withZone(zone).format(Instant.ofEpochMilli(epochMillis))

    fun date(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).withZone(zone).format(Instant.ofEpochMilli(epochMillis))

    /** A short date for dense rows (D-055): "Dec 3", with the year only when it isn't [now]'s year: "Dec 3, 2025". */
    fun shortDate(epochMillis: Long, nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val d = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        val thisYear = Instant.ofEpochMilli(nowMillis).atZone(zone).year
        return DateTimeFormatter.ofPattern(if (d.year == thisYear) "MMM d" else "MMM d, yyyy", locale).format(d)
    }

    /** "Dec 7, 3:12 AM" (year added when not this year) from an ISO-8601 UTC string; the text itself if it can't be read. */
    fun shortDateTimeIso(iso: String, nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        runCatching {
            val t = Instant.parse(iso)
            shortDate(t.toEpochMilli(), nowMillis, zone, locale) + ", " +
                DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone).format(t)
        }.getOrDefault(iso)

    /** "3:12 AM" from an ISO-8601 UTC string; the text itself if it can't be read. */
    fun timeIso(iso: String, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        runCatching { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone).format(Instant.parse(iso)) }.getOrDefault(iso)

    /** An ISO-8601 UTC string such as "2026-12-04T08:26:01Z" for display; the text itself if it can't be read. */
    fun dateTimeIso(iso: String, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        runCatching { dateTime(Instant.parse(iso).toEpochMilli(), zone, locale) }.getOrDefault(iso)
}

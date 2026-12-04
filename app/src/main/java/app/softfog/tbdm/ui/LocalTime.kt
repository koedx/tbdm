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

    /** An ISO-8601 UTC string such as "2026-12-04T08:26:01Z" for display; the text itself if it can't be read. */
    fun dateTimeIso(iso: String, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        runCatching { dateTime(Instant.parse(iso).toEpochMilli(), zone, locale) }.getOrDefault(iso)
}

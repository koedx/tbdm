package app.softfog.tbdm.ui.log

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogViewTest {
    private val chicago = ZoneId.of("America/Chicago")

    @Test
    fun entriesShowLocalTimeUnderDayHeaders() {
        val rows = LogView.rows(
            listOf(
                "2026-12-18T23:59:58.100Z I Run Paused by you",
                "2026-12-19T06:52:18.123Z E Storage Couldn't read",
                "    at app.softfog.tbdm.Foo",
                "2026-12-19T10:41:17Z I Run no millis",
            ),
            chicago, is24Hour = true, locale = Locale.US,
        )
        // 23:59 UTC Dec 18 is 17:59 Dec 18 in Chicago; 06:52 UTC Dec 19 is 00:52 Dec 19.
        assertEquals(LogView.Row.Day(LocalDate.of(2026, 12, 18)), rows[0])
        assertEquals("17:59:58", (rows[1] as LogView.Row.Entry).time)
        assertEquals(LogView.Row.Day(LocalDate.of(2026, 12, 19)), rows[2])
        val e = rows[3] as LogView.Row.Entry
        assertEquals("00:52:18", e.time)
        assertEquals('E', e.line.level)
        assertEquals("Storage Couldn't read", e.line.rest)
        val trace = rows[4] as LogView.Row.Entry
        assertTrue(trace.line.continuation)
        assertEquals("", trace.time)
        assertEquals("04:41:17", (rows[5] as LogView.Row.Entry).time)
    }

    @Test
    fun twelveHourClockFollowsTheSystemSetting() {
        val rows = LogView.rows(listOf("2026-12-19T20:05:00Z I App x"), chicago, is24Hour = false, locale = Locale.US)
        assertEquals("2:05:00 PM", (rows[1] as LogView.Row.Entry).time)
    }

    @Test
    fun dayLabelAddsTheYearOnlyWhenOld() {
        val today = LocalDate.of(2026, 12, 19)
        assertEquals("Sat, Dec 19", LogView.dayLabel(today, today, Locale.US))
        assertEquals("Fri, Dec 19, 2025", LogView.dayLabel(LocalDate.of(2025, 12, 19), today, Locale.US))
    }
}

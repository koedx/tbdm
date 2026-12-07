package app.softfog.tbdm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class LocalTimeTest {
    private val chicago = ZoneId.of("America/Chicago")

    @Test fun `shows the zone's wall clock, not UTC`() {
        // 2026-12-04T08:26:01Z is 02:26 in Chicago (UTC-6).
        val s = LocalTime.dateTimeIso("2026-12-04T08:26:01Z", chicago, Locale.US)
        assertTrue(s, s.contains("2:26"))
        assertTrue(s, s.contains("Dec 4, 2026"))
    }

    @Test fun `a date near midnight UTC falls on the local day`() {
        assertEquals("Dec 3, 2026", LocalTime.date(java.time.Instant.parse("2026-12-04T03:00:00Z").toEpochMilli(), chicago, Locale.US))
        assertEquals("Dec 4, 2026", LocalTime.date(java.time.Instant.parse("2026-12-04T03:00:00Z").toEpochMilli(), ZoneId.of("UTC"), Locale.US))
    }

    @Test fun `unreadable text is shown as it is`() {
        assertEquals("never", LocalTime.dateTimeIso("never", chicago, Locale.US))
    }

    @Test fun shortDateShowsYearOnlyWhenNotCurrent() {
        val utc = ZoneId.of("UTC")
        val now = java.time.Instant.parse("2026-12-07T06:00:00Z").toEpochMilli()
        assertEquals("Dec 3", LocalTime.shortDate(java.time.Instant.parse("2026-12-03T12:00:00Z").toEpochMilli(), now, utc, Locale.US))
        assertEquals("Dec 3, 2025", LocalTime.shortDate(java.time.Instant.parse("2025-12-03T12:00:00Z").toEpochMilli(), now, utc, Locale.US))
    }
}

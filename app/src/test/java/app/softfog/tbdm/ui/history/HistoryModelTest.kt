package app.softfog.tbdm.ui.history

import app.softfog.tbdm.data.JournalEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

class HistoryModelTest {
    private val utc = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 7)

    private fun e(id: Long, finished: String, size: Long = 100, fetched: Long = size, seconds: Long = 10) = JournalEntity(
        id = id, torrentId = 1, fileId = id, path = "t/f$id.mkv", size = size, destination = "/d",
        startedAt = finished, finishedAt = finished, seconds = seconds, bytesFetched = fetched,
        avgBytesPerSecond = fetched / seconds, peakBytesPerSecond = fetched / seconds, resumed = false,
    )

    private val entries = listOf(
        e(1, "2026-12-07T01:00:00Z"),
        e(2, "2026-12-01T23:00:00Z"),   // 7th day back: still recent
        e(3, "2026-11-30T12:00:00Z"),   // older: Nov 2026, week of Nov 30 (Monday)
        e(4, "2026-11-24T12:00:00Z"),   // older: week of Nov 23
        e(5, "2025-06-02T12:00:00Z", size = 1000),
    )

    @Test fun recentIsTheLastSevenDays() {
        val s = HistoryModel.sections(entries, today, utc)
        assertEquals(listOf(1L, 2L), s.recent.map { it.id })
        assertEquals(listOf(2026, 2025), s.older.map { it.year })
        val nov = s.older.first().months.single()
        assertEquals(YearMonth.of(2026, 11), nov.month)
        assertEquals(listOf(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 23)), nov.weeks.map { it.start })
        assertEquals(1000L, s.older.last().totals.bytes)
    }

    @Test fun periodsFilterByLocalDay() {
        assertEquals(listOf(1L, 2L), HistoryModel.inPeriod(entries, Period.LastDays(7), today, utc).map { it.id })
        assertEquals(listOf(1L, 2L, 3L, 4L), HistoryModel.inPeriod(entries, Period.LastDays(30), today, utc).map { it.id })
        assertEquals(listOf(1L, 2L), HistoryModel.inPeriod(entries, Period.ThisMonth, today, utc).map { it.id })
        assertEquals(listOf(5L), HistoryModel.inPeriod(entries, Period.Month(YearMonth.of(2025, 6)), today, utc).map { it.id })
    }

    @Test fun dailyHasEveryDayOfThePeriod() {
        val d = HistoryModel.daily(entries, Period.LastDays(7), today, utc)
        assertEquals(7, d.size)
        assertEquals(LocalDate.of(2026, 12, 1) to 100L, d.first())
        assertEquals(today to 100L, d.last())
        assertEquals(0L, d[3].second)
    }

    @Test fun totalsAverageOverTimeSpent() {
        val t = Totals.of(listOf(e(1, "2026-12-07T01:00:00Z", size = 100, fetched = 60, seconds = 3), e(2, "2026-12-07T02:00:00Z", size = 50, fetched = 50, seconds = 2)))
        assertEquals(150L, t.bytes)
        assertEquals(22L, t.avgBytesPerSecond)
    }

    @Test fun monthsWithDownloadsNewestFirst() {
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11), YearMonth.of(2025, 6)), HistoryModel.months(entries, utc))
    }
}

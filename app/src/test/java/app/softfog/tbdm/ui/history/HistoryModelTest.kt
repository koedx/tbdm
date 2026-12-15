package app.softfog.tbdm.ui.history

import app.softfog.tbdm.data.JournalEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class HistoryModelTest {
    private val utc = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 20)  // a Sunday; its week starts Monday Dec 14

    private fun e(id: Long, finished: String, size: Long = 100, fetched: Long = size, seconds: Long = 10) = JournalEntity(
        id = id, torrentId = 1, fileId = id, path = "t/f$id.mkv", size = size, destination = "/d",
        startedAt = finished, finishedAt = finished, seconds = seconds, bytesFetched = fetched,
        avgBytesPerSecond = fetched / seconds, peakBytesPerSecond = fetched / seconds, resumed = false,
    )

    private val entries = listOf(
        e(1, "2026-12-20T21:05:00Z"),
        e(2, "2026-12-20T21:40:00Z", size = 50),
        e(3, "2026-12-17T18:00:00Z", size = 300),
        e(4, "2026-12-13T23:59:59Z"),            // Sunday of the previous week
        e(5, "2026-11-20T12:00:00Z", size = 1000),
        e(6, "2025-06-02T12:00:00Z"),
    )

    @Test fun windowsStartOnTheirFirstDay() {
        assertEquals(LocalDate.of(2026, 12, 14), Window.of(Scale.Week, today).start)
        assertEquals(LocalDate.of(2026, 12, 1), Window.of(Scale.Month, today).start)
        assertEquals(LocalDate.of(2026, 1, 1), Window.of(Scale.Year, today).start)
        assertEquals(today, Window.of(Scale.Day, today).start)
        assertEquals(LocalDate.of(2026, 12, 7), Window.of(Scale.Week, today).step(-1).start)
    }

    @Test fun eachScaleHasItsBars() {
        assertEquals(24, Window.of(Scale.Day, today).slices().size)
        assertEquals(7, Window.of(Scale.Week, today).slices().size)
        assertEquals(31, Window.of(Scale.Month, today).slices().size)
        assertEquals(29, Window.of(Scale.Month, LocalDate.of(2028, 2, 10)).slices().size)
        assertEquals(12, Window.of(Scale.Year, today).slices().size)
    }

    @Test fun barsCountWhereADownloadFinished() {
        val week = HistoryModel.bars(entries, Window.of(Scale.Week, today), utc)
        assertEquals(listOf(0L, 0L, 0L, 300L, 0L, 0L, 150L), week.map { it.bytes })
        assertEquals(2, week[6].files)
        val day = HistoryModel.bars(entries, Window.of(Scale.Day, today), utc)
        assertEquals(150L, day[21].bytes)
        assertEquals(150L, day.sumOf { it.bytes })
        val year = HistoryModel.bars(entries, Window.of(Scale.Year, today), utc)
        assertEquals(1000L, year[10].bytes)
        assertEquals(550L, year[11].bytes)
    }

    @Test fun barsFollowTheLocalTimeZone() {
        // 23:59:59Z on Sunday Dec 13 is Monday Dec 14 in Berlin: it moves into this week.
        val berlin = ZoneId.of("Europe/Berlin")
        val week = HistoryModel.bars(entries, Window.of(Scale.Week, today), berlin)
        assertEquals(100L, week[0].bytes)
    }

    @Test fun aSliceListsOnlyItsDownloadsNewestFirst() {
        val w = Window.of(Scale.Week, today)
        val sunday = w.slices()[6]
        assertEquals(listOf(2L, 1L), HistoryModel.between(entries, sunday.from, sunday.to, utc).map { it.id })
        assertEquals(listOf(2L, 1L, 3L), HistoryModel.inWindow(entries, w, utc).map { it.id })
    }

    @Test fun logGroupsMatchWhatIsShown() {
        assertEquals(Grain.Day, HistoryModel.grain(Scale.Week, selected = false))
        assertEquals(Grain.Hour, HistoryModel.grain(Scale.Week, selected = true))
        assertEquals(Grain.Month, HistoryModel.grain(Scale.Year, selected = false))
        assertEquals(Grain.Day, HistoryModel.grain(Scale.Year, selected = true))
        val year = HistoryModel.inWindow(entries, Window.of(Scale.Year, today), utc)
        val groups = HistoryModel.groups(year, Grain.Month, utc)
        assertEquals(listOf(LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 11, 1, 0, 0)), groups.map { it.start })
        assertEquals(4, groups[0].totals.files)
        assertEquals(listOf(2L, 1L, 3L, 4L), groups[0].entries.map { it.id })
    }

    @Test fun stepsStopAtTodayAndTheOldestDownload() {
        val first = HistoryModel.firstDay(entries, utc)
        assertEquals(LocalDate.of(2025, 6, 2), first)
        val week = Window.of(Scale.Week, today)
        assertFalse(HistoryModel.canStep(week, 1, first, today))
        assertTrue(HistoryModel.canStep(week.step(-1), 1, first, today))
        assertTrue(HistoryModel.canStep(week, -1, first, today))
        val y2025 = Window.of(Scale.Year, LocalDate.of(2025, 3, 1))
        assertFalse(HistoryModel.canStep(y2025, -1, first, today))
        assertFalse(HistoryModel.canStep(week, -1, null, today))
    }

    @Test fun totalsAverageOnlyTimeSpentDownloading() {
        val t = Totals.of(listOf(e(1, "2026-12-14T00:00:00Z", size = 1000, seconds = 10), e(2, "2026-12-14T00:00:00Z", size = 500, fetched = 200, seconds = 10)))
        assertEquals(1500L, t.bytes)
        assertEquals(60L, t.avgBytesPerSecond)
    }

    @Test fun finerScales() {
        assertEquals(Scale.Month, Scale.Year.finer)
        assertEquals(Scale.Day, Scale.Week.finer)
        assertEquals(Scale.Day, Scale.Month.finer)
        assertEquals(null, Scale.Day.finer)
    }
}

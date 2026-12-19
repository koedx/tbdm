package app.softfog.tbdm.ui.history

import app.softfog.tbdm.data.JournalEntity
import app.softfog.tbdm.data.SessionEntity
import app.softfog.tbdm.data.SessionOutcome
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

    private val journal = listOf(
        e(1, "2026-12-20T21:05:00Z"),
        e(2, "2026-12-20T21:40:00Z", size = 50),
        e(3, "2026-12-17T18:00:00Z", size = 300),
        e(4, "2026-12-13T23:59:59Z"),            // Sunday of the previous week
        e(5, "2026-11-20T12:00:00Z", size = 1000),
        e(6, "2025-06-02T12:00:00Z"),
    )
    private val entries = HistoryModel.roots(journal, emptyList())
    private val pieces = HistoryModel.usage(entries)
    private fun ids(l: List<Root>) = l.map { it.entry!!.id }

    private fun s(id: Long, file: Long, from: String, to: String, start: Long, end: Long, outcome: String = SessionOutcome.PAUSED, seconds: Long = 60) = SessionEntity(
        id = id, torrentId = 1, fileId = file, path = "t/f$file.mkv", size = 400, startedAt = from, endedAt = to,
        startBytes = start, endBytes = end, seconds = seconds, peakBytesPerSecond = 10, outcome = outcome,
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
        val week = HistoryModel.bars(entries, pieces, Window.of(Scale.Week, today), utc)
        assertEquals(listOf(0L, 0L, 0L, 300L, 0L, 0L, 150L), week.map { it.bytes })
        assertEquals(2, week[6].files)
        val day = HistoryModel.bars(entries, pieces, Window.of(Scale.Day, today), utc)
        assertEquals(150L, day[21].bytes)
        assertEquals(150L, day.sumOf { it.bytes })
        val year = HistoryModel.bars(entries, pieces, Window.of(Scale.Year, today), utc)
        assertEquals(1000L, year[10].bytes)
        assertEquals(550L, year[11].bytes)
    }

    @Test fun barsFollowTheLocalTimeZone() {
        // 23:59:59Z on Sunday Dec 13 is Monday Dec 14 in Berlin: it moves into this week.
        val berlin = ZoneId.of("Europe/Berlin")
        val week = HistoryModel.bars(entries, pieces, Window.of(Scale.Week, today), berlin)
        assertEquals(100L, week[0].bytes)
    }

    @Test fun aSliceListsOnlyItsDownloadsNewestFirst() {
        val w = Window.of(Scale.Week, today)
        val sunday = w.slices()[6]
        assertEquals(listOf(2L, 1L), ids(HistoryModel.between(entries, sunday.from, sunday.to, utc)))
        assertEquals(listOf(2L, 1L, 3L), ids(HistoryModel.inWindow(entries, w, utc)))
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
        assertEquals(listOf(2L, 1L, 3L, 4L), ids(groups[0].entries))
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
        val t = Totals.of(HistoryModel.roots(listOf(e(1, "2026-12-14T00:00:00Z", size = 1000, seconds = 10), e(2, "2026-12-14T00:00:00Z", size = 500, fetched = 200, seconds = 10)), emptyList()))
        assertEquals(1500L, t.bytes)
        assertEquals(60L, t.avgBytesPerSecond)
    }

    @Test fun finerScales() {
        assertEquals(Scale.Month, Scale.Year.finer)
        assertEquals(Scale.Day, Scale.Week.finer)
        assertEquals(Scale.Day, Scale.Month.finer)
        assertEquals(null, Scale.Day.finer)
    }

    // ---- sessions (D-141) ----

    /** The user's case: 400 bytes over 3 sessions on 2 days, then finished. */
    private val three = listOf(
        s(10, 7, "2026-12-18T20:00:00Z", "2026-12-18T22:00:00Z", 0, 200),
        s(11, 7, "2026-12-19T09:00:00Z", "2026-12-19T09:30:00Z", 200, 300, SessionOutcome.OFFLINE),
        s(12, 7, "2026-12-19T09:31:00Z", "2026-12-19T10:00:00Z", 300, 400, SessionOutcome.FINISHED),
    )
    private val finished = e(7, "2026-12-19T10:00:00Z", size = 400, fetched = 100).copy(fileId = 7, startedAt = "2026-12-19T09:31:00Z")

    @Test fun sessionsHangUnderTheEntryTheirFileFinishedWith() {
        val roots = HistoryModel.roots(listOf(finished), three)
        assertEquals(1, roots.size)
        assertEquals(3, roots[0].sessions.size)
        assertEquals(400L, roots[0].fetched)
        assertEquals("2026-12-18T20:00:00Z", roots[0].startedAt)
        assertEquals(1, Totals.of(roots).files)
    }

    @Test fun barsHoldBytesWhenTheyWereFetched() {
        val roots = HistoryModel.roots(listOf(finished), three)
        val p = HistoryModel.usage(roots)
        val day18 = HistoryModel.bars(roots, p, Window.of(Scale.Day, LocalDate.of(2026, 12, 18)), utc)
        assertEquals(100L, day18[20].bytes)
        assertEquals(100L, day18[21].bytes)
        assertEquals(0, day18.sumOf { it.files })
        val week = HistoryModel.bars(roots, p, Window.of(Scale.Week, LocalDate.of(2026, 12, 18)), utc)
        assertEquals(listOf(0L, 0L, 0L, 0L, 200L, 200L, 0L), week.map { it.bytes })
        assertEquals(1, week[5].files)
    }

    @Test fun whatNoSessionRecordedCountsAtTheFinish() {
        // Started before sessions were recorded: only the last 100 of 400 bytes have a session.
        val roots = HistoryModel.roots(listOf(finished), listOf(three[2]))
        val day = HistoryModel.bars(roots, HistoryModel.usage(roots), Window.of(Scale.Day, LocalDate.of(2026, 12, 19)), utc)
        assertEquals(100L, day[9].bytes)
        assertEquals(300L, day[10].bytes)
        assertEquals(400L, day.sumOf { it.bytes })
    }

    @Test fun anUnfinishedFileIsItsOwnRoot() {
        val roots = HistoryModel.roots(emptyList(), three.take(2))
        assertEquals(1, roots.size)
        assertEquals(null, roots[0].entry)
        assertEquals(300L, roots[0].onDisk)
        assertEquals("2026-12-19T09:30:00Z", roots[0].at)
        assertEquals(0, Totals.of(roots).files)
        // A later download of a file that finished before is a new root.
        val again = s(20, 7, "2026-12-20T08:00:00Z", "2026-12-20T08:10:00Z", 0, 50)
        assertEquals(2, HistoryModel.roots(listOf(finished), three + again).size)
    }

    @Test fun closeSessionsMergeUnlessPaused() {
        // 09:30 offline, 09:31 back: one line. 22:00 paused, next day: separate.
        val runs = HistoryModel.runs(three)
        assertEquals(2, runs.shown.size)
        assertEquals(200L, runs.shown[1].fetched)
        assertEquals(2, runs.shown[1].sessions)
        assertEquals(SessionOutcome.FINISHED, runs.shown[1].outcome)
        val paused = listOf(
            s(1, 1, "2026-12-19T09:00:00Z", "2026-12-19T09:10:00Z", 0, 5L shl 20),
            s(2, 1, "2026-12-19T09:10:30Z", "2026-12-19T09:20:00Z", 5L shl 20, 10L shl 20, SessionOutcome.FINISHED),
        )
        assertEquals(2, HistoryModel.runs(paused).shown.size)
    }

    @Test fun shortTriesFold() {
        val l = listOf(
            s(1, 1, "2026-12-19T09:00:00Z", "2026-12-19T09:00:05Z", 0, 1000, SessionOutcome.PAUSED),
            s(2, 1, "2026-12-19T10:00:00Z", "2026-12-19T10:30:00Z", 1000, 50L shl 20, SessionOutcome.PAUSED),
            s(3, 1, "2026-12-19T11:00:00Z", "2026-12-19T11:00:05Z", 50L shl 20, (50L shl 20) + 2000, SessionOutcome.FINISHED),
        )
        val runs = HistoryModel.runs(l)
        assertEquals(1, runs.shown.size)
        assertEquals(2, runs.folded)
        assertEquals(3000L, runs.foldedBytes)
        // Only tiny ones: nothing folds.
        assertEquals(2, HistoryModel.runs(listOf(l[0], l[2])).shown.size)
    }
}

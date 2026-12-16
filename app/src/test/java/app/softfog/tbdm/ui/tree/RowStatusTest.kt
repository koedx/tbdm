package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.data.SavedMark
import app.softfog.tbdm.data.SavedState
import app.softfog.tbdm.data.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RowStatusTest {
    private val files = (0L until 10L).map { Node.File(1, it, "E$it.mkv", "Show/E$it.mkv", 100) }
    private val torrent = Node.Torrent(1, "Show", null, files)
    private val rec = SavedFileEntity("vol:x", "r", "k", "p", 1, 0, 100, "2026-12-13T00:00:00Z", "download")

    @Test fun `torrent counts say of N, storage glyph is solid unless every copy is away`() {
        val row = TreeRow(torrent, 0, false, total = 10, queuedFiles = 3, queuedSize = 300, queuedDone = 150,
            savedFiles = 5, savedBytes = 500, awayFiles = 2, watchedFiles = 4, savedKinds = StorageKind.Card.bit)
        val p = RowStatus.parts(row)
        assertEquals(listOf("queued: 3 of 10 · 300 B left · 50%", "saved: 5 of 10 · 500 B (2 not attached)", "watched: 4 of 10"), p.map { it.text })
        assertEquals(RowStatus.Lead.Storage(StorageKind.Card.bit, away = false), p[1].lead)
        assertEquals(RowStatus.Lead.Watched(false), p[2].lead)
        assertEquals(RowStatus.Action.AddPartial, RowStatus.action(row))
    }

    @Test fun `everything saved, all away`() {
        val row = TreeRow(torrent, 0, false, total = 10, savedFiles = 10, savedBytes = 1000, awayFiles = 10, savedKinds = StorageKind.Card.bit)
        val p = RowStatus.parts(row).single()
        assertEquals("saved: all 10 · 1000 B", p.text)
        assertEquals(RowStatus.Lead.Storage(StorageKind.Card.bit, away = true), p.lead)
        assertEquals(RowStatus.Action.Add, RowStatus.action(row))
    }

    @Test fun `queued and saved cover the torrent, so the action removes`() {
        val row = TreeRow(torrent, 0, false, total = 10, queuedFiles = 5, savedFiles = 5)
        assertEquals(RowStatus.Action.Remove, RowStatus.action(row))
        assertEquals(RowStatus.Action.Add, RowStatus.action(TreeRow(torrent, 0, false, total = 10)))
    }

    @Test fun `a file shows where it is saved, or that it is missing with relink`() {
        val f = files[0]
        val saved = TreeRow(f, 1, false, total = 1, savedFiles = 1, savedKinds = StorageKind.Internal.bit, watchedFiles = 1,
            saved = SavedMark(SavedState.Here, "Internal", rec, StorageKind.Internal))
        assertEquals(listOf("saved · Internal", "watched"), RowStatus.parts(saved).map { it.text })
        val missing = TreeRow(f, 1, false, total = 1, missingFiles = 1, saved = SavedMark(SavedState.Missing, "32 GB SD card", rec, StorageKind.Card))
        val m = RowStatus.parts(missing).single()
        assertEquals("not found · 32 GB SD card", m.text)
        // Not found is a status, not an error (D-131).
        assertTrue(m.relink && m.notFound && !m.problem)
        val queued = TreeRow(f, 1, false, total = 1, queuedFiles = 1, job = JobProgress(50, 100, JobState.Paused))
        assertEquals(listOf("paused · 50%"), RowStatus.parts(queued).map { it.text })
    }

    @Test fun `the add dialog's summary names only what applies`() {
        val ask = LibraryViewModel.QueueAsk("Show", files.take(2), files.subList(2, 4), alreadyQueued = 1, savedHere = 5, total = 10)
        assertEquals("10 files: 5 saved on attached storage, 2 saved elsewhere or not found, 1 queued, 2 new.", ask.summary)
        assertEquals(200L, ask.freshSize)
        assertEquals("3 files: 3 new.", LibraryViewModel.QueueAsk("A", files.take(3), emptyList(), 0, 0, 3).summary)
    }

    @Test fun `changes waiting for a session's host show last`() {
        val row = TreeRow(torrent, 0, false, total = 10, queuedFiles = 2, queuedSize = 200, stagedFiles = 2)
        val p = RowStatus.parts(row)
        assertEquals("waiting to send: 2", p.last().text)
        assertEquals(RowStatus.Lead.Staged, p.last().lead)
    }
}

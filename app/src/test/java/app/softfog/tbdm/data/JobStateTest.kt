package app.softfog.tbdm.data

import app.softfog.tbdm.download.QueueBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobStateTest {
    private val size = 1000L
    private fun disk(exists: Boolean, length: Long = 0, sidecar: Boolean = false) = DiskFacts(exists, length, sidecar)

    @Test fun `complete file without sidecar becomes Completed`() {
        assertEquals(JobUpdate(JobState.Completed, null, size), reconcile(JobState.Queued, null, 0, size, disk(true, size), "p"))
        assertNull(reconcile(JobState.Completed, null, size, size, disk(true, size), "p"))
    }

    @Test fun `a crash during download leaves a paused job`() {
        assertEquals(JobUpdate(JobState.Paused, null, 400), reconcile(JobState.Downloading, null, 100, size, disk(true, 400, sidecar = true), "p"))
    }

    @Test fun `interrupted partial queued again counts as paused with its bytes`() {
        assertEquals(JobUpdate(JobState.Paused, null, 400), reconcile(JobState.Queued, null, 0, size, disk(true, 400, sidecar = true), "p"))
    }

    @Test fun `needs attention keeps its reason while the partial grows`() {
        assertEquals(JobUpdate(JobState.NeedsAttention, "why", 500), reconcile(JobState.NeedsAttention, "why", 400, size, disk(true, 500, sidecar = true), "p"))
    }

    @Test fun `missing finished file stays completed, is never downloaded again on its own, and says so`() {
        val u = reconcile(JobState.Completed, null, size, size, disk(false), "/x/p")!!
        assertEquals(JobState.Completed, u.state)
        assertTrue(u.reason!!.contains("Not at /x/p"))
        assertEquals(size, u.bytes)
        assertTrue(!u.state.pending)
        // A job 0.5.8 had set to download again goes back to Completed.
        val old = reconcile(JobState.NeedsAttention, "The finished file is missing from /x/p; it downloads again on the next start unless you remove it", 0, size, disk(false), "/x/p")!!
        assertEquals(JobUpdate(JobState.Completed, missingReason("/x/p"), size), old)
        // Found again (relinked back or restored): the reason goes.
        assertEquals(JobUpdate(JobState.Completed, null, size), reconcile(JobState.Completed, u.reason, size, size, disk(true, size), "/x/p"))
    }

    @Test fun `foreign file of another size is flagged`() {
        val u = reconcile(JobState.Queued, null, 0, size, disk(true, 5), "/x/p")!!
        assertEquals(JobState.NeedsAttention, u.state)
        assertTrue(u.reason!!.contains("different file"))
    }

    @Test fun `queued job with nothing on disk is unchanged`() {
        assertNull(reconcile(JobState.Queued, null, 0, size, disk(false), "p"))
    }

    @Test fun `pending excludes completed and skipped`() {
        assertEquals(listOf(JobState.Queued, JobState.Downloading, JobState.Paused, JobState.Retrying, JobState.NeedsAttention), JobState.entries.filter { it.pending })
        assertEquals(JobState.Queued, JobState.of("nonsense"))
        assertEquals(JobState.NeedsAttention, JobState.of("NeedsAttention"))
    }

    @Test fun `queue backup round-trips and ignores unknown fields`() {
        val b = QueueBackup(accountId = 7, writtenAt = "2026-12-03T12:00:00Z", jobs = listOf(QueueBackup.Job(1, 2, "T/a.mkv", 10, "Paused", null)))
        assertEquals(b, QueueBackup.decode(b.encode()))
        val extra = b.encode().replaceFirst("{", "{\"future\": 1,")
        assertEquals(b, QueueBackup.decode(extra))
        assertNull(QueueBackup.decode("not json"))
        assertEquals("queue-7.json", QueueBackup.fileName(7))
        assertEquals(".tbdm-queue-7.json", QueueBackup.oldFileName(7))
    }

    @Test fun `skipped for now lasts one run`() {
        assertEquals(JobUpdate(JobState.Paused, null, 400), reconcile(JobState.Retrying, "lost", 100, size, disk(true, 400, sidecar = true), "p"))
        assertEquals(JobUpdate(JobState.Queued, null, 0), reconcile(JobState.Retrying, "lost", 0, size, disk(false, 0, sidecar = false), "p"))
    }
}

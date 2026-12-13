package app.softfog.tbdm.remote

import app.softfog.tbdm.data.QueueItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SyncTest {
    @Suppress("UNCHECKED_CAST")
    private val queue = Sync.spec("queue") as Sync.Spec<QueueItemEntity>

    private fun job(file: Long, bytes: Long = 0) = QueueItemEntity(1, file, file.toInt(), "Show/e$file.mkv", 1000, bytesOnDisk = bytes)

    @Test fun versionFollowsContentNotOrder() {
        val a = Sync.Snapshot.of(queue, listOf(job(1), job(2)))
        val b = Sync.Snapshot.of(queue, listOf(job(2), job(1)))
        assertEquals(a.version, b.version)
        assertNotEquals(a.version, Sync.Snapshot.of(queue, listOf(job(1), job(2, bytes = 5))).version)
    }

    @Test fun deltaHasOnlyChangedAndRemovedRows() {
        val old = Sync.Snapshot.of(queue, listOf(job(1), job(2), job(3)))
        val new = Sync.Snapshot.of(queue, listOf(job(1), job(2, bytes = 500), job(4)))
        val (rows, gone) = new.since(old)
        assertEquals(setOf(2L, 4L), rows.map { queue.decode(it).fileId }.toSet())
        assertEquals(listOf(3L), gone.map { queue.decode(it).fileId })
        assertEquals(job(2, bytes = 500), queue.decode(rows.first { queue.decode(it).fileId == 2L }))
    }

    @Test fun largeBodiesTravelDeflatedAndComeBackTheSame() {
        val many = (1L..400L).map { job(it) }
        val snap = Sync.Snapshot.of(queue, many)
        val f = Sync.frame("queue", snap.version, true, snap.rows.values.toList(), emptyList())
        assertNotNull(f.z)
        assertNull(f.rows)
        // Through the wire format and back.
        val back = Wire.decode(Wire.encode(f)) as Rows
        assertEquals(many.toSet(), Sync.body(back).rows.map(queue::decode).toSet())
        val small = Sync.frame("queue", "v", false, listOf(queue.encode(job(1))), emptyList())
        assertNull(small.z)
        assertEquals(job(1), queue.decode(Sync.body(small).rows.single()))
    }

    @Test fun everyStreamHasAKnownGroup() {
        Sync.streams.forEach { assert(it.group in Sync.Group.ALL) { it.id } }
        assertEquals(Sync.streams.size, Sync.streams.map { it.id }.toSet().size)
    }

    @Test fun subAndRowsRoundTrip() {
        val sub = Sub(listOf(Sync.Group.CORE, Sync.Group.HISTORY), mapOf("queue" to "abc"))
        assertEquals(sub, Wire.decode(Wire.encode(sub)))
    }

    @Test fun actionsAndControlRoundTrip() {
        val acts = listOf(
            Req(7, Op.ACT, act = Act.SetDestination(1, "Show/S01", "S01", "/storage/emulated/0/Download/torbox", null, move = true)),
            Req(8, Op.ACT, act = Act.RetryNow),
            Req(9, Op.ACT, act = Act.Relocate("/x", null, listOf(JobKey(1, 2)), true, false, keepFiles = false)),
        )
        acts.forEach { assertEquals(it, Wire.decode(Wire.encode(it))) }
        val ctl = ControlFrame(ControlState(move = app.softfog.tbdm.ui.tree.MoveState(1, 2, "a.mkv", 10, 20), checking = true))
        assertEquals(ctl, Wire.decode(Wire.encode(ctl)))
    }
}

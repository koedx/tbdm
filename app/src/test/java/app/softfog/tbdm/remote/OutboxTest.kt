package app.softfog.tbdm.remote

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxTest {
    private val add = Req(5, Op.ADD, torrent = 7, files = listOf(1, 2))
    private val watched = Req(6, Op.ACT, act = Act.Watched(listOf(FileRef(7, 3, "c.mkv", "T/c.mkv", 10)), on = true))

    @Test fun `intents are staged, things that need the host are not`() {
        assertTrue(Staging.stageable(add))
        assertTrue(Staging.stageable(Req(1, Op.MOVE, keys = listOf(JobKey(7, 1)), position = 1)))
        assertTrue(Staging.stageable(watched))
        assertFalse(Staging.stageable(Req(1, Op.START)))
        assertFalse(Staging.stageable(Req(1, Op.ACT, act = Act.RemoveTorrents(listOf(7), archive = true))))
        assertFalse(Staging.stageable(Req(1, Op.DIRS)))
    }

    @Test fun `file keys and descriptions`() {
        assertEquals(setOf("f7:1", "f7:2"), Staging.fileKeys(add))
        assertEquals(setOf("f7:3"), Staging.fileKeys(watched))
        assertEquals("Add 2 files to the queue", Staging.describe(add))
        assertEquals("Mark 1 file watched", Staging.describe(watched))
    }

    @Test fun `the outbox keeps order across a restart, pops and drops`() {
        val dir = Files.createTempDirectory("outbox").toFile()
        val f = File(dir, "outbox-x.json")
        val box = Outbox(f)
        box.add(add, "2026-12-13T16:00:00Z")
        box.add(watched, "2026-12-13T16:01:00Z")
        val again = Outbox(f)
        assertEquals(listOf(Op.ADD, Op.ACT), again.items.value.map { it.req.op })
        assertEquals(0, again.items.value.first().req.id)
        assertEquals(watched.act, again.items.value[1].req.act)
        again.drop(0)
        assertEquals(Op.ACT, again.pop()?.req?.op)
        assertTrue(again.items.value.isEmpty())
        assertFalse(f.exists())
        dir.deleteRecursively()
    }

    @Test fun `every op is decided, staged or live`() {
        val ops = Op::class.java.declaredFields.filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.isAccessible = true; it.get(null) as String }.filter { it != Op.ACT }
        val undecided = ops.filter { it !in Staging.STAGED_OPS && it !in Staging.LIVE_OPS }
        assertTrue("Ops with no staging decision (Outbox.kt): $undecided", undecided.isEmpty())
        assertTrue((Staging.STAGED_OPS intersect Staging.LIVE_OPS).isEmpty())
    }

    @Test fun `remove and restore keep time order`() {
        val dir = Files.createTempDirectory("outbox").toFile()
        val box = Outbox(File(dir, "outbox-y.json"))
        box.add(add, "2026-12-13T16:00:00Z")
        box.add(watched, "2026-12-13T16:01:00Z")
        val first = box.items.value.first()
        box.remove(first)
        assertEquals(listOf(Op.ACT), box.items.value.map { it.req.op })
        box.restore(listOf(first))
        assertEquals(listOf(Op.ADD, Op.ACT), box.items.value.map { it.req.op })
    }

    @Test fun `drift notes say what the host moved past`() {
        val none = HostNow(emptyMap(), emptySet(), emptyMap())
        assertEquals(null, Drift.check(add, none, "Tablet"))
        val one = HostNow(mapOf("f7:1" to app.softfog.tbdm.data.JobState.Queued), emptySet(), emptyMap())
        assertEquals(DriftNote("1 already in Tablet's queue", stale = false), Drift.check(add, one, "Tablet"))
        val both = HostNow(mapOf("f7:1" to app.softfog.tbdm.data.JobState.Queued, "f7:2" to app.softfog.tbdm.data.JobState.Completed), emptySet(), emptyMap())
        assertEquals(true, Drift.check(add, both, "Tablet")?.stale)
        val remove = Req(1, Op.REMOVE, torrent = 7, files = listOf(1, 2))
        assertEquals(DriftNote("No longer in Tablet's queue", stale = true), Drift.check(remove, none, "Tablet"))
        assertEquals(DriftNote("Tablet already finished 1", stale = false), Drift.check(remove, both, "Tablet"))
        assertEquals(DriftNote("Already watched on Tablet", stale = true), Drift.check(watched, HostNow(emptyMap(), setOf("f7:3"), emptyMap()), "Tablet"))
        val setting = Req(1, Op.SETTING, setting = "autoSort", text = "on")
        assertEquals(DriftNote("Already so on Tablet", stale = true), Drift.check(setting, HostNow(emptyMap(), emptySet(), mapOf("autoSort" to "on")), "Tablet"))
        assertEquals(DriftNote("Now off on Tablet", stale = false), Drift.check(setting, HostNow(emptyMap(), emptySet(), mapOf("autoSort" to "off")), "Tablet"))
    }
}

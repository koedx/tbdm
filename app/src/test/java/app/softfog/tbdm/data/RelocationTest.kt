package app.softfog.tbdm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RelocationTest {
    private val oldDef = "/storage/emulated/0/Download/torbox"
    private val newDef = "/storage/1A2B-3C4D/Download/torbox"

    private fun job(id: Long, state: JobState, onDisk: Long, now: Resolved, size: Long = 100) = Relocation.Job(
        QueueItemEntity(1, id, id.toInt(), "T/f$id.mkv", size, state.name, bytesOnDisk = onDisk),
        "T/f$id.mkv",
        now,
    )

    private val queuedDefault = job(1, JobState.Queued, 0, Resolved(oldDef, null))
    private val partialDefault = job(2, JobState.Paused, 40, Resolved(oldDef, null))
    private val doneDefault = job(3, JobState.Completed, 100, Resolved(oldDef, null))
    private val partialOwn = job(4, JobState.Queued, 10, Resolved("/sd/elsewhere", ""))

    @Test fun `default change moving active jobs brings ruled ones along and pins completed ones`() {
        val all = listOf(queuedDefault, partialDefault, doneDefault, partialOwn)
        val p = Relocation.plan(all, FOLLOW_DEFAULT, newDef, chosen = { !it.completed }, defaultChanges = true)
        assertEquals(3, p.moving)
        // The ruled job gets a follow-default file rule; the finished one is pinned at the old default.
        assertEquals(
            setOf(Relocation.Rule(1, "T/f4.mkv", FOLLOW_DEFAULT), Relocation.Rule(1, "T/f3.mkv", oldDef)),
            p.rules.toSet(),
        )
        assertEquals(listOf(2L, 4L), p.moves.map { it.job.item.fileId })
        // Queued: 100 to download; partial: 40 moved + 60 left; ruled partial: 10 moved + 90 left.
        assertEquals(mapOf("/storage/1A2B-3C4D" to 300L), p.need)
    }

    @Test fun `unticked jobs that follow the default stay where they are`() {
        val p = Relocation.plan(listOf(queuedDefault, partialOwn), FOLLOW_DEFAULT, newDef, chosen = { false }, defaultChanges = true)
        assertEquals(listOf(Relocation.Rule(1, "T/f1.mkv", oldDef)), p.rules)
        assertTrue(p.moves.isEmpty())
        assertEquals(0, p.moving)
    }

    @Test fun `move to a folder sets file rules and moves what is on disk`() {
        val p = Relocation.plan(listOf(queuedDefault, doneDefault), "/sd/x", oldDef, chosen = { true }, defaultChanges = false)
        assertEquals(listOf(Relocation.Rule(1, "T/f1.mkv", "/sd/x"), Relocation.Rule(1, "T/f3.mkv", "/sd/x")), p.rules)
        assertEquals(listOf("/sd/x/T/f3.mkv"), p.moves.map { it.to.path })
    }

    @Test fun `back to default only overrides jobs a rule sends elsewhere, keeping the sorting folder`() {
        val sorted = job(5, JobState.Completed, 100, Resolved("/sd/elsewhere", "", Category.Movies))
        val p = Relocation.plan(listOf(queuedDefault, sorted), FOLLOW_DEFAULT, oldDef, chosen = { true }, defaultChanges = false)
        assertEquals(listOf(Relocation.Rule(1, "T/f5.mkv", FOLLOW_DEFAULT)), p.rules)
        assertEquals(listOf("$oldDef/Movies/T/f5.mkv"), p.moves.map { it.to.path })
    }

    @Test fun `don't move files moves no data and keeps own folders`() {
        val all = listOf(queuedDefault, partialDefault, doneDefault, partialOwn)
        val ask = app.softfog.tbdm.ui.tree.RelocateAsk(FOLLOW_DEFAULT, newDef, all, moveActive = true, moveCompleted = true, keepFiles = true)
        val p = Relocation.plan(all, FOLLOW_DEFAULT, newDef, ask::chosen, defaultChanges = true)
        assertTrue(p.moves.isEmpty())
        assertEquals(1, p.moving)
        // Started and finished files that followed the default are pinned where they are; the ruled job keeps its rule.
        assertEquals(setOf(Relocation.Rule(1, "T/f2.mkv", oldDef), Relocation.Rule(1, "T/f3.mkv", oldDef)), p.rules.toSet())
    }

    @Test fun `a follow-default rule resolves to the current default`() {
        val idx = RuleIndex(listOf(Relocation.Rule(1, "", "/sd/all").asLike(), Relocation.Rule(1, "T/a.mkv", FOLLOW_DEFAULT).asLike()))
        assertEquals(Resolved(oldDef, "T/a.mkv", followsDefault = true), idx.resolve(1, "T/a.mkv", oldDef))
        assertEquals(Resolved("/sd/all", ""), idx.resolve(1, "T/b.mkv", oldDef))
    }

    private fun Relocation.Rule.asLike() = object : RuleLike {
        override val torrentId = this@asLike.torrentId
        override val relPath = this@asLike.relPath
        override val destination = this@asLike.destination
    }

    @Test fun `only a new target or files to move need the write test`() {
        val none = Relocation.Plan(emptyList(), emptyList(), emptyMap(), emptyMap(), 2)
        val move = Relocation.Plan(emptyList(), listOf(Relocation.Move(Relocation.Job(QueueItemEntity(1, 1, 0, "a", 1), "a", Resolved("/x", null)), java.io.File("/x/a"), java.io.File("/y/a"))), emptyMap(), emptyMap(), 1)
        assertEquals(false, Relocation.needsWriteTest(FOLLOW_DEFAULT, false, none))
        assertEquals(true, Relocation.needsWriteTest(FOLLOW_DEFAULT, true, none))
        assertEquals(true, Relocation.needsWriteTest(FOLLOW_DEFAULT, false, move))
        assertEquals(true, Relocation.needsWriteTest("/storage/BBBB-2222/TV", false, none))
    }

    @Test fun `a late check stops only a change that touches files or the default`() {
        val none = Relocation.Plan(emptyList(), emptyList(), emptyMap(), emptyMap(), 2)
        val move = none.copy(moves = listOf(Relocation.Move(Relocation.Job(QueueItemEntity(1, 1, 0, "a", 1), "a", Resolved("/x", null)), java.io.File("/x/a"), java.io.File("/y/a"))))
        assertEquals(false, Relocation.lateCheckStops(false, none))
        assertEquals(true, Relocation.lateCheckStops(true, none))
        assertEquals(true, Relocation.lateCheckStops(false, move))
    }

    @Test fun `a storage check that hangs ends with its message`() {
        val stuck = java.util.concurrent.CountDownLatch(1)
        kotlinx.coroutines.runBlocking {
            assertEquals("late", app.softfog.tbdm.ui.tree.checkWithin(100, "late") { stuck.await(); null })
            assertEquals(null, app.softfog.tbdm.ui.tree.checkWithin(5_000, "late") { null })
            assertEquals("no", app.softfog.tbdm.ui.tree.checkWithin(5_000, "late") { error("no") })
        }
        stuck.countDown()
    }
}

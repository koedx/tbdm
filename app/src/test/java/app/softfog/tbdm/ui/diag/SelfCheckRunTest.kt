package app.softfog.tbdm.ui.diag

import app.softfog.tbdm.diag.CheckResult
import app.softfog.tbdm.diag.CheckStatus
import app.softfog.tbdm.diag.SelfCheckCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfCheckRunTest {
    private fun ok(id: String) = SelfCheckCatalog.def(id).let { CheckResult(id, it.section, it.title, CheckStatus.Pass, "fine") }

    @Test fun `results fill in one by one and the report waits for all`() {
        val run = SelfCheckRun()
        val ids = SelfCheckCatalog.ids
        run.start()
        ids.forEachIndexed { i, id ->
            run.checking(id)
            assertEquals("Checking ${i + 1} of ${ids.size}: ${SelfCheckCatalog.def(id).title}", run.summary)
            run.found(ok(id))
            assertFalse(run.complete)
        }
        run.stop()
        assertTrue(run.complete)
        assertEquals("${ids.size} OK", run.summary)
        assertEquals(ids, run.report.map { it.id })
    }

    @Test fun `a run that stops early says so, and a new run keeps old results until replaced`() {
        val run = SelfCheckRun()
        run.start(); run.checking("version"); run.found(ok("version")); run.stop()
        assertFalse(run.complete)
        assertEquals("Stopped after 1 of ${SelfCheckCatalog.all.size} · 1 OK", run.summary)
        run.start()
        assertEquals(setOf("version"), run.results.keys)
        assertEquals(0f, run.fraction)
    }
}

package app.softfog.tbdm.dev

import app.softfog.tbdm.remote.SessionParity
import app.softfog.tbdm.remote.SessionParity.Kind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Tap traces (spec 13-diagnostics.md): off outside the Dev channel, and every action has one. */
class TraceTest {
    @After fun reset() { Trace.devChannel = false; Trace.lines.value.forEach { Trace.expire(it.id) } }

    @Test fun silentOutsideTheDevChannel() {
        Trace.devChannel = false
        Trace.tap("queueSelection") { error("the detail must not be built") }
        assertEquals(emptyList<Trace.Line>(), Trace.lines.value)
    }

    @Test fun showsTheNewestLines() {
        Trace.devChannel = true
        Trace.tap("a")
        Trace.tap("b") { "torrent 1" }
        Trace.stub("c") { "torrent 2" }
        Trace.stub("d")
        assertEquals(listOf("b · torrent 1", "c · torrent 2: stub, not wired yet", "d · stub, not wired yet"), Trace.lines.value.map { it.text })
        Trace.expire(Trace.lines.value.first().id)
        assertEquals(2, Trace.lines.value.size)
    }

    /**
     * The drift guard: every action `SessionParity` lists for the view models calls `Trace.tap`
     * with its own name, so a new action can't be missing from the traces.
     */
    @Test fun everyActionHasATrace() {
        // Run by the app itself, not by a tap.
        val automatic = setOf("infer", "checkImport", "close", "archiveFilePath")
        val missing = listOf(
            SessionParity.viewModel to "ui/tree/LibraryViewModel.kt",
            SessionParity.saved to "ui/saved/SavedController.kt",
            SessionParity.torrents to "ui/addtorrent/TorrentsController.kt",
        ).flatMap { (ops, path) ->
            val src = File("src/main/java/app/softfog/tbdm/$path").readText()
            ops.filter { (name, e) -> (e.kind == Kind.Action || e.act != null) && !e.why.startsWith("the host's session controller") && name !in automatic }
                .keys.filter { "Trace.tap(\"$it\")" !in src }.map { "$path: $it" }
        }
        assertTrue("Actions without Trace.tap(\"<name>\") as their first line: $missing", missing.isEmpty())
    }
}

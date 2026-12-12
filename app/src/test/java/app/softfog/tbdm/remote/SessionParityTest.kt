package app.softfog.tbdm.remote

import app.softfog.tbdm.remote.SessionParity.Kind
import app.softfog.tbdm.remote.SessionParity.Parity
import app.softfog.tbdm.ui.addtorrent.TorrentsController
import app.softfog.tbdm.ui.saved.SavedController
import app.softfog.tbdm.ui.tree.Dest
import app.softfog.tbdm.ui.tree.LibraryViewModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/**
 * The drift guard for sessions (D-112): every screen, public view model operation and Room table
 * has a parity entry, and what is marked as working on an attached session has the protocol
 * operation or sync stream it needs. A failure here means: decide what the new thing does on an
 * attached session and add it to `SessionParity.kt` (spec 18-sessions.md, Parity).
 */
class SessionParityTest {
    /** Public functions a class declares itself, by name (property getters left out). */
    private fun operations(c: Class<*>): Set<String> = c.declaredMethods
        .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic && !it.isBridge && '$' !in it.name }
        .filterNot { (it.name.startsWith("get") || it.name.startsWith("is")) && it.parameterCount == 0 }
        .filterNot { it.name.startsWith("get") && it.parameterCount == 1 && it.parameterTypes[0].name == "kotlin.coroutines.Continuation" }
        .mapTo(sortedSetOf()) { it.name }

    private fun check(what: String, actual: Set<String>, registry: Map<String, SessionParity.Entry>) {
        val missing = actual - registry.keys
        val stale = registry.keys - actual
        if (missing.isNotEmpty() || stale.isNotEmpty()) fail(
            "$what and SessionParity.kt differ.\n" +
                (if (missing.isNotEmpty()) "Not classified (decide their remote-session behaviour): $missing\n" else "") +
                (if (stale.isNotEmpty()) "Classified but gone (remove them): $stale" else ""),
        )
    }

    private val ops: Set<String> = Op::class.java.declaredFields
        .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
        .mapTo(HashSet()) { it.isAccessible = true; it.get(null) as String }

    @Test fun everyDestinationIsClassified() = check("Navigation destinations", Dest.entries.mapTo(sortedSetOf()) { it.name }, SessionParity.destinations)

    @Test fun everyViewModelOperationIsClassified() = check("LibraryViewModel's public operations", operations(LibraryViewModel::class.java), SessionParity.viewModel)

    @Test fun everySavedOperationIsClassified() = check("SavedController's public operations", operations(SavedController::class.java), SessionParity.saved)

    @Test fun everyTorrentsOperationIsClassified() = check("TorrentsController's public operations", operations(TorrentsController::class.java), SessionParity.torrents)

    @Test fun everyTableIsClassifiedAndSynced() {
        // The newest exported Room schema names every table (app/schemas, committed).
        val dir = File("schemas/app.softfog.tbdm.data.LibraryDb")
        val newest = dir.listFiles { f -> f.name.endsWith(".json") }!!.maxBy { it.name.removeSuffix(".json").toInt() }
        val tables = Json.parseToJsonElement(newest.readText()).jsonObject["database"]!!.jsonObject["entities"]!!.jsonArray
            .mapTo(sortedSetOf()) { it.jsonObject["tableName"]!!.jsonPrimitive.content }
        check("Room tables (${newest.name})", tables, SessionParity.tables)
        val streamed = Sync.streams.mapTo(HashSet()) { it.table }
        val unsynced = SessionParity.tables.filter { (t, e) -> e.parity != Parity.ThisDeviceOnly && t !in streamed }.keys
        assertTrue("Tables shown on an attached session but not synced (add a stream in Sync.kt): $unsynced", unsynced.isEmpty())
    }

    @Test fun actionsThatWorkRemotelyHaveAnOperation() {
        val all = SessionParity.viewModel + SessionParity.saved + SessionParity.torrents + SessionParity.screens
        val noOp = all.filter { (_, e) -> e.kind == Kind.Action && e.parity == Parity.Same && e.op == null }.keys
        assertTrue("Actions marked Same need the protocol operation that carries them: $noOp", noOp.isEmpty())
        val unknown = all.filter { (_, e) -> e.op != null && e.op !in ops }.mapValues { it.value.op }
        assertTrue("Unknown protocol operations: $unknown", unknown.isEmpty())
        val unexplained = all.filter { (_, e) -> e.parity != Parity.Same && e.why.isBlank() }.keys
        assertTrue("Adapted and This device only entries need a reason: $unexplained", unexplained.isEmpty())
    }

    /** The session controller's actions (D-114): each one is used by an entry, and each entry names a real one. */
    @Test fun everySessionActionHasAnEntry() {
        val sealed = Act.serializer().descriptor.getElementDescriptor(1)
        val acts = (0 until sealed.elementsCount).mapTo(sortedSetOf()) { sealed.getElementName(it) }
        val all = SessionParity.destinations + SessionParity.screens + SessionParity.viewModel + SessionParity.saved + SessionParity.torrents
        val named = all.values.mapNotNullTo(HashSet()) { it.act }
        val unused = acts - named - setOf("undo")
        assertTrue("Session actions no entry uses (classify the operation that sends them): $unused", unused.isEmpty())
        val unknown = named - acts
        assertTrue("Entries name actions that don't exist: $unknown", unknown.isEmpty())
        val wrongOp = all.filter { (_, e) -> e.act != null && e.op != Op.ACT }.keys
        assertTrue("Entries with an action must use Op.ACT: $wrongOp", wrongOp.isEmpty())
    }
}

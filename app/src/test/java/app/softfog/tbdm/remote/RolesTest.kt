package app.softfog.tbdm.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Roles (D-120): what each may send, and what a Guest receives. */
class RolesTest {
    private fun req(op: String, text: String? = null, act: Act? = null) = Req(1, op, text = text, act = act)

    @Test fun ownerMayDoEverything() {
        listOf(Op.START, Op.PAUSE, Op.REMOVE, Op.SETTING, Op.UPDATE, Op.ACCOUNT, Op.ACT, Op.LIBRARY).forEach {
            assertTrue(it, Roles.allows(Role.Owner, req(it)))
        }
    }

    @Test fun viewerOnlyReads() {
        listOf(Op.LIBRARY, Op.FILES, Op.LOG, Op.POWER, Op.DIRS).forEach { assertTrue(it, Roles.allows(Role.Viewer, req(it))) }
        assertTrue(Roles.allows(Role.Viewer, req(Op.SELF_CHECK)))
        // A self-check fix changes something.
        assertFalse(Roles.allows(Role.Viewer, req(Op.SELF_CHECK, text = "SomeFix")))
        listOf(Op.START, Op.PAUSE, Op.SKIP, Op.UNSKIP, Op.REMOVE, Op.MOVE, Op.CLEAR_COMPLETED, Op.SPEED_CAP, Op.ADD, Op.REFRESH,
            Op.LOG_LEVEL, Op.SAVER, Op.SETTING, Op.UPDATE, Op.ACCOUNT).forEach { assertFalse(it, Roles.allows(Role.Viewer, req(it))) }
        assertFalse(Roles.allows(Role.Viewer, req(Op.ACT, act = Act.RetryNow)))
    }

    @Test fun guestNeverReadsTheHostsLibraryOrChangesTheQueue() {
        listOf(Op.LIBRARY, Op.FILES, Op.LOG, Op.POWER, Op.DIRS, Op.SELF_CHECK, Op.PAUSE, Op.REMOVE, Op.MOVE, Op.ACT, Op.ACCOUNT, Op.SETTING).forEach {
            assertFalse(it, Roles.allows(Role.Guest, req(it)))
        }
        // Its own jobs (D-122): adding them, their links, Start; skip and remove only when every job named is its own.
        listOf(Op.GUEST_ADD, Op.LINKS, Op.START).forEach { assertTrue(it, Roles.allows(Role.Guest, req(it))) }
        val mine = Req(1, Op.REMOVE, keys = listOf(JobKey(1, 2)))
        assertTrue(Roles.allows(Role.Guest, mine) { true })
        assertFalse(Roles.allows(Role.Guest, mine) { false })
        assertFalse(Roles.allows(Role.Viewer, req(Op.GUEST_ADD)))
        assertFalse(Roles.controls(Role.Guest))
        assertFalse(Roles.controls(Role.Viewer))
        assertFalse(Roles.hearsChanges(Role.Guest))
    }

    @Test fun guestGetsOnlyTheQueueStream() {
        val ok = Sync.streams.map { it.id }.filter(Roles.streams(Role.Guest))
        assertEquals(listOf("queue"), ok)
        assertEquals(Sync.streams.size, Sync.streams.map { it.id }.count(Roles.streams(Role.Viewer)))
    }

    @Test fun guestRowsHideNameReasonAndAccount() {
        val row = buildJsonObject {
            put("torrentId", 5); put("fileId", 2); put("position", 1); put("path", "Show/S01E01.mkv"); put("size", 100)
            put("reason", "Disk full"); put("account", "p1")
        }
        val r = Roles.redactJob(row, "Phone")
        assertEquals(JsonPrimitive("Added by Phone"), r["path"])
        assertEquals(JsonNull, r["reason"])
        assertEquals(JsonNull, r["account"])
        assertEquals(JsonPrimitive(100), r["size"])
        val job = Roles.redactJob(RemoteJob(5, 2, 1, "Show/S01E01.mkv", 100, "Queued", "why"), "Phone")
        assertEquals("Added by Phone", job.path)
        assertNull(job.reason)
        val run = Roles.redactRun(RemoteRun(running = true, currentPath = "Show/S01E01.mkv", message = "Downloading Show"), "Phone")
        assertEquals("Added by Phone", run.currentPath)
        assertNull(run.message)
        val info = Roles.redactInfo(HostInfo("Phone", account = "me@x", destination = "/sdcard/Download/torbox", settings = mapOf("a" to "b")))
        assertNull(info.account); assertNull(info.destination); assertNull(info.settings)
    }

    @Test fun queueRowsNeverCarryHostSecretsAndGuestsSeeTheirOwn() {
        val row = buildJsonObject {
            put("torrentId", 5); put("fileId", 2); put("path", "Private · Tablet"); put("owner", "aa"); put("ownerName", "Tablet")
            put("guest", "{\"link\":\"https://x\"}")
        }
        val owner = Roles.queueRow(row, Role.Owner, "zz", "Phone")
        assertEquals(JsonNull, owner["guest"])
        assertEquals(JsonPrimitive("Private · Tablet"), owner["path"])
        val own = Roles.queueRow(row, Role.Guest, "aa", "Phone")
        assertEquals(JsonNull, own["guest"])
        assertEquals(JsonPrimitive("Private · Tablet"), own["path"])
        val other = Roles.queueRow(row, Role.Guest, "bb", "Phone")
        assertEquals(JsonPrimitive("Added by Tablet"), other["path"])
        val hosts = Roles.queueRow(buildJsonObject { put("torrentId", 1); put("path", "Movie.mkv") }, Role.Guest, "bb", "Phone")
        assertEquals(JsonPrimitive("Added by Phone"), hosts["path"])
    }

    @Test fun devicesPairedBeforeRolesAreOwners() {
        assertEquals(Role.Owner, Role.of(null))
        assertEquals(Role.Guest, Role.of("Guest"))
        val json = Json { ignoreUnknownKeys = true }
        val p = json.decodeFromString(Peer.serializer(), """{"kind":"Client","fp":"ab","pairedAt":"2026-12-10T00:00:00Z"}""")
        assertEquals(Role.Owner, p.role)
        val w = Wire.decode("""{"t":"welcome","name":"Phone","status":"ok"}""") as Welcome
        assertNull(w.role)
    }
}

package app.softfog.tbdm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SavedTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `locate maps internal storage and cards to volume and relative path`() {
        assertEquals(VolumePath("primary", "Download/torbox/Show/E1.mkv"), SavedPaths.locate("/storage/emulated/0/Download/torbox/Show/E1.mkv"))
        assertEquals(VolumePath("primary", "Download/x"), SavedPaths.locate("/sdcard/Download/x"))
        assertEquals(VolumePath("primary", "Movies"), SavedPaths.locate("/storage/self/primary/Movies/"))
        assertEquals(VolumePath("1A2B-3C4D", "TV/Show/E1.mkv"), SavedPaths.locate("/storage/1A2B-3C4D//TV/Show/E1.mkv"))
        assertEquals(VolumePath("1A2B-3C4D", ""), SavedPaths.locate("/storage/1A2B-3C4D"))
        assertEquals(VolumePath("primary", "a"), SavedPaths.locate("/mnt/user/0/emulated/0/a", primaryRoot = "/mnt/user/0/emulated/0"))
        assertNull(SavedPaths.locate("/data/data/app"))
        assertNull(SavedPaths.locate("/storage/emulated"))
    }

    @Test fun `torrent key prefers the hash, lowercased`() {
        assertEquals("abcdef", SavedPaths.torrentKey(" ABCDEF ", 7))
        assertEquals("id:7", SavedPaths.torrentKey(null, 7))
        assertEquals("id:7", SavedPaths.torrentKey("", 7))
    }

    private fun rec(endpoint: String, rel: String, size: Long = 5, path: String = "T/f.mkv") =
        SavedFileEntity(endpoint, rel, "h", path, 1, 0, size, "2026-12-08T00:00:00Z", "download")

    private val internal = EndpointEntity("vol:primary", "Internal", "primary", true, "2026-12-08T00:00:00Z")
    private val card = EndpointEntity("vol:1A2B-3C4D", "32 GB SD card", "1A2B-3C4D", true, "2026-12-08T00:00:00Z")
    private val device = EndpointEntity("dev:x", "Alice's tablet", null, true, "2026-12-08T00:00:00Z")

    @Test fun `state is here, away or missing`() {
        val root = tmp.newFolder("internal")
        File(root, "T").mkdirs()
        File(root, "T/f.mkv").writeBytes(ByteArray(5))
        val roots = mapOf("primary" to root)
        val len: (File) -> Long? = { if (it.isFile) it.length() else null }
        assertEquals(SavedState.Here, SavedPaths.state(rec(internal.id, "T/f.mkv"), internal, roots, len))
        assertEquals(SavedState.Missing, SavedPaths.state(rec(internal.id, "T/f.mkv", size = 6), internal, roots, len))
        assertEquals(SavedState.Missing, SavedPaths.state(rec(internal.id, "T/gone.mkv"), internal, roots, len))
        // A card that is out, another device, an unknown endpoint: away, never missing.
        assertEquals(SavedState.Away, SavedPaths.state(rec(card.id, "T/f.mkv"), card, roots, len))
        assertEquals(SavedState.Away, SavedPaths.state(rec(device.id, "T/f.mkv"), device, roots, len))
        assertEquals(SavedState.Away, SavedPaths.state(rec("vol:gone", "T/f.mkv"), null, roots, len))
    }

    @Test fun `best copy prefers here over away over missing`() {
        val a = rec(card.id, "T/f.mkv")
        val b = rec(internal.id, "T/f.mkv")
        val eps = listOf(internal, card).associateBy { it.id }
        val states = mapOf(SavedPaths.recordKey(a) to SavedState.Away, SavedPaths.recordKey(b) to SavedState.Missing)
        assertEquals(SavedMark(SavedState.Away, "32 GB SD card", a, StorageKind.Card), SavedPaths.best(listOf(b, a), eps, states)["h|T/f.mkv"])
        val here = states + (SavedPaths.recordKey(b) to SavedState.Here)
        assertEquals(SavedState.Here, SavedPaths.best(listOf(a, b), eps, here)["h|T/f.mkv"]?.state)
    }

    @Test fun `find looks by name and size, below the folder, skipping hidden folders`() {
        val root = tmp.newFolder("card")
        File(root, "TV/Show/S01").mkdirs()
        File(root, "TV/Show/S01/E1.mkv").writeBytes(ByteArray(3))
        File(root, ".trash").mkdirs()
        File(root, ".trash/E2.mkv").writeBytes(ByteArray(4))
        File(root, "E1.mkv").writeBytes(ByteArray(9))
        assertEquals(File(root, "TV/Show/S01/E1.mkv"), SavedPaths.find(root, listOf("E1.mkv"), 3))
        assertNull(SavedPaths.find(root, listOf("E2.mkv"), 4))
        assertNull(SavedPaths.find(root, listOf("E1.mkv"), 7))
        assertNull(SavedPaths.find(root, listOf("E1.mkv"), 3, maxDepth = 2))
    }

    // ---- moves keep records linked (D-086)

    private val prim = "/storage/emulated/0"

    @Test fun `a moved file's record follows it to the new place`() {
        val r = rec("vol:primary", "Download/torbox/T/f.mkv")
        val other = rec("vol:1A2B-3C4D", "Download/torbox/T/f.mkv")
        val (old, new) = SavedPaths.followMove(listOf(other, r), "$prim/Download/torbox/T/f.mkv", "vol:primary", "Download/torbox/Movies/T/f.mkv", prim)!!
        assertEquals(r, old)
        assertEquals(r.copy(relPath = "Download/torbox/Movies/T/f.mkv"), new)
        // Same file: key, size, finish time and source stay.
        assertEquals(listOf(r.torrentKey, r.size, r.finishedAt, r.source), listOf(new.torrentKey, new.size, new.finishedAt, new.source))
    }

    @Test fun `a move to a card changes the endpoint`() {
        val r = rec("vol:primary", "Download/torbox/T/f.mkv")
        val (_, new) = SavedPaths.followMove(listOf(r), "/sdcard/Download/torbox/T/f.mkv", "vol:1A2B-3C4D", "Download/torbox/T/f.mkv", prim)!!
        assertEquals("vol:1A2B-3C4D", new.endpointId)
    }

    @Test fun `nothing follows when no record is at the old place`() {
        val r = rec("vol:primary", "Download/torbox/T/f.mkv")
        assertNull(SavedPaths.followMove(listOf(r), "$prim/Other/T/f.mkv", "vol:primary", "Download/torbox/Movies/T/f.mkv", prim))
        assertNull(SavedPaths.followMove(listOf(r), "/data/x/f.mkv", "vol:primary", "x", prim))
    }

    @Test fun `a stale missing record is repaired to where the file is`() {
        val stale = rec("vol:primary", "Download/torbox/T/f.mkv")
        val at = VolumePath("primary", "Download/torbox/Movies/T/f.mkv")
        assertEquals(stale, SavedPaths.stale(listOf(stale), { SavedState.Missing }, at, 5))
    }

    @Test fun `no repair when a record already points at the file, none is missing, or the size differs`() {
        val stale = rec("vol:primary", "Download/torbox/T/f.mkv")
        val good = rec("vol:primary", "Download/torbox/Movies/T/f.mkv")
        val at = VolumePath("primary", "Download/torbox/Movies/T/f.mkv")
        assertNull(SavedPaths.stale(listOf(stale, good), { SavedState.Missing }, at, 5))
        assertNull(SavedPaths.stale(listOf(stale), { SavedState.Away }, at, 5))
        assertNull(SavedPaths.stale(listOf(stale), { SavedState.Missing }, at, 6))
    }

    @Test fun `storage kinds by endpoint, single kind of a mask`() {
        assertEquals(StorageKind.Internal, StorageKind.of(internal))
        assertEquals(StorageKind.Card, StorageKind.of(card))
        assertEquals(StorageKind.Device, StorageKind.of(device))
        assertEquals(StorageKind.Device, StorageKind.of(null))
        assertEquals(StorageKind.Card, StorageKind.single(StorageKind.Card.bit))
        assertEquals(null, StorageKind.single(StorageKind.Card.bit or StorageKind.Internal.bit))
        assertEquals(null, StorageKind.single(0))
    }
}

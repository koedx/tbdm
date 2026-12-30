package app.softfog.tbdm.data

import app.softfog.tbdm.ui.tree.Node
import app.softfog.tbdm.ui.tree.RootOrder
import app.softfog.tbdm.ui.tree.TreeBuilder
import app.softfog.tbdm.ui.tree.TreeFile
import app.softfog.tbdm.ui.tree.TreeTorrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DestinationRulesTest {
    private class R(override val torrentId: Long, override val relPath: String, override val destination: String) : RuleLike

    private val def = "/storage/emulated/0/Download/torbox"

    @Test fun `most specific rule wins and says where it was set`() {
        val idx = RuleIndex(listOf(
            R(1, "", "/sd/all"),
            R(1, "Show S01", "/sd/season"),
            R(1, "Show S01/Extras", "/sd/extras"),
            R(1, "Show S01/E02.mkv", "/sd/one"),
        ))
        assertEquals(Resolved("/sd/one", "Show S01/E02.mkv"), idx.resolve(1, "Show S01/E02.mkv", def))
        assertEquals(Resolved("/sd/season", "Show S01"), idx.resolve(1, "Show S01/E01.mkv", def))
        assertEquals(Resolved("/sd/extras", "Show S01/Extras"), idx.resolve(1, "Show S01/Extras/Deep/x.srt", def))
        assertEquals(Resolved("/sd/all", ""), idx.resolve(1, "Other/y.mkv", def))
        assertEquals(Resolved(def, null), idx.resolve(2, "Show S01/E01.mkv", def))
    }

    @Test fun `a folder name that only starts the same does not match`() {
        val idx = RuleIndex(listOf(R(1, "Show", "/sd")))
        assertEquals(Resolved(def, null), idx.resolve(1, "Show S01/E01.mkv", def))
        assertEquals("/sd", idx.own(1, "Show"))
        assertNull(idx.own(1, "Show S01"))
    }

    @Test fun `tree paths match what the tree builder shows`() {
        val torrents = listOf(TreeTorrent(1, "Show S01", 0, 1), TreeTorrent(2, "single.iso", 0, 2), TreeTorrent(3, "Album", 0, 3))
        val files = listOf(
            TreeFile(1, 0, "Show S01/Subs/E1.srt", 1),
            TreeFile(1, 1, "Show S01/E1.mkv", 1),
            TreeFile(2, 0, "single.iso", 1),
            TreeFile(3, 0, "01 Song.flac", 1),            // TorBox path without the torrent folder
        )
        val tree = TreeBuilder.build(torrents, files, RootOrder.Alpha)
        val byKey = HashMap<String, Node.File>()
        fun walk(n: Node) { if (n is Node.File) byKey["${n.torrentId}:${n.fileId}"] = n else n.let { x -> (x as? Node.Torrent)?.children?.forEach(::walk); (x as? Node.Folder)?.children?.forEach(::walk) } }
        tree.forEach(::walk)
        for (f in files) {
            val name = torrents.first { it.id == f.torrentId }.name
            assertEquals(byKey.getValue("${f.torrentId}:${f.fileId}").path, TreePaths.of(name, f.path))
        }
    }

    @Test fun `volume keys group paths by storage volume`() {
        assertEquals("/storage/emulated/0", volumeKey("/storage/emulated/0/Download/torbox"))
        assertEquals("/storage/1234-ABCD", volumeKey("/storage/1234-ABCD/TV/Show"))
        assertEquals(volumeKey("/storage/1234-ABCD/TV"), volumeKey("/storage/1234-ABCD/Movies"))
    }

    // ---- downloading again while the old card is out

    private val old = "/storage/AAAA-1111/Download/torbox"
    private val new = "/storage/BBBB-2222/Download/torbox"
    private val onlyNew = { p: String -> volumeKey(p) != "/storage/AAAA-1111" }
    private fun again(path: String, saved: Boolean = true, torrent: Long = 1) = DownloadAgain.Item(torrent, path, saved)

    @Test fun `a file downloaded again leaves the card that is out for the default folder`() {
        // The pins a change of the default folder leaves on finished files (D-070).
        val rules = listOf(R(1, "Show/E1.mkv", old), R(1, "Show/E2.mkv", old))
        val out = DownloadAgain.release(listOf(again("Show/E1.mkv"), again("Show/E2.mkv")), RuleIndex(rules), new, onlyNew)
        assertEquals(listOf("Show/E1.mkv", "Show/E2.mkv"), out.map { it.treePath })
        val after = RuleIndex(rules + out.map { R(it.torrentId, it.treePath, FOLLOW_DEFAULT) })
        assertEquals(new, after.resolve(1, "Show/E1.mkv", new).base)
        assertEquals("2 files go to the default folder, $new: /storage/AAAA-1111 isn't attached", DownloadAgain.message(out, new))
    }

    @Test fun `a rule on the whole torrent is overridden, also for its new files`() {
        val out = DownloadAgain.release(listOf(again("Show/E1.mkv"), again("Show/E2.mkv", saved = false)), RuleIndex(listOf(R(1, "", old))), new, onlyNew)
        assertEquals(2, out.size)
    }

    @Test fun `a pin on the file itself is dropped without a saved record`() {
        val out = DownloadAgain.release(listOf(again("Show/E1.mkv", saved = false), again("Show/E2.mkv", saved = false)), RuleIndex(listOf(R(1, "Show/E1.mkv", old), R(1, "Show", old))), new, onlyNew)
        assertEquals(listOf("Show/E1.mkv"), out.map { it.treePath })
    }

    @Test fun `the log says why files keep a folder of their own`() {
        val items = listOf(again("Show/E1.mkv", saved = false), again("Show/E2.mkv", saved = false))
        val rules = RuleIndex(listOf(R(1, "Show", old)))
        assertEquals(listOf("2 file(s) keep their folder $old: its storage is attached"), DownloadAgain.kept(items, emptyList(), rules, new) { true })
        assertEquals(true, DownloadAgain.kept(items, emptyList(), rules, new, onlyNew).single().contains("never saved"))
        assertEquals(emptyList<String>(), DownloadAgain.kept(items, emptyList(), RuleIndex(emptyList()), new, onlyNew))
    }

    @Test fun `Android's mounted storage decides whether a card is in, not its folder`() {
        val m = setOf("/storage/emulated/0", "/storage/BBBB-2222")
        val a = app.softfog.tbdm.download.StorageAccess
        assertEquals(false, a.cardMounted(old, m))
        assertEquals(true, a.cardMounted("/storage/bbbb-2222/TV", m))
        assertNull(a.cardMounted("/storage/emulated/0/Download", m))
        assertNull(a.cardMounted("/storage/self/primary/Download", m))
        assertNull(a.cardMounted(old, null))
        a.mountedKeys = { m }
        try {
            assertNull(a.nearestFolder(old) { true })
            assertEquals(false, a.attached(old))
            assertEquals(true, a.attached(new))
        } finally { a.mountedKeys = { null } }
    }

    @Test fun `rules stay for new files, attached storage and a default that is out`() {
        val rules = RuleIndex(listOf(R(1, "", old)))
        assertEquals(emptyList<Any>(), DownloadAgain.release(listOf(again("Show/E1.mkv", saved = false)), rules, new, onlyNew))
        assertEquals(emptyList<Any>(), DownloadAgain.release(listOf(again("Show/E1.mkv")), rules, new) { true })
        assertEquals(emptyList<Any>(), DownloadAgain.release(listOf(again("Show/E1.mkv")), rules, new) { false })
        assertEquals(emptyList<Any>(), DownloadAgain.release(listOf(again("Show/E1.mkv", torrent = 2)), rules, new, onlyNew))
        assertNull(DownloadAgain.message(emptyList(), new))
    }
}

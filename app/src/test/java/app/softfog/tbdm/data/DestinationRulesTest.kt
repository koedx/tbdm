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
}

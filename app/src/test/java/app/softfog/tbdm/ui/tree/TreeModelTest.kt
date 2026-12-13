package app.softfog.tbdm.ui.tree

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TreeModelTest {

    @Test fun `natural order puts 1 before 02 before 2 before 10`() {
        assertEquals(listOf("1", "02", "2", "10"), listOf("10", "2", "02", "1").sortedWith(NaturalOrder))
        assertEquals(
            listOf("Episode 2.mkv", "episode 9.mkv", "Episode 10.mkv"),
            listOf("Episode 10.mkv", "Episode 2.mkv", "episode 9.mkv").sortedWith(NaturalOrder),
        )
        assertEquals(listOf("a", "a1", "b"), listOf("b", "a1", "a").sortedWith(NaturalOrder))
    }

    @Test fun `huge numbers don't overflow`() {
        assertEquals(listOf("x99999999999999999999", "x100000000000000000000"),
            listOf("x100000000000000000000", "x99999999999999999999").sortedWith(NaturalOrder))
    }

    private val torrents = listOf(
        TreeTorrent(1, "Show S01", 0, createdAt = 100),
        TreeTorrent(2, "Album", 0, createdAt = 300),
        TreeTorrent(3, "single.iso", 0, createdAt = 200),
    )
    private val files = listOf(
        TreeFile(1, 0, "Show S01/E10.mkv", 10),
        TreeFile(1, 1, "Show S01/E2.mkv", 20),
        TreeFile(1, 2, "Show S01/Subs/E2.srt", 1),
        TreeFile(1, 3, "Show S01/Subs/Extra/notes.txt", 2),
        TreeFile(2, 0, "Album/01 Song.flac", 5),
        TreeFile(3, 0, "single.iso", 7),
    )

    @Test fun `folders first, natural file order, torrent prefix dropped`() {
        val show = TreeBuilder.build(torrents, files, RootOrder.Alpha).first { it.id == 1L }
        assertEquals(listOf("Subs", "E2.mkv", "E10.mkv"), show.children.map { it.name })
        val subs = show.children[0] as Node.Folder
        assertEquals("Show S01/Subs", subs.path)
        assertEquals(listOf("Extra", "E2.srt"), subs.children.map { it.name })
        assertEquals(33L, show.size)
        assertEquals(4, show.fileCount)
        assertEquals("Show S01/Subs/Extra/notes.txt", ((subs.children[0] as Node.Folder).children[0]).path)
    }

    @Test fun `single file torrent keeps its file`() {
        val iso = TreeBuilder.build(torrents, files, RootOrder.Alpha).first { it.id == 3L }
        assertEquals(listOf("single.iso"), iso.children.map { it.name })
    }

    @Test fun `root order alpha and newest`() {
        assertEquals(listOf("Album", "Show S01", "single.iso"), TreeBuilder.build(torrents, files, RootOrder.Alpha).map { it.name })
        assertEquals(listOf("Album", "single.iso", "Show S01"), TreeBuilder.build(torrents, files, RootOrder.Newest).map { it.name })
    }

    @Test fun `flatten follows expansion and expand all below`() {
        val roots = TreeBuilder.build(torrents, files, RootOrder.Alpha)
        assertEquals(3, TreeBuilder.flatten(roots, emptySet()).size)
        val show = roots.first { it.id == 1L }
        val rows = TreeBuilder.flatten(roots, TreeBuilder.allBelow(show))
        val names = rows.map { "  ".repeat(it.depth) + it.node.name }
        assertEquals(
            listOf("Album", "Show S01", "  Subs", "    Extra", "      notes.txt", "    E2.srt", "  E2.mkv", "  E10.mkv", "single.iso"),
            names,
        )
    }

    @Test fun `filtered tree keeps matches grouped and ranks folders by best descendant`() {
        val roots = TreeBuilder.build(torrents, files, RootOrder.Alpha)
        val q = app.softfog.tbdm.filter.Query.parse("e2")
        val all = roots.flatMap { TreeBuilder.filesUnder(it) }
        val ranks = all.mapIndexedNotNull { i, f -> q.rank(f.path, i)?.let { f.key to it } }.toMap()
        val filtered = TreeBuilder.filtered(roots, ranks)
        assertEquals(listOf("Show S01"), filtered.map { it.name })
        val names = TreeBuilder.flatten(filtered, null).map { "  ".repeat(it.depth) + it.node.name }
        // E2.mkv (filename match) outranks the Subs folder, whose best file is Subs/E2.srt.
        assertEquals(listOf("Show S01", "  E2.mkv", "  Subs", "    E2.srt"), names)
    }

    @Test fun `tri-state counts`() {
        val roots = TreeBuilder.build(torrents, files, RootOrder.Alpha)
        val show = roots.first { it.id == 1L }
        val marked = setOf("f1:2") // Subs/E2.srt
        val rows = TreeBuilder.flatten(roots, TreeBuilder.allBelow(show), marked).associateBy { it.node.name }
        assertEquals(Mark.Some, rows.getValue("Show S01").state)
        assertEquals(Mark.Some, rows.getValue("Subs").state)
        assertEquals(Mark.All, rows.getValue("E2.srt").state)
        assertEquals(Mark.None, rows.getValue("Extra").state)
        assertEquals(listOf("notes.txt", "E2.srt", "E2.mkv", "E10.mkv"), TreeBuilder.filesUnder(show).map { it.name })
    }

    @Test fun `folder progress counts only queued files`() {
        val roots = TreeBuilder.build(torrents, files, RootOrder.Alpha)
        val show = roots.first { it.id == 1L }
        // E10 (10 B) fully on disk, E2.srt (1 B) not started; E2.mkv and notes.txt not queued.
        val jobs = mapOf(
            "f1:0" to JobProgress(10, 10, app.softfog.tbdm.data.JobState.Completed),
            "f1:2" to JobProgress(0, 1, app.softfog.tbdm.data.JobState.Queued),
        )
        val rows = TreeBuilder.flatten(roots, TreeBuilder.allBelow(show), setOf("f1:0", "f1:2"), jobs).associateBy { it.node.name }
        val top = rows.getValue("Show S01")
        assertEquals(11L, top.queuedSize)
        assertEquals(10L, top.queuedDone)
        assertEquals(10f / 11f, top.progress!!, 1e-6f)
        assertEquals(0f, rows.getValue("Subs").progress!!, 0f)
        assertEquals(null, rows.getValue("Extra").progress)
        assertEquals(null, rows.getValue("E2.mkv").job)
        assertEquals(1f, rows.getValue("E10.mkv").progress!!, 0f)
    }

    @Test fun sortByFieldAndDirection() {
        assertEquals(listOf("single.iso", "Show S01", "Album"), TreeBuilder.build(torrents, files, Sort(SortField.Name, descending = true)).map { it.name })
        val s = Sort(SortField.Name)
        assertEquals(Sort(SortField.Name, true), s.tapped(SortField.Name))
        assertEquals(Sort(SortField.Size, true), s.tapped(SortField.Size))
    }

    @Test fun fillOnlyWhilePartialAndSavedCounts() {
        val roots = TreeBuilder.build(torrents, files, RootOrder.Alpha)
        val show = roots.first { it.id == 1L }
        val f = TreeBuilder.filesUnder(show).filter { it.name.endsWith(".mkv") }
        val jobs = mapOf(
            f[0].key to JobProgress(f[0].size, f[0].size, app.softfog.tbdm.data.JobState.Completed, 1),
            f[1].key to JobProgress(f[1].size / 2, f[1].size, app.softfog.tbdm.data.JobState.Paused, 4),
        )
        val rows = TreeBuilder.flatten(roots, TreeBuilder.allBelow(show) + show.key, jobs = jobs)
        val top = rows.first { it.node.key == show.key }
        assertEquals(1, top.savedFiles)
        assertEquals(1, top.queuedFiles)
        // The finished job has no number any more (D-089): the chip shows the paused one's.
        assertEquals(4, top.firstPosition)
        assertEquals(null, rows.first { it.node.key == f[0].key }.fill)
        assertTrue(rows.first { it.node.key == f[1].key }.fill!! in 0.4f..0.6f)
    }

    @Test fun `prune drops hidden files and folders left empty`() {
        val roots = TreeBuilder.build(torrents, files, RootOrder.Alpha)
        val keep = TreeBuilder.prune(roots) { !it.name.endsWith(".mkv") && it.name != "notes.txt" }
        val show = keep.first { it.id == 1L }
        assertEquals(listOf("Subs"), show.children.map { it.name })
        assertEquals(listOf("E2.srt"), (show.children[0] as Node.Folder).children.map { it.name })
        assertEquals(3, keep.size)
        assertTrue(TreeBuilder.prune(roots) { false }.isEmpty())
    }

    @Test fun `saved, away, missing and watched counts roll up`() {
        val roots = TreeBuilder.build(torrents, files, RootOrder.Alpha)
        val rec = app.softfog.tbdm.data.SavedFileEntity("e", "r", "k", "p", 1, 0, 10, "2026-12-08T00:00:00Z", "download")
        val saved = mapOf(
            "f1:0" to app.softfog.tbdm.data.SavedMark(app.softfog.tbdm.data.SavedState.Here, "Internal", rec, app.softfog.tbdm.data.StorageKind.Internal),
            "f1:1" to app.softfog.tbdm.data.SavedMark(app.softfog.tbdm.data.SavedState.Away, "SD", rec, app.softfog.tbdm.data.StorageKind.Card),
            "f1:2" to app.softfog.tbdm.data.SavedMark(app.softfog.tbdm.data.SavedState.Missing, "SD", rec, app.softfog.tbdm.data.StorageKind.Card),
        )
        val rows = TreeBuilder.flatten(roots, expanded = null, saved = saved, watched = setOf("f1:0", "f1:1"))
        val show = rows.first { it.node.key == "t1" }
        assertEquals(2, show.savedFiles)
        assertEquals(30L, show.savedBytes)
        assertEquals(1, show.awayFiles)
        assertEquals(1, show.missingFiles)
        assertEquals(2, show.watchedFiles)
        // Kinds of the saved files only (D-123): the missing copy's card doesn't count.
        assertEquals(app.softfog.tbdm.data.StorageKind.Internal.bit or app.softfog.tbdm.data.StorageKind.Card.bit, show.savedKinds)
        assertEquals(app.softfog.tbdm.data.StorageKind.Card.bit, rows.first { it.node.key == "f1:1" }.savedKinds)
        assertEquals(0, rows.first { it.node.key == "f1:2" }.savedKinds)
        assertTrue(!show.allWatched)
        assertTrue(rows.first { it.node.key == "f1:0" }.allWatched)
        // A completed job with no record yet counts as saved; a missing record doesn't.
        assertTrue(TreeBuilder.isSaved(null, JobProgress(1, 1, app.softfog.tbdm.data.JobState.Completed)))
        assertTrue(!TreeBuilder.isSaved(app.softfog.tbdm.data.SavedState.Missing, JobProgress(1, 1, app.softfog.tbdm.data.JobState.Completed)))
    }

    @Test fun `live bytes touch only the downloading file and its folders`() {
        val roots = TreeBuilder.build(torrents, files, RootOrder.Alpha)
        val key = "f1:3"   // Show S01/Subs/Extra/notes.txt, 2 bytes
        val keys = TreeBuilder.ancestorKeys(roots, key)
        assertEquals(setOf("t1", "d1:Show S01/Subs", "d1:Show S01/Subs/Extra", key), keys)
        val jobs = mapOf(key to JobProgress(0, 2, app.softfog.tbdm.data.JobState.Downloading, 1))
        val rows = TreeBuilder.flatten(roots, null, jobs = jobs)
        val live = TreeBuilder.withLive(rows, keys, key, base = 0, live = 1, size = 2)
        live.zip(rows).forEach { (after, before) ->
            if (after.node.key in keys) assertEquals(before.queuedDone + 1, after.queuedDone) else assertTrue(after === before)
        }
        assertEquals(1L, live.first { it.node.key == key }.job!!.bytes)
        assertEquals(emptySet<String>(), TreeBuilder.ancestorKeys(roots, "f9:9"))
    }
}

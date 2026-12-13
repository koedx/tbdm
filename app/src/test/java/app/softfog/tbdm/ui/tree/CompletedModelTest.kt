package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.Category
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.data.queueOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class CompletedModelTest {
    private fun job(t: Long, f: Long, path: String, at: String, cat: Category = Category.Other, name: String? = null, size: Long = 10) =
        CompletedJob(QueueItemEntity(t, f, 0, path, size, JobState.Completed.name), at, name, cat)

    private val a = job(1, 0, "Show/S01/b.mkv", "2026-12-01T10:00:00Z", Category.Shows, "Show")
    private val b = job(1, 1, "Show/S01/a.mkv", "2026-12-03T10:00:00Z", Category.Shows, "Show")
    private val c = job(2, 0, "Film.mkv", "2026-12-02T10:00:00Z", Category.Movies, "Film.mkv")
    private val d = job(3, 0, "Book/c.m4b", "2026-11-30T10:00:00Z", Category.None, "Book")

    private fun names(lines: List<CompletedLine>) = lines.map {
        when (it) {
            is CompletedLine.Header -> "#" + it.info.category.name
            is CompletedLine.Folder -> "  ".repeat(it.depth) + it.name + "/"
            is CompletedLine.File -> "  ".repeat(it.depth) + it.job.item.path.substringAfterLast('/')
        }
    }

    @Test fun `default is flat, newest finished first`() {
        assertEquals(listOf("a.mkv", "Film.mkv", "b.mkv", "c.m4b"), names(CompletedModel.lines(listOf(a, b, c, d), CompletedView())))
    }

    @Test fun `name sort reverses on second tap`() {
        val s = CompletedSort().tapped(CompletedSortField.Name)
        assertEquals(listOf("a.mkv", "b.mkv", "c.m4b", "Film.mkv"), names(CompletedModel.lines(listOf(a, b, c, d), CompletedView(s))))
        assertEquals(listOf("Film.mkv", "c.m4b", "b.mkv", "a.mkv"), names(CompletedModel.lines(listOf(a, b, c, d), CompletedView(s.tapped(CompletedSortField.Name)))))
    }

    @Test fun `folders group files under torrent and sub-folders, folders by newest file`() {
        assertEquals(
            listOf("Show/", "  S01/", "    a.mkv", "    b.mkv", "Film.mkv/", "  Film.mkv", "Book/", "  c.m4b"),
            names(CompletedModel.lines(listOf(a, b, c, d), CompletedView(folders = true))),
        )
    }

    @Test fun `collapsed folders hide their files`() {
        assertEquals(listOf("Show/", "Film.mkv/", "  Film.mkv"), names(CompletedModel.lines(listOf(a, b, c), CompletedView(folders = true), collapsedFolders = setOf("t1"))))
    }

    @Test fun `categories make sections A to Z with Other last, none goes under Other, counts per section`() {
        val lines = CompletedModel.lines(listOf(a, b, c, d), CompletedView(categories = true))
        assertEquals(listOf("#Movies", "Film.mkv", "#Shows", "a.mkv", "b.mkv", "#Other", "c.m4b"), names(lines))
        val shows = lines.first { it is CompletedLine.Header && it.info.category == Category.Shows } as CompletedLine.Header
        assertEquals(SectionInfo(Category.Shows, 1, 2, 20), shows.info)
        assertEquals(listOf("#Movies", "Film.mkv", "#Shows", "#Other", "c.m4b"),
            names(CompletedModel.lines(listOf(a, b, c, d), CompletedView(categories = true), collapsedSections = setOf(Category.Shows))))
    }

    @Test fun `view survives encode and decode`() {
        val v = CompletedView(CompletedSort(CompletedSortField.Name, true), folders = true, categories = false)
        assertEquals(v, CompletedView.decode(v.encode()))
        assertEquals(CompletedView(), CompletedView.decode(null))
        assertEquals(CompletedView(), CompletedView.decode("junk"))
    }

    @Test fun `queue order puts jobs still to download first, keeping their order`() {
        fun q(f: Long, s: JobState) = QueueItemEntity(1, f, f.toInt(), "p$f", 1, s.name)
        val order = queueOrder(listOf(q(1, JobState.Queued), q(2, JobState.Completed), q(3, JobState.Paused), q(4, JobState.Skipped), q(5, JobState.Queued)))
        assertEquals(listOf(1L, 3L, 5L, 2L, 4L), order.map { it.fileId })
    }
}

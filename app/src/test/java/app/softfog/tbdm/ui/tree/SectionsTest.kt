package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.Category
import org.junit.Assert.assertEquals
import org.junit.Test

class SectionsTest {
    private fun torrent(id: Long) = TreeRow(Node.Torrent(id, "T$id", null, listOf(Node.File(id, 0, "f", "T$id/f", 1))), 0, false)
    private val cats = mapOf(1L to Category.Shows, 2L to Category.Movies, 3L to Category.Audiobooks, 4L to Category.None)
    private val rows = listOf(torrent(1), torrent(2), torrent(3), torrent(4))

    @Test fun `A to Z with Other last`() {
        assertEquals(listOf(Category.Audiobooks, Category.Movies, Category.Shows, Category.Other), Sections.library(rows) { cats[it] }.map { it.first.category })
    }

    @Test fun `while filtering, sections follow their best match`() {
        // Rows come ranked: the Shows torrent matched best.
        assertEquals(listOf(Category.Shows, Category.Movies, Category.Audiobooks, Category.Other), Sections.library(rows, ranked = true) { cats[it] }.map { it.first.category })
    }
}

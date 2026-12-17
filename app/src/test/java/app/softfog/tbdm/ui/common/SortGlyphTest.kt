package app.softfog.tbdm.ui.common

import app.softfog.tbdm.ui.tree.SortField
import org.junit.Assert.assertEquals
import org.junit.Test

/** One glyph per sort state, one state per glyph (D-130, spec 14 Glyphs). */
class SortGlyphTest {
    @Test fun `every library sort state has its own glyph and label`() {
        val states = SortField.entries.flatMap { f -> listOf(true, false).map { d -> librarySortGlyph(f, d) } }
        assertEquals(6, states.size)
        assertEquals(6, states.map { it.first }.toSet().size)
        assertEquals(6, states.map { it.second }.toSet().size)
    }

    @Test fun `six entries, each field's natural direction first, the current one chosen`() {
        val o = librarySortOptions(SortField.Added, true) { _, _ -> }
        assertEquals(listOf("Name (A–Z)", "Name (Z–A)", "Date added (newest)", "Date added (oldest)", "Size (largest)", "Size (smallest)"), o.map { it.label })
        assertEquals(listOf("Date added (newest)"), o.filter { it.chosen }.map { it.label })
    }
}

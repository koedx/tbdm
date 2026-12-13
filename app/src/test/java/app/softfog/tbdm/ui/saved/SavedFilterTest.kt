package app.softfog.tbdm.ui.saved

import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.data.SavedPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedFilterTest {
    private fun rec(path: String, i: Long) =
        SavedFileEntity("primary", "Download/torbox/$path", "k$i", path, i, i, 100, "2026-12-13T00:00:00Z", "download")

    private val records = listOf(
        rec("The Show S01/The.Show.S01E01.mkv", 1),
        rec("The Show S01/The.Show.S01E02.mkv", 2),
        rec("A Movie (2020)/A.Movie.2020.mkv", 3),
    )

    @Test fun `blank query filters nothing`() {
        assertNull(SavedFilter.ranks(records, "  "))
    }

    @Test fun `fzf syntax matches paths`() {
        val r = SavedFilter.ranks(records, "show e02")!!
        assertEquals(setOf(SavedPaths.recordKey(records[1])), r.keys)
        assertEquals(2, SavedFilter.ranks(records, "!movie")!!.size)
    }

    @Test fun `best rank orders torrents`() {
        val r = SavedFilter.ranks(records, "mkv")!!
        assertEquals(r[SavedPaths.recordKey(records[2])], SavedFilter.best(records.subList(2, 3), r))
        assertNull(SavedFilter.best(records, emptyMap()))
    }
}

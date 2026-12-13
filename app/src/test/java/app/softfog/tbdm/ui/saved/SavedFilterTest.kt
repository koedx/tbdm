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

    @Test fun `places: attached first, then ranked by best match within each tier`() {
        fun ep(id: String, name: String, vol: String?) = app.softfog.tbdm.data.EndpointEntity(id, name, vol, createdAt = "2026-12-13T00:00:00Z")
        val phone = ep("primary", "Phone", "primary")
        val card = ep("card", "SD card", "AB12")
        val out = ep("old", "Old card", "CD34")
        val tablet = ep("tab", "Tablet", null)
        val all = listOf(tablet, out, card, phone)
        fun r(e: String, path: String, i: Long) =
            SavedFileEntity(e, "Download/torbox/$path", "k$i", path, i, i, 100, "2026-12-13T00:00:00Z", "download")
        val recs = listOf(r("primary", "Zeta/zeta.mkv", 1), r("card", "Alpha/alpha.mkv", 2), r("old", "Alpha/alpha.mkv", 3), r("tab", "Alpha/alpha.mkv", 4))
        val byPlace = recs.groupBy { it.endpointId }
        val mounted = setOf("primary", "AB12")
        assertEquals(listOf(phone, card, out, tablet), SavedFilter.orderPlaces(all, mounted, byPlace, null))
        val ranks = SavedFilter.ranks(recs, "alpha")
        assertEquals(listOf(card, phone, out, tablet), SavedFilter.orderPlaces(all, mounted, byPlace, ranks))
    }
}

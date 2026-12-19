package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.Category
import app.softfog.tbdm.data.Categorizer
import app.softfog.tbdm.data.Placement
import app.softfog.tbdm.data.RuleIndex
import app.softfog.tbdm.data.ShowFolders
import app.softfog.tbdm.data.StorageKind
import app.softfog.tbdm.data.TorrentCategoryEntity
import app.softfog.tbdm.power.PowerMonitor
import app.softfog.tbdm.ui.remote.DrawerStats
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** D-140: the show pill's reasons, pre-schema-10 rows, Saved's folder line, battery and drawer figures. */
class PartOneUxTest {
    private fun row(show: String?, source: String?) = TorrentCategoryEntity("k", Category.Shows.name, "auto", "2026-12-01T00:00:00Z", show = show, showSource = source)

    @Test fun `show pill says why there is no folder`() {
        assertEquals("auto" to "not detected", Breadcrumb.showReason(null, on = true, started = false))
        assertEquals("off" to "show folders off", Breadcrumb.showReason(null, on = false, started = false))
        assertEquals("set" to "own folder", Breadcrumb.showReason(row("", ShowFolders.SOURCE_USER), on = true, started = true))
        assertEquals("auto" to "not detected", Breadcrumb.showReason(row("", ShowFolders.SOURCE_AUTO), on = true, started = true))
        // A row from before show folders: kept once files started, decided anew otherwise.
        assertEquals("kept" to "kept as it was", Breadcrumb.showReason(row("", null), on = true, started = true))
        assertEquals("auto" to "not detected", Breadcrumb.showReason(row("", null), on = true, started = false))
    }

    @Test fun `a pre-schema-10 none is decided anew only while nothing has started`() = runBlocking {
        val name = "Cyberpunk.Edgerunners.S02E03.720p.HEVC.x265-MeGusta"
        val files = listOf(Categorizer.Entry("$name/$name.mkv", 441_000_000))
        fun placement(started: Boolean) = Placement(
            RuleIndex(emptyList()), mapOf(7L to name), mapOf(7L to "k"), mapOf("k" to row("", null)),
            autoSort = true, showFolders = true, rules = emptyList(), detectCategory = { Category.Shows }, files = { files }, started = { started },
        )
        assertEquals("Cyberpunk Edgerunners/Season 02", placement(started = false).show(7L)?.folder)
        assertNull(placement(started = true).show(7L))
    }

    @Test fun `saved folder line starts at the storage's torbox folder`() {
        val s = LocationLine.relative(StorageKind.Card, null, "Download/torbox/Shows/ATLA (2022)/Season 02")
        assertEquals(true, s.home)
        assertEquals(listOf("Shows", "ATLA (2022)", "Season 02"), s.pieces)
        val other = LocationLine.relative(StorageKind.Internal, null, "Movies")
        assertEquals(false, other.home)
        assertEquals(listOf("Movies"), other.pieces)
    }

    @Test fun `time to empty needs ten minutes and a drop`() {
        val tenMin = 10 * 60 * 1000L
        assertNull(PowerMonitor.emptyInMs(5_000_000, 4_900_000, 80, 79, tenMin - 1))
        assertNull(PowerMonitor.emptyInMs(5_000_000, 5_000_000, 80, 80, tenMin))
        // 100 mAh in 10 min with 4,900 mAh left: 490 min.
        assertEquals(490 * 60 * 1000L, PowerMonitor.emptyInMs(5_000_000, 4_900_000, 80, 79, tenMin))
        // No charge counter: by percent, 2% in 20 min with 60% left: 600 min.
        assertEquals(600 * 60 * 1000L, PowerMonitor.emptyInMs(null, null, 62, 60, 2 * tenMin))
    }

    @Test fun `drawer stats leave out what is unknown`() {
        val gib = 1L shl 30
        assertEquals(
            listOf("5 queued · 7.0 GiB left", "battery 82%, charging", "21.0 GiB free of 54.0 GiB"),
            DrawerStats("This device", 5, 7 * gib, "82%, charging", 21 * gib, 54 * gib).lines(),
        )
        assertEquals(listOf("battery 64%"), DrawerStats("Phone", battery = "64%").lines())
        assertEquals(listOf("queue empty"), DrawerStats("This device", 0).lines())
    }
}

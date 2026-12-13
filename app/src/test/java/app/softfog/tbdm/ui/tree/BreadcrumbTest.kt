package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Test

class BreadcrumbTest {
    private val names = mapOf("1A2B-3C4D" to "32 GB SD card")

    @Test fun `card destination with a sorting folder makes three groups`() {
        val c = Breadcrumb.of("/storage/1A2B-3C4D/Download/torbox", "Shows", "The Show S01/Season 1", names::get, "default folder", "detected")
        assertEquals(
            listOf(
                Breadcrumb.Group(Breadcrumb.Kind.Destination, listOf("32 GB SD card", "torbox"), "default folder"),
                Breadcrumb.Group(Breadcrumb.Kind.Sorting, listOf("Shows"), "detected"),
                Breadcrumb.Group(Breadcrumb.Kind.TorBox, listOf("The Show S01", "Season 1"), "from TorBox"),
            ),
            c.groups,
        )
        assertEquals("/storage/1A2B-3C4D/Download/torbox/Shows/The Show S01/Season 1", c.fullPath)
        assertEquals(StorageKind.Card, c.storage)
    }

    @Test fun `internal storage without a sorting folder, a folder below torbox`() {
        val c = Breadcrumb.of("/storage/emulated/0/Download/torbox/Films/", null, "A Movie", names::get, "set here", "")
        assertEquals(listOf("Internal", "torbox", "Films"), c.groups[0].pieces)
        assertEquals(2, c.groups.size)
        assertEquals("/storage/emulated/0/Download/torbox/Films/A Movie", c.fullPath)
        assertEquals(StorageKind.Internal, c.storage)
    }

    @Test fun `no sorting folder still offers the sorting group`() {
        val c = Breadcrumb.of("/storage/emulated/0/Download/torbox", null, "X", names::get, "default folder", "auto-sorting is off", sortable = true)
        assertEquals(Breadcrumb.Group(Breadcrumb.Kind.Sorting, emptyList(), "auto-sorting is off"), c.groups[1])
        assertEquals("/storage/emulated/0/Download/torbox/X", c.fullPath)
    }
}

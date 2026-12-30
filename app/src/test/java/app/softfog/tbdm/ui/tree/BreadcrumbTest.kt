package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BreadcrumbTest {
    private val names = mapOf("1A2B-3C4D" to "32 GB SD card")

    @Test fun `card destination with a sorting folder makes three groups`() {
        val c = Breadcrumb.of("/storage/1A2B-3C4D/Download/torbox", "Shows", "The Show S01/Season 1", names::get, "default", "auto", sortLocked = true)
        assertEquals(
            listOf(
                // The card's torbox folder is a default location: ⌂, not "torbox" (D-130).
                Breadcrumb.Group(Breadcrumb.Kind.Destination, listOf("32G"), "default", home = true),
                Breadcrumb.Group(Breadcrumb.Kind.Sorting, listOf("Shows"), "auto", locked = true),
                Breadcrumb.Group(Breadcrumb.Kind.TorBox, listOf("The Show S01", "Season 1"), "from TorBox"),
            ),
            c.groups,
        )
        assertEquals("/storage/1A2B-3C4D/Download/torbox/Shows/The Show S01/Season 1", c.fullPath)
        assertEquals(StorageKind.Card, c.storage)
    }

    @Test fun `internal storage's torbox folder drops the storage name`() {
        val c = Breadcrumb.of("/storage/emulated/0/Download/torbox/Films/", null, "A Movie", names::get, "set here", "")
        assertEquals(listOf("Films"), c.groups[0].pieces)
        assertTrue(c.groups[0].home)
        assertEquals(2, c.groups.size)
        assertEquals("/storage/emulated/0/Download/torbox/Films/A Movie", c.fullPath)
        assertEquals(StorageKind.Internal, c.storage)
    }

    @Test fun `a folder outside torbox names its storage and path`() {
        val c = Breadcrumb.of("/storage/1A2B-3C4D/Movies", null, "A Movie", names::get, "set here", "")
        assertEquals(listOf("32G", "Movies"), c.groups[0].pieces)
        assertFalse(c.groups[0].home)
    }

    @Test fun `no sorting folder still offers the sorting group, never locked`() {
        val c = Breadcrumb.of("/storage/emulated/0/Download/torbox", null, "X", names::get, "default", "off", sortable = true, sortLocked = true)
        assertEquals(Breadcrumb.Group(Breadcrumb.Kind.Sorting, emptyList(), "off"), c.groups[1])
        assertEquals("/storage/emulated/0/Download/torbox/X", c.fullPath)
    }

    @Test fun `short storage names`() {
        assertEquals("32G", Breadcrumb.shortName("32 GB SD card"))
        assertEquals("1T", Breadcrumb.shortName("1TB drive"))
        assertEquals("Internal", Breadcrumb.shortName("Internal (Score 7T)"))
        assertEquals("Alice's", Breadcrumb.shortName("Alice's tablet"))
        assertEquals("Verylon…", Breadcrumb.shortName("Verylongname card"))
    }

    @Test fun aFoldersPathIsTheOneOnDisk() {
        assertEquals("Season 02 [720p]", Breadcrumb.commonFolder(listOf("Season 02 [720p]/a.mkv", "Season 02 [720p]/Extras/b.mkv")))
        assertEquals("", Breadcrumb.commonFolder(listOf("film.mkv")))
        assertEquals(null, Breadcrumb.commonFolder(emptyList()))
        val c = Breadcrumb.of("/storage/emulated/0/Download/torbox", "Movies", "Display {tags}/Real.Folder", { null }, "default", "auto", tidied = "Real.Folder", retold = false)
        assertEquals("/storage/emulated/0/Download/torbox/Movies/Real.Folder", c.fullPath)
        assertEquals("from TorBox", c.groups.last().caption)
    }
}

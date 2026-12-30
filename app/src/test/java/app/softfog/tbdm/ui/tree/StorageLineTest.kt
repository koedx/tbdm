package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Test

class StorageLineTest {
    private val gib = 1L shl 30

    @Test fun levelsFollowStartsRuleAndTheOneGibMark() {
        assertEquals(StorageUse.Level.Ok, StorageUse("/s", "/s", 10 * gib, 30 * gib, 3 * gib).level)
        assertEquals(StorageUse.Level.Low, StorageUse("/s", "/s", 3 * gib, 30 * gib, 2 * gib + gib / 2).level)
        assertEquals(StorageUse.Level.Short, StorageUse("/s", "/s", 2 * gib, 30 * gib, 2 * gib).level)
        assertEquals(StorageUse.Level.Low, StorageUse("/s", "/s", gib / 2, 30 * gib, 0).level)
        assertEquals(StorageUse.Level.Ok, StorageUse("/s", "/s", null, null, 5 * gib).level)
    }

    @Test fun barSharesStayInsideTheBar() {
        val u = StorageUse("/s", "/s", 2 * gib, 10 * gib, 5 * gib)
        assertEquals(0.8f, u.usedShare, 0.001f)
        assertEquals(0.2f, u.needShare, 0.001f)
    }

    @Test fun textLeavesOutWhatIsNotKnown() {
        assertEquals("32G · 2.0 GiB free · queue needs 1.0 GiB", storageText("32G", StorageUse("/s", "/s", 2 * gib, null, gib)).replace(",", "."))
        assertEquals("Internal · free space unknown", storageText("Internal", StorageUse("/s", "/s", null, null, 0)))
    }

    @Test fun shortLocationStartsAtHome() {
        val s = LocationLine.short("/storage/ABCD-1234/Download/torbox/Shows/Severance (2022)/Season 02", "/storage/emulated/0") { "32G" }
        assertEquals(StorageKind.Card, s.kind)
        assertEquals("32G", s.storage)
        assertEquals(true, s.home)
        assertEquals("Shows › Severance (2022) › Season 02", s.below())
        val i = LocationLine.short("/storage/emulated/0/Download/torbox/Movies/X", "/storage/emulated/0") { null }
        assertEquals(null, i.storage)
        assertEquals("Movies › X", i.below())
        val elsewhere = LocationLine.short("/storage/emulated/0/Movies/X", "/storage/emulated/0") { null }
        assertEquals(false, elsewhere.home)
        assertEquals("Internal", elsewhere.storage)
    }

    @Test fun aRunOfTheSameFolderShowsItOnce() {
        assertEquals(listOf(true, false, true, false, true), LocationLine.shown(listOf("/a", "/a", "/b", null, "/b")))
    }

    @Test fun aCardThatIsOutIsSaidAsSuchWithoutFigures() {
        val u = StorageUse("/s", "/s", null, null, gib, attached = false)
        assertEquals("32G · not attached · queue needs 1.0 GiB", storageText("32G", u))
        assertEquals(StorageUse.Level.Short, u.level)
        val p = Preflight(gib, null, "/storage/AAAA-1111/Download/torbox", attached = false)
        assertEquals(false, p.fits)
        assertEquals(true, p.problem!!.contains("isn't attached"))
        assertEquals(null, Preflight(gib, 10 * gib).problem)
    }

    @Test fun freeSpaceIsNeverReadAboveTheVolume() {
        val there = setOf("/storage", "/storage/emulated/0", "/storage/BBBB-2222", "/")
        fun at(p: String) = app.softfog.tbdm.download.StorageAccess.nearestFolder(p) { it.path in there }?.path
        assertEquals(null, at("/storage/AAAA-1111/Download/torbox"))
        assertEquals("/storage/BBBB-2222", at("/storage/BBBB-2222/Download/torbox"))
        assertEquals("/storage/emulated/0", at("/storage/emulated/0/Download/torbox"))
    }
}

package app.softfog.tbdm.ui.saved

import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.ui.names.NameTemplates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-147: Saved follows the Library's Clean · Raw names and never hides a file's name on disk. */
class SavedNamesTest {
    private val t = NameTemplates()
    private val torrent = "Severance.S02.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX"
    private val file = "Severance.S02E01.Hello.Ms.Cobel.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX.mkv"

    private fun rec(path: String, relPath: String) =
        SavedFileEntity("primary", relPath, "abc", path, 1, 2, 3, "2026-12-19T00:00:00Z", "download")

    @Test fun cleanTorrentNameAndBadges() {
        val r = rec("$torrent/$file", "Download/torbox/Shows/Severance/Season 02/$file")
        assertEquals(torrent, SavedNames.torrentRaw(listOf(r)))
        val shown = SavedNames.torrent(torrent, clean = true, templates = t)
        assertTrue(shown.cleaned)
        assertFalse(shown.name.contains("HEVC"))
        assertTrue("1080p" in shown.badges)
    }

    @Test fun rawKeepsTorBoxNames() {
        val r = rec("$torrent/$file", "Download/torbox/$torrent/$file")
        assertEquals(torrent, SavedNames.torrent(torrent, clean = false, templates = t).name)
        val f = SavedNames.file(r, torrent, clean = false, templates = t)
        assertEquals(file, f.shown.name)
        assertTrue(f.shown.badges.isEmpty())
        assertNull("same name on disk: no extra line", f.onDisk)
    }

    @Test fun cleanFileShowsItsNameOnDisk() {
        val r = rec("$torrent/$file", "Download/torbox/Shows/Severance/Season 02/$file")
        val f = SavedNames.file(r, torrent, clean = true, templates = t)
        assertTrue(f.shown.cleaned)
        assertEquals(file, f.onDisk)
        // The torrent row above shows 1080p and FLUX already.
        assertFalse("1080p" in f.shown.badges)
    }

    @Test fun smartRenamedFileShowsItsNameOnDiskWithRaw() {
        val r = rec("ATLA S02 (2022, 720p)/1.mp4", "Download/torbox/Shows/ATLA (2022)/Season 02/ATLA S02E01 720p.mp4")
        val f = SavedNames.file(r, "ATLA S02 (2022, 720p)", clean = false, templates = t)
        assertEquals("1.mp4", f.shown.name)
        assertEquals("ATLA S02E01 720p.mp4", f.onDisk)
    }
}

package app.softfog.tbdm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRenameTest {
    private val atla = listOf("ATLA S02 (2022, 720p)/1.mp4", "ATLA S02 (2022, 720p)/2.mp4", "ATLA S02 (2022, 720p)/srt/1.srt", "ATLA S02 (2022, 720p)/srt/2.en.srt")
    private val show = ShowPlace("ATLA (2022)", flat = false)

    @Test fun theUsersExampleKeepsItsFacts() {
        val s = SmartRename.suggest(atla, Category.Shows, show, "ATLA S02 (2022, 720p)").associateBy { it.path }
        assertEquals("ATLA S02E01 720p.mp4", s[atla[0]]!!.new)
        assertEquals("ATLA S02E02 720p.mp4", s[atla[1]]!!.new)
        // Subtitles follow their video's number, keeping a language tag.
        assertEquals("ATLA S02E01 720p.srt", s[atla[2]]!!.new)
        assertEquals("ATLA S02E02 720p.en.srt", s[atla[3]]!!.new)
        assertTrue(s.values.all { it.ok })
    }

    @Test fun afterRenameThePackFolderOnlyRestates() {
        val s = SmartRename.suggest(atla, Category.Shows, show, "ATLA S02 (2022, 720p)").associate { it.path to it.new!! }
        val renamed = atla.map { p -> p.substringBeforeLast('/') + "/" + s.getValue(p) }
        val plan = TidyPaths.plan(renamed, Category.Shows, show, "ATLA S02 (2022, 720p)")
        assertEquals("Season 02/ATLA S02E01 720p.mp4", plan[renamed[0]])
        assertEquals("Season 02/ATLA S02E01 720p.srt", plan[renamed[2]])
    }

    @Test fun namesThatSayItAllAreLeftAlone() {
        val files = listOf("Show.S01.1080p/Show.S01E01.1080p.WEB-DL.mkv")
        assertTrue(SmartRename.suggest(files, Category.Shows, ShowPlace("Show", false), "Show.S01.1080p").isEmpty())
        assertTrue(SmartRename.suggest(atla, Category.Movies, null, "x").isEmpty())
    }

    @Test fun unsureRowsStartUnticked() {
        val files = listOf("Pack S01 1080p/Pilot.mkv", "Pack S01 1080p/02 - Second.mkv")
        val s = SmartRename.suggest(files, Category.Shows, ShowPlace("Pack", false), "Pack S01 1080p").associateBy { it.path }
        assertNull(s[files[0]]!!.new)
        assertFalse(s[files[0]]!!.ok)
        assertEquals("Pack S01E02 1080p.mkv", s[files[1]]!!.new)
        val clash = listOf("P S01/1.mkv", "P S01/01.mkv")
        assertTrue(SmartRename.suggest(clash, Category.Shows, ShowPlace("P", false), "P S01").none { it.ok })
    }

    @Test fun bareNumbers() {
        assertEquals(1, SmartRename.bareNumber("1.mp4"))
        assertEquals(12, SmartRename.bareNumber("12 - Title.mkv"))
        assertEquals(3, SmartRename.bareNumber("Episode 3.mkv"))
        assertNull(SmartRename.bareNumber("Pilot.mkv"))
    }

    @Test fun placementUsesStoredNames() {
        val r = Resolved("/d", null, Category.Shows, show = show, renamed = mapOf(atla[0] to "ATLA S02 (2022, 720p)/ATLA S02E01 720p.mp4"))
        assertEquals("ATLA S02 (2022, 720p)/ATLA S02E01 720p.mp4", r.below(atla[0]))
        assertEquals(atla[1], r.below(atla[1]))
    }
}

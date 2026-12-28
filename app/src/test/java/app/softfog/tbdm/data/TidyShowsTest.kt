package app.softfog.tbdm.data

import app.softfog.tbdm.ui.names.ReleaseName
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Show paths since 0.7.36: `<show>/Season NN/<file>`, and the older rules kept for what is on disk. */
class TidyShowsTest {
    /** Every file's path below Shows/, as a new torrent called [name] gets it. */
    private fun layout(name: String, files: List<String>, existing: List<String> = emptyList()): Map<String, String> {
        val show = ShowFolders.detect(name, files.map { Categorizer.Entry(it, 1_000) }, emptyList(), existing)
        val plan = TidyPaths.plan(files, Category.Shows, show, name)
        return files.associate { it.substringAfterLast('/') to listOfNotNull(show?.folder, plan.getValue(it)).joinToString("/") }
    }

    @Test fun aSeasonFolderInsideAPackIsNotDoubled() {
        val p = layout("Andor S01 1080p", listOf("Andor S01 1080p/Season 1/Andor S01E01 1080p.mkv", "Andor S01 1080p/Season 1/Andor S01E02 1080p.mkv"))
        assertEquals("Andor/Season 01/Andor S01E01 1080p.mkv", p["Andor S01E01 1080p.mkv"])
    }

    @Test fun aPackFolderWithATagTheNamesLackStillGoes() {
        val d = "Severance (2022) Season 1 S01 (1080p x265 EAC3 Atmos Ghost)"
        val p = layout(d, listOf("$d/Severance (2022) - S01E01 - A.mkv", "$d/Severance (2022) - S01E02 - B.mkv"))
        assertEquals("Severance (2022)/Season 01/Severance (2022) - S01E01 - A.mkv", p["Severance (2022) - S01E01 - A.mkv"])
    }

    @Test fun aMultiSeasonPackSplitsIntoSeasons() {
        val d = "Fargo S01-S03 1080p BluRay"
        val p = layout(d, listOf("$d/Fargo S01 1080p BluRay/Fargo S01E01.mkv", "$d/Fargo S02 1080p BluRay/Fargo S02E01.mkv", "$d/Fargo S02 1080p BluRay/Featurettes/Making of.mkv", "$d/readme.txt"))
        assertEquals("Fargo/Season 01/Fargo S01E01.mkv", p["Fargo S01E01.mkv"])
        assertEquals("Fargo/Season 02/Fargo S02E01.mkv", p["Fargo S02E01.mkv"])
        assertEquals("Fargo/Season 02/Featurettes/Making of.mkv", p["Making of.mkv"])
        assertEquals("Fargo/$d.readme.txt", p["readme.txt"])
    }

    @Test fun aCompleteSeriesGetsTheShowItsEpisodesName() {
        val d = "Breaking Bad Complete Series 1080p"
        val files = listOf("$d/Season 1/Breaking Bad S01E01.mkv", "$d/Season 2/Breaking Bad S02E01.mkv")
        assertEquals("Breaking Bad/Season 02/Breaking Bad S02E01.mkv", layout(d, files)["Breaking Bad S02E01.mkv"])
        assertEquals("Breaking Bad (2008)/Season 01/Breaking Bad S01E01.mkv", layout(d, files, listOf("Breaking Bad (2008)"))["Breaking Bad S01E01.mkv"])
        // Two shows in one torrent: no guess.
        assertNull(ShowFolders.detect("Bundle", listOf(Categorizer.Entry("Bundle/Dark S01E01.mkv", 1), Categorizer.Entry("Bundle/Silo S01E01.mkv", 1)), emptyList()))
    }

    @Test fun aSitesNameIsNotTheShow() {
        val d = "www.UIndex.org    -    Slow Horses S04E01 1080p WEB h264-ETHEL"
        val p = layout(d, listOf("$d/Slow.Horses.S04E01.1080p.WEB.h264-ETHEL.mkv", "$d/www.UIndex.org.txt"))
        assertEquals("Slow Horses/Season 04/Slow.Horses.S04E01.1080p.WEB.h264-ETHEL.mkv", p["Slow.Horses.S04E01.1080p.WEB.h264-ETHEL.mkv"])
        assertNull(ReleaseName.parse("[ Torrent911.com ] Dark.S01E02.720p.WEB")!!.group)
        // A fansub group stays the group.
        assertEquals("SubsPlease", ReleaseName.parse("[SubsPlease] Frieren - S01E05 (1080p)")!!.group)
    }

    @Test fun subtitlesSitBesideTheirVideoUnderItsName() {
        val d = "The Bear S02 1080p-RARBG"
        val files = listOf("$d/The.Bear.S02E01.1080p-RARBG.mp4", "$d/The.Bear.S02E02.1080p-RARBG.mp4", "$d/Subs/The.Bear.S02E01.1080p-RARBG/2_English.srt", "$d/Subs/The.Bear.S02E02.1080p-RARBG/2_English.srt", "$d/The.Bear.S02E02.1080p-RARBG.en.srt")
        val plan = TidyPaths.plan(files, Category.Shows, ShowPlace("The Bear", false), d)
        assertEquals("Season 02/The.Bear.S02E01.1080p-RARBG.2_English.srt", plan[files[2]])
        assertEquals("Season 02/The.Bear.S02E02.1080p-RARBG.2_English.srt", plan[files[3]])
        assertEquals("Season 02/The.Bear.S02E02.1080p-RARBG.en.srt", plan[files[4]])
    }

    @Test fun twoEpisodesFilesNeverMeetInTheirSeason() {
        fun episode(n: Int): Collection<String> {
            val d = "Silo.S02E0$n.1080p.WEB.H264-NHTFS[TGx]"
            val inner = "$d/Silo.S02E0$n.1080p.WEB.H264-NHTFS"
            return layout(d, listOf("$inner/silo.s02e0$n.mkv", "$inner/Subs/2_English.srt", "$inner/RARBG.txt", "$inner/Sample/sample.mkv")).values
        }
        val one = episode(1); val two = episode(2)
        assertTrue("Silo/Season 02/silo.s02e01.mkv" in one)
        assertTrue("Silo/Season 02/silo.s02e01.2_English.srt" in one)
        assertTrue("Silo/Season 02/Sample/silo.s02e01.sample.mkv" in one)
        assertEquals(emptySet<String>(), one.toSet() intersect two.toSet())
    }

    @Test fun namesWithoutAnEpisodeKeepTheirFolders() {
        val d = "Avatar S01-S03"
        val files = listOf("$d/Book 1/101 - A.mkv", "$d/Book 2/201 - B.mkv")
        assertEquals("$d/Book 1/101 - A.mkv", TidyPaths.plan(files, Category.Shows, ShowPlace("Avatar", false), d)[files[0]])
    }

    /** Files downloaded by 0.7.29 to 0.7.35 are found by these rules; if this fails, they'd be lost. */
    @Test fun theFirstRulesStayAsTheyWere() {
        fun v1(files: List<String>, show: ShowPlace, name: String) = TidyPaths.plan(files, Category.Shows, show, name, TidyPaths.V1)
        val andor = listOf("Andor S01 1080p/Season 1/Andor S01E01 1080p.mkv")
        assertEquals("Season 01/Season 1/Andor S01E01 1080p.mkv", v1(andor, ShowPlace("Andor", false), "Andor S01 1080p")[andor[0]])
        val silo = listOf("Silo.S02E01/Silo.S02E01.mkv", "Silo.S02E01/Subs/2_English.srt")
        assertEquals("2_English.srt", v1(silo, ShowPlace("Silo/Season 02", true), "Silo.S02E01")[silo[1]])
        val site = listOf("[ Torrent911.com ] Dark S01/Dark.S01E01.mkv", "[ Torrent911.com ] Dark S01/Dark.S01E02.mkv")
        assertEquals(site[0], v1(site, ShowPlace("Dark", false), "[ Torrent911.com ] Dark S01")[site[0]])
        val old = ShowFolders.detect("www.UIndex.org - Slow Horses S04E01", listOf(Categorizer.Entry("Slow.Horses.S04E01.mkv", 1)), emptyList(), legacy = true)!!
        assertEquals("www UIndex org - Slow Horses", old.show)
        assertNull(ShowFolders.detect("Lost Complete Series", listOf(Categorizer.Entry("a/Lost S01E01.mkv", 1), Categorizer.Entry("a/Lost S01E02.mkv", 1)), emptyList(), legacy = true))
    }

    @Test fun aTorrentKeepsTheRulesItWasDecidedWith() = runBlocking {
        val path = "Andor S01 1080p/Season 1/Andor S01E01 1080p.mkv"
        suspend fun at(row: TorrentCategoryEntity?, started: Boolean): String {
            val p = Placement(RuleIndex(emptyList()), mapOf(1L to "Andor S01 1080p"), mapOf(1L to "k"), listOfNotNull(row).associateBy { it.torrentKey }, true, true, emptyList(),
                { Category.Shows }, { listOf(Categorizer.Entry(path, 1), Categorizer.Entry(path.replace("S01E01", "S01E02"), 1)) }, { started })
            return p.show(1)!!.folder + "/" + (p.tidy(1)?.get(path) ?: path)
        }
        val row = TorrentCategoryEntity("k", Category.Shows.name, "auto", "t0", show = "Andor", showSource = "auto", tidy = true)
        assertEquals("Andor/Season 01/Season 1/Andor S01E01 1080p.mkv", at(row, true))
        assertEquals("Andor/Season 01/Andor S01E01 1080p.mkv", at(row.copy(tidyRules = TidyPaths.V2), true))
        assertEquals("Andor/Season 01/Andor S01E01 1080p.mkv", at(null, false))
        assertEquals("Andor/$path", at(null, true))
        // Tidy existing files… stores today's rules; another choice keeps the row's own.
        assertEquals(TidyPaths.CURRENT, ShowChoice("Andor").copy(tidy = true).applyTo(row, "k", "t1")!!.tidyRules)
        assertNull(ShowChoice("Andor").applyTo(row, "k", "t1")!!.tidyRules)
    }

    @Test fun tidyingReplacesOnlyAShowNamedAfterASite() {
        val name = "www.UIndex.org - Slow Horses S04E01 1080p"
        val files = listOf(Categorizer.Entry("$name/Slow.Horses.S04E01.mkv", 1))
        fun again(show: String, source: String) = ShowFolders.redetect(ShowPlace("$show/Season 04", true), source, name, files, emptyList(), emptyList()).folder
        assertEquals("Slow Horses/Season 04", again("www UIndex org - Slow Horses", "auto"))
        assertEquals("www UIndex org - Slow Horses/Season 04", again("www UIndex org - Slow Horses", "user"))
        assertEquals("My Spies/Season 04", again("My Spies", "auto"))
    }
}

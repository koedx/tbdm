package app.softfog.tbdm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowFoldersTest {
    private fun e(path: String, mb: Long = 900) = Categorizer.Entry(path, mb * 1_000_000)

    @Test fun singleEpisodeGoesToItsSeasonFolderWithoutTheTorrentFolder() {
        val name = "Severance.S02E01.Hello.Ms.Cobel.1080p.ATVP.WEB-DL.DDP5.1.HEVC-FLUX"
        val p = ShowFolders.detect(name, listOf(e("$name/$name.mkv"), e("$name/Subs/eng.srt", 0)), emptyList())!!
        assertEquals("Severance/Season 02", p.folder)
        assertEquals("Severance", p.show)
        assertTrue(p.flat)
    }

    @Test fun seasonPackKeepsItsTorrentFolderInsideTheShow() {
        val name = "Severance.S01.1080p.WEB-DL.DDP5.1.HEVC-FLUX"
        val files = (1..9).map { e("$name/Severance.S01E0$it.1080p.mkv") }
        val p = ShowFolders.detect(name, files, emptyList())!!
        assertEquals("Severance", p.folder)
        assertFalse(p.flat)
    }

    @Test fun yearBecomesPartOfTheFolder() {
        val name = "Shogun.2024.S01E03.Tomorrow.Is.Tomorrow.1080p.DSNP.WEB-DL"
        assertEquals("Shogun (2024)/Season 01", ShowFolders.detect(name, listOf(e("$name.mkv")), emptyList())!!.folder)
    }

    @Test fun aSampleDoesNotMakeASingleEpisodeAPack() {
        val name = "Severance.S02E03.1080p.WEB-DL-FLUX"
        val p = ShowFolders.detect(name, listOf(e("$name/$name.mkv"), e("$name/Sample/sample.mkv", 20)), emptyList())!!
        assertTrue(p.flat)
    }

    @Test fun joinsAnExistingFolderOfTheSameTitle() {
        val name = "Severance.S02E04.1080p.WEB-DL-FLUX"
        assertEquals("Severance (2022)/Season 02", ShowFolders.detect(name, listOf(e("$name.mkv")), emptyList(), listOf("Severance (2022)"))!!.folder)
        // Another year is another show.
        assertEquals("Shogun (2024)", ShowFolders.join("Shogun (2024)", listOf("Shogun (1980)")))
        // Two candidates: no guess.
        assertEquals("Doctor Who", ShowFolders.join("Doctor Who", listOf("Doctor Who (1963)", "Doctor Who (2005)")))
    }

    @Test fun noSeasonNoEpisodeNoShowFolder() {
        assertNull(ShowFolders.detect("Some.Film.2019.1080p.BluRay.x264", listOf(e("Some.Film.2019.1080p.BluRay.x264.mkv")), emptyList()))
        assertNull(ShowFolders.detect("random stuff", listOf(e("random stuff/a.mkv")), emptyList()))
    }

    @Test fun smartFolderWinsWithItsOwnTemplateAndGroups() {
        val rule = ShowRule(1, "(?i)^(?<title>the[ ._-]+office)[ ._-]+us\\b", "{title} (US)")
        val name = "The.Office.US.S03E05.720p.HDTV"
        val p = ShowFolders.detect(name, listOf(e("$name.mkv")), listOf(rule))!!
        assertEquals("The Office (US)/Season 03", p.folder)
        assertEquals(1L, p.rule)
    }

    @Test fun aBrokenSmartFolderIsSkipped() {
        val name = "Severance.S02E01.1080p"
        val p = ShowFolders.detect(name, listOf(e("$name.mkv")), listOf(ShowRule(1, "(unclosed", "{title}")))!!
        assertEquals("Severance/Season 02", p.folder)
        assertNotNull(ShowFolders.patternError("(unclosed"))
        assertNull(ShowFolders.patternError("(?<title>x)"))
    }

    @Test fun autoPatternMatchesSeparatorsYearAndSeason() {
        val pattern = ShowFolders.autoPattern("The Office")
        val regex = ShowFolders.compile(pattern)!!
        assertEquals(listOf("title", "year", "season"), ShowFolders.groupNames(pattern))
        val g = ShowFolders.match(regex, pattern, "the_office.2005.S04E01.720p")!!
        assertEquals("the_office", g["title"])
        assertEquals("2005", g["year"])
        assertEquals("04", g["season"])
        val t = ShowFolders.tokens(g, "the_office.2005.S04E01.720p")
        assertEquals("the office (2005)", ShowFolders.render(ShowFolders.DEFAULT_TEMPLATE, t))
        assertEquals("4", t["season"])
        assertNull(ShowFolders.match(regex, pattern, "Not.The.Office.S01E01"))
    }

    @Test fun renderDropsEmptyBracketsAndCharactersCardsRefuse() {
        assertEquals("Severance", ShowFolders.render("{title} ({year})", mapOf("title" to "Severance")))
        assertEquals("Star Trek Picard", ShowFolders.render("{title}", mapOf("title" to "Star Trek: Picard")))
        assertNull(ShowFolders.render("{title}", emptyMap()))
        assertNull(ShowFolders.render("{nope}", mapOf("title" to "x")))
        assertEquals(listOf("nope"), ShowFolders.unknownTokens("{title} {nope}", listOf("title")))
    }

    @Test fun resolvedFlatLeavesOutTheTorrentFolder() {
        val r = Resolved("/sd/Download/torbox", null, Category.Shows, show = ShowPlace("Severance/Season 02", flat = true))
        assertEquals("/sd/Download/torbox/Shows/Severance/Season 02", r.destination)
        assertEquals("/sd/Download/torbox/Shows/Severance/Season 02/ep.mkv", r.file("Severance.S02E01/ep.mkv").path)
        val pack = r.copy(show = ShowPlace("Severance", flat = false))
        assertEquals("/sd/Download/torbox/Shows/Severance/Severance.S01/ep.mkv", pack.file("Severance.S01/ep.mkv").path)
        // A show folder means nothing outside Shows.
        assertEquals("/sd/Download/torbox/Movies/x/ep.mkv", r.copy(category = Category.Movies).file("x/ep.mkv").path)
    }

    @Test fun choicesSetTheShowAndKeepTheRest() {
        val old = TorrentCategoryEntity("k", Category.Shows.name, "auto", "t0", show = "", showSource = "auto")
        val into = ShowChoice("Severance/Season 02", flat = true, rule = 3).applyTo(old, "k", "t1")!!
        assertEquals("Severance/Season 02", into.show)
        assertTrue(into.showFlat)
        assertEquals("user", into.showSource)
        assertEquals("auto", into.source)
        val none = ShowChoice.NoShow.applyTo(into, "k", "t2")!!
        assertEquals("", none.show)
        assertFalse(none.showFlat)
        assertNull(ShowChoice.Automatic.applyTo(null, "k", "t3"))
        assertNull(ShowChoice.Automatic.applyTo(into, "k", "t3")!!.show)
        // Collecting a torrent sorted elsewhere makes it a show.
        val movie = TorrentCategoryEntity("m", Category.Movies.name, "auto", "t0")
        assertEquals(Category.Shows.name, ShowChoice("X").applyTo(movie, "m", "t1")!!.category)
    }
}

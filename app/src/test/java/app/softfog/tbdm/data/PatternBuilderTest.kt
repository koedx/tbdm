package app.softfog.tbdm.data

import app.softfog.tbdm.IcuRegex
import app.softfog.tbdm.data.PatternBuilder.How
import app.softfog.tbdm.data.PatternBuilder.Pick
import app.softfog.tbdm.data.PatternBuilder.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PatternBuilderTest {
    private val office = "The.Office.US.S03E07.Branch.Closing.1080p.BluRay.x265-GRP"

    private fun build(name: String, change: MutableList<Pick>.(List<PatternBuilder.Piece>) -> Unit = {}): PatternBuilder.Built {
        val pieces = PatternBuilder.pieces(name)
        val picks = PatternBuilder.guess(name, pieces).toMutableList().apply { change(pieces) }
        val b = PatternBuilder.build(pieces, picks)!!
        assertNull(b.pattern, IcuRegex.problem(b.pattern))
        assertNull(b.pattern, PatternExplain.explain(b.pattern).problem)
        assertNotNull("its own name matches ${b.pattern}", groups(b, name))
        return b
    }

    private fun groups(b: PatternBuilder.Built, name: String) = ShowFolders.match(Regex(b.pattern), b.pattern, name)

    @Test
    fun cutsANameIntoPieces() = assertEquals(
        listOf("The", "Office", "US", "S", "03", "E", "07", "Branch", "Closing", "1080p", "BluRay", "x265", "GRP"),
        PatternBuilder.pieces(office).map { it.text },
    )

    @Test
    fun anOptionalWordKeepsBothSpellingsInOneFolder() {
        val b = build(office) { p ->
            val us = p.indexOfFirst { it.text == "US" }
            this[us - 2] = Pick(Role.Title); this[us - 1] = Pick(Role.Title); this[us] = Pick(Role.Fixed, How.Optional)
        }
        assertEquals("The Office", b.template)
        assertEquals("03", groups(b, office)!!["season"])
        assertEquals("03", groups(b, "The Office (US) S03E08 The Merger 720p WEB-DL")!!["season"])
        assertEquals("04", groups(b, "the_office_s04e01_fun_run_720p")!!["season"])
        assertNull(groups(b, "The.Office.UK.S01E01.Downsize.DVDRip.XviD"))
        assertNull(groups(b, "Office.Space.1999.1080p.BluRay.x264-GRP"))
    }

    @Test
    fun theFirstGuessWorksForOrdinaryNames() {
        assertEquals("2022", groups(build("Severance.2022.S02E04.1080p.WEB-DL"), "severance 2022 s03e01")!!["year"])
        assertEquals("Severance ({year})", build("Severance.2022.S02E04.1080p.WEB-DL").template)
        assertEquals("05", groups(build("Taskmaster 3x05 720p HDTV"), "Taskmaster - 4x05")!!["episode"])
    }

    /** The parser leaves a site's name out, but a show rule sees the whole name. */
    @Test
    fun aSiteNameInFrontIsAllowedButNotRequired() {
        val b = build("www.UIndex.org - Slow Horses S04E02 1080p WEB-DL")
        assertEquals("Slow Horses", b.template)
        assertEquals("04", groups(b, "Slow.Horses.S04E03.720p")!!["season"])
    }

    @Test
    fun anythingAsTitleTakesTheNameFromTheTorrent() {
        val b = build("[Grp] Some Show - 07 (1080p)") { p ->
            p.indices.forEach { this[it] = Pick(Role.Ignore) }
            this[0] = Pick(Role.Fixed); this[1] = Pick(Role.Title, How.Any); this[2] = Pick(Role.Title, How.Any); this[3] = Pick(Role.Episode, How.Any)
        }
        assertEquals("{title}", b.template)
        assertEquals("Another Long Show", groups(b, "[Grp] Another Long Show - 112 (720p)")!!["title"])
    }

    @Test
    fun aTitleOfSeveralWordsMatchesOneWay() {
        val title = Pick(Role.Title)
        val picks = listOf(title, title, Pick(Role.Ignore), Pick(Role.Fixed))
        assertEquals(listOf(How.Any, How.Any, How.Exact, How.Exact), PatternBuilder.set(picks, 1, title.copy(how = How.Any)).map { it.how })
        assertEquals(title.copy(how = How.Any), PatternBuilder.set(listOf(title.copy(how = How.Any), Pick(Role.Ignore)), 1, title)[1])
        assertEquals(Pick(Role.Year, How.Any), PatternBuilder.set(picks, 2, Pick(Role.Year, How.Any))[2])
    }

    @Test
    fun awkwardPicksStillMatchTheirOwnName() {
        build(office) { this[0] = Pick(Role.Fixed, How.Optional) }
        build(office) { p -> p.indices.forEach { this[it] = Pick(Role.Fixed, How.Any) } }
        build(office) { p -> p.indices.forEach { this[it] = Pick(Role.Ignore) }; this[p.lastIndex] = Pick(Role.Custom, How.Exact, "group") }
        build("What.If...?.S01E01.C++.{x}.1080p") { p -> p.indices.forEach { this[it] = Pick(Role.Fixed) } }
        assertNull(PatternBuilder.build(PatternBuilder.pieces(office), PatternBuilder.pieces(office).map { Pick(Role.Ignore) }))
    }
}

package app.softfog.tbdm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleTestTest {
    private val pattern = """(?i)^(?<title>The[ ._-]+Office)(?:[ ._()\[\]\-]+US)?[ ._()\[\]\-]+S(?<season>\d{1,2})E(?<episode>\d{1,4})"""
    private val rule = ShowRule(2, pattern, "The Office")
    private fun t(id: Long, name: String) = RuleTest.Torrent(id, name, listOf(Categorizer.Entry("$name/$name.mkv", 900_000_000)))
    private val library = listOf(
        t(1, "The.Office.US.S03E07.Branch.Closing.1080p"), t(2, "the_office_s04e01_fun_run_720p"),
        t(3, "The.Office.UK.S01E01.Downsize"), t(4, "Office.Space.1999.1080p"), t(5, "Dune.Part.Two.2024"),
    )

    @Test fun showsWhatMatchesWhereItGoesAndWhatComesClose() {
        val r = RuleTest.run(rule, listOf(rule), library)
        assertNull(r.error)
        assertEquals(2, r.matching)
        assertEquals(5, r.total)
        assertEquals(listOf("The Office/Season 04", "The Office/Season 03"), r.rows.sortedByDescending { it.torrentId }.map { it.folder })
        assertEquals(listOf(3L, 4L), r.close.map { it.torrentId })
        val row = r.rows.first { it.torrentId == 1L }
        assertEquals(listOf("title" to "The.Office", "season" to "03", "episode" to "07"), row.spans.map { it.group to row.name.substring(it.start, it.end) })
    }

    @Test fun markedNamesAreCheckedAlsoWhenTheyLeftTheLibrary() {
        val marked = rule.copy(examples = listOf(
            RuleExample("The.Office.UK.S01E01.Downsize", false), RuleExample("The Office S09E23 Finale", true), RuleExample("The.Office.2005.S01E01", true),
        ))
        val r = RuleTest.run(marked, listOf(marked), library)
        assertEquals(1, r.wrong)
        assertEquals("The.Office.2005.S01E01", r.rows.first().name)
        assertEquals(2, r.matching)
        assertFalse(r.close.any { it.torrentId == 3L })
    }

    @Test fun anEarlierRuleTakesItFirst() {
        val first = ShowRule(1, "(?i)office", "Offices")
        assertEquals(first, RuleTest.run(rule, listOf(first, rule), library).rows.first { it.torrentId == 1L }.earlier)
        assertNull(RuleTest.run(rule, listOf(rule, first), library).rows.first { it.torrentId == 1L }.earlier)
        // A new rule goes last.
        assertEquals(first, RuleTest.run(rule, listOf(first), library).rows.first { it.torrentId == 1L }.earlier)
    }

    @Test fun aMistakeIsNamedAndNothingRuns() {
        assertEquals("Character 5: This group is never closed; add )", RuleTest.run(rule.copy(pattern = "(?i)(abc"), emptyList(), library).error)
        assertTrue(RuleTest.run(rule.copy(pattern = " "), emptyList(), library).error!!.startsWith("Enter a pattern"))
    }

    @Test fun aTapMarksThenTurnsThenClears() {
        val one = RuleTest.mark(emptyList(), "a", true)
        assertEquals(listOf(RuleExample("a", true)), one)
        val two = RuleTest.mark(one, "a", true)
        assertEquals(listOf(RuleExample("a", false)), two)
        assertEquals(emptyList<RuleExample>(), RuleTest.mark(two, "a", true))
    }

    @Test fun savingAnEditKeepsTheOrder() {
        val rules = listOf(ShowRule(1, "a"), ShowRule(2, "b"), ShowRule(3, "c"))
        assertEquals(listOf("a", "x", "c"), ShowFolders.put(rules, ShowRule(2, "x")).map { it.pattern })
        assertEquals(listOf("a", "b", "c", "d"), ShowFolders.put(rules, ShowRule(4, "d")).map { it.pattern })
    }

    @Test fun rulesFromBeforeTheTesterStillLoad() {
        assertEquals(listOf(ShowRule(1, "a", "{title}")), ShowFolders.decodeRules("""[{"id":1,"pattern":"a","template":"{title}"}]"""))
        val marked = listOf(rule.copy(examples = listOf(RuleExample("n", false))))
        assertEquals(marked, ShowFolders.decodeRules(ShowFolders.encodeRules(marked)))
    }
}

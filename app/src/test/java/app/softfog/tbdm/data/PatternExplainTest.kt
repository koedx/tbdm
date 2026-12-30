package app.softfog.tbdm.data

import app.softfog.tbdm.IcuRegex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PatternExplainTest {
    private fun said(p: String) = PatternExplain.explain(p).also { assertNull(p, it.problem) }.parts.map { it.text to it.meaning }

    @Test
    fun saysWhatEachPartDoes() {
        assertEquals(
            listOf(
                "(?i)" to "Capital and small letters count as the same.",
                "^" to "The start of the name.",
                "(?<title>" to "Keeps what follows as {title}.",
                "The" to "The text \"The\".",
                "[ ._-]+" to "One of space, dot, underscore or dash, one or more times.",
                "Office" to "The text \"Office\".",
                ")?" to "Ends {title}, which may be missing.",
                "\\d{1,2}" to "A digit, 1 to 2 times.",
            ),
            said("""(?i)^(?<title>The[ ._-]+Office)?\d{1,2}"""),
        )
    }

    @Test
    fun aRepeatBelongsToTheLastCharacter() =
        assertEquals(listOf("colo" to "The text \"colo\".", "u?" to "The text \"u\", or nothing.", "r" to "The text \"r\"."), said("colou?r"))

    @Test
    fun partsCoverThePatternInOrder() {
        for (p in listOf(ShowFolders.autoPattern("The Office"), """(?i)(?:a|b\.)*?[^\]x-z]{2,}(?=\p{L})\Qa.b\E\bfoo$""", """(?<a>x)\k<a>(?<!y)z++""")) {
            val r = PatternExplain.explain(p)
            assertNull(p, r.problem)
            assertEquals(p, r.parts.joinToString("") { it.text })
        }
    }

    @Test
    fun namesTheMistakeAndItsPlace() {
        fun at(p: String) = PatternExplain.explain(p).problem?.at
        assertEquals(5, at("(?i)^(?<title>The[ ._-]+Office"))
        assertEquals(3, at("abc)"))
        assertEquals(1, at("a[bc"))
        assertEquals(0, at("*a"))
        assertEquals(1, at("a{b"))
        assertEquals(10, at("(a)(?<n>b)(?<n>c)"))
        assertEquals(1, at("a\\"))
    }

    @Test
    fun refusesWhatAndroidRefuses() {
        listOf("""\{([A-Za-z]+)}""", """[(){}]""", "a{", "x{a}", "[a--b]", "[]a]").forEach {
            assertNotNull(it, IcuRegex.problem(it))
            assertNotNull(it, PatternExplain.explain(it).problem)
        }
    }

    @Test
    fun findsWhereEachNamedGroupIs() {
        val p = "x(?<a>b(c)d)?(?<e>f)"
        assertEquals(listOf("a" to "(?<a>b(c)d)?", "e" to "(?<e>f)"), PatternExplain.explain(p).groupSpans.map { (n, s, e) -> n to p.substring(s, e) })
    }

    @Test
    fun onlyARepeatedGroupCanBlowUp() {
        for (p in listOf("(a|b)+", "(a?){30}", "(ab)*?", "(ab){2,}?")) assertTrue(p, PatternExplain.explain(p).repeatsGroup)
        for (p in listOf("(ab)?", "(ab)??", ".*a+", ShowFolders.autoPattern("The Office"))) assertTrue(p, !PatternExplain.explain(p).repeatsGroup)
    }

    @Test
    fun findsARepeatInsideARepeat() {
        assertEquals("(a+)+", PatternExplain.explain("x(a+)+y").nested?.text)
        assertEquals("(?:(b*)c)*", PatternExplain.explain("(?:(b*)c)*").nested?.text)
        assertNull(PatternExplain.explain("(a+)?(b{1,3})+(c++)+").nested)
    }
}

class PatternSpeedTest {
    /** An engine whose cost doubles with each character after the start, on a made-up clock. */
    @Test
    fun stopsAtTheFirstSlowNameWhileTriesAreShort() {
        var now = 0L
        var longest = 0L
        val name = PatternSpeed.slowName(listOf("", "The Office"), { now }) {
            val cost = if (it.startsWith("The Office")) 100L shl (it.length - 10).coerceAtMost(40) else 100L
            now += cost; longest = maxOf(longest, cost)
        }
        assertTrue(name!!.startsWith("The Office"))
        assertTrue("longest try $longest ns", longest < 1_000_000_000L)
    }

    @Test
    fun oneSlowTryIsNotASlowPattern() {
        var now = 0L
        var tries = 0
        assertNull(PatternSpeed.slowName(listOf(""), { now }) { now += if (++tries == 5) 50_000_000L else 100L })
    }

    @Test
    fun aFailingEngineCountsAsSlow() {
        assertNotNull(PatternSpeed.slowName(listOf(""), { 0L }) { if (it.length > 100) throw StackOverflowError() })
    }

    /** A real pattern whose time doubles on the JVM too: found within moments, not run to the end. */
    @Test(timeout = 20_000)
    fun aRealSlowPatternIsCaught() {
        val p = """^The Office (?:(a|aa)+)+$"""
        val name = "The Office " + "a".repeat(200) + "!"
        assertNotNull(PatternSpeed.slowName(Regex(p), listOf(name)))
        val r = RuleTest.run(ShowRule(1, p, "X"), emptyList(), listOf(RuleTest.Torrent(1, name, emptyList())))
        assertTrue(r.error, r.slow)
    }

    @Test
    fun ordinaryRulesAreFast() {
        val p = ShowFolders.autoPattern("The Office")
        assertNull(PatternSpeed.slowName(Regex(p), listOf("The.Office.2005.S03E07.Branch.Closing.1080p")))
    }
}

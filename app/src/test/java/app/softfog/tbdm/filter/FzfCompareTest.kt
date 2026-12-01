package app.softfog.tbdm.filter

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Compares the port with real fzf's output, captured on the tablet by
 * `tools/fzf-compare.fish` into `fzf/expected.txt`. Skipped until that file exists.
 */
class FzfCompareTest {
    private fun resource(name: String): String? = javaClass.classLoader?.getResource("fzf/$name")?.readText()

    @Test fun `matches real fzf ranking`() {
        val expected = resource("expected.txt")
        assumeTrue("fzf/expected.txt not captured yet", expected != null)
        val paths = resource("paths.txt")!!.lines().filter { it.isNotEmpty() }
        val blocks = LinkedHashMap<String, MutableList<String>>()
        var current: MutableList<String>? = null
        for (line in expected!!.lines()) {
            when {
                line.startsWith("## ") -> current = mutableListOf<String>().also { blocks[line.removePrefix("## ")] = it }
                line.startsWith("#") || line.isEmpty() -> Unit
                else -> current?.add(line)
            }
        }
        val mismatches = blocks.mapNotNull { (q, want) ->
            val query = Query.parse(q)
            val got = paths.mapIndexedNotNull { i, p -> query.rank(p, i)?.let { p to it } }.sortedBy { it.second }.map { it.first }
            if (got == want) null else "query '$q'\n  fzf:  $want\n  port: $got"
        }
        assertEquals("", mismatches.joinToString("\n"))
    }
}

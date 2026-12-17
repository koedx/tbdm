package app.softfog.tbdm.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regex literals must compile on Android too (D-134). Android's `java.util.regex` is ICU's engine,
 * which rejects a bare `{` or `}` that isn't part of a `{n,m}` quantifier; the JVM running these
 * tests accepts them, so a pattern like `\{(\w+)}` passes here and crashes on the device.
 */
class AndroidRegexTest {
    @Test
    fun regexLiteralsEscapeLiteralBraces() {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        val literal = Regex("(?:Regex|toRegex|Pattern\\.compile)\\(\\s*(?:\"\"\"([\\s\\S]*?)\"\"\"|\"((?:[^\"\\\\]|\\\\.)*)\")")
        val hits = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            literal.findAll(f.readText()).mapNotNull { m ->
                val raw = m.groups[1]?.value
                val pattern = raw ?: m.groupValues[2].replace("\\\\", "\\")
                if (raw == null && "\${" in m.groupValues[2]) return@mapNotNull null
                bareBrace(pattern)?.let { "${f.relativeTo(root)}: $pattern (at $it)" }
            }
        }.toList()
        assertTrue("Escape literal braces as \\{ and \\} (D-134):\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test
    fun detectsWhatIcuRejects() {
        // The two patterns that crashed 0.7.20 at startup, checked against ICU 74's uregex_open.
        assertEquals(13, bareBrace("""\{([A-Za-z]+)}"""))
        assertEquals(20, bareBrace("""\(\s*\)|\[\s*]|\{\s*}"""))
        assertEquals(null, bareBrace("""\{([A-Za-z]+)\}"""))
        assertEquals(null, bareBrace("""\bS(\d{1,2})[ ._-]?E(\d{1,3})x{2,}"""))
        assertEquals(null, bareBrace("""[\[\](){}]"""))
        assertEquals(null, bareBrace("""\p{L}+\x{263A}"""))
    }

    /** The index of the first `{` or `}` outside a character class that isn't an escaped brace or a quantifier; null if none. */
    private fun bareBrace(p: String): Int? {
        var i = 0
        var inClass = false
        while (i < p.length) {
            val c = p[i]
            when {
                c == '\\' -> {
                    i++
                    // \p{L}, \P{Lu}, \N{name}, \x{263A}: the braces belong to the escape.
                    if (p.getOrNull(i) in setOf('p', 'P', 'N', 'x') && p.getOrNull(i + 1) == '{') i = p.indexOf('}', i).takeIf { it >= 0 } ?: return i
                }
                inClass -> if (c == ']') inClass = false
                c == '[' -> { inClass = true; if (p.getOrNull(i + 1) == '^') i++; if (p.getOrNull(i + 1) == ']') i++ }
                c == '{' -> {
                    val q = Regex("""\{\d+(,\d*)?\}""").find(p, i)?.takeIf { it.range.first == i } ?: return i
                    i = q.range.last
                }
                c == '}' -> return i
            }
            i++
        }
        return null
    }
}

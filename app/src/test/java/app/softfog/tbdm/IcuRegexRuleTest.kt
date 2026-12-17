package app.softfog.tbdm

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android compiles regular expressions with ICU, which is stricter than `java.util.regex`, the
 * engine these unit tests run on (D-134). The JVM reads a stray `}` as a literal; ICU refuses the
 * pattern, so 0.7.20's `\{([A-Za-z]+)}` passed every test and crashed the app on launch. This
 * scans every regex literal in the app's sources for syntax that ICU rejects or reads differently:
 * - `{` or `}` that isn't part of a `{n}`, `{n,}` or `{n,m}` quantifier, outside or inside `[...]`
 * - `--` inside `[...]` (a set difference in ICU, two dashes on the JVM)
 * - `]` first in a class, and `\p{java...}` classes (JVM-only)
 * Escape the character (`\{`, `\}`, `\-`, `\]`) to fix a hit.
 */
class IcuRegexRuleTest {
    @Test
    fun appRegexesAreIcuSafe() {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        var scanned = 0
        val hits = root.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.flatMap { f ->
            IcuRegex.literalsIn(f.readText()).mapNotNull { (line, pattern) ->
                scanned++
                IcuRegex.problem(pattern)?.let { "${f.relativeTo(root)}:$line: $it in `$pattern`" }
            }
        }.toList()
        assertTrue("Found only $scanned regex literals; the scanner no longer finds them", scanned >= 30)
        assertTrue("Regexes Android's ICU engine rejects or reads differently (D-134):\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test
    fun checkerCatchesWhatCrashedOnAndroid() {
        assertNotNull(IcuRegex.problem("""\{([A-Za-z]+)}"""))
        assertNotNull(IcuRegex.problem("""\(\s*\)|\{\s*}"""))
        assertNotNull(IcuRegex.problem("""[\[\](){}]"""))
        assertNotNull(IcuRegex.problem("""a{"""))
        assertNotNull(IcuRegex.problem("""x{a}"""))
        assertNotNull(IcuRegex.problem("""[a--b]"""))
        assertNotNull(IcuRegex.problem("""[]a]"""))
        assertNotNull(IcuRegex.problem("""\p{javaLowerCase}"""))
    }

    @Test
    fun checkerAcceptsWhatIcuAccepts() {
        listOf(
            """\{([A-Za-z]+)\}""", """[\[\]()\{\}]""", """\d{1,2}""", """\d{3}""", """a{2,}""", """\p{L}+""",
            """\P{Lu}""", """\x{41}""", """[._\-\s]+""", """[ .-]""", """[^\]]""", """\Q{}\E""", """(?<![\w.])x""",
        ).forEach { assertNull(it, IcuRegex.problem(it)) }
    }

    @Test
    fun literalsAreReadFromKotlinSource() {
        val src = "val a = Regex(\"\"\"\\{x}\"\"\")\nval b =\n  Regex(\n    \"\\\\d{2}\\\"\")\nval c = \"[a-z]\".toRegex()\nval d = Regex(name)\n"
        assertEquals(listOf(1 to """\{x}""", 4 to """\d{2}"""", 5 to "[a-z]"), IcuRegex.literalsIn(src))
    }
}

/** A small reader for regex literals in Kotlin source and a checker for ICU-only syntax rules. */
object IcuRegex {
    private val call = Regex("""(?:\bRegex|Pattern\.compile|\.matches)\(\s*""")
    private val toRegex = Regex("(\"\"\"[\\s\\S]*?\"\"\"|\"(?:[^\"\\\\\\n]|\\\\.)*\")\\s*\\.toRegex\\(")
    private val quantifier = Regex("""\{\d+(,\d*)?\}""")

    /** Each literal passed to `Regex(…)`, `Pattern.compile(…)`, `.matches(…)` or `.toRegex()`, with its line. */
    fun literalsIn(src: String): List<Pair<Int, String>> {
        val found = sortedMapOf<Int, String>()
        call.findAll(src).forEach { m -> read(src, m.range.last + 1)?.let { found[m.range.last + 1] = it } }
        toRegex.findAll(src).forEach { m -> read(src, m.range.first)?.let { found[m.range.first] = it } }
        return found.map { (at, p) -> src.substring(0, at).count { it == '\n' } + 1 to p }
    }

    /** The string literal at [at], as the program sees it; null if it isn't a plain literal. */
    private fun read(src: String, at: Int): String? {
        if (src.startsWith("\"\"\"", at)) {
            var end = src.indexOf("\"\"\"", at + 3)
            if (end < 0) return null
            while (end + 3 < src.length && src[end + 3] == '"') end++
            val body = src.substring(at + 3, end).replace("\${'$'}", "$")
            return if (Regex("""\$[{A-Za-z_]""").containsMatchIn(body)) null else body
        }
        if (at >= src.length || src[at] != '"') return null
        val out = StringBuilder()
        var i = at + 1
        while (i < src.length && src[i] != '"') {
            val c = src[i]
            if (c == '\n') return null
            if (c == '$' && i + 1 < src.length && (src[i + 1] == '{' || src[i + 1].isLetter())) return null
            if (c != '\\') { out.append(c); i++; continue }
            val n = src.getOrNull(i + 1) ?: return null
            when (n) {
                'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r'); 'b' -> out.append('\b')
                'u' -> { out.append(src.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 }
                else -> out.append(n)
            }
            i += 2
        }
        return if (i < src.length) out.toString() else null
    }

    /** What ICU would reject or read differently in [p], or null when it's fine. */
    fun problem(p: String): String? {
        var i = 0
        var depth = 0
        while (i < p.length) {
            val c = p[i]
            when {
                c == '\\' -> {
                    val n = p.getOrNull(i + 1) ?: return "trailing backslash"
                    if (n == 'Q') {
                        val e = p.indexOf("\\E", i + 2)
                        i = if (e < 0) p.length else e + 2
                        continue
                    }
                    if (n in "pPNx" && p.getOrNull(i + 2) == '{') {
                        val e = p.indexOf('}', i + 3)
                        if (e < 0) return "unclosed \\$n{ at $i"
                        if (p.substring(i + 3, e).startsWith("java")) return "JVM-only class \\$n{${p.substring(i + 3, e)}} at $i"
                        i = e + 1
                        continue
                    }
                    i += 2
                    continue
                }
                depth > 0 && (c == '{' || c == '}') -> return "unescaped $c in a character class at $i"
                depth > 0 && c == '-' && p.getOrNull(i + 1) == '-' -> return "-- in a character class at $i"
                depth > 0 && c == '[' -> { depth++; i++; continue }
                depth > 0 && c == ']' -> { depth--; i++; continue }
                depth > 0 -> { i++; continue }
                c == '[' -> {
                    depth = 1
                    i++
                    if (p.getOrNull(i) == '^') i++
                    if (p.getOrNull(i) == ']') return "] first in a character class at $i"
                    continue
                }
                c == '{' -> {
                    val q = quantifier.matchAt(p, i) ?: return "unescaped { at $i"
                    i = q.range.last + 1
                    continue
                }
                c == '}' -> return "unescaped } at $i"
                else -> i++
            }
        }
        return null
    }
}

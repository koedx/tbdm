package app.softfog.tbdm.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Glyphs are welcome when consistent and unambiguous (D-088, D-106, spec 14-ui-conventions.md,
 * Glyphs). The text glyphs whose download-state meanings were retired (✓ saved or finished,
 * ↓ queued, ✗ failed) stay out of UI strings until the spec's table gives one a new, single
 * meaning; then drop it from [banned].
 */
class GlyphRuleTest {
    private val banned = listOf('✓', '✔', '↓', '✗', '✘')
    private val literal = Regex(""""(?:[^"\\]|\\.)*"""")

    @Test
    fun noStateGlyphsInUiStrings() {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        val hits = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().withIndex().mapNotNull { (i, line) ->
                val t = line.trimStart()
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) return@mapNotNull null
                val code = line.substringBefore(" // ")
                literal.findAll(code).firstOrNull { m -> m.value.any { it in banned } }?.let { "${f.relativeTo(root)}:${i + 1}: ${t.take(100)}" }
            }
        }.toList()
        assertTrue("State glyphs in UI strings (use the spec's icon or words):\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}

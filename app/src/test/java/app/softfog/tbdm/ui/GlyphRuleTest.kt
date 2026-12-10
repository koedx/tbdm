package app.softfog.tbdm.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One glyph per state (D-088, spec 14-ui-conventions.md, Glyphs): states are shown with the icons
 * in the spec's table or in words. Text glyphs that once doubled for a state (✓ saved or finished,
 * ↓ queued, ✗ failed) must not come back in a UI string. To add a glyph, add it to the spec's table
 * first, then here if it needs guarding.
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

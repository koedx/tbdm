package app.softfog.tbdm.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * No silent Copy (D-140): every copy goes through `Copy.text`, which confirms it (a toast on
 * Android 12L and lower, the system's own confirmation on 13 and later) and says why it failed.
 * Screens never write to the clipboard themselves.
 */
class CopyRuleTest {
    @Test
    fun everyCopyGivesFeedback() {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        val hits = root.walkTopDown().filter { it.extension == "kt" && it.name != "Copy.kt" }.flatMap { f ->
            f.readLines().withIndex().mapNotNull { (i, line) ->
                val code = line.substringBefore("//")
                val bad = "setPrimaryClip(" in code || Regex("""[Cc]lipboard\w*\.setText\(""").containsMatchIn(code) || "setClipEntry(" in code
                if (bad) "${f.relativeTo(root)}:${i + 1}: ${line.trim().take(100)}" else null
            }
        }.toList()
        assertTrue("Copy through ui/common/Copy.text so it says it worked (D-140):\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}

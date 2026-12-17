package app.softfog.tbdm.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every snackbar can be swiped away and is short (D-130): screens use `TbSnackbarHost` and
 * `offerUndo`, never Compose's `SnackbarHost` or a long duration.
 */
class SnackbarRuleTest {
    @Test
    fun screensUseTheSwipeableHost() {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        val hits = root.walkTopDown().filter { it.extension == "kt" && it.name != "TbSnackbar.kt" }.flatMap { f ->
            f.readLines().withIndex().mapNotNull { (i, line) ->
                val code = line.substringBefore("//")
                val bad = Regex("""(?<![\w.])SnackbarHost\(""").containsMatchIn(code) ||
                    "SnackbarDuration.Long" in code || "SnackbarDuration.Indefinite" in code ||
                    ("showSnackbar(" in code && "actionLabel" in code)
                if (bad) "${f.relativeTo(root)}:${i + 1}: ${line.trim().take(100)}" else null
            }
        }.toList()
        assertTrue("Use TbSnackbarHost / offerUndo (D-130):\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}

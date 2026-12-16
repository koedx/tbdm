package app.softfog.tbdm.data

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Saved, Watched and History are their own records (D-130): Transfers tracks jobs, History what was
 * downloaded, Saved where copies live. Clearing Transfers, removing a job or a torrent, a run or a
 * refresh never deletes a saved record, a Watched mark or a History entry; only the user's own
 * Forget, Remove place and Clear watched do, through [SavedController][app.softfog.tbdm.ui.saved.SavedController].
 *
 * This guards it by source: the calls that delete those rows may appear only in the database layer,
 * the Saved controller and the session mirror (which copies a host's rows); anywhere else only the
 * user's Clear watched (`saved.clearWatched(`) may.
 */
class CatalogIndependenceTest {
    private val deleting = Regex(
        """\b(deleteSaved|deleteSavedOn|forgetSaved|clearSaved|dropSaved|deleteEndpoint|clearWatched|dropWatched|clearJournal|dropJournal|deleteJournal)\s*\(|DELETE FROM (saved_file|watched|download_journal|endpoint)\b""",
    )
    private val allowed = setOf(
        "data/LibraryDb.kt", "data/AccountLibrary.kt", "data/LibraryRepository.kt",
        "ui/saved/SavedController.kt",
        "remote/Sync.kt", "remote/Protocol.kt", "remote/SessionParity.kt", "remote/SessionController.kt",
    )

    @Test
    fun onlyTheUserDeletesCatalogRows() {
        val root = listOf(File("src/main/java/app/softfog/tbdm"), File("app/src/main/java/app/softfog/tbdm")).first { it.isDirectory }
        val hits = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            val rel = f.relativeTo(root).path.replace('\\', '/')
            if (rel in allowed) emptySequence()
            else f.readLines().withIndex().asSequence().mapNotNull { (i, line) ->
                val t = line.trimStart()
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) return@mapNotNull null
                val code = line.substringBefore(" // ").replace("saved.clearWatched(", "")
                if (deleting.containsMatchIn(code)) "$rel:${i + 1}: ${t.take(100)}" else null
            }
        }.toList()
        assertTrue("Saved, Watched or History rows deleted outside the user's own actions (D-130):\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}

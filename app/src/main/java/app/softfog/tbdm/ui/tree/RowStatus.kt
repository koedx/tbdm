package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.SavedState
import app.softfog.tbdm.download.formatBytes

/**
 * A Library row's status line (D-087, D-123, spec 05-tree-ui.md, Row anatomy): what TBxDM did
 * with the item on this device (or the session's host), in words, each piece with at most one
 * leading glyph. Line 1 above it holds only TorBox's facts. Pure, so it is unit-tested.
 */
object RowStatus {
    /** The glyph before a piece, drawn by the screen (spec 14's glyph table). */
    sealed interface Lead {
        /** Where the saved copies are: [kinds] is a mask of storage kinds; [away] when none is visible now. */
        data class Storage(val kinds: Int, val away: Boolean) : Lead
        /**
         * `help_outline` (?), tertiary: a saved copy isn't where it was recorded on a storage that is
         * attached (D-131). The catalog's status, not an error: Relink is offered, never required.
         */
        data object NotFound : Lead
        /** The `visibility` eye: [all] filled, else outlined. */
        data class Watched(val all: Boolean) : Lead
        /** `cloud_upload`: a change made while a session's host was away, not sent yet (D-124). */
        data object Staged : Lead
    }

    /**
     * One piece of the status line. [problem] pieces (a download that needs you) show in the error
     * colour, [notFound] ones in the tertiary colour (D-131); [relink] pieces open Relink when tapped.
     */
    data class Part(val text: String, val lead: Lead? = null, val problem: Boolean = false, val relink: Boolean = false, val notFound: Boolean = false)

    fun parts(row: TreeRow): List<Part> = base(row) + listOfNotNull(
        when {
            row.stagedFiles == 0 -> null
            row.node is Node.File -> Part("waiting to send", Lead.Staged)
            else -> Part("waiting to send: ${row.stagedFiles}", Lead.Staged)
        },
    )

    private fun base(row: TreeRow): List<Part> {
        val node = row.node
        val watched = when {
            row.watchedFiles == 0 -> null
            node is Node.File -> Part("watched", Lead.Watched(true))
            row.allWatched -> Part("watched: all", Lead.Watched(true))
            else -> Part("watched: ${row.watchedFiles} of ${node.fileCount}", Lead.Watched(false))
        }
        if (node is Node.File) {
            val j = row.job
            val s = row.saved
            if (j != null && j.state != JobState.Completed) {
                val pct = if (j.size > 0) (j.bytes * 100 / j.size).toInt() else 0
                val p = when {
                    j.state == JobState.Queued && j.bytes == 0L -> Part("queued")
                    j.state == JobState.NeedsAttention -> Part("${j.state.label} · $pct%", problem = true)
                    else -> Part("${j.state.label} · $pct%")
                }
                return listOfNotNull(p, watched)
            }
            val saved = when {
                row.savedFiles > 0 -> Part(
                    if (s != null) "saved · ${s.endpoint}" else "saved",
                    Lead.Storage(row.savedKinds, away = row.awayFiles > 0),
                )
                s?.state == SavedState.Missing -> Part("not found · ${s.endpoint}", Lead.NotFound, relink = true, notFound = true)
                else -> null
            }
            return listOfNotNull(saved, watched)
        }
        val n = node.fileCount
        val queued = if (row.queuedFiles > 0) {
            val left = row.queuedSize - row.queuedSavedBytes
            val pct = if (left > 0) ((row.queuedDone - row.queuedSavedBytes).coerceAtLeast(0) * 100 / left).toInt() else 0
            Part("queued: ${row.queuedFiles} of $n · ${formatBytes(left)} left · $pct%")
        } else null
        val saved = if (row.savedFiles > 0) Part(
            "saved: ${if (row.savedFiles == n) "all $n" else "${row.savedFiles} of $n"} · ${formatBytes(row.savedBytes)}" +
                (if (row.awayFiles in 1 until row.savedFiles) " (${row.awayFiles} not attached)" else ""),
            Lead.Storage(row.savedKinds, away = row.awayFiles == row.savedFiles),
        ) else null
        val missing = if (row.missingFiles > 0) Part("not found: ${row.missingFiles}", Lead.NotFound, notFound = true) else null
        return listOfNotNull(queued, saved, missing, watched)
    }

    /** The ⊕/⊖ on the right (D-123): what it shows and whether it is tinted. */
    enum class Action { Add, AddPartial, Remove }

    fun action(row: TreeRow): Action {
        val n = row.node.fileCount
        val covered = row.queuedFiles + row.savedFiles
        return when {
            row.queuedFiles > 0 && covered >= n -> Action.Remove
            covered > 0 && covered < n -> Action.AddPartial
            else -> Action.Add
        }
    }
}

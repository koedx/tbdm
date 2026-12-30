package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.SavedPaths
import app.softfog.tbdm.data.StorageKind
import app.softfog.tbdm.ui.common.TBXDM_ROOT

/**
 * The details pane's breadcrumb (D-123, spec 09-storage.md): where an item goes, as one line of
 * path pieces grouped by what decides them, each group with a caption. Pure, so it is unit-tested.
 */
object Breadcrumb {
    enum class Kind {
        /** Storage and base folder: the destination (default folder or a rule). Tap: the destination dialog. */
        Destination,
        /** The sorting folder (D-066). Tap: Sort into. */
        Sorting,
        /** The show folder inside Shows/ (D-137). Tap: Show folder. */
        Show,
        /** The torrent's own folders and name, from TorBox. Nothing to change. */
        TorBox,
    }

    /**
     * One pill. For the destination, [home] means its first pieces stop at a storage's TBxDM root
     * (`Download/torbox`), drawn as ⌂ (Material `home`) instead of "torbox" (D-130); [pieces] then
     * hold the storage's name (left out for internal storage, whose glyph says it) and what is below.
     * [locked] draws a lock beside the caption: the sorting folder was fixed at the first download.
     */
    data class Group(val kind: Kind, val pieces: List<String>, val caption: String, val home: Boolean = false, val locked: Boolean = false, val empty: String = "") {
        /** What the pill says: its pieces, else why it has none (D-140). */
        val label: String get() = if (pieces.isNotEmpty()) pieces.joinToString(" › ") else empty.ifEmpty { if (kind == Kind.Show) "no show folder" else "no sorting folder" }
    }

    /**
     * The show group's caption and, when it has no folder, the reason its pill says instead of a
     * bare "no show folder" (D-140). [stored] is the torrent's row, [on] the One folder per show
     * setting, [started] whether any of its files has started. A row from before show folders
     * (no source) is "kept" only once files have started; otherwise it is decided anew, like none.
     */
    fun showReason(stored: app.softfog.tbdm.data.TorrentCategoryEntity?, on: Boolean, started: Boolean): Pair<String, String> {
        val open = stored?.show == null || (stored.legacyNone && !started)
        return when {
            open -> if (on) "auto" to "not detected" else "off" to "show folders off"
            stored!!.showSource == app.softfog.tbdm.data.ShowFolders.SOURCE_USER -> "set" to "own folder"
            stored.showSource == app.softfog.tbdm.data.ShowFolders.SOURCE_AUTO -> "auto" to "not detected"
            else -> "kept" to "kept as it was"
        }
    }

    /** The folder on disk that holds all of [files] (paths below the destination): what a folder's or torrent's row stands for. */
    fun commonFolder(files: List<String>): String? =
        files.map { it.split('/').dropLast(1) }.reduceOrNull { a, b -> a.zip(b).takeWhile { (x, y) -> x == y }.map { it.first } }?.joinToString("/")

    data class Crumbs(
        val groups: List<Group>,
        /** The full path on the device, for the long-press popup and Copy. */
        val fullPath: String,
        /** The destination's storage, for its glyph. */
        val storage: StorageKind,
    )

    /**
     * [base] is the resolved destination folder (absolute), [sortFolder] the sorting folder or null,
     * [itemPath] the item's TorBox path. [storageName] names the base's volume (its Saved endpoint
     * name) when known. [destinationCaption] and [sortCaption] say why each is so. When [sortable]
     * and there is no sorting folder, the sorting group has no pieces (shown as "no sorting folder",
     * still a tap target for Sort into) and adds nothing to the path.
     */
    /**
     * A storage's name made short for a pill (D-132): its size when the name has one ("32 GB SD
     * card" → "32G"), else its first word, at most 8 characters. The full name stays in Saved and
     * in the long-press popup.
     */
    fun shortName(name: String): String {
        Regex("""(\d+(?:[.,]\d+)?)\s*([GT])B\b""", RegexOption.IGNORE_CASE).find(name)?.let { m -> return m.groupValues[1] + m.groupValues[2].uppercase() }
        val first = name.trim().split(Regex("""[\s(]+""")).firstOrNull { it.isNotEmpty() } ?: name
        return if (first.length <= 8) first else first.take(7) + "…"
    }

    fun of(
        base: String,
        sortFolder: String?,
        itemPath: String,
        storageName: (volumeId: String) -> String?,
        destinationCaption: String,
        sortCaption: String,
        sortable: Boolean = sortFolder != null,
        primaryRoot: String = "/storage/emulated/0",
        sortLocked: Boolean = false,
        /** The show folder's pieces ("Severance (2022)", "Season 02"), empty for none; null: no show group (not in Shows). */
        show: List<String>? = null,
        showCaption: String = "",
        showLocked: Boolean = false,
        /** What the show pill says when [show] is empty (D-140). */
        showEmpty: String = "",
        /** A single episode in its season folder: TorBox's torrent folder is left out (D-137). */
        flat: Boolean = false,
        /**
         * The item's path on disk below the show or sorting folder, when known: it replaces
         * [itemPath], whose first folder is the torrent's display name and may not be on disk.
         */
        tidied: String? = null,
        /** Whether that path is tidied or renamed (D-142), for the caption. */
        retold: Boolean = tidied != null && tidied != itemPath.substringAfter('/'),
    ): Crumbs {
        val at = SavedPaths.locate(base, primaryRoot)
        val storage = when (at?.volumeId) { null -> StorageKind.Device; SavedPaths.PRIMARY -> StorageKind.Internal; else -> StorageKind.Card }
        var home = false
        val head = when {
            at == null -> base.trim('/').split('/').filter { it.isNotEmpty() }
            else -> {
                val name = shortName(storageName(at.volumeId) ?: if (at.volumeId == SavedPaths.PRIMARY) "Internal" else "SD ${at.volumeId.take(4)}")
                // Every storage's TBxDM root is Download/torbox (D-067), a default location: it shows
                // as ⌂ (D-130), and internal storage's name is left out there (its glyph says it).
                val r = at.relPath.trim('/')
                home = r == TBXDM_ROOT || r.startsWith("$TBXDM_ROOT/")
                if (home) listOfNotNull(name.takeUnless { at.volumeId == SavedPaths.PRIMARY }) + r.removePrefix(TBXDM_ROOT).split('/').filter { it.isNotEmpty() }
                else listOf(name) + r.split('/').filter { it.isNotEmpty() }
            }
        }
        // A flat single episode (D-137) has no torrent folder on disk: TorBox's names start below it.
        val torbox = tidied?.split('/')?.filter { it.isNotEmpty() } ?: itemPath.split('/').filter { it.isNotEmpty() }.let { if (flat && it.size > 1) it.drop(1) else it }
        val groups = listOfNotNull(
            Group(Kind.Destination, head, destinationCaption, home = home),
            if (sortFolder != null || sortable) Group(Kind.Sorting, listOfNotNull(sortFolder), sortCaption, locked = sortLocked && sortFolder != null) else null,
            show?.let { Group(Kind.Show, it, showCaption, locked = showLocked && it.isNotEmpty(), empty = showEmpty) },
            Group(Kind.TorBox, torbox, if (retold) "from TorBox, tidied" else "from TorBox"),
        ).filterNot { it.kind == Kind.TorBox && it.pieces.isEmpty() }
        val full = listOfNotNull(base.trimEnd('/'), sortFolder, show?.joinToString("/")?.takeIf { it.isNotEmpty() }, torbox.joinToString("/").takeIf { it.isNotEmpty() }).joinToString("/")
        return Crumbs(groups, full, storage)
    }
}

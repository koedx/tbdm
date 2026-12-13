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
        /** The torrent's own folders and name, from TorBox. Nothing to change. */
        TorBox,
    }

    data class Group(val kind: Kind, val pieces: List<String>, val caption: String)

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
    fun of(
        base: String,
        sortFolder: String?,
        itemPath: String,
        storageName: (volumeId: String) -> String?,
        destinationCaption: String,
        sortCaption: String,
        sortable: Boolean = sortFolder != null,
        primaryRoot: String = "/storage/emulated/0",
    ): Crumbs {
        val at = SavedPaths.locate(base, primaryRoot)
        val storage = when (at?.volumeId) { null -> StorageKind.Device; SavedPaths.PRIMARY -> StorageKind.Internal; else -> StorageKind.Card }
        val head = when {
            at == null -> base.trim('/').split('/').filter { it.isNotEmpty() }
            else -> {
                val name = storageName(at.volumeId) ?: if (at.volumeId == SavedPaths.PRIMARY) "Internal" else "SD card ${at.volumeId}"
                // Every storage's TBxDM root is Download/torbox (D-067): it shows as "torbox".
                val rel = at.relPath.let { r ->
                    when {
                        r == TBXDM_ROOT -> "torbox"
                        r.startsWith("$TBXDM_ROOT/") -> "torbox/" + r.removePrefix("$TBXDM_ROOT/")
                        else -> r
                    }
                }
                listOf(name) + rel.split('/').filter { it.isNotEmpty() }
            }
        }
        val groups = listOfNotNull(
            Group(Kind.Destination, head, destinationCaption),
            if (sortFolder != null || sortable) Group(Kind.Sorting, listOfNotNull(sortFolder), sortCaption) else null,
            Group(Kind.TorBox, itemPath.split('/').filter { it.isNotEmpty() }, "from TorBox"),
        )
        val full = listOfNotNull(base.trimEnd('/'), sortFolder, itemPath.trim('/')).joinToString("/")
        return Crumbs(groups, full, storage)
    }
}

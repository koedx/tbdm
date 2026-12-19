package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.SavedPaths
import app.softfog.tbdm.data.StorageKind
import app.softfog.tbdm.ui.common.TBXDM_ROOT

/**
 * The location line under a Completed row (D-138, spec 07-queue.md): where the file's folder is.
 * Short starts at the storage's TBxDM root, drawn as ⌂ as in the breadcrumb (D-130), or at the
 * storage's name elsewhere; the file name is left out, the row shows it. Pure, so it is unit-tested.
 */
object LocationLine {
    /** [storage] is the storage's name (null for internal storage at ⌂, its glyph says it); [pieces] follow ⌂ or the name. */
    data class Short(val kind: StorageKind, val storage: String?, val home: Boolean, val pieces: List<String>) {
        /** The folders after the storage's name and ⌂ (drawn as icons, as in the breadcrumb). */
        fun below(): String = pieces.joinToString(" › ")
    }

    /** [folder] in short form; [storageName] names a volume (its Saved endpoint name, made short). */
    fun short(folder: String, primaryRoot: String, storageName: (String) -> String?): Short {
        val at = SavedPaths.locate(folder, primaryRoot) ?: return Short(StorageKind.Device, null, false, folder.trim('/').split('/').filter { it.isNotEmpty() })
        val kind = if (at.volumeId == SavedPaths.PRIMARY) StorageKind.Internal else StorageKind.Card
        val name = if (kind == StorageKind.Internal) null else storageName(at.volumeId) ?: "SD ${at.volumeId.take(4)}"
        val rel = at.relPath.trim('/')
        val home = rel == TBXDM_ROOT || rel.startsWith("$TBXDM_ROOT/")
        val below = (if (home) rel.removePrefix(TBXDM_ROOT) else rel).split('/').filter { it.isNotEmpty() }
        return Short(kind, if (home) name else name ?: "Internal", home, below)
    }

    /**
     * A folder given relative to its storage's root ([relFolder], as Saved records hold it, D-140):
     * the same short form, for a storage that may not be attached now.
     */
    fun relative(kind: StorageKind, storage: String?, relFolder: String): Short {
        val rel = relFolder.trim('/')
        val home = rel == TBXDM_ROOT || rel.startsWith("$TBXDM_ROOT/")
        val below = (if (home) rel.removePrefix(TBXDM_ROOT) else rel).split('/').filter { it.isNotEmpty() }
        return Short(kind, storage, home, below)
    }

    /**
     * Which rows show their line: a row whose folder is the same as the row just above it in the
     * list leaves it out, as the reader already has it. [folders] are the rows' folders in list
     * order, null where a header or folder line breaks the run.
     */
    fun shown(folders: List<String?>): List<Boolean> = folders.mapIndexed { i, f -> f != null && (i == 0 || folders[i - 1] != f) }
}

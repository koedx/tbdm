package app.softfog.tbdm.data

import java.io.File

/*
 * Saved vs visible (D-063, spec 16-saved.md), as plain Kotlin with no Android types so it is
 * tested on the JVM. A file is saved when TBxDM recorded a finished copy at a known place; it is
 * visible when the app can see that copy now. Visibility is re-checked and never erases saved.
 */

/** Where a path lives: a volume ("primary" for internal storage, else a card's volume id) and the path below its root. */
data class VolumePath(val volumeId: String, val relPath: String)

/** What the app sees of one saved copy right now. Ordered best first. */
enum class SavedState(val label: String) {
    /** On a mounted endpoint, found with the right size. */
    Here("here"),
    /** Its endpoint isn't mounted (card swapped out) or is another device: expected, not an error. */
    Away("away"),
    /** Its endpoint is mounted but the file is gone or a different size: relink or forget. */
    Missing("missing"),
}

/** A file's best saved copy, for the tree and the Saved view: its state and the endpoint's name. */
data class SavedMark(val state: SavedState, val endpoint: String, val record: SavedFileEntity)

object SavedPaths {
    const val PRIMARY = "primary"

    /** How a file is matched across re-adds: the torrent's info hash, else its TorBox id. */
    fun torrentKey(hash: String?, torrentId: Long): String = hash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "id:$torrentId"

    /** The key of one file in [torrentKey]: TorBox path, as stored in saved and watched records. */
    fun fileKey(torrentKey: String, path: String) = "$torrentKey|$path"

    fun volumeEndpointId(volumeId: String) = "vol:$volumeId"

    /**
     * The volume and the path below its root, for an absolute [path]: `/storage/emulated/0/...` (or
     * [primaryRoot], `/sdcard/...`, `/storage/self/primary/...`) is internal storage;
     * `/storage/1A2B-3C4D/...` is that card. Null for anything else.
     */
    fun locate(path: String, primaryRoot: String = "/storage/emulated/0"): VolumePath? {
        val p = normalize(path)
        val prim = normalize(primaryRoot)
        fun under(root: String) = p == root || p.startsWith("$root/")
        fun rel(root: String) = p.removePrefix(root).trim('/')
        return when {
            under(prim) -> VolumePath(PRIMARY, rel(prim))
            under("/storage/emulated/0") -> VolumePath(PRIMARY, rel("/storage/emulated/0"))
            under("/sdcard") -> VolumePath(PRIMARY, rel("/sdcard"))
            under("/storage/self/primary") -> VolumePath(PRIMARY, rel("/storage/self/primary"))
            p.startsWith("/storage/") -> {
                val parts = p.removePrefix("/storage/").split('/')
                val id = parts.first()
                if (id.isEmpty() || id == "emulated" || id == "self") null
                else VolumePath(id, parts.drop(1).joinToString("/"))
            }
            else -> null
        }
    }

    private fun normalize(path: String): String = File(path).normalize().path.replace(Regex("/+"), "/").trimEnd('/').ifEmpty { "/" }

    /**
     * The state of one record: [roots] maps each mounted volume id to its root; [length] gives a
     * file's length, or null when it isn't a file. A device endpoint is always away.
     */
    fun state(record: SavedFileEntity, endpoint: EndpointEntity?, roots: Map<String, File>, length: (File) -> Long?): SavedState {
        val volume = endpoint?.volumeId ?: return SavedState.Away
        val root = roots[volume] ?: return SavedState.Away
        return if (length(File(root, record.relPath)) == record.size) SavedState.Here else SavedState.Missing
    }

    /** Each file's best copy (here before away before missing), by [fileKey]. */
    fun best(records: List<SavedFileEntity>, endpoints: Map<String, EndpointEntity>, states: Map<String, SavedState>): Map<String, SavedMark> {
        val out = HashMap<String, SavedMark>(records.size * 2)
        for (r in records) {
            val st = states[recordKey(r)] ?: continue
            val mark = SavedMark(st, endpoints[r.endpointId]?.name ?: r.endpointId, r)
            val k = fileKey(r.torrentKey, r.path)
            val cur = out[k]
            if (cur == null || st.ordinal < cur.state.ordinal) out[k] = mark
        }
        return out
    }

    /** The key of a record in the visibility map. */
    fun recordKey(r: SavedFileEntity) = "${r.endpointId}|${r.relPath}"

    /**
     * Relink's search (D-063): a file named [name] with [size] bytes at or below [folder]. Skips
     * hidden folders and the volume's `Android` folder, goes at most [maxDepth] levels down and
     * looks at no more than [limit] entries, so a whole card never stalls the app.
     */
    fun find(folder: File, name: String, size: Long, maxDepth: Int = 8, limit: Int = 50_000): File? {
        File(folder, name).takeIf { it.isFile && it.length() == size }?.let { return it }
        var seen = 0
        return folder.walkTopDown()
            .maxDepth(maxDepth)
            .onEnter { d -> d == folder || (!d.name.startsWith(".") && locate(d.path)?.relPath != "Android") }
            .takeWhile { seen++ < limit }
            .firstOrNull { it.isFile && it.name == name && it.length() == size }
    }
}

/** The Watched mark's key for one library file (D-063): same shape as saved records. */
fun watchedKey(w: WatchedEntity) = SavedPaths.fileKey(w.torrentKey, w.path)

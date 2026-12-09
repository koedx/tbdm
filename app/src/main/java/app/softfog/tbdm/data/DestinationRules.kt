package app.softfog.tbdm.data

/**
 * Where a file goes and why: [from] is the rule's path ("" = the whole torrent), or null for the
 * default. [base] is the rule's or default folder; [category] adds its sorting folder below it
 * (D-066), and [destination] is the two together: the file is at destination / TorBox path.
 */
data class Resolved(val base: String, val from: String?, val category: Category = Category.None) {
    val destination: String get() = category.folder?.let { base.trimEnd('/') + "/" + it } ?: base
}

/**
 * Destination rules (spec 09-storage.md, D-034): a rule on a torrent, a folder or a file; the
 * most specific one wins (file, nearest folder, torrent, default). Paths are tree paths ([TreePaths]).
 */
/** What the resolver needs of a rule; the database entity implements it. */
interface RuleLike {
    val torrentId: Long
    val relPath: String
    val destination: String
}

class RuleIndex(rules: List<RuleLike>) {
    private val byKey = HashMap<String, String>(rules.size * 2)

    init { for (r in rules) byKey[key(r.torrentId, r.relPath)] = r.destination }

    fun resolve(torrentId: Long, path: String, default: String): Resolved {
        var p = path
        while (true) {
            byKey[key(torrentId, p)]?.let { return Resolved(it, p) }
            val cut = p.lastIndexOf('/')
            if (cut < 0) break
            p = p.substring(0, cut)
        }
        byKey[key(torrentId, "")]?.let { return Resolved(it, "") }
        return Resolved(default, null)
    }

    /** The rule set exactly on this node, if any. */
    fun own(torrentId: Long, relPath: String): String? = byKey[key(torrentId, relPath)]

    private fun key(t: Long, p: String) = "$t|$p"
}

/**
 * A file's path as the tree shows it: torrent name / sub-folders / file, with TorBox's
 * leading torrent folder not doubled. Rules are keyed by this path, the same as `Node.path`.
 */
object TreePaths {
    fun of(torrentName: String, rawPath: String): String {
        var segments = rawPath.split('/').filter { it.isNotEmpty() }
        if (segments.size > 1 && segments.first() == torrentName) segments = segments.drop(1)
        return (listOf(torrentName) + segments).joinToString("/")
    }
}

/**
 * Which storage volume a destination is on, to add up the space needed per volume:
 * "/storage/emulated/0" for internal storage, "/storage/<id>" for a card, else the path itself.
 */
fun volumeKey(path: String): String {
    val parts = path.trim('/').split('/')
    return when {
        parts.size >= 3 && parts[0] == "storage" && parts[1] == "emulated" -> "/storage/emulated/${parts[2]}"
        parts.size >= 2 && parts[0] == "storage" -> "/storage/${parts[1]}"
        parts.size >= 3 && parts[0] == "sdcard" -> "/sdcard"
        else -> "/" + parts.firstOrNull().orEmpty()
    }
}

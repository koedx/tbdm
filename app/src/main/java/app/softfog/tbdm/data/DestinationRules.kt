package app.softfog.tbdm.data

/**
 * Where a file goes and why: [from] is the rule's path ("" = the whole torrent), or null for the
 * default. [base] is the rule's or default folder; [category] adds its sorting folder below it
 * (D-066), and [destination] is the two together: the file is at destination / TorBox path.
 */
data class Resolved(
    val base: String,
    val from: String?,
    val category: Category = Category.None,
    /** It goes to the default folder: no rule, or a [FOLLOW_DEFAULT] rule (D-070). */
    val followsDefault: Boolean = from == null,
    /** Its show folder inside `Shows/` (D-137), when [category] is Shows and the torrent has one. */
    val show: ShowPlace? = null,
    /** Tidy paths (D-142): each TorBox path of the torrent to its path below [destination]; null when not tidied. */
    val tidy: Map<String, String>? = null,
    /** Smart rename (D-143): each renamed file's TorBox path to the same path with its new name. */
    val renamed: Map<String, String>? = null,
) {
    /** The sorting folder (D-066) and the show folder (D-137) below [base]: the torrent's files go under it. */
    val destination: String get() {
        val sort = category.folder ?: return base
        val showPath = show?.takeIf { category == Category.Shows }?.folder
        return listOfNotNull(base.trimEnd('/'), sort, showPath).joinToString("/")
    }

    /** Whether TorBox's torrent folder is left out below [destination]: a single episode in its season folder (D-137). */
    val flat: Boolean get() = category == Category.Shows && show?.flat == true

    /**
     * The path below [destination] for a file whose TorBox path is [rawPath]: its tidied path
     * (D-142), else the path itself, or without its torrent folder when [flat].
     */
    fun below(rawPath: String): String = tidy?.get(rawPath) ?: (renamed?.get(rawPath) ?: rawPath).let { p -> if (flat && p.contains('/')) p.substringAfter('/') else p }

    /** Where the file whose TorBox path is [rawPath] lives. Every place that works out a file's location uses this. */
    fun file(rawPath: String): java.io.File = java.io.File(destination, below(rawPath))

    /**
     * At the default folder now: following it, or a folder the user picked that is the same path
     * (D-130). A pinned folder shows as its own only once the default moves elsewhere.
     */
    fun isDefault(default: String): Boolean = followsDefault || base.trimEnd('/') == default.trimEnd('/')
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

/**
 * A rule whose destination is [FOLLOW_DEFAULT] sends its node to the default download folder,
 * whatever that is now, overriding a rule further up (D-070: Move to… → Default folder).
 */
const val FOLLOW_DEFAULT = ""

class RuleIndex(rules: List<RuleLike>) {
    private val byKey = HashMap<String, String>(rules.size * 2)

    init { for (r in rules) byKey[key(r.torrentId, r.relPath)] = r.destination }

    fun resolve(torrentId: Long, path: String, default: String): Resolved {
        var p = path
        while (true) {
            byKey[key(torrentId, p)]?.let { return Resolved(it.ifEmpty { default }, p, followsDefault = it.isEmpty()) }
            val cut = p.lastIndexOf('/')
            if (cut < 0) break
            p = p.substring(0, cut)
        }
        byKey[key(torrentId, "")]?.let { return Resolved(it.ifEmpty { default }, "", followsDefault = it.isEmpty()) }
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
 * Downloading a saved file again (spec 09-storage.md): its old destination rule may still point at a
 * card that is out, often the pin a change of the default folder left on it (D-070). Such a file
 * would wait for a card the user has replaced, so it follows the default folder instead.
 */
object DownloadAgain {
    /** A file being queued: its tree path (rule key), and whether a saved copy of it is on record. */
    data class Item(val torrentId: Long, val treePath: String, val savedBefore: Boolean)

    /** A file that leaves the folder [from], whose storage isn't attached, for the default folder. */
    data class Released(val torrentId: Long, val treePath: String, val from: String)

    /**
     * Which of [items] get a [FOLLOW_DEFAULT] rule. A torrent's items go together: when one of them
     * was saved before, new files beside it don't stay behind on the missing card. A file with a
     * rule of its own goes too, saved record or not: that is the pin of an earlier download. Other
     * files keep a rule on their torrent or folder (the card may be put back), and nothing changes
     * while the default folder's own storage is out.
     */
    fun release(items: List<Item>, rules: RuleIndex, default: String, attached: (String) -> Boolean): List<Released> {
        val again = items.filter { it.savedBefore }.mapTo(HashSet()) { it.torrentId }
        if (items.isEmpty() || !attached(default)) return emptyList()
        val seen = HashMap<String, Boolean>()
        return items.filter { it.torrentId in again || !rules.own(it.torrentId, it.treePath).isNullOrEmpty() }.mapNotNull { i ->
            val r = rules.resolve(i.torrentId, i.treePath, default)
            if (r.followsDefault || seen.getOrPut(volumeKey(r.base)) { attached(r.base) }) null
            else Released(i.torrentId, i.treePath, r.base)
        }
    }

    /** For the log: the folders other than the default that [items] still go to after [released], each with how many files and why. */
    fun kept(items: List<Item>, released: List<Released>, rules: RuleIndex, default: String, attached: (String) -> Boolean): List<String> {
        val gone = released.mapTo(HashSet()) { it.torrentId to it.treePath }
        return items.filter { (it.torrentId to it.treePath) !in gone }
            .map { rules.resolve(it.torrentId, it.treePath, default) }.filter { !it.followsDefault }
            .groupingBy { it.base }.eachCount().map { (base, n) ->
                val why = when {
                    attached(base) -> "its storage is attached"
                    !attached(default) -> "its storage isn't attached, and neither is the default folder's"
                    else -> "its storage isn't attached, but these files were never saved and the rule is on their torrent or folder"
                }
                "$n file(s) keep their folder $base: $why"
            }
    }

    /** What the user is told; null when nothing was released. */
    fun message(released: List<Released>, default: String): String? {
        if (released.isEmpty()) return null
        val from = released.map { volumeKey(it.from) }.distinct()
        val n = if (released.size == 1) "1 file goes" else "${released.size} files go"
        return "$n to the default folder, $default: ${from.joinToString(" and ")} ${if (from.size == 1) "isn't" else "aren't"} attached"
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

package app.softfog.tbdm.ui.tree

/*
 * The library tree (spec 05-tree-ui.md), as plain Kotlin with no Android types, so it is
 * tested on the JVM. Built once per library change; expanding and collapsing only
 * re-flattens it.
 */

/** Input: one torrent. [createdAt] is epoch milliseconds (UTC). */
data class TreeTorrent(val id: Long, val name: String, val size: Long, val createdAt: Long?)

/** Input: one file. [path] is TorBox's `name`: torrent folder / sub-folders / file. */
data class TreeFile(val torrentId: Long, val fileId: Long, val path: String, val size: Long)

enum class RootOrder { Alpha, Newest }

sealed class Node {
    /** Stable across rebuilds: used for expansion state and list keys. */
    abstract val key: String
    abstract val name: String
    /** Path shown in the info pane: torrent folder / sub-folders / name. */
    abstract val path: String
    abstract val size: Long
    abstract val fileCount: Int

    class Torrent(
        val id: Long,
        override val name: String,
        val createdAt: Long?,
        val children: List<Node>,
    ) : Node() {
        override val key = "t$id"
        override val path get() = name
        override val size = children.sumOf { it.size }
        override val fileCount = children.sumOf { it.fileCount }
    }

    class Folder(
        override val key: String,
        override val name: String,
        override val path: String,
        val children: List<Node>,
    ) : Node() {
        override val size = children.sumOf { it.size }
        override val fileCount = children.sumOf { it.fileCount }
    }

    class File(
        val torrentId: Long,
        val fileId: Long,
        override val name: String,
        override val path: String,
        override val size: Long,
    ) : Node() {
        override val key = "f$torrentId:$fileId"
        override val fileCount = 1
    }
}

val Node.children: List<Node>
    get() = when (this) {
        is Node.Torrent -> children
        is Node.Folder -> children
        is Node.File -> emptyList()
    }

/** One visible line of the tree. */
data class TreeRow(val node: Node, val depth: Int, val expanded: Boolean)

object TreeBuilder {

    fun build(torrents: List<TreeTorrent>, files: List<TreeFile>, order: RootOrder): List<Node.Torrent> {
        val byTorrent = files.groupBy { it.torrentId }
        val roots = torrents.map { t -> Node.Torrent(t.id, t.name, t.createdAt, children(t, byTorrent[t.id].orEmpty())) }
        return when (order) {
            RootOrder.Alpha -> roots.sortedWith(compareBy(NaturalOrder) { it.name })
            RootOrder.Newest -> roots.sortedWith(compareByDescending<Node.Torrent> { it.createdAt ?: Long.MIN_VALUE }.thenBy(NaturalOrder) { it.name })
        }
    }

    /** Lines to draw: roots, plus the children of every expanded node, depth-first. */
    fun flatten(roots: List<Node>, expanded: Set<String>): List<TreeRow> {
        val out = ArrayList<TreeRow>()
        fun walk(node: Node, depth: Int) {
            val open = node.key in expanded
            out += TreeRow(node, depth, open)
            if (open) node.children.forEach { walk(it, depth + 1) }
        }
        roots.forEach { walk(it, 0) }
        return out
    }

    /** Keys of [node] and every folder below it: "expand all below". */
    fun allBelow(node: Node): Set<String> {
        val out = HashSet<String>()
        fun walk(n: Node) {
            if (n is Node.File) return
            out += n.key
            n.children.forEach(::walk)
        }
        walk(node)
        return out
    }

    private class Dir(val name: String, val path: String) {
        val dirs = LinkedHashMap<String, Dir>()
        val files = ArrayList<Node.File>()
    }

    private fun children(torrent: TreeTorrent, files: List<TreeFile>): List<Node> {
        val root = Dir(torrent.name, torrent.name)
        for (f in files) {
            var segments = f.path.split('/').filter { it.isNotEmpty() }
            // TorBox prefixes each file with the torrent folder; the root row already shows it.
            if (segments.size > 1 && segments.first() == torrent.name) segments = segments.drop(1)
            var dir = root
            for (segment in segments.dropLast(1)) {
                dir = dir.dirs.getOrPut(segment) { Dir(segment, "${dir.path}/$segment") }
            }
            val name = segments.lastOrNull() ?: f.path
            dir.files += Node.File(f.torrentId, f.fileId, name, "${dir.path}/$name", f.size)
        }
        return toNodes(torrent.id, root)
    }

    /** Sub-folders first, then files, each in natural order. */
    private fun toNodes(torrentId: Long, dir: Dir): List<Node> {
        val folders = dir.dirs.values
            .map { Node.Folder("d$torrentId:${it.path}", it.name, it.path, toNodes(torrentId, it)) }
            .sortedWith(compareBy(NaturalOrder) { it.name })
        val files = dir.files.sortedWith(compareBy(NaturalOrder) { it.name })
        return folders + files
    }
}

/**
 * Numeric-aware order: runs of digits compare by value, so 1 < 02 < 2 < 10. Equal values
 * put more leading zeros first (02 before 2). Text compares case-insensitively first.
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val ei = digitsEnd(a, i)
                val ej = digitsEnd(b, j)
                val na = a.substring(i, ei).trimStart('0')
                val nb = b.substring(j, ej).trimStart('0')
                // Compare values without overflow: longer (after zeros) is larger, else lexical.
                val byValue = if (na.length != nb.length) na.length - nb.length else na.compareTo(nb)
                if (byValue != 0) return byValue
                val zeros = (ej - j) - (ei - i) // more leading zeros sorts first
                if (zeros != 0) return zeros
                i = ei
                j = ej
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        return if (rest != 0) rest else a.compareTo(b)
    }

    private fun digitsEnd(s: String, from: Int): Int {
        var k = from
        while (k < s.length && s[k].isDigit()) k++
        return k
    }
}

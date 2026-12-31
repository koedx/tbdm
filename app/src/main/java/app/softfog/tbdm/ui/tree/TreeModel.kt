package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.filter.Rank

/*
 * The library tree (spec 05-tree-ui.md), as plain Kotlin with no Android types, so it is
 * tested on the JVM. Built once per library change; expanding and collapsing only
 * re-flattens it.
 */

/** Input: one torrent. [createdAt] is epoch milliseconds (UTC). */
data class TreeTorrent(val id: Long, val name: String, val size: Long, val createdAt: Long?, val cachedAt: Long? = null)

/** Input: one file. [path] is TorBox's `name`: torrent folder / sub-folders / file. */
data class TreeFile(val torrentId: Long, val fileId: Long, val path: String, val size: Long)

enum class RootOrder { Alpha, Newest }

/** What roots are sorted by (D-055): a field and a direction; tapping the active field again reverses it. */
enum class SortField(val label: String, val defaultDescending: Boolean) {
    Name("Name", false), Added("Date added", true), Size("Size", true)
}

data class Sort(val field: SortField = SortField.Added, val descending: Boolean = field.defaultDescending) {
    /** The menu's tap: the active field reverses, another field starts in its natural direction. */
    fun tapped(f: SortField) = if (f == field) copy(descending = !descending) else Sort(f)
}

sealed class Node {
    /** Stable across rebuilds: used for expansion state and list keys. */
    abstract val key: String
    abstract val name: String
    /** Path shown in the info pane: torrent folder / sub-folders / name. */
    abstract val path: String
    abstract val size: Long
    abstract val fileCount: Int

    /** For tap traces: ids only, never the name. */
    val traceId: String get() = when (this) {
        is Torrent -> "torrent $id"
        is File -> "torrent $torrentId, file $fileId"
        is Folder -> "a folder, $fileCount file(s)"
    }

    class Torrent(
        val id: Long,
        override val name: String,
        /** Added to this account (sort key for "new"). */
        val createdAt: Long?,
        val children: List<Node>,
        /** First cached by TorBox; info pane only. */
        val cachedAt: Long? = null,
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

/** The torrent a node belongs to (a folder's id is in its key, "d<torrent id>:<path>"). */
val Node.owningTorrentId: Long
    get() = when (this) {
        is Node.Torrent -> id
        is Node.File -> torrentId
        is Node.Folder -> key.substring(1).substringBefore(':').toLong()
    }

/** The path destination rules use for this node: "" for a whole torrent, else its tree path. */
val Node.ruleKey: String get() = if (this is Node.Torrent) "" else path

val Node.children: List<Node>
    get() = when (this) {
        is Node.Torrent -> children
        is Node.Folder -> children
        is Node.File -> emptyList()
    }

/**
 * One visible line of the tree. [marked] of [total] files below it (counting only visible
 * files while filtering) drive the tri-state checkbox.
 */
/** A queued file's progress: bytes on disk (live for the current file) and its state. */
data class JobProgress(val bytes: Long, val size: Long, val state: app.softfog.tbdm.data.JobState, val position: Int = 0)

data class TreeRow(
    val node: Node,
    val depth: Int,
    val expanded: Boolean,
    val marked: Int = 0,
    val total: Int = 0,
    /** Total size of the queued files at or below this row. */
    val queuedSize: Long = 0,
    /** Bytes on disk of those queued files. */
    val queuedDone: Long = 0,
    /** The job of a queued file row; null for folders and unqueued files. */
    val job: JobProgress? = null,
    /** Queued files at or below this row, and the first queue position among them (0 = none). */
    val queuedFiles: Int = 0,
    val firstPosition: Int = 0,
    /** Saved files at or below this row (here or away, D-063) and their bytes. */
    val savedFiles: Int = 0,
    val savedBytes: Long = 0,
    /** Of those, saved only where the app can't see them now (card out, another device). */
    val awayFiles: Int = 0,
    /** Saved files whose copy is gone from a mounted endpoint: relink or forget. */
    val missingFiles: Int = 0,
    /** Files marked watched at or below this row. */
    val watchedFiles: Int = 0,
    /** Bytes of completed jobs below: queued progress leaves them out. */
    val queuedSavedBytes: Long = 0,
    /** A file row's best saved copy, if any. */
    val saved: app.softfog.tbdm.data.SavedMark? = null,
    /** The kinds of place the saved files below are on, as a mask of [app.softfog.tbdm.data.StorageKind.bit] (D-123). */
    val savedKinds: Int = 0,
    /** Files below with a change waiting to be sent to a session's host (D-124). */
    val stagedFiles: Int = 0,
) {
    /** Progress of the queued files below (D-035); null when nothing below is queued. */
    val progress: Float? get() = if (queuedSize > 0) (queuedDone.toDouble() / queuedSize).toFloat().coerceIn(0f, 1f) else null

    /** The background fill: only while something is partly downloaded (D-055); finished rows show the badge instead. */
    val fill: Float? get() = progress?.takeIf { it > 0f && it < 1f && (job == null || job.state != app.softfog.tbdm.data.JobState.Completed) }

    /** Every file at or below is saved. */
    val allSaved: Boolean get() = total > 0 && savedFiles == node.fileCount

    /** Every file at or below is marked watched. */
    val allWatched: Boolean get() = node.fileCount > 0 && watchedFiles == node.fileCount

    val state: Mark get() = when {
        total == 0 || marked == 0 -> Mark.None
        marked == total -> Mark.All
        else -> Mark.Some
    }
}

enum class Mark { None, Some, All }

object TreeBuilder {

    fun build(torrents: List<TreeTorrent>, files: List<TreeFile>, order: RootOrder): List<Node.Torrent> =
        build(torrents, files, if (order == RootOrder.Alpha) Sort(SortField.Name) else Sort(SortField.Added))

    fun build(torrents: List<TreeTorrent>, files: List<TreeFile>, sort: Sort): List<Node.Torrent> {
        val byTorrent = files.groupBy { it.torrentId }
        val roots = torrents.map { t -> Node.Torrent(t.id, t.name, t.createdAt, children(t, byTorrent[t.id].orEmpty()), t.cachedAt) }
        val byName = compareBy<Node.Torrent, String>(NaturalOrder) { it.name }
        val primary: Comparator<Node.Torrent> = when (sort.field) {
            SortField.Name -> byName
            SortField.Added -> compareBy { it.createdAt ?: Long.MIN_VALUE }
            SortField.Size -> compareBy { it.size }
        }
        // Ties always fall back to name A–Z, whatever the direction.
        return roots.sortedWith((if (sort.descending) primary.reversed() else primary).then(byName))
    }

    /**
     * Lines to draw: roots, plus the children of every expanded node, depth-first, each with
     * its marked/total file counts and the progress of its queued files ([jobs], by file key).
     * [expanded] null means everything is expanded (filtering).
     */
    fun flatten(
        roots: List<Node>,
        expanded: Set<String>?,
        marked: Set<String> = emptySet(),
        jobs: Map<String, JobProgress> = emptyMap(),
        saved: Map<String, app.softfog.tbdm.data.SavedMark> = emptyMap(),
        watched: Set<String> = emptySet(),
        staged: Set<String> = emptySet(),
    ): List<TreeRow> {
        class Count(
            var marked: Int = 0, var total: Int = 0, var queuedSize: Long = 0, var queuedDone: Long = 0,
            var queuedFiles: Int = 0, var firstPosition: Int = 0, var savedFiles: Int = 0, var savedBytes: Long = 0,
            var awayFiles: Int = 0, var missingFiles: Int = 0, var watchedFiles: Int = 0, var queuedSavedBytes: Long = 0,
            var savedKinds: Int = 0, var stagedFiles: Int = 0,
        )
        val counts = HashMap<String, Count>()
        fun count(node: Node): Count = when (node) {
            is Node.File -> {
                val j = jobs[node.key]
                val done = j?.state == app.softfog.tbdm.data.JobState.Completed
                val mark = saved[node.key]
                val s = mark?.state
                val isSaved = isSaved(s, j)
                Count(
                    if (node.key in marked) 1 else 0, 1, j?.size ?: 0, j?.let { it.bytes.coerceIn(0, it.size) } ?: 0,
                    queuedFiles = if (j != null && !done) 1 else 0, firstPosition = if (j != null && j.state.pending) j.position else 0,
                    savedFiles = if (isSaved) 1 else 0, savedBytes = if (isSaved) node.size else 0,
                    awayFiles = if (isSaved && s == app.softfog.tbdm.data.SavedState.Away) 1 else 0,
                    missingFiles = if (!isSaved && s == app.softfog.tbdm.data.SavedState.Missing) 1 else 0,
                    watchedFiles = if (node.key in watched) 1 else 0,
                    queuedSavedBytes = if (done) j!!.size else 0,
                    // A finished job without a record yet is on this device's own storage.
                    savedKinds = if (!isSaved) 0 else (mark?.kind?.bit ?: app.softfog.tbdm.data.StorageKind.Internal.bit),
                    stagedFiles = if (node.key in staged) 1 else 0,
                )
            }
            else -> node.children.fold(Count()) { acc, child ->
                val c = count(child)
                acc.marked += c.marked; acc.total += c.total; acc.queuedSize += c.queuedSize; acc.queuedDone += c.queuedDone
                acc.queuedFiles += c.queuedFiles; acc.savedFiles += c.savedFiles; acc.savedBytes += c.savedBytes
                acc.awayFiles += c.awayFiles; acc.missingFiles += c.missingFiles; acc.watchedFiles += c.watchedFiles
                acc.queuedSavedBytes += c.queuedSavedBytes
                acc.savedKinds = acc.savedKinds or c.savedKinds
                acc.stagedFiles += c.stagedFiles
                if (c.firstPosition > 0 && (acc.firstPosition == 0 || c.firstPosition < acc.firstPosition)) acc.firstPosition = c.firstPosition
                acc
            }
        }.also { counts[node.key] = it }
        roots.forEach { count(it) }

        val out = ArrayList<TreeRow>()
        fun walk(node: Node, depth: Int) {
            val open = node !is Node.File && (expanded == null || node.key in expanded)
            val c = counts.getValue(node.key)
            out += TreeRow(
                node, depth, open, c.marked, c.total, c.queuedSize, c.queuedDone, if (node is Node.File) jobs[node.key] else null,
                c.queuedFiles, c.firstPosition, c.savedFiles, c.savedBytes,
                c.awayFiles, c.missingFiles, c.watchedFiles, c.queuedSavedBytes, if (node is Node.File) saved[node.key] else null,
                c.savedKinds, c.stagedFiles,
            )
            if (open) node.children.forEach { walk(it, depth + 1) }
        }
        roots.forEach { walk(it, 0) }
        return out
    }

    /**
     * Saved for the tree (D-063): a copy here or away; a completed job with no record yet (the
     * record follows from the run or the inference scan) counts too, unless its copy is missing.
     */
    fun isSaved(state: app.softfog.tbdm.data.SavedState?, job: JobProgress?): Boolean = when (state) {
        app.softfog.tbdm.data.SavedState.Here, app.softfog.tbdm.data.SavedState.Away -> true
        app.softfog.tbdm.data.SavedState.Missing -> false
        null -> job?.state == app.softfog.tbdm.data.JobState.Completed
    }

    /**
     * The tree with only the files [keep] accepts; folders and torrents left empty go too (Hide saved,
     * Hide watched, D-063). Order is kept.
     */
    fun prune(roots: List<Node.Torrent>, keep: (Node.File) -> Boolean): List<Node.Torrent> {
        fun walk(node: Node): Node? = when (node) {
            is Node.File -> node.takeIf(keep)
            is Node.Folder -> node.children.mapNotNull(::walk).let { k -> if (k.isEmpty()) null else if (k.size == node.children.size) node else Node.Folder(node.key, node.name, node.path, k) }
            is Node.Torrent -> node.children.mapNotNull(::walk).let { k -> if (k.isEmpty()) null else if (k.size == node.children.size) node else Node.Torrent(node.id, node.name, node.createdAt, k, node.cachedAt) }
        }
        return roots.mapNotNull { walk(it) as Node.Torrent? }
    }

    /** Keys of the nodes from a root down to the file [fileKey], the file's own included; empty if it isn't in [roots]. */
    fun ancestorKeys(roots: List<Node>, fileKey: String): Set<String> {
        val path = ArrayList<String>()
        fun walk(n: Node): Boolean {
            path += n.key
            if (n.key == fileKey) return true
            if (n !is Node.File && n.children.any(::walk)) return true
            path.removeAt(path.size - 1)
            return false
        }
        return if (roots.any(::walk)) path.toSet() else emptySet()
    }

    /**
     * The live bytes of the file downloading now, applied to the rows that show it: the file and
     * the folders above it (D-094). The rest of the tree isn't rebuilt every second.
     * [keys] = [ancestorKeys] of the file; [base] = its bytes the rows were built with.
     */
    fun withLive(rows: List<TreeRow>, keys: Set<String>, fileKey: String, base: Long, live: Long, size: Long): List<TreeRow> {
        val delta = live.coerceIn(0, size) - base.coerceIn(0, size)
        if (delta == 0L || keys.isEmpty()) return rows
        return rows.map { r ->
            when {
                r.node.key !in keys -> r
                r.node.key == fileKey -> r.copy(queuedDone = r.queuedDone + delta, job = r.job?.copy(bytes = live))
                else -> r.copy(queuedDone = r.queuedDone + delta)
            }
        }
    }

    /** Files below [node] in displayed order: what a folder mark appends to the queue. */
    fun filesUnder(node: Node): List<Node.File> {
        val out = ArrayList<Node.File>()
        fun walk(n: Node) { if (n is Node.File) out += n else n.children.forEach(::walk) }
        walk(node)
        return out
    }

    /**
     * The tree pruned to files that matched, each level sorted by rank: a folder ranks by its
     * best descendant, and folders and files interleave by rank (spec 06-filter.md).
     */
    fun filtered(roots: List<Node.Torrent>, ranks: Map<String, Rank>): List<Node.Torrent> {
        fun prune(node: Node): Pair<Node, Rank>? = when (node) {
            is Node.File -> ranks[node.key]?.let { node to it }
            is Node.Folder -> {
                val kept = node.children.mapNotNull(::prune).sortedBy { it.second }
                if (kept.isEmpty()) null else Node.Folder(node.key, node.name, node.path, kept.map { it.first }) to kept.first().second
            }
            is Node.Torrent -> {
                val kept = node.children.mapNotNull(::prune).sortedBy { it.second }
                if (kept.isEmpty()) null else Node.Torrent(node.id, node.name, node.createdAt, kept.map { it.first }, node.cachedAt) to kept.first().second
            }
        }
        return roots.mapNotNull(::prune).sortedBy { it.second }.map { it.first as Node.Torrent }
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

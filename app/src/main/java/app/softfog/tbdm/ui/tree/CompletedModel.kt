package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.Category
import app.softfog.tbdm.data.QueueItemEntity

/*
 * The Completed tab's views (D-090, spec 05-tree-ui.md, Transfers): sort by finish time or name,
 * flat or under folders, with or without category sections. Plain Kotlin, tested on the JVM.
 */

/** What Completed sorts by; tapping the active field again reverses it (the Library's pattern). */
enum class CompletedSortField(val label: String, val defaultDescending: Boolean) {
    Finished("Finished", true), Name("Name", false)
}

data class CompletedSort(val field: CompletedSortField = CompletedSortField.Finished, val descending: Boolean = field.defaultDescending) {
    fun tapped(f: CompletedSortField) = if (f == field) copy(descending = !descending) else CompletedSort(f)
}

/** The tab's view options; the default is a flat list, newest finished first, no sections. */
data class CompletedView(val sort: CompletedSort = CompletedSort(), val folders: Boolean = false, val categories: Boolean = false) {
    /** Stored in the profile's meta table, for example "Finished,1,0,0". */
    fun encode(): String = listOf(sort.field.name, flag(sort.descending), flag(folders), flag(categories)).joinToString(",")

    companion object {
        private fun flag(b: Boolean) = if (b) "1" else "0"

        fun decode(s: String?): CompletedView {
            val p = s?.split(',') ?: return CompletedView()
            val field = CompletedSortField.entries.firstOrNull { it.name == p.getOrNull(0) } ?: return CompletedView()
            return CompletedView(CompletedSort(field, p.getOrNull(1) == "1"), p.getOrNull(2) == "1", p.getOrNull(3) == "1")
        }
    }
}

/** Counts for a section header: "Movies · 3 torrents · 7 files · 41 GiB" (D-090, D-091). */
data class SectionInfo(
    val category: Category, val torrents: Int, val files: Int, val size: Long,
    /** Library sections only (D-130): saved and queued files below, with their bytes; 0 hides them. */
    val savedFiles: Int = 0, val savedBytes: Long = 0, val queuedFiles: Int = 0, val queuedBytes: Long = 0,
)

/** Category sections, in a fixed order; a torrent set to no sorting folder goes under Other. */
object Sections {
    /** A to Z by label, Other last as the catch-all (D-121). */
    val ORDER = listOf(Category.Audiobooks, Category.Movies, Category.Shows, Category.Other)

    fun of(c: Category?): Category = if (c == null || c == Category.None) Category.Other else c

    /**
     * Splits the Library's flat rows into sections by their torrent's category, keeping the row
     * order inside each. Counts cover the rows shown (filtered, chips applied). While [ranked]
     * (filtering), sections follow their best match: the order in which [rows], already ranked,
     * first reach each one (D-123); else [ORDER].
     */
    fun library(rows: List<TreeRow>, ranked: Boolean = false, categoryOf: (Long) -> Category?): List<Pair<SectionInfo, List<TreeRow>>> {
        val buckets = LinkedHashMap<Category, MutableList<TreeRow>>()
        var current: MutableList<TreeRow>? = null
        for (r in rows) {
            if (r.depth == 0) current = buckets.getOrPut(of(categoryOf(r.node.owningTorrentId))) { ArrayList() }
            current?.add(r)
        }
        return (if (ranked) buckets.keys.toList() else ORDER).mapNotNull { c ->
            buckets[c]?.let { list ->
                val roots = list.filter { it.depth == 0 }
                SectionInfo(
                    c, roots.size, roots.sumOf { it.node.fileCount }, roots.sumOf { it.node.size },
                    savedFiles = roots.sumOf { it.savedFiles }, savedBytes = roots.sumOf { it.savedBytes },
                    queuedFiles = roots.sumOf { it.queuedFiles }, queuedBytes = roots.sumOf { it.queuedSize },
                ) to list
            }
        }
    }
}

/** One finished job with what the views need: when it finished (UTC ISO), its torrent and category. */
data class CompletedJob(val item: QueueItemEntity, val finishedAt: String, val torrentName: String?, val category: Category)

/** A line of the Completed list. */
sealed interface CompletedLine {
    val key: String

    data class Header(val info: SectionInfo, val collapsed: Boolean) : CompletedLine {
        override val key get() = "h" + info.category.name
    }

    /** A torrent (depth 0) or a folder below it, with its files and their newest finish. */
    data class Folder(
        override val key: String, val name: String, val depth: Int, val files: Int, val size: Long,
        val newest: String, val expanded: Boolean,
    ) : CompletedLine

    data class File(val job: CompletedJob, val depth: Int) : CompletedLine {
        override val key get() = "c${job.item.torrentId}:${job.item.fileId}"
    }
}

object CompletedModel {

    /**
     * The lines to draw for [jobs] in [view]. [collapsedSections] and [collapsedFolders] (Folder
     * keys) are closed; everything else is open.
     */
    fun lines(
        jobs: List<CompletedJob>, view: CompletedView,
        collapsedSections: Set<Category> = emptySet(), collapsedFolders: Set<String> = emptySet(),
    ): List<CompletedLine> {
        if (!view.categories) return body(jobs, view, collapsedFolders)
        val byCategory = jobs.groupBy { Sections.of(it.category) }
        return Sections.ORDER.flatMap { c ->
            val list = byCategory[c] ?: return@flatMap emptyList()
            val info = SectionInfo(c, list.distinctBy { it.item.torrentId }.size, list.size, list.sumOf { it.item.size })
            val open = c !in collapsedSections
            listOf<CompletedLine>(CompletedLine.Header(info, !open)) + if (open) body(list, view, collapsedFolders) else emptyList()
        }
    }

    private fun body(jobs: List<CompletedJob>, view: CompletedView, collapsed: Set<String>): List<CompletedLine> =
        if (view.folders) tree(jobs, view.sort, collapsed) else sortFiles(jobs, view.sort).map { CompletedLine.File(it, 0) }

    private val byName = compareBy<CompletedJob, String>(NaturalOrder) { fileName(it.item.path) }

    private fun sortFiles(jobs: List<CompletedJob>, sort: CompletedSort): List<CompletedJob> {
        val primary = when (sort.field) {
            CompletedSortField.Finished -> compareBy<CompletedJob> { it.finishedAt }
            CompletedSortField.Name -> byName
        }
        // Ties fall back to name A–Z, whatever the direction (as in the Library).
        return jobs.sortedWith((if (sort.descending) primary.reversed() else primary).then(byName))
    }

    /** A folder while building: sub-folders by name, files. */
    private class Dir(val key: String, val name: String) {
        val dirs = LinkedHashMap<String, Dir>()
        val files = ArrayList<CompletedJob>()
        fun count(): Int = files.size + dirs.values.sumOf { it.count() }
        fun size(): Long = files.sumOf { it.item.size } + dirs.values.sumOf { it.size() }
        fun newest(): String = (files.map { it.finishedAt } + dirs.values.map { it.newest() }).maxOrNull() ?: ""
    }

    /** Files under their torrent and folders, like the Library; each level sorted by [sort]. */
    private fun tree(jobs: List<CompletedJob>, sort: CompletedSort, collapsed: Set<String>): List<CompletedLine> {
        val roots = LinkedHashMap<Long, Dir>()
        for (j in jobs) {
            val parts = j.item.path.split('/').filter { it.isNotEmpty() }
            val torrentName = j.torrentName ?: parts.firstOrNull() ?: "?"
            val root = roots.getOrPut(j.item.torrentId) { Dir("t${j.item.torrentId}", torrentName) }
            // TorBox paths start with the torrent's folder, which is the root row itself.
            val inner = if (parts.size > 1 && parts.first() == torrentName) parts.drop(1) else parts
            var dir = root
            for (seg in inner.dropLast(1)) dir = dir.dirs.getOrPut(seg) { Dir(dir.key + "/" + seg, seg) }
            dir.files += j
        }
        val out = ArrayList<CompletedLine>()
        fun folderOrder(list: Collection<Dir>): List<Dir> {
            val byDirName = compareBy<Dir, String>(NaturalOrder) { it.name }
            val primary = when (sort.field) {
                CompletedSortField.Finished -> compareBy<Dir> { it.newest() }
                CompletedSortField.Name -> byDirName
            }
            return list.sortedWith((if (sort.descending) primary.reversed() else primary).then(byDirName))
        }
        fun walk(d: Dir, depth: Int) {
            val open = d.key !in collapsed
            out += CompletedLine.Folder(d.key, d.name, depth, d.count(), d.size(), d.newest(), open)
            if (!open) return
            // Sub-folders first, then files, as in the Library.
            folderOrder(d.dirs.values).forEach { walk(it, depth + 1) }
            sortFiles(d.files, sort).forEach { out += CompletedLine.File(it, depth + 1) }
        }
        folderOrder(roots.values).forEach { walk(it, 0) }
        return out
    }

    private fun fileName(path: String) = path.substringAfterLast('/')
}

package app.softfog.tbdm.data

import app.softfog.tbdm.storage.Backend
import java.io.File
import java.io.IOException

/**
 * `tidy-names.txt`: which original name each tidied file had (spec 17-auto-sorting.md, Tidy paths).
 * One plain, tab-separated list per show folder (or sorting folder, such as Movies), so the names
 * can be read and restored without TBxDM. Lines are only ever added; a file's last line is where it
 * is. Words Tidy paths keeps out of the paths (site names, "Complete Series") stay readable here.
 */
object TidyManifest {
    const val NAME = "tidy-names.txt"
    private const val HEADER = "# TBxDM: the original name of each file it tidied. Lines are only added; a file's last line is where it is now.\n" +
        "# time (UTC)\ttorrent hash\tbytes\tfingerprint\toriginal path\tpath in this folder\n"

    data class Entry(val at: String, val torrentKey: String, val size: Long, val fingerprint: String?, val original: String, val path: String) {
        fun line() = listOf(at, torrentKey, size.toString(), fingerprint ?: "-", clean(original), clean(path)).joinToString("\t") + "\n"
    }

    /** The list a file placed by [r] belongs in: the show's folder (not a season's), else its sorting folder. */
    fun fileFor(r: Resolved): File {
        val show = r.show?.takeIf { r.category == Category.Shows }?.folder?.substringBefore('/')
        return File(listOfNotNull(r.base.trimEnd('/'), r.category.folder, show).joinToString("/"), NAME)
    }

    /** The entry for the file at TorBox path [raw], placed by [r]; null when it kept TorBox's path and [always] is off. */
    fun entry(r: Resolved, raw: String, torrentKey: String, size: Long, fingerprint: String?, at: String, always: Boolean = false): Entry? {
        if (!always && r.below(raw) == raw) return null
        return Entry(at, torrentKey, size, fingerprint, raw, r.file(raw).path.removePrefix(fileFor(r).parent.orEmpty()).trimStart('/'))
    }

    /** Adds [entry] at the end of [file]; what is there is never rewritten. */
    @Throws(IOException::class)
    fun append(storage: Backend, file: File, entry: Entry) {
        // Read to the end rather than asked for its size, which Android can report late after a write.
        val end = if (file.isFile) file.readBytes().size.toLong() else 0L
        val bytes = ((if (end == 0L) HEADER else "") + entry.line()).toByteArray()
        file.parentFile?.let(storage::mkdirs)
        storage.open(file).use { h ->
            h.seek(end)
            h.write(bytes)
            h.sync()
        }
    }

    private fun clean(s: String) = s.map { if (it < ' ') ' ' else it }.joinToString("")
}

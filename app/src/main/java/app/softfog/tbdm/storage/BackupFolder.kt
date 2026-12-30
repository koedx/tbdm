package app.softfog.tbdm.storage

import java.io.File
import java.io.IOException

/**
 * The hidden folder that holds TBxDM's own backup files, `.tbdm` in a download folder (spec
 * 08-downloads.md, Backup folder): out of the way in a file manager, so a backup isn't deleted by
 * accident. Before 0.7.42 the files sat loose in the download folder; [write] removes such an old
 * one once the new one is written and reads back.
 */
object BackupFolder {
    const val DIR = ".tbdm"

    /** Where a backup [name] is kept: internal storage's TBxDM root first, so a card that is out never leaves none (D-071), then the default download folder when it is elsewhere. */
    fun copies(internalRoot: File, destination: File, name: String): List<File> =
        listOf(internalRoot, destination).distinctBy { it.absoluteFile.normalize().path }.map { File(File(it, DIR), name) }

    /** Where [file] was kept before 0.7.42, under its [oldName]. */
    fun oldPlace(file: File, oldName: String): File = File(file.parentFile!!.parentFile, oldName)

    /** What a write did besides writing: why it wasn't atomic (D-079), and the old file it replaced. */
    data class Written(val inPlace: String?, val removedOld: File?)

    /**
     * Writes [text] to [file] atomically, creating the folder, then removes the old file. Throws when
     * the file can't be written or doesn't read back; the old file then stays.
     */
    fun write(backend: Backend, file: File, text: String, oldName: String): Written {
        file.parentFile?.let(backend::mkdirs)
        val inPlace = backend.writeAtomically(file, text)
        val old = oldPlace(file, oldName)
        if (!old.isFile) return Written(inPlace, null)
        if (file.readText() != text) throw IOException("${file.path} doesn't read back as written; kept ${old.path}")
        // The backup is written by now, so an old file that won't go is no failure: the next write tries again.
        val gone = runCatching { backend.delete(old) }.getOrDefault(false)
        return Written(inPlace, old.takeIf { gone })
    }

    /** Removes a copy at a place no longer used, and its folder when nothing else is in it. */
    fun remove(backend: Backend, file: File): Boolean {
        val gone = backend.delete(file)
        // Checked first: a card's folder is deleted with whatever it holds.
        val dir = file.parentFile
        if (dir != null && dir.name == DIR && dir.listFiles()?.isEmpty() == true) backend.delete(dir)
        return gone
    }

    /** The newest readable copy among [files], by [writtenAt] (UTC ISO-8601, so text order is time order). */
    fun <T> newest(files: List<File>, decode: (String) -> T?, writtenAt: (T) -> String): Pair<File, T>? =
        files.distinctBy { it.path }.filter { it.isFile }
            .mapNotNull { f -> runCatching { decode(f.readText()) }.getOrNull()?.let { f to it } }
            .maxByOrNull { writtenAt(it.second) }
}

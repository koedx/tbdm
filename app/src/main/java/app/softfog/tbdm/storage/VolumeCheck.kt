package app.softfog.tbdm.storage

import java.io.File
import java.io.RandomAccessFile

/** One step of the storage volumes check, with what happened (spec 09-storage.md). */
data class CheckStep(val name: String, val passed: Boolean, val detail: String)

/**
 * Proves a back end on one folder: list, create, write, append, seek and read back, rename,
 * delete. Reads use plain paths, as the downloader's do. The test folder is always removed.
 */
object VolumeCheck {
    const val DIR = ".tbdm-check"
    private const val BLOCK = 64 * 1024

    fun run(folder: File, backend: Backend, now: () -> Long = System::nanoTime): List<CheckStep> {
        val steps = mutableListOf<CheckStep>()
        val dir = File(folder, DIR)
        val file = File(dir, "check.bin")
        val renamed = File(dir, "check-renamed.bin")
        val a = ByteArray(BLOCK) { (it % 251).toByte() }
        val b = ByteArray(BLOCK) { (it % 241 + 7).toByte() }

        fun step(name: String, block: () -> String): Boolean {
            val t0 = now()
            return try {
                val detail = block()
                steps += CheckStep(name, true, "$detail (${(now() - t0) / 1_000_000} ms)")
                true
            } catch (e: Throwable) {
                steps += CheckStep(name, false, e.message ?: e.javaClass.simpleName)
                false
            }
        }

        val ok = step("Read folder (plain path)") {
            val names = folder.list() ?: error("Can't list ${folder.path}")
            "${names.size} entries, ${formatSize(folder.usableSpace)} free"
        } && step("Create folder") {
            backend.mkdirs(dir)
            check(dir.isDirectory) { "Folder not visible at ${dir.path}" }
            "${backend.label}"
        } && step("Write 64 KiB") {
            backend.open(file).use { it.write(a); it.sync() }
            check(file.length() == BLOCK.toLong()) { "Length is ${file.length()}, expected $BLOCK" }
            "length ${file.length()}"
        } && step("Append 64 KiB at the end") {
            backend.open(file).use { it.seek(file.length()); it.write(b); it.sync() }
            check(file.length() == 2L * BLOCK) { "Length is ${file.length()}, expected ${2 * BLOCK}" }
            "length ${file.length()}"
        } && step("Seek and read back") {
            val back = ByteArray(BLOCK)
            RandomAccessFile(file, "r").use { it.seek(BLOCK.toLong()); it.readFully(back) }
            check(back.contentEquals(b)) { "Appended bytes differ" }
            RandomAccessFile(file, "r").use { it.readFully(back) }
            check(back.contentEquals(a)) { "First bytes differ" }
            "both blocks match"
        } && step("Rename") {
            backend.replace(file, renamed)
            check(renamed.exists() && !file.exists()) { "Rename not visible" }
            "ok"
        } && step("Delete") {
            check(backend.delete(renamed)) { "Delete returned false" }
            check(!renamed.exists()) { "File still there" }
            "ok"
        }
        // Always clean up, whichever step failed.
        val made = dir.exists()
        runCatching { if (file.exists()) backend.delete(file) }
        runCatching { if (renamed.exists()) backend.delete(renamed) }
        val cleaned = runCatching { if (dir.exists()) backend.delete(dir) }.isSuccess && !dir.exists()
        if (made) steps += CheckStep("Remove test folder", cleaned, if (cleaned) "ok" else "${dir.path} is left; delete it by hand")
        return steps
    }

    private fun formatSize(bytes: Long) = "%.1f GiB".format(java.util.Locale.ROOT, bytes / 1073741824.0)
}

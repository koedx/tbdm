package app.softfog.tbdm.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.coroutines.coroutineContext

/** How one move ended; [message] is a sentence for the user. */
sealed class MoveResult {
    abstract val message: String
    data object Moved : MoveResult() { override val message = "Moved" }
    /** The source isn't there (nothing to move): not an error. */
    data object NothingToMove : MoveResult() { override val message = "Nothing on disk to move" }
    data class Failed(override val message: String) : MoveResult()
}

/**
 * Moves a file (and the sidecar of a partial one) to a new place without overwriting anything
 * (D-034): it streams a copy, checks its size, and only then deletes the original. No temporary
 * file survives: the copy is written beside the target under a temporary name and renamed.
 * The sidecar is written at the new place before the old data goes, so a crash leaves a copy
 * that the reconcile scan can pick up, never a loss.
 */
class FileMover(private val storage: StorageRouter) {

    suspend fun move(src: File, dst: File, progress: (done: Long, total: Long) -> Unit): MoveResult = withContext(Dispatchers.IO) {
        if (!src.isFile) return@withContext MoveResult.NothingToMove
        if (src.absoluteFile.normalize() == dst.absoluteFile.normalize()) return@withContext MoveResult.NothingToMove
        if (dst.exists()) return@withContext MoveResult.Failed("A file already exists at ${dst.path}; left untouched")
        val total = src.length()
        val free = freeSpace(dst)
        if (free != null && free < total + MARGIN) {
            return@withContext MoveResult.Failed("Not enough space at ${dst.parent}: needs ${total + MARGIN} bytes, ${free} free")
        }
        val out = storage.backendFor(dst)
        val tmp = File(dst.path + ".tbdm.move")
        try {
            dst.parentFile?.let(out::mkdirs)
            out.open(tmp).use { h ->
                h.setLength(0)
                RandomAccessFile(src, "r").use { input ->
                    val buf = ByteArray(BUFFER)
                    var done = 0L
                    progress(0, total)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        h.write(buf, 0, n)
                        done += n
                        progress(done, total)
                    }
                }
                h.sync()
            }
            val copied = settledLength(tmp, total)
            if (copied != total) throw IOException("The copy is $copied bytes, expected $total; original kept")
            out.replace(tmp, dst)
            // A partial file carries its sidecar along; it is written at the new place first.
            val side = File(src.path + SIDECAR)
            if (side.isFile) {
                out.writeAtomically(File(dst.path + SIDECAR), side.readText())
                storage.backendFor(side).delete(side)
            }
            storage.backendFor(src).delete(src)
            MoveResult.Moved
        } catch (e: IOException) {
            runCatching { if (tmp.exists()) out.delete(tmp) }
            MoveResult.Failed("${e.message ?: e.javaClass.simpleName}; the original is kept at ${src.path}")
        } catch (e: kotlinx.coroutines.CancellationException) {
            runCatching { if (tmp.exists()) out.delete(tmp) }
            throw e
        }
    }

    private fun freeSpace(target: File): Long? {
        var d: File? = target.parentFile
        while (d != null && !d.exists()) d = d.parentFile
        return d?.usableSpace
    }

    private companion object {
        const val BUFFER = 256 * 1024
        const val MARGIN = 64L * 1024 * 1024
        const val SIDECAR = ".tbdm"
    }
}

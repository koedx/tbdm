package app.softfog.tbdm.data

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * A quick content fingerprint, so a saved file is recognised after it was moved or renamed outside
 * TBxDM (spec 16-saved.md, Relink). From 128 KiB up it is the OpenSubtitles hash: the size plus the
 * first and last 64 KiB summed as little-endian 64-bit numbers, so a file of any length costs two
 * short reads; TorBox gives the same number for videos (`opensubtitles_hash`). Smaller files are
 * read whole (SHA-256). It tells files apart; it doesn't prove that every byte is right.
 */
object Fingerprint {
    private const val EDGE = 64 * 1024
    private const val OS = "os:"
    private const val SHA = "sha256:"

    @Throws(IOException::class)
    fun of(file: File, expected: Long? = null): String = RandomAccessFile(file, "r").use { f ->
        val size = f.length()
        // Right after a write Android can report an old size: no fingerprint then, rather than a wrong one.
        if (expected != null && size != expected) throw IOException("${file.name} reads as $size bytes, not $expected")
        if (size < 2 * EDGE) {
            val all = ByteArray(size.toInt()).also(f::readFully)
            return@use SHA + MessageDigest.getInstance("SHA-256").digest(all).joinToString("") { "%02x".format(it) }
        }
        val edge = ByteArray(EDGE)
        f.readFully(edge)
        var sum = size + sum(edge)
        f.seek(size - EDGE)
        f.readFully(edge)
        sum += sum(edge)
        fromTorBox("%016x".format(sum))!!
    }

    /** TorBox's `opensubtitles_hash` as a fingerprint, or null when it isn't one. */
    fun fromTorBox(hash: String?): String? = hash?.trim()?.lowercase()?.takeIf { h -> h.length == 16 && h.all { it in '0'..'9' || it in 'a'..'f' } }?.let { OS + it }

    private fun sum(bytes: ByteArray): Long {
        val longs = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
        var s = 0L
        while (longs.hasRemaining()) s += longs.get()
        return s
    }
}

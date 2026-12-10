package app.softfog.tbdm.remote

import java.io.IOException
import java.io.InputStream

/** A frame longer than the limit: the connection is closed (spec 18-sessions.md, Connection). */
class FrameTooLong(limit: Int) : IOException("Frame longer than $limit bytes")

/**
 * Reads UTF-8 lines of at most [limit] bytes, so a peer can't make a low-RAM device buffer an
 * endless line. Returns null at end of stream.
 */
class LineReader(private val input: InputStream, private val limit: Int = MAX_FRAME) {
    private val buf = ByteArray(8192)
    private var pos = 0
    private var len = 0

    fun readLine(): String? {
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            if (pos == len) {
                len = input.read(buf)
                pos = 0
                if (len <= 0) { len = 0; return if (out.size() > 0) out.toString("UTF-8") else null }
            }
            var i = pos
            while (i < len && buf[i] != '\n'.code.toByte()) i++
            out.write(buf, pos, i - pos)
            if (out.size() > limit) throw FrameTooLong(limit)
            if (i < len) { pos = i + 1; return out.toString("UTF-8").trimEnd('\r') }
            pos = len
        }
    }

    companion object {
        const val MAX_FRAME = 8 shl 20
    }
}

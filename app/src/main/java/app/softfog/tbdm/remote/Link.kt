package app.softfog.tbdm.remote

import java.io.Closeable
import javax.net.ssl.SSLSocket

/** One framed connection (spec 18-sessions.md): writes are serialised, reads are bounded lines. */
class Link(val socket: SSLSocket) : Closeable {
    private val reader = LineReader(socket.inputStream)
    private val out = socket.outputStream.buffered()

    /** Next frame, or null when the peer closed. Lines that aren't frames are skipped. */
    fun receive(): Frame? {
        while (true) {
            val line = reader.readLine() ?: return null
            if (line.isBlank()) continue
            return runCatching { Wire.decode(line) }.getOrNull() ?: continue
        }
    }

    @Synchronized
    fun send(f: Frame) {
        out.write(Wire.encode(f).toByteArray(Charsets.UTF_8))
        out.write('\n'.code)
        out.flush()
    }

    /** Sends without throwing; false when the connection is gone. */
    fun trySend(f: Frame): Boolean = runCatching { send(f) }.isSuccess

    override fun close() { runCatching { socket.close() } }

    val ip: String get() = socket.inetAddress?.hostAddress ?: "?"
}

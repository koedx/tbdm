package app.softfog.tbdm.download

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private val content = ByteArray(300_000) { (it * 31 % 251).toByte() }

    /** A server that honours Range like TorBox's (206 + Content-Range), or ignores it. */
    private fun server(honourRange: Boolean = true, totalOverride: Long? = null) = Interceptor { chain ->
        val req = chain.request()
        val range = req.header("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toLongOrNull()
        val b = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("x")
        if (range != null && honourRange) {
            val total = totalOverride ?: content.size.toLong()
            b.code(206).header("Content-Range", "bytes $range-${content.size - 1}/$total")
                .body(content.copyOfRange(range.toInt(), content.size).toResponseBody("application/octet-stream".toMediaType()))
        } else {
            b.code(200).body(content.toResponseBody("application/octet-stream".toMediaType()))
        }.build()
    }

    private fun dl(i: Interceptor) = FileDownloader(OkHttpClient.Builder().addInterceptor(i).build())
    private fun sidecar() = Sidecar(1, 2, "T/f.bin", content.size.toLong(), updatedAt = "2026-12-01T00:00:00Z")
    private val noop = ProgressSink { _, _ -> }

    @Test fun `fresh download writes the file and removes the sidecar`() = runBlocking {
        val target = File(tmp.root, "T/f.bin")
        val r = dl(server()).download("https://x/f", target, sidecar(), noop)
        assertEquals(FileResult.Done(content.size.toLong(), 0), r)
        assertArrayEquals(content, target.readBytes())
        assertFalse(Sidecar.fileFor(target).exists())
    }

    @Test fun `resumes a partial with a sidecar`() = runBlocking {
        val target = File(tmp.root, "T/f.bin").apply { parentFile!!.mkdirs(); writeBytes(content.copyOf(100_000)) }
        Sidecar.write(Sidecar.fileFor(target), sidecar())
        var last = 0L
        val r = dl(server()).download("https://x/f", target, sidecar(), { d, _ -> last = d })
        assertEquals(FileResult.Done(content.size.toLong(), 100_000), r)
        assertArrayEquals(content, target.readBytes())
        assertEquals(content.size.toLong(), last)
    }

    @Test fun `server ignoring Range leaves the partial untouched`() = runBlocking {
        val partial = content.copyOf(100_000)
        val target = File(tmp.root, "T/f.bin").apply { parentFile!!.mkdirs(); writeBytes(partial) }
        Sidecar.write(Sidecar.fileFor(target), sidecar())
        val r = dl(server(honourRange = false)).download("https://x/f", target, sidecar(), noop)
        assertEquals(FileResult.NoResume(100_000), r)
        assertArrayEquals(partial, target.readBytes())
        assertTrue(Sidecar.fileFor(target).exists())
    }

    @Test fun `restart from zero after NoResume`() = runBlocking {
        val target = File(tmp.root, "T/f.bin").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(100_000)) }
        Sidecar.write(Sidecar.fileFor(target), sidecar())
        val r = dl(server(honourRange = false)).download("https://x/f", target, sidecar(), noop, restart = true)
        assertEquals(FileResult.Done(content.size.toLong(), 0), r)
        assertArrayEquals(content, target.readBytes())
    }

    @Test fun `wrong Content-Range total is not appended`() = runBlocking {
        val target = File(tmp.root, "T/f.bin").apply { parentFile!!.mkdirs(); writeBytes(content.copyOf(100_000)) }
        Sidecar.write(Sidecar.fileFor(target), sidecar())
        val r = dl(server(totalOverride = 999)).download("https://x/f", target, sidecar(), noop)
        assertTrue(r is FileResult.Failed)
        assertEquals(100_000L, target.length())
    }

    @Test fun `complete file without sidecar is not downloaded again`() = runBlocking {
        val target = File(tmp.root, "T/f.bin").apply { parentFile!!.mkdirs(); writeBytes(content) }
        assertEquals(FileResult.AlreadyComplete, dl(server()).download("https://x/f", target, sidecar(), noop))
    }

    @Test fun `foreign file of another size is left alone`() = runBlocking {
        val target = File(tmp.root, "T/f.bin").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(5)) }
        assertEquals(FileResult.Conflict(5), dl(server()).download("https://x/f", target, sidecar(), noop))
        assertEquals(5L, target.length())
    }

    @Test fun `batched writes give the same file with far fewer writes`() = runBlocking {
        val target = File(tmp.root, "T/f.bin")
        val counters = app.softfog.tbdm.power.Power.Counters()
        val d = FileDownloader(OkHttpClient.Builder().addInterceptor(server()).build(), writeChunk = { 128 * 1024 }, counters = counters)
        val r = d.download("https://x/f", target, sidecar(), noop)
        assertEquals(FileResult.Done(content.size.toLong(), 0), r)
        assertArrayEquals(content, target.readBytes())
        assertEquals(content.size.toLong(), counters.bytes.get())
        // 300,000 bytes in 128 KiB chunks: two full chunks and the rest.
        assertEquals(3L, counters.writes.get())
    }

    @Test fun `a lost connection keeps every byte that arrived, batched or not`() {
        for (chunk in listOf(0, 1024 * 1024)) runBlocking {
            val cut = 150_000
            val dropping = Interceptor { chain ->
                val src = object : ForwardingSource(Buffer().write(content, 0, cut)) {
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        val n = super.read(sink, byteCount)
                        if (n < 0) throw IOException("connection reset")
                        return n
                    }
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("x").code(200)
                    .body(src.buffer().asResponseBody("application/octet-stream".toMediaType(), content.size.toLong())).build()
            }
            val target = File(tmp.root, "T$chunk/f.bin")
            val d = FileDownloader(OkHttpClient.Builder().addInterceptor(dropping).build(), writeChunk = { chunk })
            val r = d.download("https://x/f", target, sidecar(), noop)
            assertTrue(r is FileResult.Transient && r.network)
            assertArrayEquals(content.copyOf(cut), target.readBytes())
            assertTrue(Sidecar.fileFor(target).exists())
        }
    }

    @Test fun `server errors are temporary and carry Retry-After`() = runBlocking {
        val busy = Interceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("x").code(503).header("Retry-After", "42")
                .body(ByteArray(0).toResponseBody(null)).build()
        }
        val target = File(tmp.root, "T/busy.bin")
        val r = FileDownloader(OkHttpClient.Builder().addInterceptor(busy).build()).download("https://x/f", target, sidecar(), noop)
        assertEquals(FileResult.Transient("Download server answered HTTP 503", network = false, retryAfterSeconds = 42), r)
    }
}

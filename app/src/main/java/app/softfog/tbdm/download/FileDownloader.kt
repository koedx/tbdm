package app.softfog.tbdm.download

import app.softfog.tbdm.api.Redact
import app.softfog.tbdm.storage.Backend
import app.softfog.tbdm.storage.StorageRouter
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.coroutines.coroutineContext

/** How one file ended. Every outcome carries a sentence for the user (never silent). */
sealed class FileResult {
    abstract val message: String

    data class Done(val bytes: Long, val resumedFrom: Long) : FileResult() {
        override val message get() = if (resumedFrom > 0) "Done (resumed from ${formatBytes(resumedFrom)})" else "Done"
    }

    /** The file is already complete on disk (no sidecar, right size): not downloaded again. */
    data object AlreadyComplete : FileResult() {
        override val message = "Already downloaded; not downloaded again"
    }

    /** The server ignored the Range request: nothing was overwritten. The user decides. */
    data class NoResume(val have: Long) : FileResult() {
        override val message get() = "The server won't resume this file (have ${formatBytes(have)}); restart from zero or skip"
    }

    /** A file of another size is already there and isn't ours (no sidecar): left untouched. */
    data class Conflict(val existing: Long) : FileResult() {
        override val message get() = "A different file (${formatBytes(existing)}) is already at this path; left untouched"
    }

    /** Storage ran short: the partial file and sidecar stay, and the run ends. */
    data class NoSpace(val have: Long, val need: Long) : FileResult() {
        override val message get() = "Not enough free space (needs ${formatBytes(need)} more); stopped here, resumes once space is freed"
    }

    data class Failed(override val message: String) : FileResult()

    /**
     * A failure that can fix itself (D-104): a lost connection, a timeout, a server that ended
     * early or answered 408/429/5xx. The run retries it in place. [network] = the connection
     * failed (as opposed to the server answering with an error); [retryAfterSeconds] is the
     * server's Retry-After, if any. The partial file and sidecar stay.
     */
    data class Transient(override val message: String, val network: Boolean, val retryAfterSeconds: Long? = null) : FileResult()
}

/** Bytes so far for the current file. */
fun interface ProgressSink {
    fun onProgress(done: Long, total: Long)
}

/**
 * Downloads one file with HTTP Range resume (spec 08-downloads.md, Resume). The file is
 * written at its final path with a [Sidecar] beside it; the sidecar goes when the file is
 * complete. Cancelling the coroutine stops cleanly and keeps the partial for later. Writes go
 * through the back end [storage] picks for the path (plain files, or SAF on an SD card).
 */
class FileDownloader(
    private val http: OkHttpClient,
    private val storage: StorageRouter = StorageRouter.plain,
    /** Speed cap in bytes per second, read on every chunk; 0 = none (D-054). */
    private val speedLimit: () -> Long = { 0L },
    /** Bytes collected in memory per disk write; 0 = write each network read as it comes (D-093). */
    private val writeChunk: () -> Int = { 0 },
    /** Counts bytes and disk writes for the run's power record (D-095). */
    private val counters: app.softfog.tbdm.power.Power.Counters? = null,
) {

    /**
     * [restart] = the user chose "restart from zero" after a [FileResult.NoResume]. [transform]
     * changes bytes in place before they are written (buffer, offset, length, their offset in the
     * file): a private job's encryption (D-122).
     */
    suspend fun download(
        url: String,
        target: File,
        sidecar: Sidecar,
        progress: ProgressSink,
        restart: Boolean = false,
        transform: ((ByteArray, Int, Int, Long) -> Unit)? = null,
    ): FileResult = withContext(Dispatchers.IO) {
        val expected = sidecar.expectedSize
        val sideFile = Sidecar.fileFor(target)
        val hasSidecar = sideFile.exists() || Sidecar.tmpFor(target).exists()
        val backend = storage.backendFor(target)

        if (target.exists() && !hasSidecar && !restart) {
            return@withContext if (target.length() == expected) FileResult.AlreadyComplete else FileResult.Conflict(target.length())
        }
        try {
            if (restart && target.exists()) backend.delete(target)
            target.parentFile?.let(backend::mkdirs)
        } catch (e: IOException) {
            return@withContext FileResult.Failed(e.message ?: "Can't prepare ${target.path}")
        }

        var have = if (target.exists()) target.length() else 0L
        if (have > expected) return@withContext FileResult.Failed("Partial file is larger than expected (${formatBytes(have)} > ${formatBytes(expected)}); left untouched")
        val dir = target.parentFile ?: target.absoluteFile.parentFile
        if (dir.usableSpace < expected - have) return@withContext FileResult.NoSpace(have, expected - have)
        try {
            Sidecar.write(sideFile, sidecar.copy(updatedAt = now()), backend)
        } catch (e: Exception) {
            return@withContext FileResult.Failed("Can't write the sidecar ${sideFile.name} (${e.message})")
        }
        if (have == expected) return@withContext complete(backend, sideFile, expected, have)

        val request = Request.Builder().url(url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        val resumedFrom = have
        // Pause or an update cancels the run: cancel the HTTP call too, so a read blocked on a dead
        // connection ends at once instead of after the read timeout (D-060).
        val call = http.newCall(request)
        val cancelOnStop = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use { response ->
                when {
                    have > 0 && response.code == 200 -> return@withContext FileResult.NoResume(have)
                    have > 0 && response.code == 206 -> {
                        val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                        val start = response.header("Content-Range")?.removePrefix("bytes ")?.substringBefore('-')?.toLongOrNull()
                        if (total != expected || start != have) {
                            return@withContext FileResult.Failed("Server answered with a different range or size (${response.header("Content-Range")}); not appended")
                        }
                    }
                    have == 0L && response.code == 200 -> {
                        val length = response.body.contentLength()
                        if (length >= 0 && length != expected) {
                            return@withContext FileResult.Failed("Server size ${formatBytes(length)} differs from TorBox's ${formatBytes(expected)}")
                        }
                    }
                    response.code == 416 -> return@withContext FileResult.Failed("Server refused the resume range (HTTP 416)")
                    response.code in TRANSIENT_CODES -> return@withContext FileResult.Transient(
                        "Download server answered HTTP ${response.code}", network = false,
                        retryAfterSeconds = response.header("Retry-After")?.trim()?.toLongOrNull(),
                    )
                    // An expired link (UNVERIFIED which codes TorBox's servers use): each retry resolves a new one.
                    response.code == 403 || response.code == 410 -> return@withContext FileResult.Transient("Download link refused (HTTP ${response.code}); getting a new link", network = false)
                    else -> return@withContext FileResult.Failed("Download server answered HTTP ${response.code}")
                }
                backend.open(target).use { out ->
                    out.seek(have)
                    // Network reads come in pieces of about 8 KiB. Writing each one costs a system
                    // call, and on Android 11+ a trip through FUSE; collecting 1 MiB first cuts that
                    // roughly 100 times (D-093). Bytes still in memory are written on every way out
                    // (pause, lost connection), so the partial file keeps all it received.
                    val chunkSize = writeChunk()
                    val batching = chunkSize > 0
                    val chunk = ByteArray(maxOf(chunkSize, BUFFER))
                    var filled = 0
                    fun flush() {
                        if (filled == 0) return
                        out.write(chunk, 0, filled)
                        filled = 0
                        counters?.writes?.incrementAndGet()
                    }
                    val input = response.body.byteStream()
                    val limiter = RateLimiter()
                    progress.onProgress(have, expected)
                    try {
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(chunk, filled, minOf(BUFFER, chunk.size - filled))
                            if (n < 0) break
                            if (have + n > expected) return@withContext FileResult.Failed("Server sent more than ${formatBytes(expected)}; stopped")
                            // Once per byte, as it arrives: a flush that is tried again never transforms twice.
                            transform?.invoke(chunk, filled, n, have)
                            filled += n
                            have += n
                            counters?.bytes?.addAndGet(n.toLong())
                            if (!batching || filled == chunk.size) flush()
                            progress.onProgress(have, expected)
                            val wait = limiter.waitNanos(n, speedLimit())
                            if (wait > 0) kotlinx.coroutines.delay(wait / 1_000_000)
                        }
                        flush()
                        // Data reaches the disk before the sidecar says the file is complete.
                        out.sync()
                    } finally {
                        // A pause or a lost connection: keep what arrived. A failing write (disk
                        // full) fails again here and is ignored; the file length says what's on disk.
                        runCatching { flush() }
                    }
                }
            }
        } catch (e: IOException) {
            coroutineContext.ensureActive()   // cancelled (paused): not a failure
            if (dir.usableSpace < BUFFER) return@withContext FileResult.NoSpace(have, expected - have)
            return@withContext FileResult.Transient("Connection lost at ${formatBytes(have)} of ${formatBytes(expected)} (${Redact.text(e.message ?: e.javaClass.simpleName)})", network = true)
        } finally {
            cancelOnStop.cancel()
        }
        if (have < expected) return@withContext FileResult.Transient("Server ended early at ${formatBytes(have)} of ${formatBytes(expected)}", network = true)
        complete(backend, sideFile, expected, resumedFrom)
    }

    private fun complete(backend: Backend, sideFile: File, size: Long, resumedFrom: Long): FileResult {
        runCatching { backend.delete(sideFile) }
        return FileResult.Done(size, resumedFrom)
    }

    private fun now() = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()

    companion object {
        private const val BUFFER = 64 * 1024
        /** Statuses worth retrying: timeout, too many requests, server errors. */
        val TRANSIENT_CODES = setOf(408, 429, 500, 502, 503, 504)
    }
}

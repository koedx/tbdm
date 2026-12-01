package app.softfog.tbdm.download

import app.softfog.tbdm.api.Redact
import app.softfog.tbdm.api.TorBoxException
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.QueueItemEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

/** One file's outcome in a run, listed at the end. */
data class ItemOutcome(val torrentId: Long, val fileId: Long, val path: String, val result: FileResult)

/** What the queue screen, the tree and the notification show (never silent). */
data class RunState(
    val running: Boolean = false,
    /** 1-based number of the current file and the files in this run so far. */
    val index: Int = 0,
    val count: Int = 0,
    val current: QueueItemEntity? = null,
    val done: Long = 0,
    val total: Long = 0,
    val bytesPerSecond: Long = 0,
    val etaSeconds: Long? = null,
    /** Files that didn't finish, with reasons; shown after the run. */
    val problems: List<ItemOutcome> = emptyList(),
    val finished: Int = 0,
    /** Last line of status: what happened and why. */
    val message: String? = null,
) {
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/**
 * Downloads the queue strictly one file at a time, in queue order (spec 08-downloads.md).
 * The queue is re-read before each file, so edits made during a run apply. Each link is
 * resolved right before its file. Finished files leave the queue; files that fail stay
 * queued and are listed at the end.
 */
class DownloadRunner(private val downloader: FileDownloader) {

    private val _state = MutableStateFlow(RunState())
    val state: StateFlow<RunState> = _state.asStateFlow()

    /** Files the user chose to restart from zero after the server refused to resume. */
    private val restart = HashSet<Pair<Long, Long>>()

    @Synchronized fun restartFromZero(torrentId: Long, fileId: Long) { restart += torrentId to fileId }

    suspend fun run(repo: LibraryRepository, destination: File) {
        val attempted = HashSet<Pair<Long, Long>>()
        _state.value = RunState(running = true, message = "Starting")
        try {
            while (true) {
                val queue = repo.queueNow()
                val item = queue.firstOrNull { (it.torrentId to it.fileId) !in attempted } ?: break
                val key = item.torrentId to item.fileId
                attempted += key
                val index = attempted.size
                val count = index + queue.count { (it.torrentId to it.fileId) !in attempted }
                _state.update { it.copy(index = index, count = count, current = item, done = 0, total = item.size, bytesPerSecond = 0, etaSeconds = null, message = "Resolving link for file $index/$count") }

                val result = runOne(repo, destination, item, restart = synchronized(this) { restart.remove(key) })
                if (result is FileResult.Done || result is FileResult.AlreadyComplete) {
                    repo.dequeue(setOf(key))
                    _state.update { it.copy(finished = it.finished + 1, message = "${item.path.substringAfterLast('/')}: ${result.message}") }
                } else {
                    _state.update { it.copy(problems = it.problems + ItemOutcome(item.torrentId, item.fileId, item.path, result), message = "${item.path.substringAfterLast('/')}: ${result.message}") }
                    // Out of space: later files would fail the same way (spec 08-downloads.md, Preflight).
                    if (result is FileResult.NoSpace) break
                }
            }
            _state.update {
                it.copy(running = false, current = null, message = when {
                    it.problems.isEmpty() -> "All done: ${it.finished} file(s)"
                    else -> "Finished ${it.finished} file(s); ${it.problems.size} need attention (listed below)"
                })
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                _state.update { it.copy(running = false, message = "Stopped. ${it.current?.path?.substringAfterLast('/') ?: "The partial file"} resumes next time.") }
            }
            throw e
        } catch (e: Exception) {
            // Never silent: an unexpected error ends the run with its reason; partials stay resumable.
            _state.update { it.copy(running = false, current = null, message = "Stopped by an error: ${Redact.text(e.message ?: e.javaClass.simpleName)}. Partial files resume next time.") }
        }
    }

    private suspend fun runOne(repo: LibraryRepository, destination: File, item: QueueItemEntity, restart: Boolean): FileResult {
        val target = File(destination, item.path)
        val sidecar = Sidecar(item.torrentId, item.fileId, item.path, item.size, repo.accountId, Instant.now().truncatedTo(ChronoUnit.SECONDS).toString())
        // A finished or foreign file is decided before going online.
        if (!restart && target.exists() && !Sidecar.fileFor(target).exists()) {
            return if (target.length() == item.size) FileResult.AlreadyComplete else FileResult.Conflict(target.length())
        }
        val url = try {
            repo.downloadUrl(item.torrentId, item.fileId)
        } catch (e: TorBoxException) {
            return FileResult.Failed("Couldn't get a download link: ${e.message}")
        }
        val meter = SpeedMeter()
        return downloader.download(url, target, sidecar, { done, total ->
            val speed = meter.sample(done)
            _state.update {
                it.copy(
                    done = done, total = total, bytesPerSecond = speed,
                    etaSeconds = if (speed > 0) (total - done) / speed else null,
                    message = "Downloading file ${it.index}/${it.count}",
                )
            }
        }, restart)
    }

    fun clearProblems() { _state.update { it.copy(problems = emptyList(), message = null, finished = 0) } }
}

/** Speed over the last few seconds, so ETA doesn't jump with every packet. */
class SpeedMeter(private val now: () -> Long = System::nanoTime) {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    fun sample(bytes: Long): Long {
        val t = now()
        samples.addLast(t to bytes)
        while (samples.size > 2 && t - samples.first().first > WINDOW_NS) samples.removeFirst()
        val (t0, b0) = samples.first()
        val dt = t - t0
        return if (dt < MIN_NS) 0 else (bytes - b0) * 1_000_000_000 / dt
    }

    private companion object {
        const val WINDOW_NS = 5_000_000_000L
        const val MIN_NS = 500_000_000L
    }
}

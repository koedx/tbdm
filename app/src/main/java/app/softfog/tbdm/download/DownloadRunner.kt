package app.softfog.tbdm.download

import app.softfog.tbdm.api.Redact
import app.softfog.tbdm.api.TorBoxException
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.JournalEntity
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.QueueItemEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import app.softfog.tbdm.log.AppLog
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
    /** The run was paused (by the user or Android); the queue and partial file wait for Resume. */
    val paused: Boolean = false,
) {
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/**
 * Downloads the queue strictly one file at a time, in queue order (spec 08-downloads.md).
 * The queue is re-read before each file, so edits made during a run apply. Each link is
 * resolved right before its file. Every job stays in the queue (D-033): finished files become
 * Completed, files that fail are marked "needs attention" with the reason and are listed at
 * the end; the next run tries them again.
 */
class DownloadRunner(
    private val downloader: FileDownloader,
    /** Paces the in-app progress by screen state and battery saver (D-094); null = 4 times a second. */
    private val power: app.softfog.tbdm.power.Power? = null,
) {

    private val _state = MutableStateFlow(RunState())
    val state: StateFlow<RunState> = _state.asStateFlow()

    /** Files the user chose to restart from zero after the server refused to resume. */
    private val restart = HashSet<Pair<Long, Long>>()

    @Synchronized fun restartFromZero(torrentId: Long, fileId: Long) { restart += torrentId to fileId }

    /**
     * [defaultFolder] gives the default download folder; it and the destination rules (D-034) are read
     * before each file, so changes apply from the next one (D-069).
     */
    suspend fun run(repo: LibraryRepository, defaultFolder: suspend () -> File) {
        val attempted = HashSet<Pair<Long, Long>>()
        var curTarget: File? = null
        _state.value = RunState(running = true, message = "Starting")
        val pendingAtStart = repo.queueNow().count { it.job.pending }
        AppLog.i("Run") { "Run begins: $pendingAtStart pending job(s)" }
        try {
            while (true) {
                val queue = repo.queueNow().filter { it.job.pending }
                val item = queue.firstOrNull { (it.torrentId to it.fileId) !in attempted } ?: break
                val key = item.torrentId to item.fileId
                attempted += key
                val index = attempted.size
                val count = index + queue.count { (it.torrentId to it.fileId) !in attempted }
                val destination = defaultFolder()
                // The torrent's sorting folder is decided for good before its first file (D-066).
                runCatching { repo.freezeCategory(item.torrentId, destination.path) }.onFailure { e -> AppLog.e("Run", e) { "Couldn't store the torrent's category" } }
                val where = repo.resolver(destination.path)(item).destination
                val target = File(where, item.path)
                curTarget = target
                repo.setJob(item.torrentId, item.fileId, JobState.Downloading, bytes = target.length())
                _state.update { it.copy(index = index, count = count, current = item, done = 0, total = item.size, bytesPerSecond = 0, etaSeconds = null, message = "Resolving link for file $index/$count") }

                AppLog.i("Run") { "File $index/$count: ${item.path} -> ${target.path} (${item.size} bytes, on disk ${target.length()})" }
                lastSession = null
                val result = runOne(repo, File(where), item, restart = synchronized(this) { restart.remove(key) })
                AppLog.i("Run") { "File $index/$count result: ${result::class.simpleName} ${result.message}" }
                if (result is FileResult.Done || result is FileResult.AlreadyComplete) {
                    repo.setJob(item.torrentId, item.fileId, JobState.Completed, bytes = item.size)
                    // The finished copy is saved on the endpoint of its volume (D-063).
                    runCatching {
                        repo.recordSaved(item.torrentId, item.fileId, item.path, item.size, target, if (result is FileResult.Done) "download" else "found")
                    }.onFailure { e -> AppLog.e("Run", e) { "Couldn't record the saved copy" } }
                    // Downloads (not files found already complete) go into the journal (D-059).
                    if (result is FileResult.Done) lastSession?.let { s ->
                        runCatching { repo.addJournal(s.entry(item, where)) }.onFailure { e -> AppLog.e("Run", e) { "Couldn't write the journal entry" } }
                    }
                    _state.update { it.copy(finished = it.finished + 1, message = "${item.path.substringAfterLast('/')}: ${result.message}") }
                } else {
                    repo.setJob(item.torrentId, item.fileId, JobState.NeedsAttention, result.message, target.length())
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
            AppLog.i("Run") { "Run cancelled (pause)" }
            withContext(NonCancellable) {
                _state.value.current?.let { c ->
                    runCatching { repo.setJob(c.torrentId, c.fileId, JobState.Paused, bytes = curTarget?.length() ?: 0) }
                }
                _state.update {
                    it.copy(running = false, paused = true, message = "Paused. ${it.current?.path?.substringAfterLast('/') ?: "The partial file"} resumes where it stopped.")
                }
            }
            throw e
        } catch (e: Exception) {
            AppLog.e("Run", e) { "Run stopped by an error" }
            // Never silent: an unexpected error ends the run with its reason; partials stay resumable.
            _state.value.current?.let { c ->
                runCatching { repo.setJob(c.torrentId, c.fileId, JobState.NeedsAttention, "Stopped by an error: ${Redact.text(e.message ?: e.javaClass.simpleName)}", curTarget?.length() ?: 0) }
            }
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
        var lastUi = 0L
        val session = Session(Instant.now(), System.nanoTime(), if (restart || !target.exists()) 0 else target.length(), meter)
        lastSession = session
        return downloader.download(url, target, sidecar, { done, total ->
            session.done = done
            val speed = meter.sample(done)
            // The UI and notification need a calm 4 updates a second at most, not one per read;
            // fewer with the screen off or in battery saver, where nobody watches (D-094).
            val t = System.nanoTime()
            if (done >= total || t - lastUi >= (power?.uiIntervalNs() ?: UI_INTERVAL_NS)) {
                lastUi = t
                power?.counters?.uiUpdates?.incrementAndGet()
                _state.update {
                    it.copy(
                        done = done, total = total, bytesPerSecond = speed,
                        etaSeconds = if (speed > 0) roundedEta((total - done) / speed) else null,
                        message = "Downloading file ${it.index}/${it.count}",
                    )
                }
            }
        }, restart)
    }

    private companion object {
        const val UI_INTERVAL_NS = 250_000_000L
    }

    /** The current file's download session, for its journal entry. */
    private var lastSession: Session? = null

    private class Session(val startedAt: Instant, val startNs: Long, val startBytes: Long, val meter: SpeedMeter) {
        @Volatile var done: Long = startBytes

        fun entry(item: QueueItemEntity, destination: String): JournalEntity {
            val seconds = ((System.nanoTime() - startNs) / 1_000_000_000L).coerceAtLeast(1)
            val fetched = (done - startBytes).coerceAtLeast(0)
            return JournalEntity(
                torrentId = item.torrentId, fileId = item.fileId, path = item.path, size = item.size, destination = destination,
                startedAt = startedAt.truncatedTo(ChronoUnit.SECONDS).toString(),
                finishedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                seconds = seconds, bytesFetched = fetched, avgBytesPerSecond = fetched / seconds,
                peakBytesPerSecond = maxOf(meter.peak, fetched / seconds), resumed = startBytes > 0,
            )
        }
    }

    fun clearProblems() { _state.update { it.copy(problems = emptyList(), message = null, finished = 0) } }
}

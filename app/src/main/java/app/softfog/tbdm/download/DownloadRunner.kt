package app.softfog.tbdm.download

import app.softfog.tbdm.api.Redact
import app.softfog.tbdm.api.TorBoxException
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.JournalEntity
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.data.SessionEntity
import app.softfog.tbdm.data.SessionOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import app.softfog.tbdm.net.NetworkMonitor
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
    /** What the run waits for, if anything: a retry, a connection, skipped files (D-104). */
    val waiting: Waiting? = null,
    /**
     * A run the user started ran to its end in this process (not paused, not stopped by an error).
     * Only then may jobs that waited for another device go on by themselves (D-144); after a
     * restart of the app nothing starts until the user starts it.
     */
    val ended: Boolean = false,
) {
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** A wait the run is in, with the sentence the strip and notification show (never silent). */
data class Waiting(val kind: Kind, /** Wall-clock end of the wait, for local-time display; null = until something happens. */ val untilEpochMillis: Long?, val text: String) {
    enum class Kind { Retry, Offline, Hold, Lazy }

    /** Long waits let the CPU sleep: the wake lock is released and taken again when the wait ends. */
    val long: Boolean get() = kind == Kind.Offline || kind == Kind.Lazy || kind == Kind.Hold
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
    /** Android's view of the connection (D-104); null = always online (tests). */
    private val net: NetworkMonitor? = null,
    /** The retry settings, read when needed so changes apply at once (D-104). */
    private val retry: () -> RetryPolicy = { RetryPolicy() },
    private val storage: app.softfog.tbdm.storage.StorageRouter = app.softfog.tbdm.storage.StorageRouter.plain,
) {

    private val _state = MutableStateFlow(RunState())
    val state: StateFlow<RunState> = _state.asStateFlow()

    /** Files the user chose to restart from zero after the server refused to resume. */
    private val restart = HashSet<Pair<Long, Long>>()

    @Synchronized fun restartFromZero(torrentId: Long, fileId: Long) { restart += torrentId to fileId }

    /** Jobs other devices added from their own accounts (D-122); null = none can run (tests). */
    @Volatile var guests: GuestSupport? = null

    /** Asks a wait (a retry, a hold, the wait for skipped files) to end now. */
    private val retryNowSignal = MutableStateFlow(0)

    /** A finished file TBxDM tidied or renamed is added to its folder's `tidy-names.txt`. */
    private suspend fun listOriginal(repo: LibraryRepository, item: QueueItemEntity, placed: app.softfog.tbdm.data.Resolved, target: File) = withContext(Dispatchers.IO) {
        val entry = app.softfog.tbdm.data.TidyManifest.entry(
            placed, item.path, repo.torrentKeys()[item.torrentId] ?: "id:${item.torrentId}", item.size, runCatching { app.softfog.tbdm.data.Fingerprint.of(target, item.size) }.getOrNull(),
            java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString(),
        ) ?: return@withContext
        val list = app.softfog.tbdm.data.TidyManifest.fileFor(placed)
        app.softfog.tbdm.data.TidyManifest.append(storage.backendFor(list), list, entry)
    }

    /** Retry now (D-104): ends the current wait at once, and skipped files may go again. */
    fun retryNow() {
        AppLog.i("Run") { "Retry now" }
        retryNowSignal.update { it + 1 }
    }

    private fun mono() = System.nanoTime() / 1_000_000

    /**
     * [defaultFolder] gives the default download folder; it and the destination rules (D-034) are read
     * before each file, so changes apply from the next one (D-069).
     *
     * Retry (D-104, spec 08-downloads.md): a temporary failure retries in place with capped
     * exponential backoff; when the retries run out the file is skipped for now (Retrying) and the
     * run goes on. It goes back to a skipped file, pausing the current one, as soon as there is a
     * sign the cause is fixed (another file made progress, the network changed) or its lazy timer
     * runs out. Nothing is spent while Android reports no connection, and when two files in a row
     * lose the connection the run holds where it is instead of skipping down the queue. Everything
     * here runs on one thread (the service's main dispatcher), so the book needs no locks.
     */
    suspend fun run(repo: LibraryRepository, defaultFolder: suspend () -> File) {
        // Finished, or failed for good, in this run: not tried again until the next Start.
        val finishedOrFailed = HashSet<Pair<Long, Long>>()
        val numbered = LinkedHashSet<Pair<Long, Long>>()
        val book = RetryBook({ retry() }, ::mono)
        var holding = false
        var holds = 0
        var curTarget: File? = null
        _state.value = RunState(running = true, message = "Starting")
        val pendingAtStart = repo.queueNow().count { it.job.pending }
        AppLog.i("Run") { "Run begins: $pendingAtStart pending job(s); ${retry()}" }
        try {
            coroutineScope {
                // A network that comes back or changes is a sign skipped files may work (no polling: Android calls back).
                val netWatch = net?.let { n -> launch { n.changes.drop(1).collect { if (n.online && book.recover(progress = false)) AppLog.i("Run") { "Network changed: skipped files may go again" } } } }
                val announced = HashSet<Pair<Long, Long>>()
                while (true) {
                    val queue = repo.queueNow().filter { it.job.pending }
                    val unfinished = queue.filter { (it.torrentId to it.fileId) !in finishedOrFailed }
                    // Another device's job without a fresh link waits for that device; the run goes on (D-122).
                    val g = guests
                    val held = unfinished.filter { it.owner != null && (g == null || !g.ready(it)) }
                    held.forEach { h ->
                        if (announced.add(h.torrentId to h.fileId)) {
                            val why = g?.waitingText(h) ?: "Waiting for ${h.ownerName ?: "its device"}"
                            AppLog.i("Run") { "Job ${h.torrentId}/${h.fileId}: $why" }
                            repo.setJob(h.torrentId, h.fileId, h.job, why, null)
                        }
                    }
                    val open = unfinished - held.toSet()
                    if (open.isEmpty()) {
                        if (held.isNotEmpty()) _state.update { it.copy(message = "${held.size} job(s) wait for the device that added them") }
                        break
                    }
                    val item = open.firstOrNull { book.eligible(it.torrentId to it.fileId) }
                    if (item == null) {
                        // Only skipped files are left: wait for the first timer, a sign of recovery or Retry now.
                        val until = open.mapNotNull { book[it.torrentId to it.fileId]?.nextTry }.minOrNull() ?: mono()
                        val ms = (until - mono()).coerceAtLeast(0)
                        val n = open.size
                        AppLog.i("Run") { "Only skipped files left ($n); waiting up to ${ms / 1000} s" }
                        val why = waitFor(ms, Waiting(Waiting.Kind.Lazy, System.currentTimeMillis() + ms, "$n skipped file(s) wait to retry. Next try in ${formatDuration(ms / 1000)}, or sooner when the connection changes."))
                        if (why == Wake.RetryNow) book.releaseAll()
                        continue
                    }
                    val key = item.torrentId to item.fileId
                    numbered += key
                    val index = numbered.indexOf(key) + 1
                    val count = numbered.size + open.count { (it.torrentId to it.fileId) !in numbered }
                    val destination = defaultFolder()
                    val guest = item.owner != null
                    // The torrent's sorting folder is decided for good before its first file (D-066).
                    if (!guest) runCatching { repo.freezeCategory(item.torrentId, destination.path) }.onFailure { e -> AppLog.e("Run", e) { "Couldn't store the torrent's category" } }
                    // Another device's job goes under the default folder, in Guests/ or Private/ (D-122).
                    val placed = if (guest) null else repo.resolver(destination.path)(item)
                    val where = placed?.destination ?: destination.path
                    val target = if (guest) g!!.target(item, destination) else placed!!.file(item.path)
                    curTarget = target
                    val ahead = queue.takeWhile { it !== item }.map { it.torrentId to it.fileId }.toSet()
                    val entry = book[key]
                    val recoveryTry = entry?.recoveryTry == true
                    entry?.recoveryTry = false
                    _state.update { it.copy(index = index, count = count, current = item, done = 0, total = item.size, bytesPerSecond = 0, etaSeconds = null, waiting = null, message = "Resolving link for file $index/$count") }
                    AppLog.i("Run") { "File $index/$count: ${item.path} -> ${target.path} (${item.size} bytes, on disk ${target.length()})" + (entry?.let { " · skipped before, round ${it.round}" } ?: "") }

                    var retries = 0
                    var firstAttempt = true
                    var result: FileResult? = null
                    var skip: FileResult.Transient? = null
                    var switched = false
                    while (true) {
                        awaitConnection()
                        repo.setJob(item.torrentId, item.fileId, JobState.Downloading, bytes = target.length())
                        _state.update { it.copy(current = item, waiting = null) }
                        val a = attempt(repo, target, item, key, ahead, book)
                        if (a.progressed) { retries = 0; holding = false; holds = 0 }
                        val r = a.result
                        if (r == null) { switched = true; break }   // a skipped file earlier in the queue goes first
                        if (r !is FileResult.Transient) { result = r; break }
                        AppLog.i("Run") { "File $index/$count: ${r.message} (progress ${a.progressed}, network ${net?.status?.value})" }
                        // Offline: nothing is spent; the next attempt waits for the connection.
                        if (r.network && net != null && !net.online) continue
                        if (recoveryTry && firstAttempt && !a.progressed) {
                            // Brought back because other files work, yet it failed at once: its own problem.
                            book.markFileProblem(key)
                            skip = r
                            break
                        }
                        firstAttempt = false
                        if (r.network && !a.progressed && (holding || book.networkSuspect(except = key))) {
                            if (holding && entry != null) {
                                // While holding, a skipped file that still fails goes back to its timer; the next file probes.
                                book.defer(key)
                            } else {
                                holding = true
                                holds++
                                val ms = retry().holdWaitMillis(holds)
                                repo.setJob(item.torrentId, item.fileId, if (target.length() > 0) JobState.Paused else JobState.Queued, null, target.length())
                                AppLog.i("Run") { "Two files in a row lost the connection: holding ${ms / 1000} s" }
                                waitFor(ms, Waiting(Waiting.Kind.Hold, System.currentTimeMillis() + ms, "Two files in a row lost the connection. Waiting ${formatDuration(ms / 1000)}, or until the connection changes."))
                                book.releaseHold()
                            }
                            switched = true
                            break
                        }
                        retries++
                        val policy = retry()
                        if (retries > policy.retries) { skip = r; break }
                        val ms = policy.waitMillis(retries, r.retryAfterSeconds)
                        val text = "${r.message}. Retry $retries of ${policy.retries} in ${formatDuration((ms + 999) / 1000)}"
                        AppLog.i("Run") { "File $index/$count: retry $retries of ${policy.retries} in $ms ms" }
                        waitFor(ms, Waiting(Waiting.Kind.Retry, System.currentTimeMillis() + ms, text))
                    }
                    if (switched) {
                        // Back to its own state: still skipped for now (with its reason), or simply paused.
                        val kept = book[key]
                        if (kept != null) repo.setJob(item.torrentId, item.fileId, JobState.Retrying, kept.reason, target.length())
                        else if (repo.queueNow().any { it.torrentId == item.torrentId && it.fileId == item.fileId && it.job == JobState.Downloading }) {
                            repo.setJob(item.torrentId, item.fileId, if (target.length() > 0) JobState.Paused else JobState.Queued, null, target.length())
                        }
                        continue
                    }
                    if (skip != null) {
                        val e = book.skip(key, skip.network, skip.message)
                        if (e == null) {
                            finishedOrFailed += key
                            val why = FileResult.Failed("${skip.message}; still failing after ${retry().lazyRounds} later tries")
                            repo.setJob(item.torrentId, item.fileId, JobState.NeedsAttention, why.message, target.length())
                            _state.update { it.copy(problems = it.problems + ItemOutcome(item.torrentId, item.fileId, item.path, why), message = "${item.path.substringAfterLast('/')}: ${why.message}") }
                        } else {
                            val wait = formatDuration(retry().lazyWaitMillis(e.round) / 1000)
                            val reason = "${skip.message}. " + if (e.network) "Tries again when another file downloads, or in $wait" else "Tries again in $wait"
                            AppLog.i("Run") { "File $index/$count skipped for now (round ${e.round}): $reason" }
                            repo.setJob(item.torrentId, item.fileId, JobState.Retrying, reason, target.length())
                            _state.update { it.copy(message = "${item.path.substringAfterLast('/')}: skipped for now. $reason") }
                        }
                        continue
                    }
                    val done = result!!
                    finishedOrFailed += key
                    book.clear(key)
                    AppLog.i("Run") { "File $index/$count result: ${done::class.simpleName} ${done.message}" }
                    val sealProblem = if (guest && item.private && (done is FileResult.Done || done is FileResult.AlreadyComplete)) g!!.seal(item, target) else null
                    if (sealProblem != null) {
                        AppLog.e("Run") { "Private job ${item.torrentId}/${item.fileId}: $sealProblem" }
                        repo.setJob(item.torrentId, item.fileId, JobState.NeedsAttention, sealProblem, target.length())
                        _state.update { it.copy(problems = it.problems + ItemOutcome(item.torrentId, item.fileId, item.path, FileResult.Failed(sealProblem)), message = "${item.path}: $sealProblem") }
                    } else if (done is FileResult.Done || done is FileResult.AlreadyComplete) {
                        repo.setJob(item.torrentId, item.fileId, JobState.Completed, bytes = item.size)
                        // The finished copy is saved on the endpoint of its volume (D-063); another device's file isn't this device's Saved (D-122).
                        if (!guest) runCatching {
                            repo.recordSaved(item.torrentId, item.fileId, item.path, item.size, target, if (done is FileResult.Done) "download" else "found")
                        }.onFailure { e -> AppLog.e("Run", e) { "Couldn't record the saved copy" } }
                        if (placed != null) runCatching { listOriginal(repo, item, placed, target) }.onFailure { e -> AppLog.e("Run", e) { "Couldn't add the file to the list of original names" } }
                        // Downloads (not files found already complete) go into the journal (D-059).
                        if (done is FileResult.Done) lastSession?.let { s ->
                            runCatching { repo.addJournal(s.entry(item, where)) }.onFailure { e -> AppLog.e("Run", e) { "Couldn't write the journal entry" } }
                        }
                        _state.update { it.copy(finished = it.finished + 1, message = "${item.path.substringAfterLast('/')}: ${done.message}") }
                    } else {
                        repo.setJob(item.torrentId, item.fileId, JobState.NeedsAttention, done.message, target.length())
                        _state.update { it.copy(problems = it.problems + ItemOutcome(item.torrentId, item.fileId, item.path, done), message = "${item.path.substringAfterLast('/')}: ${done.message}") }
                        // Out of space: later files would fail the same way (spec 08-downloads.md, Preflight).
                        if (done is FileResult.NoSpace) break
                    }
                }
                netWatch?.cancel()
            }
            restoreSkipped(repo)
            _state.update {
                it.copy(running = false, current = null, waiting = null, ended = true, message = when {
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
                runCatching { restoreSkipped(repo) }
                _state.update {
                    it.copy(running = false, paused = true, waiting = null, message = "Paused. ${it.current?.path?.substringAfterLast('/') ?: "The partial file"} resumes where it stopped.")
                }
            }
            throw e
        } catch (e: Exception) {
            AppLog.e("Run", e) { "Run stopped by an error" }
            // Never silent: an unexpected error ends the run with its reason; partials stay resumable.
            _state.value.current?.let { c ->
                runCatching { repo.setJob(c.torrentId, c.fileId, JobState.NeedsAttention, "Stopped by an error: ${Redact.text(e.message ?: e.javaClass.simpleName)}", curTarget?.length() ?: 0) }
            }
            runCatching { restoreSkipped(repo) }
            _state.update { it.copy(running = false, current = null, waiting = null, message = "Stopped by an error: ${Redact.text(e.message ?: e.javaClass.simpleName)}. Partial files resume next time.") }
        }
    }

    /** Skipped-for-now lasts one run: each Start begins fresh, in queue order (D-104). */
    private suspend fun restoreSkipped(repo: LibraryRepository) {
        repo.queueNow().filter { it.job == JobState.Retrying }.forEach {
            repo.setJob(it.torrentId, it.fileId, if (it.bytesOnDisk > 0) JobState.Paused else JobState.Queued, null, null)
        }
    }

    private class Attempt(val result: FileResult?, val progressed: Boolean)

    /**
     * One try at [item]. Watches the download: once it has made progress (8 MiB or 60 s) the
     * network works, so files skipped for a network reason may go again, and if one of them is
     * earlier in the queue ([ahead]) this file pauses cleanly and the run switches back to it
     * (result null). The partial file stays and resumes later.
     */
    private suspend fun attempt(repo: LibraryRepository, target: File, item: QueueItemEntity, key: Pair<Long, Long>, ahead: Set<Pair<Long, Long>>, book: RetryBook): Attempt = coroutineScope {
        var progressed = false
        var switching = false
        val started = mono()
        lastSession = null
        val dl = async { runOne(repo, target, item, restart = synchronized(this@DownloadRunner) { restart.remove(key) }) }
        var ticks = 0
        val watch = launch {
            while (true) {
                delay(1_000)
                val s = lastSession ?: continue
                // The History session row (D-141): written once bytes arrive, checkpointed each minute.
                if (++ticks % CHECKPOINT_TICKS == 0 || (s.rowId == 0L && s.done > s.startBytes)) withContext(NonCancellable) { record(repo, item, s, SessionOutcome.RUNNING) }
                if (!progressed && madeProgress(s.done - s.startBytes, mono() - started)) {
                    progressed = true
                    net?.reportReachable()
                    if (book.recover(progress = true)) AppLog.i("Run") { "This file is downloading fine: skipped files may go again" }
                }
                if (progressed && book.keys.any { it in ahead && book.eligible(it) }) {
                    AppLog.i("Run") { "A skipped file earlier in the queue goes first; pausing ${item.path} (it resumes later)" }
                    _state.update { it.copy(message = "Switching back to a skipped file earlier in the queue") }
                    switching = true
                    dl.cancel()
                    break
                }
            }
        }
        var outcome = SessionOutcome.FAILED
        try {
            val r = dl.await()
            outcome = outcomeOf(r)
            val s = lastSession
            if (!progressed && s != null && madeProgress(s.done - s.startBytes, mono() - started)) { progressed = true; book.recover(progress = true) }
            Attempt(r, progressed)
        } catch (e: CancellationException) {
            outcome = if (switching) SessionOutcome.SWITCHED else SessionOutcome.PAUSED
            if (switching && isActive) Attempt(null, progressed) else throw e
        } finally {
            withContext(NonCancellable) {
                watch.cancelAndJoin()   // a checkpoint in flight finishes first, so the row is written once
                lastSession?.let { s -> record(repo, item, s, outcome) }
            }
        }
    }

    private fun outcomeOf(r: FileResult): String = when (r) {
        is FileResult.Done, is FileResult.AlreadyComplete -> SessionOutcome.FINISHED
        is FileResult.Transient -> if (r.network) SessionOutcome.OFFLINE else SessionOutcome.RETRY
        else -> SessionOutcome.FAILED
    }

    /**
     * Writes [s] as a History session row (D-141): inserted once it has fetched bytes, updated
     * after. A session that fetched nothing leaves no row. Never fails the download.
     */
    private suspend fun record(repo: LibraryRepository, item: QueueItemEntity, s: Session, outcome: String) {
        if (s.rowId == 0L && s.done <= s.startBytes) return
        val row = s.row(item, outcome)
        try {
            if (s.rowId == 0L) s.rowId = repo.addSession(row) else repo.updateSession(row.copy(id = s.rowId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e("Run", e) { "Couldn't write the download session" }
        }
    }

    private enum class Wake { Timeout, Network, RetryNow }

    /**
     * Waits [ms] or until the network changes or the user taps Retry now, showing [w] (never
     * silent). A pause cancels it at once.
     */
    private suspend fun waitFor(ms: Long, w: Waiting): Wake {
        _state.update { it.copy(waiting = w, bytesPerSecond = 0, etaSeconds = null) }
        try {
            val events = listOfNotNull(
                net?.changes?.drop(1)?.map { Wake.Network },
                retryNowSignal.drop(1).map { Wake.RetryNow },
            ).merge()
            return withTimeoutOrNull(ms) { events.first() } ?: Wake.Timeout
        } finally {
            _state.update { it.copy(waiting = null) }
        }
    }

    /**
     * No connection: wait, spending no retries, until Android reports one (D-104). A network
     * without verified internet (Limited) is tried every 2 minutes, because Android's check can
     * be wrong; a request that gets through marks the device online.
     */
    private suspend fun awaitConnection() {
        val n = net ?: return
        while (n.status.value != NetworkMonitor.Status.Online) {
            val offline = n.status.value == NetworkMonitor.Status.Offline
            AppLog.i("Run") { "Waiting for a connection (${n.status.value})" }
            val text = if (offline) "You're offline. Downloads resume when you're back online." else "Connected, but the internet isn't reachable. Trying again every 2 min."
            val why = waitFor(if (offline) Long.MAX_VALUE else LIMITED_PROBE_MS, Waiting(Waiting.Kind.Offline, null, text))
            if (why != Wake.Network) return   // Retry now, or time to probe a Limited network
        }
        // A short settle, so a flapping connection doesn't start and stop at once.
        delay(SETTLE_MS)
    }

    private suspend fun runOne(repo: LibraryRepository, target: File, item: QueueItemEntity, restart: Boolean): FileResult {
        val g = if (item.owner != null) guests ?: return FileResult.Transient("Jobs from other devices can't run here now", network = false) else null
        // A finished private blob carries its trailer, so it is longer than the file (D-122).
        if (g != null && !restart && item.private && g.sealed(item, target)) return FileResult.AlreadyComplete
        val transform = try { g?.scrambler(item) } catch (e: Exception) { return FileResult.Failed(e.message ?: "Can't encrypt this private file here") }
        val sidecar = Sidecar(item.torrentId, item.fileId, item.path, item.size, repo.accountIdFor(item.torrentId), Instant.now().truncatedTo(ChronoUnit.SECONDS).toString())
        // A finished or foreign file is decided before going online.
        if (!restart && target.exists() && !Sidecar.fileFor(target).exists()) {
            return if (target.length() == item.size) FileResult.AlreadyComplete else FileResult.Conflict(target.length())
        }
        val url = if (g != null) {
            g.link(item) ?: return FileResult.Transient("${item.ownerName ?: "The device that added it"} didn't send a fresh link", network = false)
        } else try {
            repo.downloadUrl(item.torrentId, item.fileId)
        } catch (e: TorBoxException.Network) {
            return FileResult.Transient("Couldn't get a download link: ${e.message}", network = true)
        } catch (e: TorBoxException.Http) {
            return if (e.status in FileDownloader.TRANSIENT_CODES) FileResult.Transient("Couldn't get a download link: ${e.message}", network = false)
            else FileResult.Failed("Couldn't get a download link: ${e.message}")
        } catch (e: TorBoxException) {
            return FileResult.Failed("Couldn't get a download link: ${e.message}")
        } catch (e: java.io.IOException) {
            return FileResult.Transient("Couldn't get a download link: ${Redact.text(e.message ?: e.javaClass.simpleName)}", network = true)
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
        }, restart, transform)
    }

    private companion object {
        const val UI_INTERVAL_NS = 250_000_000L
        const val LIMITED_PROBE_MS = 120_000L
        const val SETTLE_MS = 2_000L
        /** Seconds between checkpoints of a running session's row (D-141). */
        const val CHECKPOINT_TICKS = 60
    }

    /** The current file's download session, for its journal entry. */
    @Volatile private var lastSession: Session? = null

    private class Session(val startedAt: Instant, val startNs: Long, val startBytes: Long, val meter: SpeedMeter) {
        @Volatile var done: Long = startBytes
        /** The History row's id once written (D-141). */
        @Volatile var rowId: Long = 0

        fun row(item: QueueItemEntity, outcome: String) = SessionEntity(
            torrentId = item.torrentId, fileId = item.fileId, path = item.path, size = item.size,
            startedAt = startedAt.truncatedTo(ChronoUnit.SECONDS).toString(),
            endedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
            startBytes = startBytes, endBytes = done,
            seconds = ((System.nanoTime() - startNs) / 1_000_000_000L).coerceAtLeast(1),
            peakBytesPerSecond = meter.peak, outcome = outcome,
        )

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

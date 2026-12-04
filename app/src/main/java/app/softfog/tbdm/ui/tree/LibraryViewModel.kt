package app.softfog.tbdm.ui.tree

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.softfog.tbdm.api.TorBoxException
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.download.DownloadRunner
import app.softfog.tbdm.download.ItemOutcome
import app.softfog.tbdm.download.RunState
import app.softfog.tbdm.download.Sidecar
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.download.QueueBackup
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.data.DiskFacts
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.reconcile
import app.softfog.tbdm.storage.StorageRouter
import app.softfog.tbdm.storage.writeAtomically
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import app.softfog.tbdm.data.ProfileStore
import java.io.File
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.filter.Query
import app.softfog.tbdm.filter.Rank
import kotlinx.coroutines.FlowPreview
import app.softfog.tbdm.data.TorrentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Result of the free-space check before a run. [free] is null when it can't be measured. */
data class Preflight(val need: Long, val free: Long?) {
    /** Keeps a margin so the tablet never fills up completely. */
    val fits: Boolean get() = free == null || need + MARGIN <= free
    /** Needs of 1 GiB or more are stated up front and confirmed (spec 08-downloads.md, Preflight). */
    val large: Boolean get() = need >= GIB

    companion object {
        const val GIB = 1L shl 30
        const val MARGIN = 64L shl 20
    }
}

/** Interrupted downloads found on disk: [items] can be queued, [unknown] aren't in this library. */
data class Interrupted(val items: List<QueueItemEntity> = emptyList(), val unknown: Int = 0)

/** A removal waiting for the user's OK (D-033): how many jobs, how many partly or fully downloaded. */
data class RemoveAsk(val keys: Set<Pair<Long, Long>>, val partial: Int, val completed: Int, val title: String)

/** Refresh progress shown under the top app bar while a refresh runs. */
sealed interface RefreshState {
    data object Idle : RefreshState
    data class Running(val pages: Int, val torrents: Int) : RefreshState
}

/** Library screen state: cache first, then a background refresh (spec 04-library-cache.md, D-010). */
class LibraryViewModel(
    private val repo: LibraryRepository,
    private val downloads: DownloadRunner,
    private val destinationFlow: Flow<String>,
    private val storage: StorageRouter = StorageRouter.plain,
) : ViewModel() {

    /** Download folder (spec 09-storage.md). */
    val destination: StateFlow<String> =
        destinationFlow.stateIn(viewModelScope, SharingStarted.Eagerly, ProfileStore.DEFAULT_DESTINATION)

    /** The download run: progress, outcome and problems (spec 08-downloads.md). */
    val run: StateFlow<RunState> = downloads.state

    /**
     * Free-space preflight: bytes still to write for the whole queue (partials count only
     * their missing part, finished files nothing) against free space at the destination.
     */
    suspend fun preflight(): Preflight = withContext(Dispatchers.IO) {
        val dest = File(destination.value)
        var need = 0L
        for (item in repo.queueNow().filter { it.job.pending }) {
            val target = File(dest, item.path)
            need += when {
                !target.exists() -> item.size
                Sidecar.fileFor(target).exists() -> (item.size - target.length()).coerceAtLeast(0)
                else -> 0
            }
        }
        Preflight(need, StorageAccess.freeBytes(dest.path))
    }

    fun restartFromZero(o: ItemOutcome) = downloads.restartFromZero(o.torrentId, o.fileId)

    fun clearProblems() = downloads.clearProblems()

    val torrents: StateFlow<List<TorrentEntity>?> =
        repo.torrents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _order = MutableStateFlow(RootOrder.Newest)
    val order: StateFlow<RootOrder> = _order.asStateFlow()

    private val expanded = MutableStateFlow<Set<String>>(emptySet())

    private val _focused = MutableStateFlow<Node?>(null)
    val focused: StateFlow<Node?> = _focused.asStateFlow()

    /** The tree, rebuilt off the main thread when the library or the order changes. */
    private val roots: StateFlow<List<Node.Torrent>?> =
        combine(repo.torrents, repo.files, _order) { t, f, o ->
            TreeBuilder.build(
                t.map { TreeTorrent(it.id, it.name, it.size, it.createdAt, it.cachedAt) },
                f.map { TreeFile(it.torrentId, it.fileId, it.path, it.size) },
                o,
            )
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The filter text as typed. */
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    fun setQuery(text: String) { _query.value = text }

    /** Last match set, reused when the query only grows (spec 06-filter.md). */
    private var lastMatch: Pair<String, Set<String>>? = null

    /** The tree to show: everything, or the filtered tree when a query is set. */
    @OptIn(FlowPreview::class)
    private val shown: StateFlow<Shown?> =
        combine(roots, _query.debounce { if (it.isEmpty()) 0 else 120 }) { r, q -> r?.let { filter(it, q) } }
            .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private data class Shown(val roots: List<Node.Torrent>, val filtering: Boolean, val matches: Int)

    private fun filter(roots: List<Node.Torrent>, raw: String): Shown {
        val query = Query.parse(raw)
        if (query.isEmpty) { lastMatch = null; return Shown(roots, false, 0) }
        val all = roots.flatMap { TreeBuilder.filesUnder(it) }
        val previous = lastMatch
        val narrowing = previous != null && raw.startsWith(previous.first) && '|' !in raw && '!' !in raw
        val ranks = HashMap<String, Rank>()
        all.forEachIndexed { i, f ->
            if (narrowing && f.key !in previous!!.second) return@forEachIndexed
            query.rank(f.path, i)?.let { ranks[f.key] = it }
        }
        lastMatch = raw to ranks.keys
        return Shown(TreeBuilder.filtered(roots, ranks), true, ranks.size)
    }

    /** Marked files = queued files (spec 07-queue.md), as tree keys. */
    val queue: StateFlow<List<QueueItemEntity>> =
        repo.queue.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val markedKeys = queue.map { q -> q.mapTo(HashSet()) { "f${it.torrentId}:${it.fileId}" } as Set<String> }

    /**
     * Each queued file's progress, by tree key: bytes on disk from the database, live bytes for
     * the file downloading now. The live part is sampled once a second so the tree stays calm.
     */
    @OptIn(FlowPreview::class)
    private val jobs: Flow<Map<String, JobProgress>> =
        combine(queue, run.sample(1_000).onStart { emit(run.value) }) { q, r ->
            val cur = r.current?.takeIf { r.running }
            q.associate { item ->
                val live = cur != null && cur.torrentId == item.torrentId && cur.fileId == item.fileId
                "f${item.torrentId}:${item.fileId}" to JobProgress(if (live) r.done else item.bytesOnDisk, item.size, if (live) JobState.Downloading else item.job)
            }
        }

    /** Visible lines; null until the cache has loaded. Filtering shows everything expanded. */
    val rows: StateFlow<List<TreeRow>?> =
        combine(shown, expanded, markedKeys, jobs) { s, e, m, j -> s?.let { TreeBuilder.flatten(it.roots, if (it.filtering) null else e, m, j) } }
            .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "N matches" while filtering, else null. */
    val matchCount: StateFlow<Int?> =
        shown.map { if (it?.filtering == true) it.matches else null }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Checkbox: marks every unmarked file below [row] (appended in displayed order), or
     * unmarks them all when all are marked. While filtering, only visible files count.
     */
    fun toggleMark(row: TreeRow) {
        val files = TreeBuilder.filesUnder(row.node)
        viewModelScope.launch {
            if (row.state == Mark.All) {
                askRemove(files.mapTo(HashSet()) { it.torrentId to it.fileId }, row.node.name)
            } else {
                repo.enqueue(files.map { QueueItemEntity(it.torrentId, it.fileId, 0, it.path, it.size) })
                // Files already (partly) on disk show their real state right away.
                if (!run.value.running) reconcileJobs(File(destination.value))
            }
        }
    }

    /** Asks before removing [item] from the queue (D-033). */
    fun removeFromQueue(item: QueueItemEntity) = askRemove(setOf(item.torrentId to item.fileId), item.path.substringAfterLast('/'))

    /** Asks before removing every completed job; their files stay on disk. */
    fun removeCompleted() =
        askRemove(queue.value.filter { it.job == JobState.Completed }.mapTo(HashSet()) { it.torrentId to it.fileId }, "completed jobs")

    private val _removeAsk = MutableStateFlow<RemoveAsk?>(null)
    val removeAsk: StateFlow<RemoveAsk?> = _removeAsk.asStateFlow()

    private fun askRemove(keys: Set<Pair<Long, Long>>, what: String) {
        val jobs = queue.value.filter { (it.torrentId to it.fileId) in keys }
        if (jobs.isEmpty()) return
        _removeAsk.value = RemoveAsk(
            keys,
            partial = jobs.count { it.job != JobState.Completed && it.bytesOnDisk > 0 },
            completed = jobs.count { it.job == JobState.Completed },
            title = if (jobs.size == 1) "Remove ${jobs.first().path.substringAfterLast('/')} from the queue?" else "Remove ${jobs.size} jobs ($what) from the queue?",
        )
    }

    fun confirmRemove() {
        val ask = _removeAsk.value ?: return
        _removeAsk.value = null
        viewModelScope.launch { repo.dequeue(ask.keys) }
    }

    fun cancelRemove() { _removeAsk.value = null }

    /**
     * Moves [item] to [input] (1-based). Bad or out-of-range input warns and clamps to the
     * nearest legal position (spec 07-queue.md). Returns the message to show, if any.
     */
    fun moveInQueue(item: QueueItemEntity, input: String): String? {
        val n = queue.value.size
        val wanted = input.trim().toIntOrNull()
        val (target, warning) = when {
            wanted == null -> item.position to "\"$input\" isn't a number; the item stays at ${item.position}"
            wanted < 1 -> 1 to "Position $wanted is out of range (1–$n); moved to 1"
            wanted > n -> n to "Position $wanted is out of range (1–$n); moved to $n"
            else -> wanted to null
        }
        if (target != item.position) viewModelScope.launch { repo.moveTo(item.torrentId, item.fileId, target) }
        return warning
    }

    /** Keys of files present in the library, to flag queue items that left TorBox. */
    val libraryFileKeys: StateFlow<Set<Pair<Long, Long>>> =
        repo.files.map { f -> f.mapTo(HashSet()) { it.torrentId to it.fileId } as Set<Pair<Long, Long>> }
            .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun toggleOrder() { _order.update { if (it == RootOrder.Alpha) RootOrder.Newest else RootOrder.Alpha } }

    /** Tap on a row: focus it, and expand or collapse it if it has children. */
    fun tap(node: Node) {
        _focused.value = node
        if (node !is Node.File) expanded.update { if (node.key in it) it - node.key else it + node.key }
    }

    fun expandAllBelow(node: Node) {
        _focused.value = node
        expanded.update { it + TreeBuilder.allBelow(node) }
    }

    fun collapseAllBelow(node: Node) {
        expanded.update { it - TreeBuilder.allBelow(node) }
    }

    val refreshedAt: StateFlow<String?> =
        repo.refreshedAt.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _refresh = MutableStateFlow<RefreshState>(RefreshState.Idle)
    val refresh: StateFlow<RefreshState> = _refresh.asStateFlow()

    /** One-shot messages for the snackbar. */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** True after TorBox rejected the key: the screen shows a persistent banner. */
    private val _keyRejected = MutableStateFlow(false)
    val keyRejected: StateFlow<Boolean> = _keyRejected.asStateFlow()

    private var job: Job? = null

    init { refresh(bypassCache = false) }

    /** Starts a refresh unless one is running. [bypassCache] forces TorBox to rebuild its list. */
    fun refresh(bypassCache: Boolean) {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            _refresh.value = RefreshState.Running(0, 0)
            val message = try {
                val result = repo.refresh(bypassCache) { pages, count -> _refresh.value = RefreshState.Running(pages, count) }
                _keyRejected.value = false
                result.summary
            } catch (e: TorBoxException.Unauthorized) {
                _keyRejected.value = true
                "TorBox rejected the API key"
            } catch (e: TorBoxException.Network) {
                val at = refreshedAt.value
                if (at != null) "Offline, showing cache from ${LocalTime.dateTimeIso(at)}" else "Offline, no cached library yet"
            } catch (e: TorBoxException) {
                "Refresh failed: ${e.message}"
            } finally {
                _refresh.value = RefreshState.Idle
            }
            _messages.send(message)
        }
    }

    /**
     * Interrupted downloads (spec 08-downloads.md, Interrupted-download scan): `*.tbdm`
     * sidecars under the destination whose file is in this account's library and not queued.
     * Works offline; runs at start, after each run and when the destination changes.
     */
    private val _interrupted = MutableStateFlow(Interrupted())
    val interrupted: StateFlow<Interrupted> = _interrupted.asStateFlow()

    init {
        viewModelScope.launch {
            combine(destination, run.map { it.running }.distinctUntilChanged()) { d, r -> d to r }
                .collectLatest { (dest, running) ->
                    if (!running) {
                        reconcileJobs(File(dest))
                        _interrupted.value = scanInterrupted(File(dest))
                    }
                }
        }
    }

    /**
     * Reconcile scan (spec 08-downloads.md, Job state and restore): each job's state and bytes
     * on disk from its file and sidecar, through plain paths. Only while no run is active.
     */
    private suspend fun reconcileJobs(dest: File) = withContext(Dispatchers.IO) {
        for (item in repo.queueNow()) {
            val target = File(dest, item.path)
            val disk = DiskFacts(target.isFile, if (target.isFile) target.length() else 0, Sidecar.fileFor(target).exists() || Sidecar.tmpFor(target).exists())
            val next = reconcile(item.job, item.reason, item.bytesOnDisk, item.size, disk, target.path) ?: continue
            repo.setJob(item.torrentId, item.fileId, next.state, next.reason, next.bytes)
        }
    }

    private fun backupFile(dest: String = destination.value) = File(dest, QueueBackup.fileName(repo.accountId))

    /** Jobs found in the queue backup when this profile's queue is empty (D-032). */
    private val _restore = MutableStateFlow<QueueBackup?>(null)
    val restore: StateFlow<QueueBackup?> = _restore.asStateFlow()

    /** Set once the restore check has run, so an empty queue never overwrites a backup before it is offered. */
    private val restoreChecked = MutableStateFlow(false)

    private suspend fun offerRestore() {
        // The saved destination, not the placeholder the state starts with.
        val dest = destinationFlow.first()
        val backup = withContext(Dispatchers.IO) {
            if (repo.queueNow().isNotEmpty()) return@withContext null
            backupFile(dest).takeIf { it.isFile }?.let { runCatching { QueueBackup.decode(it.readText()) }.getOrNull() }
        }
        if (backup != null && backup.jobs.isNotEmpty() && (backup.accountId == null || repo.accountId == null || backup.accountId == repo.accountId)) {
            _restore.value = backup
        }
        restoreChecked.value = true
    }

    /** Puts the backed-up jobs back in their order and states; the reconcile scan then checks them on disk. */
    fun restoreJobs() {
        val backup = _restore.value ?: return
        _restore.value = null
        viewModelScope.launch {
            repo.enqueue(backup.jobs.map { QueueItemEntity(it.torrentId, it.fileId, 0, it.path, it.size, it.state, it.reason) })
            reconcileJobs(File(destination.value))
            _messages.send("Restored ${backup.jobs.size} job(s)")
        }
    }

    fun dismissRestore() { _restore.value = null }

    /**
     * Writes the queue backup a few seconds after the queue settles, atomically, through the
     * back end for the destination (an SD card goes through SAF). An empty queue is written
     * only after this session has seen jobs, so a fresh install never erases a backup.
     */
    @OptIn(FlowPreview::class)
    private suspend fun backupQueue() {
        restoreChecked.first { it }
        var sawJobs = false
        repo.queue.debounce(BACKUP_DEBOUNCE_MS).collectLatest { q ->
            if (q.isNotEmpty()) sawJobs = true
            if (!sawJobs || _restore.value != null) return@collectLatest
            val file = backupFile()
            val backup = QueueBackup(
                accountId = repo.accountId,
                writtenAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                jobs = q.map { QueueBackup.Job(it.torrentId, it.fileId, it.path, it.size, it.state, it.reason) },
            )
            withContext(Dispatchers.IO) {
                runCatching {
                    val backend = storage.backendFor(file)
                    file.parentFile?.let(backend::mkdirs)
                    backend.writeAtomically(file, backup.encode())
                }.onFailure { _messages.send("Couldn't write the queue backup ${file.name}: ${it.message}") }
            }
        }
    }

    private suspend fun scanInterrupted(dest: File): Interrupted = withContext(Dispatchers.IO) {
        if (!dest.isDirectory) return@withContext Interrupted()
        val queued = repo.queueNow().mapTo(HashSet()) { it.torrentId to it.fileId }
        val found = ArrayList<QueueItemEntity>()
        var unknown = 0
        dest.walkTopDown().filter { it.isFile && it.name.endsWith(Sidecar.SUFFIX) }.forEach { f ->
            val sc = Sidecar.read(f)
            if (sc == null) { unknown++; return@forEach }
            if (sc.accountId != null && repo.accountId != null && sc.accountId != repo.accountId) return@forEach
            // Match by ids when the path still agrees, else by path (ids can change on re-add).
            val entity = repo.file(sc.torrentId, sc.fileId)?.takeIf { it.path == sc.path } ?: repo.fileByPath(sc.path)
            if (entity == null) { unknown++; return@forEach }
            val key = entity.torrentId to entity.fileId
            if (key !in queued) found += QueueItemEntity(entity.torrentId, entity.fileId, 0, entity.path, entity.size)
        }
        Interrupted(found.distinctBy { it.torrentId to it.fileId }, unknown)
    }

    /** Appends every interrupted file to the end of the queue. */
    fun queueInterrupted() {
        val items = _interrupted.value.items
        if (items.isEmpty()) return
        viewModelScope.launch {
            repo.enqueue(items)
            if (!run.value.running) reconcileJobs(File(destination.value))
            _interrupted.value = Interrupted(emptyList(), _interrupted.value.unknown)
            _messages.send("Queued ${items.size} interrupted download(s); they resume where they stopped")
        }
    }


    private companion object {
        const val BACKUP_DEBOUNCE_MS = 3_000L
    }

    // Last in the class on purpose: viewModelScope starts coroutines immediately (Main.immediate),
    // so they must not run before the properties they use are initialised (0.4.0 crashed on that).
    init {
        viewModelScope.launch { offerRestore() }
        viewModelScope.launch { backupQueue() }
    }

    override fun onCleared() {
        repo.close()
    }
}

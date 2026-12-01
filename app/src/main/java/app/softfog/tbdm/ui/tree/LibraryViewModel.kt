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

/** Refresh progress shown under the top app bar while a refresh runs. */
sealed interface RefreshState {
    data object Idle : RefreshState
    data class Running(val pages: Int, val torrents: Int) : RefreshState
}

/** Library screen state: cache first, then a background refresh (spec 04-library-cache.md, D-010). */
class LibraryViewModel(
    private val repo: LibraryRepository,
    private val downloads: DownloadRunner,
    destinationFlow: Flow<String>,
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
        for (item in repo.queueNow()) {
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

    /** Visible lines; null until the cache has loaded. Filtering shows everything expanded. */
    val rows: StateFlow<List<TreeRow>?> =
        combine(shown, expanded, markedKeys) { s, e, m -> s?.let { TreeBuilder.flatten(it.roots, if (it.filtering) null else e, m) } }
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
                repo.dequeue(files.mapTo(HashSet()) { it.torrentId to it.fileId })
            } else {
                repo.enqueue(files.map { QueueItemEntity(it.torrentId, it.fileId, 0, it.path, it.size) })
            }
        }
    }

    fun removeFromQueue(item: QueueItemEntity) {
        viewModelScope.launch { repo.dequeue(setOf(item.torrentId to item.fileId)) }
    }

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
                if (at != null) "Offline, showing cache from $at" else "Offline, no cached library yet"
            } catch (e: TorBoxException) {
                "Refresh failed: ${e.message}"
            } finally {
                _refresh.value = RefreshState.Idle
            }
            _messages.send(message)
        }
    }

    /** Rows to fill with the current file's progress: the file and every folder above it. */
    val progressKeys: StateFlow<Set<String>> =
        combine(roots, run.map { it.current?.let { c -> c.torrentId to c.fileId } }.distinctUntilChanged()) { r, cur ->
            if (r == null || cur == null) emptySet() else pathTo(r, "f${cur.first}:${cur.second}")
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private fun pathTo(roots: List<Node>, key: String): Set<String> {
        for (n in roots) {
            if (n.key == key) return setOf(key)
            val below = pathTo(n.children, key)
            if (below.isNotEmpty()) return below + n.key
        }
        return emptySet()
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
                .collectLatest { (dest, running) -> if (!running) _interrupted.value = scanInterrupted(File(dest)) }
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
            _interrupted.value = Interrupted(emptyList(), _interrupted.value.unknown)
            _messages.send("Queued ${items.size} interrupted download(s); they resume where they stopped")
        }
    }


    override fun onCleared() {
        repo.close()
    }
}

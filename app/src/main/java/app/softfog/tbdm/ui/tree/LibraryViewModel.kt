package app.softfog.tbdm.ui.tree

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.softfog.tbdm.api.TorBoxException
import app.softfog.tbdm.data.LibraryRepository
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
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Refresh progress shown under the top app bar while a refresh runs. */
sealed interface RefreshState {
    data object Idle : RefreshState
    data class Running(val pages: Int, val torrents: Int) : RefreshState
}

/** Library screen state: cache first, then a background refresh (spec 04-library-cache.md, D-010). */
class LibraryViewModel(private val repo: LibraryRepository) : ViewModel() {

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

    override fun onCleared() {
        repo.close()
    }
}

package app.softfog.tbdm.ui.tree

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.softfog.tbdm.api.TorBoxException
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.TorrentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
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
                t.map { TreeTorrent(it.id, it.name, it.size, it.createdAt) },
                f.map { TreeFile(it.torrentId, it.fileId, it.path, it.size) },
                o,
            )
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Visible lines; null until the cache has loaded. */
    val rows: StateFlow<List<TreeRow>?> =
        combine(roots, expanded) { r, e -> r?.let { TreeBuilder.flatten(it, e) } }
            .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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

package app.softfog.tbdm.ui.tree

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.softfog.tbdm.dev.Trace
import app.softfog.tbdm.api.TorBoxException
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.volumeKey
import app.softfog.tbdm.data.LibraryDao
import app.softfog.tbdm.data.Category
import app.softfog.tbdm.data.Categorizer
import app.softfog.tbdm.download.DownloadRunner
import app.softfog.tbdm.download.ItemOutcome
import app.softfog.tbdm.download.RunState
import app.softfog.tbdm.download.Sidecar
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.download.QueueBackup
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.data.DestinationRuleEntity
import app.softfog.tbdm.data.DiskFacts
import app.softfog.tbdm.data.RuleIndex
import app.softfog.tbdm.data.volumeKey
import app.softfog.tbdm.storage.BackupFolder
import app.softfog.tbdm.storage.FileMover
import app.softfog.tbdm.remote.toRunState
import app.softfog.tbdm.storage.MoveResult
import app.softfog.tbdm.data.TreePaths
import kotlinx.coroutines.withTimeoutOrNull
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.JobUpdate
import app.softfog.tbdm.data.JournalEntity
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
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/**
 * Result of the free-space check before a run, per storage volume (D-034). When a volume is
 * short, [need], [free] and [where] describe it; otherwise they describe the biggest need.
 * [total] is the whole run. [free] is null when it can't be measured.
 */
data class Preflight(val need: Long, val free: Long?, val where: String = "", val total: Long = need, /** False when [where] is on storage that is out. */ val attached: Boolean = true) {
    /** Keeps a margin so the tablet never fills up completely. */
    val fits: Boolean get() = attached && (free == null || need + MARGIN <= free)
    /** Needs of 1 GiB or more are stated up front and confirmed (spec 08-downloads.md, Preflight). */
    val large: Boolean get() = total >= GIB

    /** Why the run can't start, for a screen; null when it can. */
    val problem: String? get() = when {
        fits -> null
        !attached -> "${formatBytes(need)} of the queue goes to $where, which isn't attached. Put the storage back, or select those jobs in Transfers and use ⋮ → Move to…"
        else -> "The queue needs ${formatBytes(need)} at $where, but only ${free?.let(::formatBytes) ?: "unknown"} is free there (keeping 64 MiB spare). Remove items, change their destination or free space first."
    }

    companion object {
        const val GIB = 1L shl 30
        const val MARGIN = 64L shl 20
    }
}

/** How long Move to… and a new default folder wait for the target storage before saying it doesn't answer. */
private const val RELOCATE_CHECK_MS = 20_000L

/**
 * Runs [check], a blocking storage check, for at most [ms]; [late] is the answer when it takes
 * longer. A blocked file call can't be interrupted, so it is left to end by itself on its own thread.
 */
internal suspend fun checkWithin(ms: Long, late: String, check: () -> String?): String? {
    val answer = kotlinx.coroutines.CompletableDeferred<Result<String?>>()
    kotlin.concurrent.thread(name = "storage-check", isDaemon = true) { answer.complete(runCatching(check)) }
    val r = withTimeoutOrNull(ms) { answer.await() } ?: return late
    return r.getOrElse { it.message ?: it.javaClass.simpleName }
}

/** How often the storage line reads the volumes again while a run is active (D-138). */
private const val STORAGE_TICK_MS = 30_000L

/** Interrupted downloads found on disk: [items] can be queued, [unknown] aren't in this library. */
data class Interrupted(val items: List<QueueItemEntity> = emptyList(), val unknown: Int = 0, val keepUnsorted: Set<String> = emptySet())

/** A move in progress (D-034): file [index] of [count], [done] of [total] bytes. */
@kotlinx.serialization.Serializable
data class MoveState(val index: Int, val count: Int, val name: String, val done: Long, val total: Long)

/** One file to move when a destination changes. */
data class PlannedMove(
    val item: QueueItemEntity, val from: File, val to: File,
    /** Organize Shows (D-139): after the move, folders left empty from [from]'s folder up to (not including) this one go. */
    val tidyUpTo: File? = null,
)

/**
 * A destination change waiting for the user's choice because [moves] files are already started or
 * finished at the old place: move them too, or leave them (they then download again at the new place).
 */
data class DestAsk(
    val torrentId: Long,
    val relPath: String,
    val label: String,
    val newDestination: String?,
    val moves: List<PlannedMove>,
    /** Set when this is a change of the torrent's sorting folder (D-066), not of a destination rule. */
    val category: app.softfog.tbdm.data.Category? = null,
    /** The rules inside [relPath] that go too, so everything below follows the new destination (D-132). */
    val inside: List<String> = emptyList(),
    /** Set when this is a change of show folders (D-137), by torrent id; [torrentId] is then the first of them. */
    val shows: Map<Long, app.softfog.tbdm.data.ShowChoice>? = null,
    /** Smart show folders to store with [shows] (Collect into show…). */
    val showRules: List<app.softfog.tbdm.data.ShowRule>? = null,
    /** Organize Shows (D-139): remove the folders the moves leave empty. */
    val tidy: Boolean = false,
) {
    /** Restore original names. */
    val restores: Boolean get() = shows?.values?.any { it.restore } == true

    /** Where the files go, in words, for the messages. */
    val target: String get() = when {
        shows != null -> shows.values.firstOrNull()?.folder.let { f ->
            when {
                shows.values.all { it.pathsOnly } -> "tidy paths"
                restores -> "its original folders and names"
                f == null -> "the detected show folder"
                f.isEmpty() -> "no show folder"
                else -> "the show folder ${f.substringBefore('/')}"
            }
        }
        category != null -> category.folder?.let { "the $it folder" } ?: "no sorting folder"
        else -> newDestination ?: "the inherited folder"
    }
}

/**
 * Jobs about to go to another folder, waiting for the user's OK (D-070): a change of the default
 * download folder ([newDefault] set; ticks for active and completed jobs), or Transfers → Move to…
 * on selected jobs ([target] a folder, or [FOLLOW_DEFAULT] for the default folder).
 */
data class RelocateAsk(
    val target: String,
    val newDefault: String?,
    val jobs: List<app.softfog.tbdm.data.Relocation.Job>,
    val moveActive: Boolean = true,
    val moveCompleted: Boolean = false,
    /** Space and write checks are running. */
    val checking: Boolean = false,
    /** Why it can't go ahead (too little space, no write access). */
    val problem: String? = null,
    /**
     * "Don't move files" (D-071): only jobs with nothing on disk that follow the default go to the new
     * one; everything with data stays where it is, and jobs with their own folder keep it.
     */
    val keepFiles: Boolean = false,
) {
    val active: List<app.softfog.tbdm.data.Relocation.Job> get() = jobs.filterNot { it.completed }
    val completed: List<app.softfog.tbdm.data.Relocation.Job> get() = jobs.filter { it.completed }
    fun chosen(j: app.softfog.tbdm.data.Relocation.Job) = when {
        keepFiles -> !j.completed && j.onDisk == 0L && !j.ownRule
        j.completed -> moveCompleted
        else -> moveActive
    }
}

/** A removal waiting for the user's OK (D-033): how many jobs, how many partly or fully downloaded. */
data class RemoveAsk(val keys: Set<Pair<Long, Long>>, val partial: Int, val completed: Int, val title: String)

/** Refresh progress shown under the top app bar while a refresh runs. */
sealed interface RefreshState {
    data object Idle : RefreshState
    data class Running(val pages: Int, val torrents: Int) : RefreshState
}

/** Which profiles have had their launch refresh in this process (D-092). */
internal object LaunchRefresh {
    private val done = HashSet<String>()
    @Synchronized fun claim(profileId: String): Boolean = done.add(profileId)
    @Synchronized fun release(profileId: String) { done.remove(profileId) }
}

/** Library screen state: cache first, then a background refresh (spec 04-library-cache.md, D-010). */
class LibraryViewModel(
    private val repo: LibraryRepository,
    private val downloads: DownloadRunner,
    private val destinationFlow: Flow<String>,
    private val storage: StorageRouter = StorageRouter.plain,
    /** Asks the download service to pause (needs a Context, which the view model doesn't have). */
    private val pauseRun: () -> Unit = {},
    /** The device's mounted storage volumes now, for storage endpoints (D-063). */
    private val volumes: () -> List<app.softfog.tbdm.storage.MountedVolume> = { emptyList() },
    /** Stores a new default download folder (D-069). */
    private val setDefault: suspend (String) -> Unit = {},
    /** Android's view of the connection (D-104): a refresh that failed offline runs again when it's back. */
    private val network: app.softfog.tbdm.net.NetworkMonitor? = null,
    /**
     * The attached host whose mirror [repo] reads (D-110), or null for this device's own session.
     * Reads are the same either way; actions go to the host (D-113), never into the mirror.
     */
    val remote: app.softfog.tbdm.remote.RemoteClient? = null,
    /**
     * Run by the host's session controller for an attached device (D-114): it carries out that
     * device's actions. No launch refresh, storage scans or backups: the host's own session does those.
     */
    private val headless: Boolean = false,
    /** For tests and the host: how an attached session reaches the host; from [remote] by default. */
    private val link: app.softfog.tbdm.remote.HostLink? = remote?.let { app.softfog.tbdm.remote.HostLink.of(it) },
    /** This device's accounts (D-080); an attached session reads the host's from its `info`. */
    private val accountsFlow: Flow<List<app.softfog.tbdm.data.AccountTag>> = kotlinx.coroutines.flow.flowOf(emptyList()),
    /** Makes another of this device's accounts the one the Library shows (D-080). */
    private val switchLocal: suspend (String) -> Unit = {},
) : ViewModel() {

    /** The host's name, for messages on an attached session. */
    private val host: String get() = remote?.peer?.value?.display ?: "the host"

    /** This device's own session, not an attached one and not the host's controller: it scans storage and keeps backups. */
    private val ownSession: Boolean get() = remote == null && !headless

    /**
     * On an attached session, runs [a] in the host's session controller (D-114) and returns true.
     * The question before it was asked here, from the mirror; the host checks again before acting.
     */
    private fun act(a: app.softfog.tbdm.remote.Act, then: suspend (app.softfog.tbdm.remote.Reply) -> Unit = {}): Boolean {
        val l = link ?: return false
        l.send(viewModelScope, ::say, a, then)
        return true
    }

    /** On an attached session, says this is done on the host itself and returns true. */
    private fun onHostOnly(what: String): Boolean {
        if (remote == null) return false
        say("$what runs on $host itself")
        return true
    }

    /**
     * Sends [op] to the attached host (D-110). Its answer shows in the snackbar; the screens update
     * when the host's change arrives in the mirror. [then] gets the reply.
     */
    private fun send(op: String, keys: Collection<Pair<Long, Long>>? = null, position: Int? = null, torrent: Long? = null, files: List<Long>? = null, then: suspend (app.softfog.tbdm.remote.Reply) -> Unit = {}) {
        val r = remote ?: return
        viewModelScope.launch {
            val reply = r.op(op, keys?.map { app.softfog.tbdm.remote.JobKey(it.first, it.second) }, position = position, torrent = torrent, files = files)
            when {
                reply.message != null -> _messages.send(reply.message)
                !reply.ok -> _messages.send("$host didn't do it")
            }
            then(reply)
        }
    }

    /** Adds files to the host's queue, one request per torrent, in tree order. */
    private fun sendAdd(files: List<Node.File>) {
        files.groupBy { it.torrentId }.forEach { (t, fs) -> send(app.softfog.tbdm.remote.Op.ADD, torrent = t, files = fs.map { it.fileId }) }
    }

    /** A question the host asked before starting (its preflight, 1 GiB or more), for the Start dialog. */
    private val _hostAsk = MutableStateFlow<String?>(null)
    val hostAsk: StateFlow<String?> = _hostAsk.asStateFlow()

    /** Start on the attached host: its own preflight runs there; a large need comes back as [hostAsk]. */
    fun startOnHost(confirm: Boolean = false) {
        Trace.tap("startOnHost") { "confirm=$confirm" }
        val r = remote ?: return
        _hostAsk.value = null
        viewModelScope.launch {
            val reply = r.op(app.softfog.tbdm.remote.Op.START, confirm = confirm)
            when {
                reply.ask != null -> _hostAsk.value = reply.ask
                reply.message != null -> _messages.send(reply.message)
                !reply.ok -> _messages.send("$host didn't start")
            }
        }
    }

    fun dismissHostAsk() { _hostAsk.value = null }

    /** Pause on the attached host. */
    fun pauseOnHost() { Trace.tap("pauseOnHost"); send(app.softfog.tbdm.remote.Op.PAUSE) }

    private val mover = FileMover(storage)

    /** Non-null while files are being moved; blocks the reconcile scan and starting a run. */
    private val _moveState = MutableStateFlow<MoveState?>(null)
    val moveState: StateFlow<MoveState?> = _moveState.asStateFlow()
    private var moveJob: Job? = null

    private val _destAsk = MutableStateFlow<DestAsk?>(null)
    val destAsk: StateFlow<DestAsk?> = _destAsk.asStateFlow()

    /** Destination rules, for the info panel (D-034). */
    val rules: StateFlow<List<DestinationRuleEntity>> =
        repo.rules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Auto-sorting into Shows, Movies, Audiobooks and Other (D-066); on unless turned off. */
    val autoSort: StateFlow<Boolean> = repo.autoSort.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Stored sorting folders by torrent key (D-066), for the info pane. */
    val categories: StateFlow<List<app.softfog.tbdm.data.TorrentCategoryEntity>> =
        repo.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Smart rename (D-143): ask, always or never. */
    val smartRename: StateFlow<String> = repo.smartRename.stateIn(viewModelScope, SharingStarted.Eagerly, app.softfog.tbdm.data.SmartRename.ASK)

    fun setSmartRename(mode: String) {
        Trace.tap("setSmartRename")
        viewModelScope.launch {
            repo.setSmartRename(mode)
            _messages.send(when (mode) {
                app.softfog.tbdm.data.SmartRename.ALWAYS -> "Smart rename: always. Episodes without show, season or episode in their names get them when they're queued."
                app.softfog.tbdm.data.SmartRename.NEVER -> "Smart rename off: files keep TorBox's names."
                else -> "Smart rename: TBxDM asks when you queue files it could name better."
            })
        }
    }

    /** Smart rename's review (D-143): one torrent's suggestions, after its files were queued. */
    data class RenameAsk(val torrentId: Long, val torrentName: String, val suggestions: List<app.softfog.tbdm.data.SmartRename.Suggestion>)
    private val _renameAsk = MutableStateFlow<RenameAsk?>(null)
    val renameAsk: StateFlow<RenameAsk?> = _renameAsk.asStateFlow()
    private val renameLater = ArrayDeque<Long>()

    /**
     * After queueing (D-143): torrents with suggestions are reviewed one at a time (Ask), or
     * renamed at once and said so (Always). Never: nothing. Only on this device; a host renames
     * what attached devices add when it is set to Always.
     */
    private suspend fun offerRenames(torrentIds: Collection<Long>) {
        val mode = repo.smartRenameNow()
        if (mode == app.softfog.tbdm.data.SmartRename.NEVER) return
        for (id in torrentIds.distinct()) {
            val s = runCatching { repo.renameSuggestions(id, destination.value) }.getOrElse { e -> AppLog.e("Rename", e) { "Couldn't work out new names" }; emptyList() }
            if (s.none { it.new != null }) continue
            if (mode == app.softfog.tbdm.data.SmartRename.ALWAYS) {
                val ok = s.filter { it.ok }
                repo.storeRenames(id, ok)
                _messages.send("Smart rename: ${ok.size} file(s) of ${repo.torrentName(id).orEmpty()} get clearer names")
            } else if (_renameAsk.value == null) _renameAsk.value = RenameAsk(id, repo.torrentName(id).orEmpty(), s)
            else renameLater.addLast(id)
        }
    }

    /** Rename the ticked files ([paths]); the torrent isn't asked again. */
    fun applyRenames(paths: Set<String>) {
        Trace.tap("applyRenames")
        val ask = _renameAsk.value ?: return
        viewModelScope.launch {
            val picked = ask.suggestions.filter { it.path in paths && it.new != null }
            repo.storeRenames(ask.torrentId, picked)
            AppLog.i("Rename") { "${picked.size} file(s) of ${ask.torrentName} renamed" }
            _messages.send(if (picked.isEmpty()) "Names kept" else "${picked.size} file(s) will be saved with their new names")
            nextRename()
        }
    }

    /** Keep TorBox's names for this torrent; it isn't asked again. */
    fun keepNames() { Trace.tap("keepNames"); applyRenames(emptySet()) }

    /** Not now: asked again next time its files are queued. */
    fun dismissRename() { Trace.tap("dismissRename"); viewModelScope.launch { nextRename() } }

    private suspend fun nextRename() {
        _renameAsk.value = null
        val next = renameLater.removeFirstOrNull() ?: return
        offerRenames(listOf(next))
    }

    fun setAutoSort(on: Boolean) {
        Trace.tap("setAutoSort") { "on=$on" }
        if (act(app.softfog.tbdm.remote.Act.SetAutoSort(on))) return
        viewModelScope.launch {
            repo.setAutoSort(on)
            _messages.send(
                if (on) "Auto-sorting on: torrents not started yet go into Shows, Movies, Audiobooks or Other"
                else "Auto-sorting off: torrents not started yet go straight into their destination. Started ones stay where they are.",
            )
        }
    }

    /** A torrent's stored sorting folder, if any, and the one the rules detect (D-066). */
    suspend fun categoryInfo(torrentId: Long) = repo.categoryInfo(torrentId)

    // ---- show folders (D-137, spec 17-auto-sorting.md, Show folders) ----

    /** Show folders inside Shows/ (D-137); on unless turned off. */
    val showFolders: StateFlow<Boolean> = repo.showFolders.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** The smart show folders (D-137). */
    val showRules: StateFlow<List<app.softfog.tbdm.data.ShowRule>> =
        repo.showRules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setShowFolders(on: Boolean) {
        Trace.tap("setShowFolders") { "on=$on" }
        if (act(app.softfog.tbdm.remote.Act.SetShowFolders(on))) return
        viewModelScope.launch {
            repo.setShowFolders(on)
            _messages.send(
                if (on) "Show folders on: episodes not started yet go into one folder per show"
                else "Show folders off: torrents not started yet keep their own folder in Shows. Started ones stay where they are.",
            )
        }
    }

    /** A torrent's stored row, its category and show folder now (stored, else detected), for the info pane. */
    data class ShowInfo(
        val stored: app.softfog.tbdm.data.TorrentCategoryEntity?, val category: Category, val place: app.softfog.tbdm.data.ShowPlace?, val started: Boolean = true,
        /** Tidy paths (D-142): each file's tree path to its path below the destination; null when not tidied. */
        val tidy: Map<String, String>? = null,
        /** Some file's folders or name differ from TorBox's, so Restore original names has something to do. */
        val retold: Boolean = false,
        /** Each file's tree path to where it is, or will be, below the destination. */
        val below: Map<String, String> = emptyMap(),
    )

    suspend fun showInfo(torrentId: Long): ShowInfo = withContext(Dispatchers.IO) {
        val p = repo.placement(destination.value)
        val name = repo.torrentName(torrentId).orEmpty()
        val jobs = repo.queueNow().filter { it.torrentId == torrentId && it.owner == null }.associateBy { repo.realPath(it) }
        ShowInfo(
            repo.categoriesNow().firstOrNull { it.torrentKey == p.key(torrentId) }, p.category(torrentId), p.show(torrentId), repo.hasStarted(torrentId),
            p.tidy(torrentId)?.mapKeys { app.softfog.tbdm.data.TreePaths.of(name, it.key) },
            retold = p.tidy(torrentId)?.any { it.key != it.value } == true || p.renamed(torrentId).any { it.key != it.value } || p.show(torrentId)?.flat == true,
            below = repo.categoryFiles(torrentId).associate { f ->
                val item = jobs[f.path] ?: QueueItemEntity(torrentId, 0, 0, f.path, f.size)
                app.softfog.tbdm.data.TreePaths.of(name, f.path) to p.resolve(item, destination.value).below(item.path)
            },
        )
    }

    /**
     * What the Collect into show… sheet starts from: the smart folder already used by one of the
     * torrents, or one whose pattern matches the first; else a new one, its pattern built from the
     * title the parser reads ([app.softfog.tbdm.data.ShowFolders.autoPattern]). [folder] is the show
     * folder the first torrent gets, for the picked torrents the pattern doesn't match.
     */
    data class CollectDraft(val rule: app.softfog.tbdm.data.ShowRule, val existing: Boolean, val folder: String)

    suspend fun collectDraft(torrentIds: List<Long>): CollectDraft = withContext(Dispatchers.IO) {
        val sf = app.softfog.tbdm.data.ShowFolders
        val rules = repo.showRulesNow()
        val p = repo.placement(destination.value)
        val first = torrentIds.firstOrNull() ?: 0L
        val name = repo.torrentName(first).orEmpty()
        val placed = torrentIds.firstNotNullOfOrNull { p.show(it) }
        val used = placed?.rule?.let { r -> rules.firstOrNull { it.id == r } }
            ?: rules.firstOrNull { r -> sf.compile(r.pattern)?.let { sf.match(it, r.pattern, name) } != null }
        val rule = used ?: app.softfog.tbdm.data.ShowRule(
            (rules.maxOfOrNull { it.id } ?: 0) + 1,
            sf.autoPattern(placed?.show?.let { it.replace(Regex("""\s*\(\d{4}\)$"""), "") } ?: sf.guessTitle(name) ?: name),
        )
        val folder = placed?.show ?: sf.collect(rule, name, repo.categoryFiles(first), name).show
        CollectDraft(rule, used != null, folder)
    }

    /** A torrent's name, for the Collect sheet. */
    suspend fun torrentNameOf(torrentId: Long): String = repo.torrentName(torrentId).orEmpty()

    /** The Collect sheet's live list for [rule] (D-137): the picked torrents, then the others it matches. */
    suspend fun collectPreview(rule: app.softfog.tbdm.data.ShowRule, picked: Set<Long>, folder: String): List<app.softfog.tbdm.data.ShowFolders.Match> = withContext(Dispatchers.Default) {
        val torrents = repo.torrentNames().entries.map { it.key to it.value }
        val rows = repo.categoriesNow().associateBy { it.torrentKey }
        val keys = repo.torrentKeys()
        val files = repo.filesNow().groupBy { it.torrentId }
        app.softfog.tbdm.data.ShowFolders.preview(
            rule, torrents, { id -> files[id].orEmpty().map { Categorizer.Entry(it.path, it.size) } }, picked, folder,
        ) { id -> rows[keys[id] ?: "id:$id"]?.show }
    }

    /**
     * Collect into show… (D-137): the picked torrents go into [rule]'s show folder ([folder] where
     * its pattern doesn't match them); with [keep] the smart folder is stored, so new torrents it
     * matches join on their own. Started files get the usual Move them / Leave them question.
     */
    fun collectIntoShow(torrentIds: List<Long>, rule: app.softfog.tbdm.data.ShowRule, folder: String, keep: Boolean) {
        Trace.tap("collectIntoShow") { "${torrentIds.size} torrent(s), keep=$keep" }
        viewModelScope.launch {
            val sf = app.softfog.tbdm.data.ShowFolders
            val choices = torrentIds.associateWith { id ->
                app.softfog.tbdm.data.ShowChoice.of(sf.collect(rule, repo.torrentName(id).orEmpty(), repo.categoryFiles(id), folder))
            }
            val rules = repo.showRulesNow().let { if (keep && sf.patternError(rule.pattern) == null) sf.put(it, rule) else it.filterNot { r -> r.id == rule.id } }
            ask(showAsk(choices, rules))
        }
    }

    /** Not part of a show ([app.softfog.tbdm.data.ShowChoice.NoShow]) or Automatic for the torrents (D-137). */
    fun chooseShow(torrentIds: Collection<Long>, choice: app.softfog.tbdm.data.ShowChoice) {
        Trace.tap("chooseShow") { "${torrentIds.size} torrent(s)" }
        viewModelScope.launch { ask(showAsk(torrentIds.associateWith { choice }, null)) }
    }

    /**
     * Restore original names: the torrent keeps its sorting and show folder, and its files get
     * TorBox's folders and names back below it. Finished and started files ask Move them / Leave them.
     */
    fun restoreNames(torrentId: Long) { Trace.tap("restoreNames") { "torrent $torrentId" }; viewModelScope.launch { ask(restoreAsk(torrentId)) } }

    /** The host's session controller: an attached device's Restore original names, answered there. */
    fun restoreFromSession(a: app.softfog.tbdm.remote.Act.RestoreNames) { viewModelScope.launch { applyDestination(restoreAsk(a.torrent), a.move) } }

    private suspend fun restoreAsk(torrentId: Long): DestAsk {
        // Nothing downloaded yet: its places are decided now, so the choice has a row to be kept in.
        if (remote == null) repo.freezeCategory(torrentId, destination.value)
        return showAsk(mapOf(torrentId to app.softfog.tbdm.data.ShowChoice.Restore), null, tidy = true)
    }

    /** The rule tester's report on [rule] (spec 17-auto-sorting.md, Rule tester), over the whole library; [picked] torrents are listed first. */
    suspend fun testShowRule(rule: app.softfog.tbdm.data.ShowRule, picked: Set<Long>): app.softfog.tbdm.data.RuleTest.Report = withContext(Dispatchers.Default) {
        val files = repo.filesNow().groupBy { it.torrentId }
        val torrents = repo.torrentNames().map { (id, name) -> app.softfog.tbdm.data.RuleTest.Torrent(id, name, files[id].orEmpty().map { Categorizer.Entry(it.path, it.size) }) }
        app.softfog.tbdm.data.RuleTest.run(rule, repo.showRulesNow(), torrents, picked)
    }

    /** Every torrent's name, for the rule builder. */
    suspend fun torrentNamesNow(): List<String> = repo.torrentNames().values.distinct().sortedBy { it.lowercase() }

    /** Saves a show rule in its place, or last when it is new. Torrents already placed stay. */
    fun saveShowRule(rule: app.softfog.tbdm.data.ShowRule) {
        Trace.tap("saveShowRule")
        viewModelScope.launch { ask(showAsk(emptyMap(), app.softfog.tbdm.data.ShowFolders.put(repo.showRulesNow(), rule))) }
    }

    /** The order show rules are tried in, by id. */
    fun orderShowRules(ids: List<Long>) {
        Trace.tap("orderShowRules") { "${ids.size} id(s)" }
        viewModelScope.launch { ask(showAsk(emptyMap(), repo.showRulesNow().sortedBy { r -> ids.indexOf(r.id).let { if (it < 0) Int.MAX_VALUE else it } })) }
    }

    /** Removes a smart show folder; torrents it placed keep their folder (D-137). */
    fun forgetShowRule(id: Long) {
        Trace.tap("forgetShowRule")
        viewModelScope.launch { ask(showAsk(emptyMap(), repo.showRulesNow().filterNot { it.id == id })) }
    }

    // ---- Organize Shows (D-139) ----

    /** A downloaded torrent that isn't in a show folder, with the folder it would go to now. */
    data class OrganizeTorrent(
        val torrentId: Long, val name: String, val place: app.softfog.tbdm.data.ShowPlace?, val files: Int, val bytes: Long,
        /** Already in its show folder; only its paths get tidied (D-142). */
        val tidyOnly: Boolean = false,
        /** Not a show: the sorting folder it stays in, only its paths tidied. */
        val sorted: String? = null,
    ) {
        val group: String? get() = place?.show ?: sorted
    }

    /** Organize Shows' review: [groups] by show folder, then [unknown] (no show found in the name). */
    data class OrganizePlan(val groups: List<Pair<String, List<OrganizeTorrent>>>, val unknown: List<OrganizeTorrent>)

    /**
     * Organize Shows… (D-139): torrents TBxDM downloaded (finished or started files) that are
     * shows but not in a show folder (kept from before show folders, Not part of a show, sorted
     * before auto-sorting, or show folders off), each with where it would go now: smart folders,
     * then the detected title, joining folders in use. Reads the library and the queue only;
     * nothing moves until [organize].
     */
    suspend fun organizeScan(): OrganizePlan = withContext(Dispatchers.IO) {
        val sf = app.softfog.tbdm.data.ShowFolders
        val keys = repo.torrentKeys()
        val rows = repo.categoriesNow().associateBy { it.torrentKey }
        val names = repo.torrentNames()
        val rules = repo.showRulesNow()
        val existing = rows.values.mapNotNullTo(LinkedHashSet()) { r -> r.show?.takeIf { it.isNotEmpty() }?.substringBefore('/') }
        val onDisk = repo.queueNow().filter { it.owner == null && (it.job == JobState.Completed || it.bytesOnDisk > 0) }.groupBy { it.torrentId }
        val before = repo.placement(destination.value)
        val found = ArrayList<OrganizeTorrent>()
        for ((id, jobs) in onDisk) {
            val row = rows[keys[id] ?: "id:$id"]
            // Queued before 0.7.44 under the torrent's display name: an extra folder, which tidying didn't see.
            val real = jobs.map { it.copy(path = repo.realPath(it)) }
            val misplaced = real.zip(jobs).any { (r, j) -> r.path != j.path }
            val bytes = jobs.sumOf { if (it.job == JobState.Completed) it.size else it.bytesOnDisk }
            if (row != null && row.category != Category.Shows.name && misplaced) {
                found += OrganizeTorrent(id, names[id].orEmpty(), null, jobs.size, bytes, tidyOnly = true, sorted = Category.of(row.category)?.folder ?: "No sorting folder")
                continue
            }
            if (row?.category == Category.Shows.name && !row.show.isNullOrEmpty()) {
                // In a show folder already: listed when tidying its paths (D-142) would move a file.
                val stored = row.showPlace ?: continue
                if (before.tidyRules(id) >= app.softfog.tbdm.data.TidyPaths.CURRENT && !misplaced) continue
                val place = sf.redetect(stored, row.showSource, names[id].orEmpty(), repo.categoryFiles(id), rules, existing)
                // Both sides worked out as the downloads are, renames included.
                val after = repo.placement(destination.value, rows = mapOf(row.torrentKey to app.softfog.tbdm.data.ShowChoice.of(place).copy(tidy = true).applyTo(row, row.torrentKey, row.setAt)!!))
                if (jobs.zip(real).any { (j, r) -> before.resolve(j, "/").file(j.path).path != after.resolve(r, "/").file(r.path).path })
                    found += OrganizeTorrent(id, names[id].orEmpty(), place, jobs.size, jobs.sumOf { if (it.job == JobState.Completed) it.size else it.bytesOnDisk }, tidyOnly = true)
                continue
            }
            if (row != null && row.show == null && row.category == Category.Shows.name) continue
            val files = repo.categoryFiles(id)
            val isShow = row?.category == Category.Shows.name || Categorizer.classify(files) == Category.Shows
            if (!isShow) continue
            val place = sf.detect(names[id].orEmpty(), files, rules, existing)
            place?.let { existing += it.show }
            found += OrganizeTorrent(id, names[id].orEmpty(), place, jobs.size, jobs.sumOf { if (it.job == JobState.Completed) it.size else it.bytesOnDisk })
        }
        OrganizePlan(
            found.filter { it.group != null }.groupBy { it.group!! }.toSortedMap(String.CASE_INSENSITIVE_ORDER).map { (k, v) -> k to v.sortedBy { it.name.lowercase() } },
            found.filter { it.group == null }.sortedBy { it.name.lowercase() },
        )
    }

    /** Organize Shows (D-139): moves the chosen torrents into their show folders, then removes the folders left empty. */
    fun organize(torrents: List<OrganizeTorrent>) {
        Trace.tap("organize") { "${torrents.size} torrent(s)" }
        val choices = torrents.mapNotNull { t ->
            (t.place?.let { app.softfog.tbdm.data.ShowChoice.of(it).copy(tidy = true) } ?: app.softfog.tbdm.data.ShowChoice.PathsOnly.takeIf { t.sorted != null })?.let { t.torrentId to it }
        }.toMap()
        if (choices.isEmpty()) return
        viewModelScope.launch { applyDestination(showAsk(choices, null, "${choices.size} torrent(s) tidied", tidy = true), move = true) }
    }

    /** After Organize Shows' moves: each moved file's old folders, up to its old destination, go when empty (D-139). */
    private suspend fun tidyEmptyFolders(moves: List<PlannedMove>) = withContext(Dispatchers.IO) {
        var removed = 0
        moves.mapNotNull { m -> m.tidyUpTo?.let { m.from.parentFile to it } }.distinct().forEach { (start, stop) ->
            var dir = start
            val limit = stop.absoluteFile.normalize()
            while (dir != null && dir.absoluteFile.normalize() != limit && dir.absoluteFile.normalize().path.startsWith(limit.path + "/")) {
                val left = dir.listFiles() ?: break
                if (left.isNotEmpty() || !dir.delete()) break
                removed++
                dir = dir.parentFile
            }
        }
        if (removed > 0) AppLog.i("Move") { "Removed $removed empty folder(s) after organizing" }
    }

    /** The host's session controller (D-114): an attached device's show folder change, answered there. */
    fun applyShowsFromSession(a: app.softfog.tbdm.remote.Act.SetShows) {
        viewModelScope.launch { applyDestination(showAsk(a.shows, a.rules, a.label, tidy = a.tidy), a.move) }
    }

    private suspend fun showAsk(shows: Map<Long, app.softfog.tbdm.data.ShowChoice>, rules: List<app.softfog.tbdm.data.ShowRule>?, given: String? = null, tidy: Boolean = false): DestAsk {
        val keys = repo.torrentKeys()
        val stored = repo.categoriesNow().associateBy { it.torrentKey }
        val now = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()
        val rows = shows.mapNotNull { (id, c) -> val k = keys[id] ?: "id:$id"; c.applyTo(stored[k], k, now)?.let { k to it } }.toMap()
        val before = repo.resolver(destination.value)
        val next = repo.resolver(destination.value, rows = rows, plainNames = shows.filterValues { it.restore }.keys.mapTo(HashSet()) { keys[it] ?: "id:$it" })
        val moves = withContext(Dispatchers.IO) {
            repo.queueNow().filter { it.torrentId in shows.keys && (it.job == JobState.Completed || it.bytesOnDisk > 0) }.mapNotNull { item ->
                val was = before(item)
                val from = was.file(item.path)
                val real = item.copy(path = repo.realPath(item))
                val to = next(real).file(real.path)
                if (from.path == to.path) null else PlannedMove(real, from, to, tidyUpTo = if (tidy) File(was.destination) else null)
            }
        }
        val label = given ?: when (shows.size) {
            0 -> "Show rules"
            1 -> repo.torrentName(shows.keys.first()).orEmpty()
            else -> "${shows.size} torrents"
        }
        return DestAsk(shows.keys.firstOrNull() ?: 0L, "", label, null, moves, shows = shows, showRules = rules, tidy = tidy)
    }

    /**
     * Copy sort diagnostics (D-127): the torrent's files, setting, stored and detected category and
     * every rule's measurements, as plain text for the clipboard.
     */
    suspend fun sortDiagnostics(torrentId: Long, torrentName: String): String = withContext(Dispatchers.Default) {
        val stored = repo.categoryInfo(torrentId).first
        app.softfog.tbdm.data.SortDiagnostics.text(
            app.softfog.tbdm.data.SortDiagnostics.Input(
                torrentName = torrentName,
                torrentId = torrentId,
                torrentKey = repo.torrentKeys()[torrentId],
                files = repo.categoryFiles(torrentId),
                stored = stored,
                autoSort = repo.autoSortNow(),
                appVersion = AppInfo.HUD,
                showFolders = repo.showFoldersNow(),
                show = repo.placement(destination.value).show(torrentId),
            ),
        )
    }

    /** Download folder (spec 09-storage.md). */
    val destination: StateFlow<String> =
        destinationFlow.stateIn(viewModelScope, SharingStarted.Eagerly, ProfileStore.DEFAULT_DESTINATION)

    /** The download run: progress, outcome and problems (spec 08-downloads.md). */
    val run: StateFlow<RunState> = remote?.let { r -> r.run.map { it.toRunState() }.stateIn(viewModelScope, SharingStarted.Eagerly, r.run.value.toRunState()) }
        ?: downloads.state

    /** Nudges the storage line to read the volumes again (a view opened, a move finished). */
    private val storageKick = MutableStateFlow(0)
    fun refreshStorage() { storageKick.update { it + 1 } }

    /**
     * The storage line (D-138): free space, size and what the queue still needs on the default
     * destination's volume and every other volume a queued job goes to. Read again when the queue's
     * jobs or the current file change, on [refreshStorage], and every 30 s while a run is active.
     * An attached session shows the host's free space from its `info` (the size isn't sent).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val storageUse: StateFlow<List<StorageUse>> by lazy {
        val jobs = repo.queue.map { q -> q.filter { it.job.pending }.map { Triple(it.torrentId, it.fileId, it.job) } }.distinctUntilChanged()
        val ticks = run.map { it.running to it.current?.fileId }.distinctUntilChanged().flatMapLatest { (running, _) ->
            kotlinx.coroutines.flow.flow { emit(Unit); while (running) { delay(STORAGE_TICK_MS); emit(Unit) } }
        }
        val hostStorages = remote?.info?.map { it?.storages.orEmpty() } ?: kotlinx.coroutines.flow.flowOf(emptyList())
        // A rule change (Move to…) sends jobs to another volume without touching the jobs themselves.
        val places = combine(destination, repo.rules) { d, _ -> d }
        combine(places, jobs, ticks, combine(storageKick, _moveState.map { it == null }.distinctUntilChanged()) { k, idle -> k to idle }, hostStorages) { d, _, _, _, st -> d to st }
            .mapLatest { (d, st) ->
                app.softfog.tbdm.log.catchingFailures {
                    if (remote == null) computeStorageUse(repo, d)
                    else computeStorageUse(repo, d, freeOf = { at -> st.firstOrNull { volumeKey(it.path) == volumeKey(at) }?.free }, totalOf = { null },
                        // Out only when neither list of the host's storages has it: either may be a little old.
                        attachedOf = { at -> st.isEmpty() || st.any { volumeKey(it.path) == volumeKey(at) } || saved.mounted.value.values.any { volumeKey(it.root.path) == volumeKey(at) } },
                        onDisk = false)
                }.getOrElse { e -> AppLog.e("Storage", e) { "Couldn't read storage use" }; emptyList() }
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    /** Saved copies, storage endpoints and Watched (D-063): the Library rows and the Saved view. */
    val saved = app.softfog.tbdm.ui.saved.SavedController(repo, viewModelScope, volumes, ::say, { u -> viewModelScope.launch { _undoable.send(u) } }, host = link)

    /**
     * Adding torrents, removing them from TorBox and the Archive (D-097..D-100). Lazy: it reads the
     * queue and the undo channel, which are declared further down.
     */
    val manage: app.softfog.tbdm.ui.addtorrent.TorrentsController by lazy {
        app.softfog.tbdm.ui.addtorrent.TorrentsController(
            repo, viewModelScope, queue, run, ::say,
            offerUndo = { u -> viewModelScope.launch { _undoable.send(u) } },
            // After a running refresh, if any: TorBox's list changed since it started.
            refreshLibrary = { viewModelScope.launch { job?.join(); refreshAfterChange() } },
            host = link,
        )
    }

    /** Remove from TorBox… for one torrent (the info panel) or the selected torrents. */
    fun askRemoveTorrents(ids: Collection<Long>) {
        Trace.tap("askRemoveTorrents") { "${ids.size} id(s)" }
        val list = torrents.value.orEmpty().filter { it.id in ids }
        manage.askRemove(list, list.sumOf { it.fileCount })
    }

    /**
     * Each torrent's category for the sections (D-090, D-091): its stored sorting folder, else what
     * the rules detect from its files as TorBox lists them. Rebuilt off the main thread.
     */
    val torrentCategories: StateFlow<Map<Long, Category>> =
        combine(repo.allTorrents, repo.allFiles, repo.categories) { t, f, stored ->
            val byKey = stored.associate { it.torrentKey to Category.of(it.category) }
            val files = f.groupBy { it.torrentId }
            t.associate { tor ->
                tor.id to (byKey[app.softfog.tbdm.data.SavedPaths.torrentKey(tor.hash, tor.id)]
                    ?: Categorizer.classify(files[tor.id].orEmpty().map { Categorizer.Entry(it.path, it.size) }))
            }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The Library's Categories chip (D-091), kept per profile; on until the user turns it off (D-121). */
    val libraryCategories: StateFlow<Boolean> =
        repo.viewPref(LibraryDao.META_LIBRARY_CATEGORIES).map { it != "0" }.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setLibraryCategories(on: Boolean) { viewModelScope.launch { repo.setViewPref(LibraryDao.META_LIBRARY_CATEGORIES, if (on) "1" else "0") } }

    /** The Completed tab's sort, Folders and Categories (D-090), kept per profile. */
    val completedView: StateFlow<CompletedView> =
        repo.viewPref(LibraryDao.META_COMPLETED_VIEW).map { CompletedView.decode(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, CompletedView())
    fun setCompletedView(v: CompletedView) { viewModelScope.launch { repo.setViewPref(LibraryDao.META_COMPLETED_VIEW, v.encode()) } }

    /** The Library's filter chips (D-063): Hide saved, Hide watched. */
    // The filter facets (D-131): each Any, Only or Hide; kept while the app runs, not stored.
    private val _facets = MutableStateFlow(Facets())
    val facets: StateFlow<Facets> = _facets.asStateFlow()
    fun setFacet(facet: LibraryFacet, mode: FacetMode) { _facets.update { it.with(facet, mode) } }
    /** "Show all": every facet back to Any. */
    fun clearFacets() { _facets.value = Facets() }

    /** What the rows add from saved and watched, and what the facets hide. */
    private data class Decor(val saved: Map<String, app.softfog.tbdm.data.SavedMark>, val watched: Set<String>, val facets: Facets) {
        val hiding get() = facets.active
    }
    private val decor: StateFlow<Decor> =
        combine(saved.marks, saved.watchedKeys, _facets) { m, w, f -> Decor(m, w, f) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, Decor(emptyMap(), emptySet(), Facets()))

    /** True when the facets hide [f] (D-131). */
    private fun hidden(d: Decor, f: Node.File, job: JobProgress?): Boolean =
        !d.facets.keeps(LibraryFacet.of(d.saved[f.key]?.state, job, f.key in d.watched, if (d.facets.quality) f.path else null))

    /**
     * Free-space preflight: bytes still to write for the whole queue (partials count only
     * their missing part, finished files nothing) against free space at the destination.
     */
    suspend fun preflight(): Preflight = computePreflight(repo, destination.value)

    fun restartFromZero(o: ItemOutcome) { Trace.tap("restartFromZero") { "torrent ${o.torrentId}, file ${o.fileId}" }; if (!act(app.softfog.tbdm.remote.Act.RestartFromZero(o.torrentId, o.fileId))) downloads.restartFromZero(o.torrentId, o.fileId) }

    fun clearProblems() { if (remote == null) downloads.clearProblems() }

    val torrents: StateFlow<List<TorrentEntity>?> =
        repo.torrents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Every account's torrents (D-118): names for Transfers and Completed rows of any account. */
    val allTorrents: StateFlow<List<TorrentEntity>> =
        repo.allTorrents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---- accounts (D-080, D-118, spec 03-accounts-onboarding.md) ----

    /** The accounts the switcher lists: this device's, or the host's in an attached session. */
    val accounts: StateFlow<List<app.softfog.tbdm.data.AccountTag>> =
        (remote?.info?.map { it?.accounts.orEmpty() } ?: accountsFlow)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The account the Library shows. */
    val shownAccount: StateFlow<String?> =
        (remote?.info?.map { it?.activeAccount } ?: kotlinx.coroutines.flow.flowOf(repo.profileId))
            .stateIn(viewModelScope, SharingStarted.Eagerly, if (remote == null) repo.profileId else null)

    /** Switches the Library to another account; jobs, History and Saved stay as they are, a run goes on. */
    fun switchAccount(id: String) {
        Trace.tap("switchAccount")
        if (id == shownAccount.value) return
        viewModelScope.launch {
            val r = remote
            if (r != null) {
                val reply = runCatching { r.request({ app.softfog.tbdm.remote.Req(it, app.softfog.tbdm.remote.Op.ACCOUNT, text = id) }) }.getOrNull()
                if (reply == null || !reply.ok) _messages.send(reply?.message ?: "Couldn't reach ${link?.name?.invoke() ?: "the host"}")
            } else {
                AppLog.i("Accounts") { "Library switched to another account" }
                switchLocal(id)
            }
        }
    }

    /** Transfers' account chip (D-080): only that account's jobs, or null for all. Cleared when the queue stops mixing accounts. */
    private val _accountFilter = MutableStateFlow<String?>(null)
    val accountFilter: StateFlow<String?> = _accountFilter.asStateFlow()
    fun setAccountFilter(id: String?) { _accountFilter.value = id }

    private val _sort = MutableStateFlow(Sort())
    val sort: StateFlow<Sort> = _sort.asStateFlow()

    /** The sort menu: the active field reverses, another starts in its natural direction (D-055). */
    fun tapSort(f: SortField) { _sort.update { it.tapped(f) } }

    /** The six-entry Sort menu (D-130): any order in one tap. */
    fun setSort(f: SortField, descending: Boolean) { _sort.value = Sort(f, descending) }

    private val expanded = MutableStateFlow<Set<String>>(emptySet())

    private val _focused = MutableStateFlow<Node?>(null)
    val focused: StateFlow<Node?> = _focused.asStateFlow()

    /** The tree, rebuilt off the main thread when the library or the order changes. */
    private val roots: StateFlow<List<Node.Torrent>?> =
        combine(repo.torrents, repo.files, _sort) { t, f, o ->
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

    /** The newest journal entry of each file (D-059): the Completed tab's stats. */
    val journal: StateFlow<Map<Pair<Long, Long>, JournalEntity>> =
        repo.latestJournal.map { list -> list.associateBy { it.torrentId to it.fileId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The whole download journal, newest first, for History (D-062). */
    val history: StateFlow<List<JournalEntity>> =
        repo.journal.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Every download session (D-141), for History's usage chart and its multi-session lines. */
    val sessions: StateFlow<List<app.softfog.tbdm.data.SessionEntity>> =
        repo.sessions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Clear completed (D-059): removes finished jobs from Transfers at once, with Undo. Their files
     * stay on disk and their journal entries (History) stay. [jobs] null means every completed job.
     */
    fun clearCompleted(jobs: List<QueueItemEntity>? = null) {
        Trace.tap("clearCompleted")
        if (remote != null) {
            if (jobs == null) send(app.softfog.tbdm.remote.Op.CLEAR_COMPLETED)
            else jobs.filter { it.job == JobState.Completed }.map { it.torrentId to it.fileId }.takeIf { it.isNotEmpty() }?.let { send(app.softfog.tbdm.remote.Op.REMOVE, it) }
            _selected.value = emptySet()
            return
        }
        viewModelScope.launch {
            val keys = (jobs ?: queue.value).filter { it.job == JobState.Completed }.mapTo(HashSet()) { it.torrentId to it.fileId }
            if (keys.isEmpty()) return@launch
            val removed = repo.queueNow().filter { (it.torrentId to it.fileId) in keys }
            repo.dequeue(keys)
            AppLog.i("Queue") { "Cleared ${removed.size} completed job(s)" }
            _selected.update { it - removed.map { r -> "f${r.torrentId}:${r.fileId}" }.toSet() }
            _undoable.send(Undoable("Cleared ${removed.size} completed") { viewModelScope.launch { repo.enqueue(removed) } })
        }
    }

    /**
     * The working selection (D-052), as file keys. Checkboxes change only this; actions in the
     * command bar apply to it. Nothing is queued by selecting.
     */
    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()

    /** Selected files in tree order (unfiltered), with their sizes, for the command bar and actions. */
    val selection: StateFlow<List<Node.File>> =
        combine(roots, _selected) { r, sel -> if (sel.isEmpty() || r == null) emptyList() else r.flatMap { TreeBuilder.filesUnder(it) }.filter { it.key in sel } }
            .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Files the user can see now: every file, or only the matches while filtering, less those the chips hide. */
    private fun shownFiles(): List<Node.File> {
        val d = decor.value
        val jobsNow = queue.value.associate { "f${it.torrentId}:${it.fileId}" to JobProgress(it.bytesOnDisk, it.size, it.job, it.position) }
        return shown.value?.roots.orEmpty().flatMap { TreeBuilder.filesUnder(it) }.filterNot { d.hiding && hidden(d, it, jobsNow[it.key]) }
    }

    /** Each queued file's progress, by tree key: bytes on disk and state, from the database. */
    private val jobs: Flow<Map<String, JobProgress>> =
        queue.map { q -> q.associate { "f${it.torrentId}:${it.fileId}" to JobProgress(it.bytesOnDisk, it.size, it.job, it.position) } }

    /** Files with a change waiting for the session's host (D-124); empty on this device's own session. */
    private val stagedKeys: Flow<Set<String>> =
        remote?.outbox?.map { list -> list.flatMapTo(HashSet()) { app.softfog.tbdm.remote.Staging.fileKeys(it.req) } } ?: kotlinx.coroutines.flow.flowOf(emptySet())

    /** The tree's lines without the live bytes of the file downloading now. */
    private val baseRows: Flow<List<TreeRow>?> =
        combine(combine(shown, expanded, _selected) { s, e, m -> Triple(s, e, m) }, jobs, decor, stagedKeys) { (s, e, m), j, d, st ->
            s?.let {
                val roots = if (d.hiding) TreeBuilder.prune(it.roots) { f -> !hidden(d, f, j[f.key]) } else it.roots
                TreeBuilder.flatten(roots, if (it.filtering) null else e, m, j, d.saved, d.watched, st)
            }
        }.flowOn(Dispatchers.Default)

    /** The file downloading now and the tree nodes above it, found once per file (D-094). */
    private val liveKeys: Flow<Pair<String, Set<String>>?> =
        combine(shown, run.map { r -> r.current?.takeIf { r.running }?.let { "f${it.torrentId}:${it.fileId}" } }.distinctUntilChanged()) { s, k ->
            if (s == null || k == null) null else k to TreeBuilder.ancestorKeys(s.roots, k)
        }.flowOn(Dispatchers.Default)

    /**
     * Visible lines; null until the cache has loaded. Filtering shows everything expanded. The live
     * bytes, sampled once a second, touch only the downloading file's row and its folders (D-094).
     */
    @OptIn(FlowPreview::class)
    val rows: StateFlow<List<TreeRow>?> =
        combine(baseRows, liveKeys, run.sample(1_000).onStart { emit(run.value) }) { rows, lk, r ->
            val cur = r.current?.takeIf { r.running }
            if (rows == null || lk == null || cur == null || lk.first != "f${cur.torrentId}:${cur.fileId}") return@combine rows
            val base = queue.value.firstOrNull { it.torrentId == cur.torrentId && it.fileId == cur.fileId }?.bytesOnDisk ?: return@combine rows
            TreeBuilder.withLive(rows, lk.second, lk.first, base, r.done, cur.size)
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Files the filter menu's Hide items hide now (D-123), for "N hidden by filters · Show all"; 0 when none. */
    val hiddenCount: StateFlow<Int> =
        combine(shown, decor, jobs) { s, d, j ->
            if (s == null || !d.hiding) 0 else s.roots.sumOf { r -> TreeBuilder.filesUnder(r).count { hidden(d, it, j[it.key]) } }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** "N matches" while filtering, else null. */
    val matchCount: StateFlow<Int?> =
        shown.map { if (it?.filtering == true) it.matches else null }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Checkbox: selects every file below [row], or deselects them all when all are selected.
     * While filtering, only visible files count. Selection never queues anything (D-052).
     */
    fun toggleMark(row: TreeRow) {
        val keys = TreeBuilder.filesUnder(row.node).map { it.key }
        _selected.update { if (row.state == Mark.All) it - keys.toSet() else it + keys }
    }

    fun selectAllShown() { _selected.update { it + shownFiles().map { f -> f.key } } }

    /** Flips the selection of the visible files; hidden selected files stay selected. */
    fun invertShown() {
        val shownKeys = shownFiles().mapTo(HashSet()) { it.key }
        _selected.update { cur -> (cur - shownKeys) + shownKeys.filter { it !in cur } }
    }

    fun clearSelection() { _selected.value = emptySet() }

    /** Selects exactly [node]'s files (D-131: "Where it is" → Move to…). */
    fun selectOnly(node: Node) { _selected.value = TreeBuilder.filesUnder(node).mapTo(HashSet()) { it.key } }

    /** A filter for Saved to open with, once (D-131: "Where it is" → Open in Saved). */
    private val _savedQuery = MutableStateFlow<String?>(null)
    val savedQuery: StateFlow<String?> = _savedQuery.asStateFlow()
    fun openInSaved(query: String) { _savedQuery.value = query }
    fun takeSavedQuery(): String? = _savedQuery.value.also { _savedQuery.value = null }

    /** Undo for the last batch action, offered with its message. */
    data class Undoable(val text: String, val undo: () -> Unit)
    private val _undoable = Channel<Undoable>(Channel.BUFFERED)
    val undoable = _undoable.receiveAsFlow()

    /** A message with Undo from outside the view model (the session's staged-changes review, D-124). */
    fun offerUndo(text: String, undo: () -> Unit) {
        viewModelScope.launch { _undoable.send(Undoable(text, undo)) }
    }

    /** Adds the selected files that aren't queued yet, in tree order; then clears the selection. */
    fun queueSelection() {
        Trace.tap("queueSelection") { "${selection.value.size} file(s)" }
        val files = selection.value
        if (files.isEmpty()) return
        if (remote != null) {
            val have = queue.value.mapTo(HashSet()) { it.torrentId to it.fileId }
            val add = files.filter { (it.torrentId to it.fileId) !in have }
            _selected.value = emptySet()
            if (add.isEmpty()) say("All ${files.size} selected file(s) are already queued on $host") else sendAdd(add)
            return
        }
        viewModelScope.launch {
            val have = repo.queueNow().mapTo(HashSet()) { it.torrentId to it.fileId }
            val add = files.filter { (it.torrentId to it.fileId) !in have }
            AppLog.i("Select") { "Add to queue: ${add.size} of ${files.size} selected" }
            val released = repo.enqueueToDownload(add.map { QueueItemEntity(it.torrentId, it.fileId, 0, it.path, it.size) }, destination.value)
            if (!run.value.running) reconcileJobs(File(destination.value))
            offerRenames(add.map { it.torrentId })
            val already = files.size - add.size
            _selected.value = emptySet()
            if (add.isEmpty()) { _messages.send("All ${files.size} selected file(s) are already queued"); return@launch }
            // No Undo (D-130): the rows show their queue numbers, and ⊖ takes them out again.
            if (already > 0) _messages.send("Queued ${add.size} file(s); $already already queued")
            app.softfog.tbdm.data.DownloadAgain.message(released, destination.value)?.let { _messages.send(it) }
        }
    }

    /** Asks once, then removes the selected files' jobs; their files stay on disk. */
    fun dequeueSelection() {
        Trace.tap("dequeueSelection") { "${selection.value.size} file(s)" }
        val keys = selection.value.mapTo(HashSet()) { it.torrentId to it.fileId }
        if (queue.value.none { (it.torrentId to it.fileId) in keys }) { say("None of the selected files are queued"); return }
        askRemove(keys, "selected")
    }

    /** Marks the selected queued jobs Skipped: they stay listed, and runs pass over them. */
    fun skipSelection() {
        Trace.tap("skipSelection") { "${selection.value.size} file(s)" }
        val keys = selectedJobs().mapTo(HashSet()) { it.torrentId to it.fileId }
        if (remote != null) { if (keys.isNotEmpty()) send(app.softfog.tbdm.remote.Op.SKIP, keys); _selected.value = emptySet(); return }
        viewModelScope.launch {
            val jobs = repo.queueNow().filter { (it.torrentId to it.fileId) in keys && it.job != JobState.Completed }
            if (jobs.isEmpty()) { _messages.send("None of the selected files are queued and unfinished"); return@launch }
            jobs.forEach { repo.setJob(it.torrentId, it.fileId, JobState.Skipped, "Skipped by you", it.bytesOnDisk) }
            _selected.value = emptySet()
            // No Undo (D-130): skipped jobs stay listed, and Download again (or a swipe) reverses it.
        }
    }

    /** Selected jobs in queue order (the Queue view's selection; it shares the same keys). */
    fun selectedJobs(): List<QueueItemEntity> {
        val sel = _selected.value
        return queue.value.filter { "f${it.torrentId}:${it.fileId}" in sel }
    }

    fun toggleJob(item: QueueItemEntity) {
        val k = "f${item.torrentId}:${item.fileId}"
        _selected.update { if (k in it) it - k else it + k }
    }

    /** Selects every job in [jobs] (the Queue view's "Select all"), or deselects them when all are selected. */
    fun toggleAllJobs(jobs: List<QueueItemEntity>) {
        val keys = jobs.map { "f${it.torrentId}:${it.fileId}" }.toSet()
        _selected.update { if (it.containsAll(keys)) it - keys else it + keys }
    }

    /** Moves the selected jobs to the top, keeping their order among themselves; Undo puts them back. */
    fun moveSelectedToTop() {
        Trace.tap("moveSelectedToTop")
        val jobs = selectedJobs()
        if (jobs.isEmpty()) return
        if (remote != null) { send(app.softfog.tbdm.remote.Op.MOVE, jobs.map { it.torrentId to it.fileId }, position = 1); _selected.value = emptySet(); return }
        viewModelScope.launch {
            val before = repo.queueNow().associate { (it.torrentId to it.fileId) to it.position }
            jobs.asReversed().forEach { repo.moveTo(it.torrentId, it.fileId, 1) }
            AppLog.i("Queue") { "Moved ${jobs.size} job(s) to the top" }
            _selected.value = emptySet()
            _undoable.send(Undoable("Moved ${jobs.size} job(s) to the top") {
                viewModelScope.launch {
                    // Restore old positions from the top down, so each lands where it was.
                    jobs.sortedBy { before[it.torrentId to it.fileId] ?: Int.MAX_VALUE }
                        .forEach { j -> before[j.torrentId to j.fileId]?.let { repo.moveTo(j.torrentId, j.fileId, it) } }
                }
            })
        }
    }

    /** Skipped jobs go back to Queued; the reconcile scan then sets their real state from disk. */
    fun unskipSelection() {
        Trace.tap("unskipSelection") { "${selection.value.size} file(s)" }
        val jobs = selectedJobs().filter { it.job == JobState.Skipped }
        if (jobs.isEmpty()) { say("None of the selected jobs are skipped"); return }
        if (remote != null) { send(app.softfog.tbdm.remote.Op.UNSKIP, jobs.map { it.torrentId to it.fileId }); _selected.value = emptySet(); return }
        viewModelScope.launch {
            jobs.forEach { repo.setJob(it.torrentId, it.fileId, JobState.Queued, null, it.bytesOnDisk) }
            if (!run.value.running) reconcileJobs(File(destination.value))
            _selected.value = emptySet()
            _messages.send("${jobs.size} job(s) will download again")
        }
    }

    /** Remove from the Queue view: works for jobs whose file is no longer in the library, too. */
    fun dequeueSelectedJobs() {
        Trace.tap("dequeueSelectedJobs")
        val keys = selectedJobs().mapTo(HashSet()) { it.torrentId to it.fileId }
        if (keys.isEmpty()) return
        askRemove(keys, "selected")
    }

    /** Skip from the Queue view (same as the library's Skip, on jobs). */
    fun skipSelectedJobs() { Trace.tap("skipSelectedJobs"); skipSelection() }

    /**
     * Swipe left on a job, or ⊖ on a file: removed at once with Undo (D-054), unless the file is
     * partly downloaded (or downloading now), which asks first (D-057).
     */
    fun removeJobNow(item: QueueItemEntity, undo: Boolean = true) {
        Trace.tap("removeJobNow") { "torrent ${item.torrentId}, file ${item.fileId}, undo=$undo" }
        if (item.job != JobState.Completed && (item.bytesOnDisk > 0 || isDownloading(item))) {
            askRemove(setOf(item.torrentId to item.fileId), item.path.substringAfterLast('/'))
            return
        }
        if (remote != null) { send(app.softfog.tbdm.remote.Op.REMOVE, listOf(item.torrentId to item.fileId)); return }
        viewModelScope.launch {
            repo.dequeue(setOf(item.torrentId to item.fileId))
            AppLog.i("Queue") { "Swiped away ${item.path}" }
            // Undo only where the job leaves the screen (D-130): a Library row's ⊕ puts it back in place.
            if (undo) _undoable.send(Undoable("Removed ${item.path.substringAfterLast('/')}" + if (item.bytesOnDisk > 0) "; its file stays on disk" else "") {
                viewModelScope.launch {
                    repo.enqueue(listOf(item))
                    repo.moveTo(item.torrentId, item.fileId, item.position)
                }
            })
        }
    }

    /** Swipe right on a job: Skip, or Download again when it is skipped. */
    fun toggleSkip(item: QueueItemEntity) {
        Trace.tap("toggleSkip") { "torrent ${item.torrentId}, file ${item.fileId}" }
        if (remote != null) {
            when (item.job) {
                JobState.Skipped -> send(app.softfog.tbdm.remote.Op.UNSKIP, listOf(item.torrentId to item.fileId))
                JobState.Completed -> say("Completed jobs can't be skipped")
                else -> send(app.softfog.tbdm.remote.Op.SKIP, listOf(item.torrentId to item.fileId))
            }
            return
        }
        viewModelScope.launch {
            if (item.job == JobState.Skipped) {
                repo.setJob(item.torrentId, item.fileId, JobState.Queued, null, item.bytesOnDisk)
                if (!run.value.running) reconcileJobs(File(destination.value))
                _messages.send("${item.path.substringAfterLast('/')} will download again")
            } else if (item.job != JobState.Completed) {
                repo.setJob(item.torrentId, item.fileId, JobState.Skipped, "Skipped by you", item.bytesOnDisk)
                // No Undo (D-130): the job stays in place, and swiping right again reverses it.
            } else _messages.send("Completed jobs can't be skipped")
        }
    }

    /** Drag to reorder: puts [item] at queue [position] (1-based). */
    fun moveJobTo(item: QueueItemEntity, position: Int) {
        Trace.tap("moveJobTo") { "torrent ${item.torrentId}, file ${item.fileId}, to $position" }
        if (position == item.position) return
        if (remote != null) { send(app.softfog.tbdm.remote.Op.MOVE, listOf(item.torrentId to item.fileId), position = position.coerceIn(1, queue.value.count { it.job.pending }.coerceAtLeast(1))); return }
        viewModelScope.launch {
            AppLog.d("Queue") { "Dragged ${item.path} from ${item.position} to $position" }
            repo.moveTo(item.torrentId, item.fileId, position.coerceIn(1, queue.value.count { it.job.pending }.coerceAtLeast(1)))
        }
    }

    // ---- Quick add (D-055)

    /**
     * An add that waits for confirmation (D-123): some files of the item are already queued or
     * saved. [fresh] are the new files (neither queued nor saved), added by default; [again] are
     * saved only elsewhere or missing (a card that is out, another device, a copy that's gone) and
     * download again here only when the user ticks that choice; [savedHere] files are never added.
     */
    data class QueueAsk(
        val label: String,
        val fresh: List<Node.File>,
        val again: List<Node.File>,
        val alreadyQueued: Int,
        val savedHere: Int,
        val total: Int,
    ) {
        val freshSize: Long get() = fresh.sumOf { it.size }
        val againSize: Long get() = again.sumOf { it.size }

        /** "10 files: 5 saved on attached storage, 2 saved elsewhere or not found, 1 queued, 2 new." */
        val summary: String get() = "$total files: " + listOfNotNull(
            savedHere.takeIf { it > 0 }?.let { "$it saved on attached storage" },
            again.size.takeIf { it > 0 }?.let { "$it saved elsewhere or not found" },
            alreadyQueued.takeIf { it > 0 }?.let { "$it queued" },
            fresh.size.takeIf { it > 0 }?.let { "$it new" },
        ).joinToString(", ") + "."
    }
    private val _queueAsk = MutableStateFlow<QueueAsk?>(null)
    val queueAsk: StateFlow<QueueAsk?> = _queueAsk.asStateFlow()

    /**
     * The ⊕/⊖ on a row (D-055, D-123). ⊖ removes (a folder asks first, naming partly downloaded
     * files). ⊕ adds at once, without Undo (D-130), when nothing of the item is queued or saved; otherwise it
     * asks, offering only the new files by default: a saved file is never downloaded again without
     * the user choosing it, and one saved here never at all. Files already queued keep their places.
     */
    fun quickToggle(row: TreeRow) {
        Trace.tap("quickToggle") { "${row.node.traceId}" }
        val node = row.node
        val byKey = queue.value.associateBy { "f${it.torrentId}:${it.fileId}" }
        val marks = saved.marks.value
        if (node is Node.File) byKey[node.key]?.let { removeJobNow(it, undo = false); return }
        val files = TreeBuilder.filesUnder(node)
        val notQueued = files.filter { it.key !in byKey }
        if (notQueued.isEmpty()) { askRemove(files.mapTo(HashSet()) { it.torrentId to it.fileId }, node.name); return }
        val (fresh, savedSome) = notQueued.partition { marks[it.key] == null }
        val (here, again) = savedSome.partition { marks[it.key]?.state == app.softfog.tbdm.data.SavedState.Here }
        val inQueue = files.mapNotNull { byKey[it.key] }
        val finished = inQueue.count { it.job == JobState.Completed }
        val ask = QueueAsk(node.name, fresh, again, inQueue.size - finished, here.size + finished, files.size)
        when {
            fresh.isEmpty() && again.isEmpty() -> say(
                if (node is Node.File) "${node.name} is already saved on ${marks[node.key]?.endpoint}, which is attached"
                else "Every file of ${node.name} not in the queue is already saved on attached storage",
            )
            again.isEmpty() && fresh.size == files.size -> addNow(fresh, node.name)
            else -> _queueAsk.value = ask
        }
    }

    /** Adds [files] at once, with Undo. */
    private fun addNow(files: List<Node.File>, label: String) {
        if (remote != null) { sendAdd(files); return }
        viewModelScope.launch {
            val released = repo.enqueueToDownload(files.map { QueueItemEntity(it.torrentId, it.fileId, 0, it.path, it.size) }, destination.value)
            if (!run.value.running) reconcileJobs(File(destination.value))
            offerRenames(files.map { it.torrentId })
            val keys = files.mapTo(HashSet()) { it.torrentId to it.fileId }
            AppLog.i("Queue") { "Added ${keys.size} file(s) from $label" }
            app.softfog.tbdm.data.DownloadAgain.message(released, destination.value)?.let { _messages.send(it) }
            // No Undo (D-130): the row shows its queue number at once, and ⊖ takes it out again.
        }
    }

    /** The add dialog's choice (D-123): the new files, plus the ones saved elsewhere when [alsoAgain]. */
    fun confirmQueueAdd(alsoAgain: Boolean = false) {
        Trace.tap("confirmQueueAdd") { "alsoAgain=$alsoAgain" }
        val ask = _queueAsk.value ?: return
        _queueAsk.value = null
        val add = ask.fresh + if (alsoAgain || ask.fresh.isEmpty()) ask.again else emptyList()
        if (add.isNotEmpty()) addNow(add, ask.label)
    }

    fun cancelQueueAdd() { _queueAsk.value = null }

    /**
     * Relink's "Download again" (D-063): queues the library file of a missing saved copy. The old
     * record stays until the new copy finishes, which then replaces it (D-130): Saved never loses a
     * record without the user's Forget.
     */
    fun downloadAgain(r: app.softfog.tbdm.data.SavedFileEntity) {
        Trace.tap("downloadAgain") { "torrent ${r.torrentId}, file ${r.fileId}" }
        if (act(app.softfog.tbdm.remote.Act.DownloadAgain(r))) return
        viewModelScope.launch {
            val f = repo.file(r.torrentId, r.fileId)?.takeIf { it.path == r.path } ?: repo.fileByPath(r.path)
            if (f == null) { _messages.send("${r.path.substringAfterLast('/')} is no longer in your TorBox library"); return@launch }
            val item = QueueItemEntity(f.torrentId, f.fileId, 0, f.path, f.size)
            val released = repo.releaseDetached(listOf(item), destination.value)
            // A completed job (its file went missing, D-064) is set to download again in its place.
            if (repo.queueNow().any { it.torrentId == f.torrentId && it.fileId == f.fileId }) repo.setJob(f.torrentId, f.fileId, JobState.Queued, null, 0)
            else repo.enqueue(listOf(item))
            if (!run.value.running) reconcileJobs(File(destination.value))
            _messages.send(listOfNotNull("Queued ${f.shortName} to download again", app.softfog.tbdm.data.DownloadAgain.message(released, destination.value)).joinToString(". "))
        }
    }

    /** The reorder dialog's Top / Bottom for a folder: its queued jobs move together, in their order. */
    fun moveGroup(node: Node, top: Boolean) {
        Trace.tap("moveGroup") { "${node.traceId}, top=$top" }
        val keys = TreeBuilder.filesUnder(node).mapTo(HashSet()) { it.torrentId to it.fileId }
        if (remote != null) {
            val jobs = queue.value.filter { (it.torrentId to it.fileId) in keys }.map { it.torrentId to it.fileId }
            if (jobs.isNotEmpty()) send(app.softfog.tbdm.remote.Op.MOVE, jobs, position = if (top) 1 else queue.value.count { it.job.pending }.coerceAtLeast(1))
            return
        }
        viewModelScope.launch {
            val jobs = repo.queueNow().filter { (it.torrentId to it.fileId) in keys }
            if (top) jobs.asReversed().forEach { repo.moveTo(it.torrentId, it.fileId, 1) }
            else jobs.forEach { repo.moveTo(it.torrentId, it.fileId, Int.MAX_VALUE) }
            _messages.send("Moved ${jobs.size} job(s) to the ${if (top) "top" else "bottom"}")
        }
    }

    /** The queued job of a file row, for the reorder dialog. */
    fun jobFor(node: Node.File): QueueItemEntity? = queue.value.firstOrNull { it.torrentId == node.torrentId && it.fileId == node.fileId }

    /** True while Start's checks run, so the button can show "Checking…". */
    val checking = MutableStateFlow(false)


    /** Asks before removing [item] from the queue (D-033). */
    fun removeFromQueue(item: QueueItemEntity) { Trace.tap("removeFromQueue") { "torrent ${item.torrentId}, file ${item.fileId}" }; askRemove(setOf(item.torrentId to item.fileId), item.path.substringAfterLast('/')) }

    /** Asks before removing every completed job; their files stay on disk. */
    fun removeCompleted() {
        Trace.tap("removeCompleted")
        askRemove(queue.value.filter { it.job == JobState.Completed }.mapTo(HashSet()) { it.torrentId to it.fileId }, "completed jobs")
    }

    private val _removeAsk = MutableStateFlow<RemoveAsk?>(null)
    val removeAsk: StateFlow<RemoveAsk?> = _removeAsk.asStateFlow()

    private fun askRemove(keys: Set<Pair<Long, Long>>, what: String) {
        val jobs = queue.value.filter { (it.torrentId to it.fileId) in keys }
        if (jobs.isEmpty()) return
        _removeAsk.value = RemoveAsk(
            keys,
            partial = jobs.count { it.job != JobState.Completed && (it.bytesOnDisk > 0 || isDownloading(it)) },
            completed = jobs.count { it.job == JobState.Completed },
            title = if (jobs.size == 1) "Remove ${jobs.first().path.substringAfterLast('/')} from the queue?" else "Remove ${jobs.size} jobs ($what) from the queue?",
        )
    }

    fun confirmRemove() {
        Trace.tap("confirmRemove")
        val ask = _removeAsk.value ?: return
        _removeAsk.value = null
        if (remote != null) {
            send(app.softfog.tbdm.remote.Op.REMOVE, ask.keys)
            _selected.update { it - ask.keys.map { (t, f) -> "f$t:$f" }.toSet() }
            return
        }
        viewModelScope.launch {
            val removed = repo.queueNow().filter { (it.torrentId to it.fileId) in ask.keys }
            repo.dequeue(ask.keys)
            AppLog.i("Queue") { "Removed ${removed.size} job(s)" }
            _selected.update { it - removed.map { r -> "f${r.torrentId}:${r.fileId}" }.toSet() }
            _undoable.send(Undoable("Removed ${removed.size} job(s) from the queue") {
                // Undo puts them back, with their states, at the end of the queue.
                viewModelScope.launch { repo.enqueue(removed) }
            })
        }
    }

    fun cancelRemove() { _removeAsk.value = null }

    private fun isDownloading(item: QueueItemEntity): Boolean {
        val r = run.value
        return r.running && r.current?.torrentId == item.torrentId && r.current.fileId == item.fileId
    }

    /**
     * Moves [item] to [input] (1-based). Bad or out-of-range input warns and clamps to the
     * nearest legal position (spec 07-queue.md). Returns the message to show, if any.
     */
    fun moveInQueue(item: QueueItemEntity, input: String): String? {
        Trace.tap("moveInQueue") { "torrent ${item.torrentId}, file ${item.fileId}" }
        val n = queue.value.count { it.job.pending }.coerceAtLeast(1)
        val wanted = input.trim().toIntOrNull()
        val (target, warning) = when {
            wanted == null -> item.position to "\"$input\" isn't a number; the item stays at ${item.position}"
            wanted < 1 -> 1 to "Position $wanted is out of range (1–$n); moved to 1"
            wanted > n -> n to "Position $wanted is out of range (1–$n); moved to $n"
            else -> wanted to null
        }
        if (target != item.position) {
            if (remote != null) send(app.softfog.tbdm.remote.Op.MOVE, listOf(item.torrentId to item.fileId), position = target)
            else viewModelScope.launch { repo.moveTo(item.torrentId, item.fileId, target) }
        }
        return warning
    }

    /**
     * Sets the destination of [node] and everything below it (a folder or torrent), or of one
     * file, to [newDestination]; null removes the rule so it inherits again (D-034). If files below
     * are already started or finished somewhere else, asks first whether to move them.
     */
    fun chooseDestination(node: Node, newDestination: String?, bringInside: Boolean = false) {
        Trace.tap("chooseDestination") { "${node.traceId}, bringInside=$bringInside" }
        viewModelScope.launch { ask(destAsk(node.owningTorrentId, node.ruleKey, node.name, newDestination, null, bringInside)) }
    }

    /** Folders and files inside [node] with a destination of their own (D-132), for the dialog's "bring them along". */
    suspend fun rulesInside(node: Node): Int = repo.rulesNow().count { it.torrentId == node.owningTorrentId && it.relPath != node.ruleKey && inside(node.ruleKey, it.relPath) }

    /**
     * Sets a torrent's sorting folder (D-066). The user's choice is kept for good. If files of the
     * torrent are already started or finished elsewhere, asks first whether to move them.
     */
    fun chooseCategory(torrentId: Long, label: String, category: app.softfog.tbdm.data.Category) {
        Trace.tap("chooseCategory") { "torrent $torrentId" }
        viewModelScope.launch { ask(destAsk(torrentId, "", label, null, category)) }
    }

    private fun ask(ask: DestAsk) { if (ask.moves.isEmpty()) applyDestination(ask, move = false) else _destAsk.value = ask }

    /**
     * The change of a destination rule ([newDestination] for [rel] of [torrentId]) or of the
     * torrent's sorting folder ([category]), with the files already started or finished at the old
     * place. On an attached session this reads the mirror; the host works it out again before acting.
     */
    private suspend fun destAsk(torrentId: Long, rel: String, label: String, newDestination: String?, category: app.softfog.tbdm.data.Category?, bringInside: Boolean = false): DestAsk {
        val current = repo.rulesNow()
        val before = repo.resolver(destination.value, current)
        val next = if (category != null) {
            val key = repo.torrentKeys()[torrentId] ?: "id:$torrentId"
            repo.resolver(destination.value, rows = mapOf(key to repo.categoryRow(torrentId, category)))
        } else {
            val dropped = if (bringInside) current.filter { it.torrentId == torrentId && it.relPath != rel && inside(rel, it.relPath) }.map { it.relPath } else emptyList()
            val after = current.filterNot { it.torrentId == torrentId && (it.relPath == rel || it.relPath in dropped) } +
                (newDestination?.let { listOf(DestinationRuleEntity(torrentId, rel, it)) } ?: emptyList())
            repo.resolver(destination.value, after)
        }
        val name = repo.torrentName(torrentId) ?: ""
        val below = repo.queueNow().filter { it.torrentId == torrentId && inside(rel, TreePaths.of(name, it.path)) }
        val moves = withContext(Dispatchers.IO) {
            below.mapNotNull { item ->
                val from = before(item).file(item.path)
                val to = next(item).file(item.path)
                if (from.path == to.path || !(item.job == JobState.Completed || item.bytesOnDisk > 0)) null
                else PlannedMove(item, from, to)
            }
        }
        val insideRules = if (category == null && bringInside) current.filter { it.torrentId == torrentId && it.relPath != rel && inside(rel, it.relPath) }.map { it.relPath } else emptyList()
        return DestAsk(torrentId, rel, label, newDestination, moves, category, insideRules)
    }

    /** The host's session controller (D-114): an attached device's destination change, answered there. */
    fun applyFromSession(a: app.softfog.tbdm.remote.Act.SetDestination) {
        viewModelScope.launch { applyDestination(destAsk(a.torrent, a.rel, a.label, a.destination, a.category, a.bringInside), a.move) }
    }

    /**
     * Jobs that don't go to the default download folder, with the folder they go to (D-070), for the
     * badge on Transfers rows. Jobs that follow the default are left out.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val awayFromDefault: StateFlow<Map<Pair<Long, Long>, String>> =
        combine(repo.queue, destination, repo.rules) { q, d, _ -> q to d }
            .mapLatest { (q, d) ->
                val resolve = repo.resolver(d)
                q.mapNotNull { item -> resolve(item).takeIf { !it.isDefault(d) }?.let { (item.torrentId to item.fileId) to it.base } }.toMap()
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * The folder each finished job is in now (D-138), for Completed's location line: where the
     * resolver puts it (destination rule, sorting folder, show folder, D-137), so a moved file shows
     * its new place and a single episode its season folder.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    /** Each job's folder now, for the location line under Active and Completed rows (D-138, D-140). */
    val jobFolders: StateFlow<Map<Pair<Long, Long>, String>> =
        combine(repo.queue, destination, repo.rules, repo.categories) { q, d, _, _ -> q to d }
            .mapLatest { (q, d) ->
                val resolve = repo.resolver(d)
                q.associate { item -> (item.torrentId to item.fileId) to (resolve(item).file(item.path).parent ?: d) }
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _relocate = MutableStateFlow<RelocateAsk?>(null)
    val relocate: StateFlow<RelocateAsk?> = _relocate.asStateFlow()

    /** What [ask] would do as it stands (pure; for the dialog's numbers). */
    fun previewRelocation(ask: RelocateAsk): app.softfog.tbdm.data.Relocation.Plan =
        app.softfog.tbdm.data.Relocation.plan(ask.jobs, ask.target, ask.newDefault ?: destination.value, ask::chosen, defaultChanges = ask.newDefault != null)

    /** Every job in Transfers, or [only] those, with where each goes now. */
    private suspend fun relocationJobs(only: Set<Pair<Long, Long>>? = null): List<app.softfog.tbdm.data.Relocation.Job> {
        val resolve = repo.resolver(destination.value)
        val names = repo.torrentNames()
        return repo.queueNow().filter { only == null || (it.torrentId to it.fileId) in only }
            .map { app.softfog.tbdm.data.Relocation.Job(it, TreePaths.of(names[it.torrentId] ?: "", it.path), resolve(it)) }
    }

    /**
     * Sets a new default download folder (D-069). With jobs in Transfers it first asks which go
     * there too (D-070): active ones (ticked; also those with a folder of their own) and completed ones.
     */
    fun chooseDefaultDestination(newDefault: String) {
        Trace.tap("chooseDefaultDestination")
        if (File(newDefault).path == File(destination.value).path) return
        viewModelScope.launch {
            _relocate.value = RelocateAsk(app.softfog.tbdm.data.FOLLOW_DEFAULT, newDefault, relocationJobs())
            // Nothing on disk to move and no job with a folder of its own: nothing to ask. Check the folder and go ahead.
            if (_relocate.value?.jobs?.none { it.onDisk > 0 || (!it.completed && it.ownRule) } == true) confirmRelocate()
        }
    }

    /**
     * How many selected files Move to… can take (D-131): those with a job, unfinished, or finished
     * with its copy found on attached storage. The rest (saved only elsewhere, not attached, not
     * found, or never downloaded) stay.
     */
    fun movableSelection(): Int = movableJobs().size

    /** The same count for [node]'s files, selected or not ("Where it is", D-131). */
    fun movableIn(node: Node): Int {
        val keys = TreeBuilder.filesUnder(node).mapTo(HashSet()) { it.key }
        return movable(queue.value.filter { "f${it.torrentId}:${it.fileId}" in keys }).size
    }

    private fun movableJobs(): List<QueueItemEntity> = movable(selectedJobs())

    private fun movable(jobs: List<QueueItemEntity>): List<QueueItemEntity> {
        val marks = saved.marks.value
        return jobs.filter { j -> j.job != JobState.Completed || marks["f${j.torrentId}:${j.fileId}"]?.state.let { it == null || it == app.softfog.tbdm.data.SavedState.Here } }
    }

    /** Transfers → Move to… (D-070): the selected jobs go to [target], or back to the default folder with [FOLLOW_DEFAULT]. */
    fun moveSelectedJobsTo(target: String) {
        Trace.tap("moveSelectedJobsTo")
        // Finished files that aren't on attached storage can't move (D-131); they keep their place.
        val keys = movableJobs().mapTo(HashSet()) { it.torrentId to it.fileId }
        if (keys.isEmpty()) return
        viewModelScope.launch {
            _relocate.value = RelocateAsk(target, null, relocationJobs(keys), moveActive = true, moveCompleted = true)
        }
    }

    fun setRelocateTicks(active: Boolean, completed: Boolean) {
        _relocate.update { it?.copy(moveActive = active, moveCompleted = completed, problem = null) }
    }

    /** Closes the dialog; a check still running here is given up, so nothing changes afterwards. */
    fun cancelRelocate() {
        relocateJob?.cancel()
        _relocate.value = null
    }

    private var relocateJob: Job? = null

    /**
     * Checks write access and space on the target, then sets the default and rules and moves the
     * files. On an attached session the host checks its own storage and does it (D-114).
     */
    fun confirmRelocate(keepFiles: Boolean = false) {
        Trace.tap("confirmRelocate") { "keepFiles=$keepFiles" }
        val ask = (_relocate.value ?: return).copy(keepFiles = keepFiles)
        if (ask.checking) return
        _relocate.value = ask.copy(checking = true, problem = null)
        val done: (String?) -> Unit = { problem ->
            if (problem != null) _relocate.update { it?.copy(checking = false, problem = problem) } else _relocate.value = null
        }
        val keys = ask.jobs.map { app.softfog.tbdm.remote.JobKey(it.item.torrentId, it.item.fileId) }
        val sent = act(app.softfog.tbdm.remote.Act.Relocate(ask.target, ask.newDefault, keys.takeIf { ask.newDefault == null }, ask.moveActive, ask.moveCompleted, keepFiles)) { r ->
            done(if (r.ok) null else r.message ?: "$host didn't do it")
        }
        if (!sent) relocateJob = viewModelScope.launch { done(relocate(ask)) }
    }

    /** The host's session controller (D-114): an attached device's relocation, checked against this device's storage. Returns the problem, or null when it runs. */
    suspend fun relocateFromSession(a: app.softfog.tbdm.remote.Act.Relocate): String? {
        if (a.newDefault != null && File(a.newDefault).path == File(destination.value).path) return null
        val jobs = relocationJobs(a.keys?.mapTo(HashSet()) { it.torrent to it.file })
        return relocate(RelocateAsk(a.target, a.newDefault, jobs, a.moveActive, a.moveCompleted, keepFiles = a.keepFiles))
    }

    /** Checks the target's write access and space; then runs the relocation and returns null, or returns the problem. */
    private suspend fun relocate(ask: RelocateAsk): String? {
        val newDefault = ask.newDefault ?: destination.value
        val plan = app.softfog.tbdm.data.Relocation.plan(ask.jobs, ask.target, newDefault, ask::chosen, defaultChanges = ask.newDefault != null)
        val folder = File(if (ask.target == app.softfog.tbdm.data.FOLLOW_DEFAULT) newDefault else ask.target)
        val test = app.softfog.tbdm.data.Relocation.needsWriteTest(ask.target, ask.newDefault != null, plan)
        AppLog.i("Destination") { "Checking ${folder.path}: ${plan.moving} job(s), ${plan.moves.size} file(s) to move, write test ${if (test) "on" else "not needed"}" }
        val t0 = System.nanoTime()
        val late = "${folder.path} didn't answer within ${RELOCATE_CHECK_MS / 1000} s, so nothing was changed. The storage may be busy (a new card being scanned, or a download writing to it). Try again in a minute, or check Settings → Storage volumes."
        val problem = checkWithin(RELOCATE_CHECK_MS, late) {
            (if (test) probeWrite(folder) else null) ?: plan.need.entries.firstNotNullOfOrNull { (vol, need) ->
                val free = StorageAccess.freeBytes(plan.sample[vol] ?: vol)
                if (free != null && need + Preflight.MARGIN > free) {
                    "Not enough space on $vol: this needs ${formatBytes(need)} (files moved there plus what is left to download), ${formatBytes(free)} is free."
                } else null
            }
        }
        val unchecked = problem == late && !app.softfog.tbdm.data.Relocation.lateCheckStops(ask.newDefault != null, plan)
        if (problem != null && !unchecked) {
            AppLog.e("Destination") { "Move to ${folder.path} refused: $problem" }
            return problem
        }
        if (unchecked) AppLog.e("Destination") { "${folder.path} didn't answer within ${RELOCATE_CHECK_MS / 1000} s; no file moves, so the jobs go there unchecked" }
        else AppLog.i("Destination") { "${folder.path} checked in ${(System.nanoTime() - t0) / 1_000_000} ms" }
        runRelocation(ask, plan, newDefault, folder, unchecked)
        return null
    }

    /** Writes and removes a small file in [dir], through the back end its downloads would use. Null when it works. */
    private fun probeWrite(dir: File): String? = runCatching {
        val backend = storage.backendFor(dir)
        backend.mkdirs(dir)
        val probe = File(dir, ".tbdm-probe-${System.currentTimeMillis()}")
        backend.writeAtomically(probe, "tbdm")
        backend.delete(probe)
        null
    }.getOrElse { "Can't write to ${dir.path}: ${it.message ?: it.javaClass.simpleName}. " + (storage.grantHint(dir, android.os.Build.MODEL) ?: "Check Settings → Storage volumes.") }

    private fun runRelocation(ask: RelocateAsk, plan: app.softfog.tbdm.data.Relocation.Plan, newDefault: String, folder: File, unchecked: Boolean = false) {
        moveJob = viewModelScope.launch {
            val moves = plan.moves
            if (moves.isNotEmpty()) _moveState.value = MoveState(0, moves.size, "", 0, 0)
            try {
                // A file being downloaded is paused first; its partial file moves with its sidecar.
                val cur = run.value.current
                if (run.value.running && cur != null && moves.any { it.job.item.torrentId == cur.torrentId && it.job.item.fileId == cur.fileId }) {
                    pauseRun()
                    withTimeoutOrNull(15_000) { downloads.state.first { !it.running } }
                    if (run.value.running) {
                        _messages.send("Couldn't pause the download in time; nothing was changed. Pause it and try again.")
                        return@launch
                    }
                }
                if (ask.newDefault != null) {
                    AppLog.i("Destination") { "Default download folder ${destination.value} -> $newDefault" }
                    setDefault(newDefault)
                    // The state follows DataStore; wait for it so the scans below use the new default.
                    withTimeoutOrNull(5_000) { destination.first { File(it).path == File(newDefault).path } }
                }
                plan.rules.forEach { repo.setRule(it.torrentId, it.relPath, it.destination) }
                // A folder on a volume TBxDM hasn't seen yet becomes an endpoint (D-063).
                app.softfog.tbdm.data.SavedPaths.locate(folder.path, app.softfog.tbdm.storage.SafBackend.primaryRoot.path)?.let { repo.ensureVolumeEndpoint(it.volumeId) }
                val (moved, failures) = moveFiles(moves.map { PlannedMove(it.job.item, it.from, it.to) })
                _moveState.value = null
                reconcileJobs(File(destination.value))
                val where = if (ask.target == app.softfog.tbdm.data.FOLLOW_DEFAULT) "the default folder" else ask.target
                val stay = ask.jobs.size - plan.moving
                _messages.send(
                    listOfNotNull(
                        if (ask.newDefault != null) "Default download folder: $newDefault" else "${plan.moving} job(s) now go to $where",
                        if (ask.newDefault != null && plan.moving > 0) "${plan.moving} job(s) go there too" else null,
                        if (ask.newDefault != null && stay > 0) "$stay stay where they are" else null,
                        when {
                            moves.isEmpty() -> null
                            failures.isEmpty() -> "moved $moved file(s)"
                            else -> "moved $moved file(s); ${failures.size} failed: ${failures.first()}"
                        },
                        if (unchecked) "The storage is slow to answer, so its space wasn't checked; Start checks it" else null,
                    ).joinToString(". "),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(kotlinx.coroutines.NonCancellable) {
                    _moveState.value = null
                    reconcileJobs(File(destination.value))
                    _messages.send("Move cancelled. Files already moved stay at the new place; the rest stay where they were.")
                }
                throw e
            } finally {
                _moveState.value = null
            }
        }
    }

    /**
     * Every file move TBxDM makes goes through here (D-086): the file, the sidecar of a partial
     * one, and the saved record of a finished one move together, so no view is left pointing at
     * the old place. Shows progress in [moveState]. Returns how many moved and the failures.
     */
    private suspend fun moveFiles(moves: List<PlannedMove>): Pair<Int, List<String>> {
        val failures = ArrayList<String>()
        var moved = 0
        // Where the files belong now, for each show folder's list of original names.
        val resolve = repo.resolver(destination.value)
        val keys = repo.torrentKeys()
        moves.forEachIndexed { i, m ->
            val name = m.item.path.substringAfterLast('/')
            _moveState.value = MoveState(i + 1, moves.size, name, 0, m.from.length())
            AppLog.i("Move") { "Move ${m.from.path} -> ${m.to.path} (${m.from.length()} bytes)" }
            when (val r = mover.move(m.from, m.to) { done, total -> _moveState.update { it?.copy(done = done, total = total) } }) {
                is MoveResult.Failed -> { failures += "$name: ${r.message}"; AppLog.e("Move") { "Move failed: ${r.message}" } }
                is MoveResult.Moved -> {
                    moved++
                    // NonCancellable: the file is already at its new place; its record must follow even if the move is cancelled now.
                    val followed = withContext(kotlinx.coroutines.NonCancellable) { runCatching { repo.followMove(m.from, m.to) } }
                    followed.exceptionOrNull()?.let { e -> AppLog.e("Move") { "Saved record didn't follow ${m.to.path}: ${e.message}" } }
                    if (m.item.job == JobState.Completed) withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                        runCatching {
                            val r = resolve(m.item)
                            val list = app.softfog.tbdm.data.TidyManifest.fileFor(r)
                            if (r.file(m.item.path).path == m.to.path) app.softfog.tbdm.data.TidyManifest.entry(
                                r, m.item.path, keys[m.item.torrentId] ?: "id:${m.item.torrentId}", m.item.size, runCatching { app.softfog.tbdm.data.Fingerprint.of(m.to, m.item.size) }.getOrNull(),
                                java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString(), always = list.isFile,
                            )?.let { app.softfog.tbdm.data.TidyManifest.append(storage.backendFor(list), list, it) }
                        }.onFailure { e -> AppLog.e("Move", e) { "Couldn't add ${m.to.path} to the list of original names" } }
                    }
                    if (followed.getOrNull() == true) AppLog.i("Move") { "Saved record follows to ${m.to.path}" }
                }
                MoveResult.NothingToMove -> moved++
            }
        }
        return moved to failures
    }

    /** Whether a file at [treePath] is at or below the rule key [rel] ("" = the whole torrent). */
    private fun inside(rel: String, treePath: String) = rel.isEmpty() || treePath == rel || treePath.startsWith("$rel/")

    fun confirmDestination(move: Boolean) {
        Trace.tap("confirmDestination") { "move=$move" }
        val ask = _destAsk.value ?: return
        _destAsk.value = null
        applyDestination(ask, move)
    }

    fun cancelDestination() { _destAsk.value = null }

    fun cancelMove() { Trace.tap("cancelMove"); if (!act(app.softfog.tbdm.remote.Act.CancelMove)) moveJob?.cancel() }

    private fun applyDestination(ask: DestAsk, move: Boolean) {
        if (ask.restores) { if (act(app.softfog.tbdm.remote.Act.RestoreNames(ask.torrentId, ask.label, move))) return }
        else if (ask.shows != null) { if (act(app.softfog.tbdm.remote.Act.SetShows(ask.shows, ask.showRules, ask.label, move, tidy = ask.tidy))) return }
        else if (act(app.softfog.tbdm.remote.Act.SetDestination(ask.torrentId, ask.relPath, ask.label, ask.newDestination, ask.category, move, bringInside = ask.inside.isNotEmpty()))) return
        moveJob = viewModelScope.launch {
            if (move) _moveState.value = MoveState(0, ask.moves.size, "", 0, 0)
            try {
                // A file being downloaded is paused first; its partial file moves with its sidecar.
                val cur = run.value.current
                if (move && run.value.running && cur != null && ask.moves.any { it.item.torrentId == cur.torrentId && it.item.fileId == cur.fileId }) {
                    pauseRun()
                    withTimeoutOrNull(15_000) { downloads.state.first { !it.running } }
                    if (run.value.running) {
                        _messages.send("Couldn't pause the download in time; nothing was changed. Pause it and try again.")
                        return@launch
                    }
                }
                when {
                    ask.shows != null -> {
                        ask.showRules?.let { repo.setShowRules(it) }
                        repo.putShows(ask.shows)
                        // Their files move now (or download again there), so TorBox's own path can take over.
                        repo.correctPaths(ask.shows.keys)
                    }
                    ask.category != null -> repo.setCategory(ask.torrentId, ask.category)
                    ask.newDestination == null -> repo.clearRule(ask.torrentId, ask.relPath)
                    else -> repo.setRule(ask.torrentId, ask.relPath, ask.newDestination)
                }
                // Everything below follows (D-132): the rules inside it go.
                ask.inside.forEach { repo.clearRule(ask.torrentId, it) }
                // A destination on a volume TBxDM hasn't seen yet: it becomes an endpoint, and its name is asked once (D-063).
                ask.newDestination?.let { d -> app.softfog.tbdm.data.SavedPaths.locate(d, app.softfog.tbdm.storage.SafBackend.primaryRoot.path)?.let { repo.ensureVolumeEndpoint(it.volumeId) } }
                val (moved, failures) = if (move) moveFiles(ask.moves) else 0 to emptyList<String>()
                if (move && ask.tidy) tidyEmptyFolders(ask.moves)
                _moveState.value = null
                reconcileJobs(File(destination.value))
                _messages.send(
                    when {
                        ask.shows != null && ask.shows.isEmpty() -> "Show rules saved"
                        ask.shows != null && ask.moves.isEmpty() -> "${ask.label}: ${ask.target}"
                        ask.category != null && ask.moves.isEmpty() -> "${ask.label}: sorted into ${ask.target}"
                        ask.moves.isEmpty() -> if (ask.newDestination == null) "${ask.label}: destination reset to inherited" else "${ask.label}: files go to ${ask.newDestination}"
                        !move -> "${ask.label}: new files go to ${ask.target}; ${ask.moves.size} started or finished file(s) stay where they are and download again there"
                        failures.isEmpty() -> "Moved $moved file(s) to ${ask.target}"
                        else -> "Moved $moved file(s); ${failures.size} failed: ${failures.first()}"
                    },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                withContext(kotlinx.coroutines.NonCancellable) {
                    _moveState.value = null
                    reconcileJobs(File(destination.value))
                    _messages.send("Move cancelled. Files already moved stay at the new place; the rest stay where they were.")
                }
                throw e
            } finally {
                _moveState.value = null
            }
        }
    }

    /** Keys of files present in any account's library (D-118), to flag queue items that left TorBox. */
    val libraryFileKeys: StateFlow<Set<Pair<Long, Long>>> =
        repo.allFiles.map { f -> f.mapTo(HashSet()) { it.torrentId to it.fileId } as Set<Pair<Long, Long>> }
            .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())


    /** Tap on a row: focus it, and expand or collapse it if it has children. */
    fun tap(node: Node) {
        _focused.value = node
        if (node !is Node.File) expanded.update { if (node.key in it) it - node.key else it + node.key }
    }

    /** Closes the details sheet (D-125): swipe it down, its ×, or Back. */
    fun closeDetails() {
        _focused.value = null
    }

    fun expandAllBelow(node: Node) {
        _focused.value = node
        expanded.update { it + TreeBuilder.allBelow(node) }
    }

    fun collapseAllBelow(node: Node) {
        expanded.update { it - TreeBuilder.allBelow(node) }
    }

    /** True while any torrent or folder is open: the top bar's toggle then offers Collapse all (D-119). */
    val anyExpanded: StateFlow<Boolean> = expanded.map { it.isNotEmpty() }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Expand all (D-119): every torrent and folder of the tree as shown (filtered or not). */
    fun expandAll() {
        val shownRoots = shown.value?.roots ?: roots.value ?: return
        expanded.update { it + shownRoots.flatMap { r -> TreeBuilder.allBelow(r) } }
    }

    /** Collapse all (D-119). */
    fun collapseAll() { expanded.value = emptySet() }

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

    /** The key was replaced or tested fine in Settings (D-108): the banner goes and the library refreshes. */
    fun keyReplaced() {
        Trace.tap("keyReplaced")
        _keyRejected.value = false
        refresh(bypassCache = true)
    }

    private var job: Job? = null

    /** True after the last refresh failed for lack of network: the footer says "offline". */
    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    /** "+3 new, 1 removed" for a few seconds after a refresh that changed something. */
    private val _refreshNote = MutableStateFlow<String?>(null)
    val refreshNote: StateFlow<String?> = _refreshNote.asStateFlow()

    /** After adding or deleting a torrent through TBxDM. */
    fun refreshAfterChange() { Trace.tap("refreshAfterChange"); refresh(bypassCache = true) }

    /**
     * Starts a refresh unless one is running. [bypassCache] forces TorBox to rebuild its list.
     * Quiet (D-092): progress and the outcome show in the footer; only failures that need the user
     * (a rejected key, an error other than being offline) are announced.
     */
    fun refresh(bypassCache: Boolean, launch: Boolean = false) {
        Trace.tap("refresh") { "bypassCache=$bypassCache, launch=$launch" }
        if (job?.isActive == true) return
        // An attached session: the host refreshes its own library; the mirror follows (D-110).
        if (remote != null) {
            _refresh.value = RefreshState.Running(0, 0)
            send(app.softfog.tbdm.remote.Op.REFRESH) { _refresh.value = RefreshState.Idle }
            return
        }
        job = viewModelScope.launch {
            _refresh.value = RefreshState.Running(0, 0)
            val message: String? = try {
                val result = repo.refresh(bypassCache) { pages, count -> _refresh.value = RefreshState.Running(pages, count) }
                _keyRejected.value = false
                _offline.value = false
                AppLog.i("Library") { "Refreshed: ${result.total} torrents, +${result.added}, -${result.removed}" }
                // New library files may already be on disk (D-063); in the background, after the refresh.
                if (!run.value.running) viewModelScope.launch { runCatching { saved.infer(destination.value) } }
                result.change?.let { note ->
                    _refreshNote.value = note
                    viewModelScope.launch { delay(5_000); if (_refreshNote.value == note) _refreshNote.value = null }
                }
                null
            } catch (e: TorBoxException.Unauthorized) {
                _keyRejected.value = true
                "TorBox rejected the API key"
            } catch (e: TorBoxException.Network) {
                _offline.value = true
                if (launch) LaunchRefresh.release(repo.profileId)
                null
            } catch (e: TorBoxException) {
                if (launch) LaunchRefresh.release(repo.profileId)
                "Refresh failed: ${e.message}"
            } finally {
                _refresh.value = RefreshState.Idle
            }
            message?.let { _messages.send(it) }
        }
    }

    /**
     * The library only changes through the user (D-092): it refreshes once per app start (process),
     * after an add or delete made here ([refreshAfterChange]) and when asked. A screen created again
     * in the same process shows the cache. A launch refresh that failed is tried again next time.
     * After the fields above: the refresh may touch them before its first suspension.
     */
    init {
        // Not for an attached session: the host refreshes and tidies its own queue (D-110).
        if (ownSession) initLocal()
    }

    private fun initLocal() {
        if (LaunchRefresh.claim(repo.profileId)) refresh(bypassCache = false, launch = true)
        viewModelScope.launch {
            repo.normalizeQueue()
            val n = repo.correctPaths()
            if (n > 0) AppLog.i("Queue") { "$n job(s) not started yet go to TorBox's own path, without the display name's folder" }
        }
        // Suspend and resume (D-104): a refresh that failed for lack of network runs by itself once
        // Android reports the connection is back. No polling: the monitor follows Android's callbacks.
        network?.let { n ->
            viewModelScope.launch {
                n.status.collect { s ->
                    if (s == app.softfog.tbdm.net.NetworkMonitor.Status.Online && _offline.value) {
                        AppLog.i("Library") { "Back online: refreshing the library that couldn't refresh offline" }
                        if (LaunchRefresh.claim(repo.profileId)) refresh(bypassCache = false, launch = true) else refresh(bypassCache = false)
                    }
                }
            }
        }
    }

    /** Retry now (D-104): ends the run's current wait. */
    fun retryNow() { Trace.tap("retryNow"); if (!act(app.softfog.tbdm.remote.Act.RetryNow)) downloads.retryNow() }

    /**
     * Interrupted downloads (spec 08-downloads.md, Interrupted-download scan): `*.tbdm`
     * sidecars under the destination whose file is in this account's library and not queued.
     * Works offline; runs at start, after each run and when the destination changes.
     */
    private val _interrupted = MutableStateFlow(Interrupted())
    val interrupted: StateFlow<Interrupted> = _interrupted.asStateFlow()

    init {
        // Storage scans look at this device's files: an attached session's are on the host (D-110).
        if (ownSession) viewModelScope.launch {
            val placement = combine(repo.rules, repo.categories, repo.autoSort, repo.showFolders, repo.showRules) { r, c, a, _, _ -> Triple(r, c, a) }
            combine(destination, run.map { it.running }.distinctUntilChanged(), placement, _moveState) { d, r, _, m -> Triple(d, r, m) }
                .collectLatest { (dest, running, moving) ->
                    if (!running && moving == null) {
                        reconcileJobs(File(dest))
                        _interrupted.value = scanInterrupted(File(dest))
                        // Files already at their destination count as saved (D-063).
                        app.softfog.tbdm.log.catchingFailures { saved.infer(dest) }.onFailure { AppLog.e("Saved", it) { "Inference scan failed" } }
                    }
                }
        }
    }

    /**
     * Reconcile scan (spec 08-downloads.md, Job state and restore): each job's state and bytes
     * on disk from its file and sidecar, through plain paths. Only while no run is active.
     */
    private suspend fun reconcileJobs(dest: File) = withContext(Dispatchers.IO) {
        val resolve = repo.resolver(dest.path)
        val keys = repo.torrentKeys()
        val records = repo.savedNow().groupBy { app.softfog.tbdm.data.SavedPaths.fileKey(it.torrentKey, it.path) }
        val endpoints = repo.endpointsNow().associateBy { it.id }
        val roots = saved.mounted.value.mapValues { it.value.root }
        // Other devices' jobs (D-122) live elsewhere and aren't this device's library: the run checks them.
        for (item in repo.queueNow().filter { it.owner == null }) {
            val target = resolve(item).file(item.path)
            val disk = DiskFacts(target.isFile, if (target.isFile) target.length() else 0, Sidecar.fileFor(target).exists() || Sidecar.tmpFor(target).exists())
            var next = reconcile(item.job, item.reason, item.bytesOnDisk, item.size, disk, target.path)
            // A completed file that isn't at its destination (D-064).
            if ((item.job == JobState.Completed || next?.state == JobState.Completed) && !disk.exists) {
                // Newly missing: a completed job without its reason yet, or one 0.5.8 had queued again.
                val fresh = item.job != JobState.Completed || item.reason == null
                val key = app.softfog.tbdm.data.SavedPaths.fileKey(keys[item.torrentId] ?: "id:${item.torrentId}", repo.realPath(item))
                val copies = records[key].orEmpty()
                val elsewhere = copies.any { r ->
                    app.softfog.tbdm.data.SavedPaths.state(r, endpoints[r.endpointId], roots) { f -> if (f.isFile) f.length() else null } != app.softfog.tbdm.data.SavedState.Missing
                }
                when {
                    // Relinked, or marked as saved on another device or a card that is out: nothing is wrong.
                    elsewhere -> next = if (item.job == JobState.Completed && item.reason == null) null else JobUpdate(JobState.Completed, null, item.size)
                    // First seen missing: make sure Saved has its record, so it shows ! and can be relinked.
                    fresh && copies.isEmpty() ->
                        runCatching { repo.recordSaved(item.torrentId, item.fileId, item.path, item.size, target, "download", keys[item.torrentId]) }
                }
            }
            val n = next ?: continue
            AppLog.d("Reconcile") { "${item.path}: ${item.job.name} -> ${n.state.name} (${n.reason ?: "-"}, ${n.bytes} bytes)" }
            repo.setJob(item.torrentId, item.fileId, n.state, n.reason, n.bytes)
        }
    }

    /** Writes the queue backup again now, unchanged queue or not (self-check's fix, D-105). */
    private val backupKick = MutableStateFlow(0)
    fun backupNow() { Trace.tap("backupNow"); backupKick.update { it + 1 } }

    /** Backup errors already shown this session (D-079). */
    private val reportedBackupErrors = HashSet<String>()

    /** Each account keeps its own backup file, named by its TorBox account id (D-118). */
    private fun backupFile(dest: String = destination.value, accountId: Long? = repo.accountId) = File(File(dest, BackupFolder.DIR), QueueBackup.fileName(accountId))

    /** Where the backup is written: internal storage's Download/torbox, and the default folder when it is elsewhere (D-071). */
    private fun backupFiles(dest: String, accountId: Long? = repo.accountId): List<File> =
        BackupFolder.copies(File(app.softfog.tbdm.storage.SafBackend.primaryRoot, app.softfog.tbdm.ui.common.TBXDM_ROOT), File(dest), QueueBackup.fileName(accountId))

    /** Jobs found in the queue backup when this profile's queue is empty (D-032). */
    private val _restore = MutableStateFlow<QueueBackup?>(null)
    val restore: StateFlow<QueueBackup?> = _restore.asStateFlow()

    /** The folder the offered backup was found in, when it isn't the default download folder (D-069). */
    private val _restoreDir = MutableStateFlow<String?>(null)
    val restoreDir: StateFlow<String?> = _restoreDir.asStateFlow()

    /** Set once the restore check has run, so an empty queue never overwrites a backup before it is offered. */
    private val restoreChecked = MutableStateFlow(false)

    private suspend fun offerRestore() {
        // The saved destination, not the placeholder the state starts with.
        val dest = destinationFlow.first()
        val backup = withContext(Dispatchers.IO) {
            // Offered when the queue is empty, or when saved and watched records are (D-063): this
            // account's own, whatever the other accounts hold (D-118).
            val own = repo.members.first().first()
            val emptyQueue = own.queueNow().isEmpty()
            val emptyMarks = own.savedNow().isEmpty() && own.watchedNow().isEmpty()
            if (!emptyQueue && !emptyMarks) return@withContext null
            // The default first, then each storage's TBxDM root (D-069): after a reinstall the default
            // starts on internal storage, while the backup may sit on the SD card it was moved to.
            val candidates = (listOf(backupFile(dest)) +
                runCatching { volumes() }.getOrDefault(emptyList()).map { backupFile(File(it.root, app.softfog.tbdm.ui.common.TBXDM_ROOT).path) })
                .distinctBy { it.path }
            // The newest copy wins: the one on internal storage (D-071) and the one in the default are the same when both exist.
            // Each folder's file from before the backup folder (0.7.42) counts too.
            val found = BackupFolder.newest(candidates.flatMap { listOf(it, BackupFolder.oldPlace(it, QueueBackup.oldFileName(repo.accountId))) }, QueueBackup::decode) { it.writtenAt }
            // The default folder the backup was written with (older backups: the folder it was found in).
            _restoreDir.value = found?.let { (f, b) -> b.defaultFolder ?: (if (f.parentFile?.name == BackupFolder.DIR) f.parentFile?.parentFile else f.parentFile)?.path }
                ?.takeIf { File(it).absoluteFile.normalize().path != File(dest).absoluteFile.normalize().path }
            found?.second
                ?.let { b -> b.copy(jobs = if (emptyQueue) b.jobs else emptyList(), saved = if (emptyMarks) b.saved else emptyList(), watched = if (emptyMarks) b.watched else emptyList()) }
        }
        val hasAny = backup != null && (backup.jobs.isNotEmpty() || backup.saved.isNotEmpty() || backup.watched.isNotEmpty())
        if (backup != null && hasAny && (backup.accountId == null || repo.accountId == null || backup.accountId == repo.accountId)) {
            _restore.value = backup
        }
        restoreChecked.value = true
    }

    /** Puts the backed-up jobs back in their order and states; the reconcile scan then checks them on disk. */
    fun restoreJobs() {
        Trace.tap("restoreJobs")
        if (onHostOnly("Restoring the queue backup")) return
        val backup = _restore.value ?: return
        _restore.value = null
        val elsewhere = _restoreDir.value
        _restoreDir.value = null
        viewModelScope.launch {
            // The backup's default folder becomes the default again, so restored jobs find their files;
            // unless its storage is out (a card that was removed): then the default stays and the message says so.
            if (elsewhere != null) {
                val mounted = runCatching { volumes() }.getOrDefault(emptyList()).any { v -> File(elsewhere).absoluteFile.normalize().path.startsWith(v.root.absoluteFile.normalize().path.trimEnd('/') + "/") }
                if (mounted) {
                    AppLog.i("Destination") { "Restore: default download folder ${destination.value} -> $elsewhere" }
                    setDefault(elsewhere)
                    withTimeoutOrNull(5_000) { destination.first { File(it).path == File(elsewhere).path } }
                } else {
                    AppLog.i("Destination") { "Restore: the backup's default folder $elsewhere isn't mounted; keeping ${destination.value}" }
                    _messages.send("The backup's download folder $elsewhere isn't available (is the SD card in?). Kept ${destination.value}; change it in Settings → Download location once the card is back.")
                }
            }
            backup.rules.forEach { repo.setRule(it.torrentId, it.relPath, it.destination) }
            repo.enqueue(backup.jobs.map { QueueItemEntity(it.torrentId, it.fileId, 0, it.path, it.size, it.state, it.reason) })
            // Saved copies and Watched marks (D-063), merged: records already here stay.
            repo.insertEndpoints(backup.endpoints.map { app.softfog.tbdm.data.EndpointEntity(it.id, it.name, it.volumeId, named = true, createdAt = it.createdAt) })
            repo.addSavedIfAbsent(backup.saved.map { app.softfog.tbdm.data.SavedFileEntity(it.endpointId, it.relPath, it.torrentKey, it.path, it.torrentId, it.fileId, it.size, it.finishedAt, it.source, it.fingerprint) })
            repo.addWatched(backup.watched.map { app.softfog.tbdm.data.WatchedEntity(it.torrentKey, it.path, it.markedAt) })
            // Sorting folders (D-066). A backup from before auto-sorting keeps its torrents' files unsorted.
            val keys = repo.torrentKeys()
            if (backup.version >= 4) {
                repo.putCategories(backup.categories.map { app.softfog.tbdm.data.TorrentCategoryEntity(it.torrentKey, it.category, it.source, it.setAt, it.show, it.showFlat, it.showSource, it.showRule, it.tidy, it.tidyRules) })
                if (backup.showRules.isNotEmpty() && repo.showRulesNow().isEmpty()) repo.setShowRules(backup.showRules)
                if (backup.names.isNotEmpty()) repo.putFileNames(backup.names)
            } else {
                repo.keepUnsorted(backup.jobs.map { keys[it.torrentId] ?: "id:${it.torrentId}" } + backup.saved.map { it.torrentKey })
            }
            reconcileJobs(File(destination.value))
            _messages.send(
                listOfNotNull(
                    backup.jobs.size.takeIf { it > 0 }?.let { "$it job(s)" },
                    backup.saved.size.takeIf { it > 0 }?.let { "$it saved record(s)" },
                    backup.watched.size.takeIf { it > 0 }?.let { "$it watched mark(s)" },
                ).joinToString(", ", prefix = "Restored "),
            )
        }
    }

    fun dismissRestore() { _restore.value = null; _restoreDir.value = null }

    /**
     * Writes the queue backup a few seconds after the queue settles, atomically, through the
     * back end for the destination (an SD card goes through SAF). An empty queue is written
     * only after this session has seen jobs, so a fresh install never erases a backup.
     */
    private suspend fun backupQueue() {
        restoreChecked.first { it }
        // One backup per account, each with its own jobs and records (D-118).
        repo.members.collectLatest { ms -> kotlinx.coroutines.coroutineScope { ms.forEach { m -> launch { backupAccount(m) }; launch { keepArchive(m) } } } }
    }

    /** The archive file's copies: written again at start when one is missing, and moved along when the default download folder changes. */
    private suspend fun keepArchive(account: app.softfog.tbdm.data.AccountLibrary) {
        var previous: String? = null
        destinationFlow.distinctUntilChanged().collect { d ->
            runCatching { account.keepArchiveFiles(previous, d) }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                AppLog.e("Backup", e) { "Couldn't check the archive file's copies" }
            }
            previous = d
        }
    }

    @OptIn(FlowPreview::class)
    private suspend fun backupAccount(account: app.softfog.tbdm.data.AccountLibrary) {
        var sawJobs = false
        // The files last written: when the default download folder changes, the backup moves with it (D-069).
        var written: Set<File> = backupFiles(destinationFlow.first(), account.accountId).toSet()
        val records = combine(account.saved, account.watched, account.categories, account.showRules) { sv, w, c, _ -> Triple(sv, w, c) }
        combine(account.queue, account.rules, account.endpoints, records, destination) { q, rules, eps, (sv, w, c), d -> Marks(q, rules, eps, sv, w, c, d) }
            .combine(backupKick) { m, _ -> m }
            .debounce(BACKUP_DEBOUNCE_MS).collectLatest { (q, rules, eps, sv, w, cats, d) ->
            if (q.isNotEmpty() || sv.isNotEmpty() || w.isNotEmpty()) sawJobs = true
            if (!sawJobs || _restore.value != null) return@collectLatest
            val files = backupFiles(d, account.accountId)
            val showRules = account.showRulesNow()
            val backup = QueueBackup(
                accountId = account.accountId,
                writtenAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                // Other devices' jobs aren't backed up (D-122): their links and keys stay in the database only.
                jobs = q.filter { it.owner == null }.map { QueueBackup.Job(it.torrentId, it.fileId, it.path, it.size, it.state, it.reason) },
                rules = rules.map { QueueBackup.Rule(it.torrentId, it.relPath, it.destination) },
                endpoints = eps.map { QueueBackup.Endpoint(it.id, it.name, it.volumeId, it.createdAt) },
                saved = sv.map { QueueBackup.Saved(it.endpointId, it.relPath, it.torrentKey, it.path, it.torrentId, it.fileId, it.size, it.finishedAt, it.source, it.fingerprint) },
                watched = w.map { QueueBackup.Watched(it.torrentKey, it.path, it.markedAt) },
                categories = cats.map { QueueBackup.Category(it.torrentKey, it.category, it.source, it.setAt, it.show, it.showFlat, it.showSource, it.showRule, it.tidy, it.tidyRules) },
                showRules = showRules,
                names = account.allFileNames(),
                defaultFolder = d,
            )
            withContext(Dispatchers.IO) {
                // Internal storage first, so a card that is out never leaves the queue without a backup (D-071).
                val failed = files.mapNotNull { file ->
                    runCatching {
                        val w = BackupFolder.write(storage.backendFor(file), file, backup.encode(), QueueBackup.oldFileName(account.accountId))
                        w.inPlace?.let { why -> AppLog.i("Backup") { "Wrote ${file.path} in place: the rename was refused ($why)" } }
                        w.removedOld?.let { old -> AppLog.i("Backup") { "The queue backup is now ${file.path}; removed ${old.path}" } }
                    }.exceptionOrNull()?.let { e ->
                        AppLog.e("Backup", e) { "Couldn't write the queue backup ${file.path}" }
                        file to e
                    }
                }
                // Said once per session and reason, not after every queue change (D-079); each failure is in the log.
                if (failed.size == files.size) failed.firstOrNull()?.let { (file, e) ->
                    val text = "Couldn't write the queue backup ${file.path}: ${e.message}. Details: Settings → Diagnostics, filter Backup."
                    if (reportedBackupErrors.add(e.message ?: "")) _messages.send(text)
                }
                // No copy left behind at an old default (no cruft).
                (written - files.toSet()).filter { it.isFile }.forEach { old ->
                    runCatching { BackupFolder.remove(storage.backendFor(old), old) }
                        .onSuccess { AppLog.i("Backup") { "Removed the old queue backup ${old.path}" } }
                        .onFailure { e -> AppLog.e("Backup", e) { "Couldn't remove the old queue backup ${old.path}" } }
                }
                written = files.toSet()
            }
        }
    }

    private suspend fun scanInterrupted(dest: File): Interrupted = withContext(Dispatchers.IO) {
        // The default destination and every folder a rule points to; folders inside another root are walked once.
        val all = (listOf(dest) + repo.rulesNow().filter { it.destination != app.softfog.tbdm.data.FOLLOW_DEFAULT }.map { File(it.destination) }).distinct().filter { it.isDirectory }
        val roots = all.filter { r -> all.none { o -> o != r && r.absoluteFile.normalize().path.startsWith(o.absoluteFile.normalize().path.trimEnd('/') + "/") } }
        if (roots.isEmpty()) return@withContext Interrupted()
        val queued = repo.queueNow().mapTo(HashSet()) { it.torrentId to it.fileId }
        val found = ArrayList<QueueItemEntity>()
        var unknown = 0
        // A partial file of a torrent not sorted yet, found in the unsorted place, keeps it there (D-066).
        val resolve = repo.resolver(dest.path)
        val keys = repo.torrentKeys()
        val decided = repo.categoriesNow().mapTo(HashSet()) { it.torrentKey }
        val accounts = repo.members.first().mapNotNull { it.accountId }.toSet()
        val keep = HashSet<String>()
        roots.asSequence().flatMap { it.walkTopDown() }.filter { it.isFile && it.name.endsWith(Sidecar.SUFFIX) }.forEach { f ->
            val sc = Sidecar.read(f)
            if (sc == null) { unknown++; return@forEach }
            // A sidecar of an account that isn't saved here is left alone (D-118).
            if (sc.accountId != null && accounts.isNotEmpty() && sc.accountId !in accounts) return@forEach
            // Match by ids when the path still agrees, else by path (ids can change on re-add).
            val entity = repo.file(sc.torrentId, sc.fileId)?.takeIf { it.path == sc.path } ?: repo.fileByPath(sc.path)
            if (entity == null) { unknown++; return@forEach }
            val key = entity.torrentId to entity.fileId
            if (key !in queued) {
                val item = QueueItemEntity(entity.torrentId, entity.fileId, 0, entity.path, entity.size)
                found += item
                val tk = keys[entity.torrentId] ?: "id:${entity.torrentId}"
                val r = resolve(item)
                if (tk !in decided && r.category.folder != null && Sidecar.fileFor(File(r.base, entity.path)).path == f.path) keep += tk
            }
        }
        Interrupted(found.distinctBy { it.torrentId to it.fileId }, unknown, keep)
    }

    /** Appends every interrupted file to the end of the queue. */
    fun queueInterrupted() {
        Trace.tap("queueInterrupted")
        if (onHostOnly("Queueing interrupted downloads")) return
        val items = _interrupted.value.items
        if (items.isEmpty()) return
        val keep = _interrupted.value.keepUnsorted
        viewModelScope.launch {
            repo.keepUnsorted(keep)
            repo.enqueue(items)
            if (!run.value.running) reconcileJobs(File(destination.value))
            _interrupted.value = Interrupted(emptyList(), _interrupted.value.unknown)
            _messages.send("Queued ${items.size} interrupted download(s); they resume where they stopped")
        }
    }


    fun say(text: String) { viewModelScope.launch { _messages.send(text) } }

    /** The long-press menu's "Rescan the queue": states and bytes are re-read from disk. */
    fun rescanQueue() {
        Trace.tap("rescanQueue")
        if (act(app.softfog.tbdm.remote.Act.RescanQueue)) return
        viewModelScope.launch {
            if (run.value.running) { _messages.send("A download is running; pause it before rescanning."); return@launch }
            AppLog.i("Queue") { "Manual rescan" }
            reconcileJobs(File(destination.value))
            _messages.send("Queue rescanned from the files on disk")
        }
    }

    /** Everything the Start button decides on, as text for the "What does the app see?" dialog; also logged. */
    suspend fun diagnosticReport(context: android.content.Context): String {
        Trace.tap("diagnosticReport")
        val items = withContext(Dispatchers.IO) { repo.queueNow() }
        val r = run.value
        val p = runCatching { preflight() }.getOrNull()
        val text = buildString {
            appendLine("App ${AppInfo.HUD}")
            appendLine("Default destination: ${destination.value}")
            appendLine("Storage access: ${if (StorageAccess.granted(context)) "granted" else "OFF"}")
            appendLine("Run: running=${r.running}, paused=${r.paused}, message=${r.message ?: "-"}")
            appendLine("Move in progress: ${moveState.value != null}")
            appendLine("Queue: ${items.size} job(s); " + JobState.entries.joinToString(", ") { s -> "${s.name}=${items.count { it.job == s }}" })
            appendLine("Pending (Start would work on): ${items.count { it.job.pending }}")
            p?.let { appendLine("Preflight: need ${formatBytes(it.need)} on ${it.where}, free ${it.free?.let(::formatBytes) ?: "unknown"}, total ${formatBytes(it.total)}, fits=${it.fits}") }
                ?: appendLine("Preflight: failed to compute")
            appendLine("First jobs:")
            items.take(8).forEach { appendLine("- ${it.job.name} ${it.path.substringAfterLast('/')} (${formatBytes(it.bytesOnDisk)}/${formatBytes(it.size)})${it.reason?.let { r -> " — $r" } ?: ""}") }
        }
        AppLog.i("Report") { text.replace("\n", " | ") }
        return text
    }

    /** What the backup file holds, from the database. */
    private data class Marks(
        val q: List<QueueItemEntity>,
        val rules: List<DestinationRuleEntity>,
        val eps: List<app.softfog.tbdm.data.EndpointEntity>,
        val sv: List<app.softfog.tbdm.data.SavedFileEntity>,
        val w: List<app.softfog.tbdm.data.WatchedEntity>,
        val cats: List<app.softfog.tbdm.data.TorrentCategoryEntity>,
        val dest: String,
    )

    private companion object {
        const val BACKUP_DEBOUNCE_MS = 3_000L
    }

    // Last in the class on purpose: viewModelScope starts coroutines immediately (Main.immediate),
    // so they must not run before the properties they use are initialised (0.4.0 crashed on that).
    init {
        if (ownSession) {
            viewModelScope.launch { offerRestore() }
            viewModelScope.launch { backupQueue() }
        }
        // An attached session (D-114): moves the host runs for this device show here, and its
        // changes can be undone from here.
        remote?.let { r ->
            viewModelScope.launch { r.control.collect { c -> _moveState.value = c?.move } }
            viewModelScope.launch { r.undos.collect { u -> _undoable.send(Undoable(u.text) { act(app.softfog.tbdm.remote.Act.Undo(u.id)) }) } }
        }
    }

    /** The host's session controller ends with the device's connection (D-114). */
    fun close() { viewModelScope.cancel() }

    override fun onCleared() {
        repo.close()
    }
}

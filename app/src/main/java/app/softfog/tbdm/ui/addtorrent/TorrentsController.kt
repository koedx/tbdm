package app.softfog.tbdm.ui.addtorrent

import app.softfog.tbdm.dev.Trace
import app.softfog.tbdm.api.TorBoxException
import app.softfog.tbdm.data.ArchiveFileDoc
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.AccountLibrary.AddOutcome
import app.softfog.tbdm.data.AccountLibrary.AddSource
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.data.TorrentEntity
import app.softfog.tbdm.data.TorrentInput
import app.softfog.tbdm.data.TorrentRecordEntity
import app.softfog.tbdm.download.RunState
import app.softfog.tbdm.filter.Query
import app.softfog.tbdm.ui.tree.LibraryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A `.torrent` file picked or opened, waiting in the Add sheet. */
data class PickedFile(val name: String, val bytes: ByteArray) {
    override fun equals(other: Any?) = other is PickedFile && other.name == name && other.bytes.contentEquals(bytes)
    override fun hashCode() = name.hashCode()
}

/** The Add torrent sheet's contents while it is open. */
data class AddSheet(val text: String = "", val file: PickedFile? = null)

/** Adding in progress or done: i/N and one result per item. */
@kotlinx.serialization.Serializable
data class AddRun(val total: Int, val results: List<AddOutcome>, val running: Boolean) {
    val done: Int get() = results.size
}

/** What the Remove dialog is about: one torrent or several, with what goes with them. */
data class RemoveAsk(
    val torrents: List<TorrentEntity>,
    val files: Int,
    val size: Long,
    /** Jobs not finished yet that leave the queue. */
    val pendingJobs: Int,
    /** Name of a torrent downloading right now: removal waits for Pause. */
    val downloadingNow: String?,
)

/** Sort fields of the Archive tab (D-100): each reversible, like the Library's. */
enum class ArchiveSort(val label: String, val naturalDescending: Boolean) {
    Archived("Archived", true), FirstAdded("First added", true), Name("Name", false), Size("Size", true)
}

/**
 * Adding torrents, removing them from TorBox, and the Archive (D-097..D-100, spec
 * 10-torrent-management.md). Shared by the Library screen's sheet, dialogs and Archive tab.
 */
class TorrentsController(
    private val repo: LibraryRepository,
    private val scope: CoroutineScope,
    private val queue: StateFlow<List<QueueItemEntity>>,
    private val run: StateFlow<RunState>,
    private val say: (String) -> Unit,
    private val offerUndo: (LibraryViewModel.Undoable) -> Unit,
    /** A forced library refresh, once, after a change (TorBox's list changes only by the user's actions). */
    private val refreshLibrary: () -> Unit,
    /** On an attached session, the host that carries out the changes (D-114); null on this device's own. */
    private val host: app.softfog.tbdm.remote.HostLink? = null,
) {

    // ---- add ----

    private val _sheet = MutableStateFlow<AddSheet?>(null)
    val sheet: StateFlow<AddSheet?> = _sheet.asStateFlow()
    private val _run = MutableStateFlow<AddRun?>(null)
    val addRun: StateFlow<AddRun?> = _run.asStateFlow()

    init {
        // Adding on the host (D-114): its i/N shows here while it runs.
        host?.let { h -> scope.launch { h.control.collect { c -> c?.addRun?.takeIf { it.running }?.let { _run.value = it } } } }
    }

    fun openAdd(text: String = "", file: PickedFile? = null) {
        if (_run.value?.running == true) { _sheet.value = _sheet.value ?: AddSheet(); return }
        _run.value = null
        _sheet.value = AddSheet(text, file)
    }

    /** A magnet link or `.torrent` opened from another app: the sheet opens with it filled in. */
    fun openFromIntent(text: String?, file: PickedFile?) {
        Trace.tap("openFromIntent")
        if (text.isNullOrBlank() && file == null) return
        val current = _sheet.value
        if (current != null && _run.value?.running != true) {
            _sheet.value = current.copy(text = listOf(current.text, text.orEmpty()).filter { it.isNotBlank() }.joinToString("\n"), file = file ?: current.file)
        } else openAdd(text.orEmpty(), file)
    }

    fun editText(text: String) { _sheet.value = _sheet.value?.copy(text = text) }
    fun pickFile(file: PickedFile?) { _sheet.value = _sheet.value?.copy(file = file) }
    fun closeAdd() { _sheet.value = null; if (_run.value?.running != true) _run.value = null }

    /**
     * Adds everything in the sheet, one by one (i/N). Items that worked leave the text; what
     * failed stays, so a retry sends only those.
     */
    fun add(name: String?, seed: Int?) {
        Trace.tap("add")
        val sheet = _sheet.value ?: return
        if (_run.value?.running == true) return
        val apply: (app.softfog.tbdm.remote.AddLeft) -> Unit = { left ->
            left.run?.let { _run.value = it }
            _sheet.value = _sheet.value?.let { s -> s.copy(text = left.text, file = s.file.takeIf { left.keepFile }) }
        }
        val h = host
        if (h != null) {
            _run.value = AddRun(1, emptyList(), running = true)
            val file = sheet.file?.let { java.util.Base64.getEncoder().encodeToString(it.bytes) }
            h.send(scope, say, app.softfog.tbdm.remote.Act.AddTorrents(sheet.text, sheet.file?.name, file, name, seed)) { r ->
                r.left?.let(apply) ?: run { _run.value = _run.value?.copy(running = false) }
            }
            return
        }
        scope.launch { addNow(sheet, name, seed)?.let(apply) }
    }

    /** The host's session controller (D-114): adds what an attached device's Add sheet holds. */
    suspend fun addFromSession(a: app.softfog.tbdm.remote.Act.AddTorrents): app.softfog.tbdm.remote.AddLeft? {
        val file = a.file?.let { PickedFile(a.fileName ?: "added.torrent", java.util.Base64.getDecoder().decode(it)) }
        return addNow(AddSheet(a.text, file), a.name, a.seed)
    }

    /**
     * Adds everything in [sheet], one by one (i/N). What failed is left, so a retry sends only
     * that; null when there was nothing to add.
     */
    private suspend fun addNow(sheet: AddSheet, name: String?, seed: Int?): app.softfog.tbdm.remote.AddLeft? {
        val parsed = TorrentInput.parse(sheet.text)
        val sources = buildList<AddSource> {
            sheet.file?.let { add(AddSource.File(it.name, it.bytes, it.name.removeSuffix(".torrent"))) }
            parsed.items.forEach { add(AddSource.Magnet(it.magnet, it.hash, it.label)) }
        }
        if (sources.isEmpty()) return null
        val single = name?.takeIf { sources.size == 1 && it.isNotBlank() }
        _run.value = AddRun(sources.size, emptyList(), running = true)
        val results = ArrayList<AddOutcome>()
        val failed = ArrayList<String>()
        var fileFailed = false
        for (src in sources) {
            val outcome = repo.addTorrent(src, single, seed)
            results += outcome
            _run.value = AddRun(sources.size, results.toList(), running = true)
            if (!outcome.ok) when (src) {
                is AddSource.Magnet -> failed += src.magnet
                is AddSource.File -> fileFailed = true
            }
            // Offline: stop, nothing else would get through either.
            if (!outcome.ok && outcome.message.startsWith("Can't reach TorBox")) break
        }
        val done = AddRun(sources.size, results.toList(), running = false)
        _run.value = done
        val leftover = (failed + sources.drop(results.size).filterIsInstance<AddSource.Magnet>().map { it.magnet }) + parsed.unrecognised
        if (results.any { it.ok }) refreshLibrary()
        return app.softfog.tbdm.remote.AddLeft(leftover.joinToString("\n"), keepFile = fileFailed || results.isEmpty(), run = done)
    }

    // ---- remove ----

    private val _remove = MutableStateFlow<RemoveAsk?>(null)
    val removeAsk: StateFlow<RemoveAsk?> = _remove.asStateFlow()
    private val _removing = MutableStateFlow(false)
    val removing: StateFlow<Boolean> = _removing.asStateFlow()

    fun askRemove(torrents: List<TorrentEntity>, files: Int) {
        Trace.tap("askRemove") { "${torrents.size} torrent(s)" }
        if (torrents.isEmpty()) return
        val ids = torrents.map { it.id }.toSet()
        val current = run.value.current?.takeIf { run.value.running }
        _remove.value = RemoveAsk(
            torrents = torrents,
            files = files,
            size = torrents.sumOf { it.size },
            pendingJobs = queue.value.count { it.torrentId in ids && it.job != JobState.Completed },
            downloadingNow = current?.let { c -> torrents.firstOrNull { it.id == c.torrentId }?.name },
        )
    }

    fun cancelRemove() { if (!_removing.value) _remove.value = null }

    /** Removes the asked torrents from TorBox, one by one; [archive] keeps each in the Archive. */
    fun confirmRemove(archive: Boolean) {
        Trace.tap("confirmRemove") { "archive=$archive" }
        val ask = _remove.value ?: return
        if (ask.downloadingNow != null || _removing.value) return
        _removing.value = true
        val finish: () -> Unit = { _removing.value = false; _remove.value = null }
        val h = host
        if (h != null) { h.send(scope, say, app.softfog.tbdm.remote.Act.RemoveTorrents(ask.torrents.map { it.id }, archive)) { finish() }; return }
        scope.launch {
            val text = removeNow(ask.torrents, archive)
            finish()
            say(text)
        }
    }

    /** The host's session controller (D-114): an attached device's removal, checked again here. Returns what to say. */
    suspend fun removeFromSession(ids: List<Long>, archive: Boolean): String {
        val torrents = repo.torrents.first().filter { it.id in ids }
        if (torrents.isEmpty()) return "Those torrents are no longer in the library"
        val current = run.value.current?.takeIf { run.value.running }
        torrents.firstOrNull { it.id == current?.torrentId }?.let { return "${it.name} is downloading now: pause first" }
        return removeNow(torrents, archive)
    }

    private suspend fun removeNow(torrents: List<TorrentEntity>, archive: Boolean): String {
        var done = 0
        var failure: String? = null
        for (t in torrents) {
            try {
                repo.removeTorrent(t.id, archive)
                done++
            } catch (e: TorBoxException) {
                failure = "${t.name}: ${e.message}"
                break
            }
        }
        val what = if (torrents.size == 1) torrents.first().name else "$done torrent(s)"
        if (done > 0) refreshLibrary()
        return buildString {
            if (done > 0) append(if (archive) "Removed from TorBox and archived: $what" else "Removed from TorBox for good: $what")
            failure?.let {
                if (done > 0) append(". ")
                append("Not removed, ${it}. Nothing else changed.")
            }
        }
    }

    // ---- Archive ----

    private val records: StateFlow<List<TorrentRecordEntity>> = repo.records.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** First-added date (UTC string) by torrent key, for the Library rows (D-098). */
    val firstAdded: StateFlow<Map<String, TorrentRecordEntity>> =
        records.map { list -> list.filter { !it.archived }.associateBy { it.torrentKey } }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** TorBox's own added date of each torrent now in the account (this copy), for the info panel. */
    val torboxAddedAt: StateFlow<Map<Long, Long?>> = repo.torboxAddedAt.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val _sort = MutableStateFlow(ArchiveSort.Archived to true)
    val sort: StateFlow<Pair<ArchiveSort, Boolean>> = _sort.asStateFlow()

    fun tapSort(field: ArchiveSort) {
        val (f, desc) = _sort.value
        _sort.value = if (f == field) field to !desc else field to field.naturalDescending
    }

    private val _query = MutableStateFlow("")
    fun setQuery(q: String) { _query.value = q }

    /** The Archive, filtered by the Library's filter text and sorted. */
    val archive: StateFlow<List<TorrentRecordEntity>?> = combine(records, _sort, _query) { list, (field, desc), q ->
        val archived = list.filter { it.archived }
        val query = Query.parse(q)
        val shown = if (query.isEmpty) archived else archived.filter { query.match(it.name) != null || it.files.any { f -> query.match(f.path) != null } }
        val cmp: Comparator<TorrentRecordEntity> = when (field) {
            ArchiveSort.Archived -> compareBy { it.archivedAt }
            ArchiveSort.FirstAdded -> compareBy { it.firstAddedAt }
            ArchiveSort.Name -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            ArchiveSort.Size -> compareBy { it.size }
        }
        shown.sortedWith((if (desc) cmp.reversed() else cmp).thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }.stateIn(scope, SharingStarted.Eagerly, null)

    val archivedCount: StateFlow<Int> = records.map { l -> l.count { it.archived } }.stateIn(scope, SharingStarted.Eagerly, 0)

    private val _restoreAsk = MutableStateFlow<TorrentRecordEntity?>(null)
    val restoreAsk: StateFlow<TorrentRecordEntity?> = _restoreAsk.asStateFlow()
    private val _restoring = MutableStateFlow<String?>(null)
    /** Key of the entry being restored now. */
    val restoring: StateFlow<String?> = _restoring.asStateFlow()

    fun askRestore(r: TorrentRecordEntity) { _restoreAsk.value = r }
    fun cancelRestore() { _restoreAsk.value = null }

    /** Adds an archived torrent back through the add flow; on success it leaves the Archive. */
    fun confirmRestore() {
        Trace.tap("confirmRestore")
        val r = _restoreAsk.value ?: return
        _restoreAsk.value = null
        if (_restoring.value != null) return
        _restoring.value = r.torrentKey
        // An attached session's copy has no .torrent bytes: the host restores from its own record (D-114).
        val h = host
        if (h != null) { h.send(scope, say, app.softfog.tbdm.remote.Act.RestoreTorrent(r.torrentKey)) { _restoring.value = null }; return }
        scope.launch {
            val text = restoreNow(r)
            _restoring.value = null
            say(text)
        }
    }

    /** The host's session controller (D-114): restores an archived torrent by its key. Returns what to say. */
    suspend fun restoreFromSession(key: String): String {
        val r = repo.records.first().firstOrNull { it.torrentKey == key && it.archived } ?: return "That torrent is no longer in the Archive"
        return restoreNow(r)
    }

    private suspend fun restoreNow(r: TorrentRecordEntity): String {
        val source: AddSource = r.torrentFile?.let { AddSource.File(r.torrentFileName ?: "${r.name}.torrent", it, r.name) }
            ?: r.restoreMagnet?.let { AddSource.Magnet(it, r.hash, r.name) }
            ?: return "Can't restore ${r.name}: no magnet, file or info hash was saved"
        val outcome = repo.addTorrent(source, null, null, restoring = r)
        if (outcome.ok) refreshLibrary()
        return if (outcome.ok) "Restored to TorBox: ${r.name} · ${outcome.message}" else "Not restored: ${outcome.message}. It stays in the Archive."
    }

    private val _forgetAsk = MutableStateFlow<TorrentRecordEntity?>(null)
    val forgetAsk: StateFlow<TorrentRecordEntity?> = _forgetAsk.asStateFlow()
    fun askForget(r: TorrentRecordEntity) { _forgetAsk.value = r }
    fun cancelForget() { _forgetAsk.value = null }

    fun confirmForget() {
        Trace.tap("confirmForget")
        val r = _forgetAsk.value ?: return
        _forgetAsk.value = null
        val h = host
        if (h != null) { h.send(scope, say, app.softfog.tbdm.remote.Act.ForgetArchived(r.torrentKey)); return }
        scope.launch {
            repo.forgetArchived(r.torrentKey)
            offerUndo(LibraryViewModel.Undoable("Deleted from the Archive: ${r.name}") { scope.launch { repo.putArchived(listOf(r)) } })
        }
    }

    // ---- import of the archive file (D-099) ----

    private val _importOffer = MutableStateFlow<ArchiveFileDoc?>(null)
    val importOffer: StateFlow<ArchiveFileDoc?> = _importOffer.asStateFlow()

    /** Looks for an archive file to offer when the Archive is empty (start, and when the tab opens). */
    fun checkImport() { if (host != null) return; scope.launch { _importOffer.value = runCatching { repo.archiveFileOffer() }.getOrNull() } }

    fun importArchive() { Trace.tap("importArchive"); host?.let { it.onHost(say, "Importing the archive file"); return }
        val doc = _importOffer.value ?: return
        _importOffer.value = null
        scope.launch {
            repo.putArchived(doc.toRecords())
            say("Imported ${doc.torrents.size} archived torrent(s)")
        }
    }

    fun dismissImport() { _importOffer.value = null }

    fun archiveFilePath(): String = repo.archiveFile().path
}

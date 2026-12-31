package app.softfog.tbdm.ui.saved

import app.softfog.tbdm.dev.Trace
import app.softfog.tbdm.data.EndpointEntity
import app.softfog.tbdm.data.Fingerprint
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.data.SavedMark
import app.softfog.tbdm.data.SavedPaths
import app.softfog.tbdm.data.SavedState
import app.softfog.tbdm.data.WatchedEntity
import app.softfog.tbdm.data.watchedKey
import app.softfog.tbdm.download.Sidecar
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.storage.MountedVolume
import app.softfog.tbdm.ui.tree.LibraryViewModel
import app.softfog.tbdm.ui.tree.Node
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

/** A relinked file whose torrent has more missing files: offer to look for them in the same folder ("rebase"). */
data class RebaseAsk(val folder: File, val torrentName: String, val records: List<SavedFileEntity>)

/** "Saved on…" for files the user copied outside TBxDM, waiting for an endpoint choice. */
data class MarkSavedAsk(val files: List<Node.File>)

/**
 * Saved copies, storage endpoints and the Watched mark (D-063, spec 16-saved.md), shared by the
 * Library rows and the Saved view. Saved changes only through the user or a finished download;
 * visibility (here, away, missing) is re-checked in the background and never erases a record.
 */
class SavedController(
    private val repo: LibraryRepository,
    private val scope: CoroutineScope,
    /** The device's mounted volumes now (needs a Context, so it comes from the app). */
    private val volumes: () -> List<MountedVolume>,
    private val say: (String) -> Unit,
    private val offerUndo: (LibraryViewModel.Undoable) -> Unit,
    /** On an attached session, the host that carries out the changes (D-114); null on this device's own. */
    private val host: app.softfog.tbdm.remote.HostLink? = null,
) {
    /** On an attached session, runs [a] on the host and returns true. */
    private fun act(a: app.softfog.tbdm.remote.Act): Boolean {
        val h = host ?: return false
        h.send(scope, say, a)
        return true
    }

    val endpoints: StateFlow<List<EndpointEntity>> = repo.endpoints.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val records: StateFlow<List<SavedFileEntity>> = repo.saved.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Each record's state, by [SavedPaths.recordKey]. */
    private val _states = MutableStateFlow<Map<String, SavedState>>(emptyMap())
    val states: StateFlow<Map<String, SavedState>> = _states.asStateFlow()

    /** Mounted volumes by id, from the last check. */
    private val _mounted = MutableStateFlow<Map<String, MountedVolume>>(emptyMap())
    val mounted: StateFlow<Map<String, MountedVolume>> = _mounted.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    /** Each library file's best copy, by tree key ("f<torrent>:<file>"). */
    val marks: StateFlow<Map<String, SavedMark>> =
        combine(repo.allFiles, repo.allTorrents, records, endpoints, _states) { files, torrents, recs, eps, st ->
            if (recs.isEmpty()) return@combine emptyMap<String, SavedMark>()
            val keyOf = torrents.associate { it.id to SavedPaths.torrentKey(it.hash, it.id) }
            val best = SavedPaths.best(recs, eps.associateBy { it.id }, st)
            buildMap<String, SavedMark> {
                for (f in files) {
                    val m = best[SavedPaths.fileKey(keyOf[f.torrentId] ?: "id:${f.torrentId}", f.path)] ?: continue
                    put("f${f.torrentId}:${f.fileId}", m)
                }
            }
        }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Library files marked watched, by tree key. */
    val watchedKeys: StateFlow<Set<String>> =
        combine(repo.allFiles, repo.allTorrents, repo.watched) { files, torrents, watched ->
            if (watched.isEmpty()) return@combine emptySet<String>()
            val keyOf = torrents.associate { it.id to SavedPaths.torrentKey(it.hash, it.id) }
            val marked = watched.mapTo(HashSet()) { watchedKey(it) }
            files.filter { SavedPaths.fileKey(keyOf[it.torrentId] ?: "id:${it.torrentId}", it.path) in marked }
                .mapTo(HashSet<String>()) { "f${it.torrentId}:${it.fileId}" }
        }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptySet<String>())

    /** A volume endpoint TBxDM found but the user hasn't named yet: asked once (D-063). */
    val nameAsk: StateFlow<EndpointEntity?> =
        endpoints.map { list -> list.firstOrNull { !it.named } }.stateIn(scope, SharingStarted.Eagerly, null)

    private val _rebaseAsk = MutableStateFlow<RebaseAsk?>(null)
    val rebaseAsk: StateFlow<RebaseAsk?> = _rebaseAsk.asStateFlow()

    private val _markAsk = MutableStateFlow<MarkSavedAsk?>(null)
    val markAsk: StateFlow<MarkSavedAsk?> = _markAsk.asStateFlow()

    /** The record whose relink sheet is open. */
    private val _relinking = MutableStateFlow<SavedFileEntity?>(null)
    val relinking: StateFlow<SavedFileEntity?> = _relinking.asStateFlow()

    init {
        // Records or endpoints changed: check what is visible again. Not for an attached session's
        // copy: those files are on the host, whose storage this device can't see (D-110).
        if (host == null) scope.launch { combine(repo.saved, repo.endpoints) { a, b -> a to b }.collectLatest { recheckNow() } }
        // An attached session: the host checks its own storage and reports here (D-114).
        else scope.launch {
            host.control.collect { c ->
                _states.value = c?.saved.orEmpty()
                _mounted.value = c?.mounted.orEmpty().associate { v -> v.volumeId to MountedVolume(v.volumeId, File(v.root), v.description, v.removable) }
                _checking.value = c?.checking == true
                _rebaseAsk.value = c?.rebase?.let { RebaseAsk(File(it.folder), it.torrentName, it.records) }
            }
        }
    }

    /** Re-checks every saved copy (the Saved view's refresh, on opening it, after a run). */
    fun recheck() { Trace.tap("recheck"); if (!act(app.softfog.tbdm.remote.Act.RecheckSaved)) scope.launch { recheckNow() } }

    private suspend fun recheckNow() = withContext(Dispatchers.IO) {
        _checking.value = true
        try {
            val vols = runCatching(volumes).getOrElse { emptyList() }
            _mounted.value = vols.associateBy { it.volumeId }
            val roots = vols.associate { it.volumeId to it.root }
            val eps = repo.endpointsNow().associateBy { it.id }
            val recs = repo.savedNow()
            _states.value = recs.associate { r ->
                SavedPaths.recordKey(r) to SavedPaths.state(r, eps[r.endpointId], roots) { f -> if (f.isFile) f.length() else null }
            }
            // Internal storage is always an endpoint, so the Saved view never starts empty of places.
            if (vols.any { it.volumeId == SavedPaths.PRIMARY }) repo.ensureVolumeEndpoint(SavedPaths.PRIMARY)
            fingerprint(recs, eps, roots)
        } finally {
            _checking.value = false
        }
    }

    /** Reads the fingerprint of each copy that is here and has none yet: once per file, two short reads. */
    private suspend fun fingerprint(recs: List<SavedFileEntity>, eps: Map<String, EndpointEntity>, roots: Map<String, File>) {
        val found = HashMap<SavedFileEntity, String>()
        for (r in recs) {
            if (r.fingerprint != null || _states.value[SavedPaths.recordKey(r)] != SavedState.Here) continue
            val root = eps[r.endpointId]?.volumeId?.let { roots[it] } ?: continue
            currentCoroutineContext().ensureActive()
            found[r] = runCatching { Fingerprint.of(File(root, r.relPath), r.size) }.getOrNull() ?: continue
        }
        if (found.isEmpty()) return
        repo.setFingerprints(found)
        AppLog.i("Saved") { "Fingerprinted ${found.size} saved file(s), so Relink can find them under another name" }
    }

    /**
     * Inference (D-063): a library file with no record counts as saved, here, when a file with the
     * same name and size, and no sidecar, is at its resolved destination. Creates the record, so a
     * later card swap keeps it saved. Runs in the background after a refresh or destination change.
     */
    suspend fun infer(defaultDestination: String) = withContext(Dispatchers.IO) {
        val keys = repo.torrentKeys()
        val records = repo.savedNow().groupBy { SavedPaths.fileKey(it.torrentKey, it.path) }
        val resolve = repo.resolver(defaultDestination)
        val decided = repo.categoriesNow().mapTo(HashSet()) { it.torrentKey }
        val eps = repo.endpointsNow().associateBy { it.id }
        val roots = runCatching(volumes).getOrElse { emptyList() }.associate { it.volumeId to it.root }
        val keep = HashSet<String>()
        var found = 0
        var repaired = 0
        for (f in repo.filesNow()) {
            val tk = keys[f.torrentId] ?: continue
            val copies = records[SavedPaths.fileKey(tk, f.path)]
            if (copies != null) {
                if (repair(copies, resolve(QueueItemEntity(f.torrentId, f.fileId, 0, f.path, f.size)).file(f.path), f.size, eps, roots)) repaired++
                continue
            }
            val r = resolve(QueueItemEntity(f.torrentId, f.fileId, 0, f.path, f.size))
            var target = r.file(f.path)
            // A torrent not sorted yet whose file is already in the unsorted place (D-066): it stays there.
            if (!target.isFile && tk !in decided && r.category.folder != null) {
                val unsorted = File(r.base, f.path)
                if (unsorted.isFile && unsorted.length() == f.size) { target = unsorted; keep += tk }
            }
            if (!target.isFile || target.length() != f.size) continue
            if (Sidecar.fileFor(target).exists() || Sidecar.tmpFor(target).exists()) continue
            if (repo.recordSaved(f.torrentId, f.fileId, f.path, f.size, target, "found", tk) != null) found++
        }
        repo.keepUnsorted(keep)
        if (found > 0) AppLog.i("Saved") { "Found $found saved file(s) at their destinations" }
        if (repaired > 0) AppLog.i("Saved") { "Repaired $repaired saved record(s) left behind by a move" }
    }

    /**
     * Self-repair (D-086): the file sits complete at [target], where TBxDM puts it, while its saved
     * records point elsewhere and one of them is missing there. That record was left behind by a
     * move the records didn't follow (before 0.6.4, or interrupted), so it moves to [target].
     */
    private suspend fun repair(copies: List<SavedFileEntity>, target: File, size: Long, eps: Map<String, EndpointEntity>, roots: Map<String, File>): Boolean {
        if (!target.isFile || target.length() != size) return false
        if (Sidecar.fileFor(target).exists() || Sidecar.tmpFor(target).exists()) return false
        val at = SavedPaths.locate(target.path, app.softfog.tbdm.storage.SafBackend.primaryRoot.path) ?: return false
        val stale = SavedPaths.stale(copies, { r -> SavedPaths.state(r, eps[r.endpointId], roots) { f -> if (f.isFile) f.length() else null } }, at, size) ?: return false
        val (e, _) = repo.ensureVolumeEndpoint(at.volumeId)
        repo.moveSaved(stale, stale.copy(endpointId = e.id, relPath = at.relPath))
        AppLog.i("Saved") { "Record of ${stale.path} repaired: ${stale.endpointId}/${stale.relPath} -> ${e.id}/${at.relPath}" }
        return true
    }

    // ---- endpoints

    fun rename(e: EndpointEntity, name: String) {
        Trace.tap("rename") { "place ${e.id}" }
        val n = name.trim()
        if (n.isEmpty()) { say("A name can't be empty"); return }
        if (act(app.softfog.tbdm.remote.Act.RenameEndpoint(e.id, n))) return
        scope.launch { repo.renameEndpoint(e.id, n) }
    }

    /** "Not now" on the naming prompt keeps the suggested name; the prompt doesn't come back. */
    fun keepSuggestedName(e: EndpointEntity) { Trace.tap("keepSuggestedName") { "place ${e.id}" }; if (act(app.softfog.tbdm.remote.Act.KeepSuggestedName(e.id))) return; scope.launch { repo.renameEndpoint(e.id, e.name) } }

    fun addDevice(name: String) {
        Trace.tap("addDevice")
        val n = name.trim()
        if (n.isEmpty()) { say("A name can't be empty"); return }
        if (act(app.softfog.tbdm.remote.Act.AddDevice(n))) return
        scope.launch { repo.addDeviceEndpoint(n); say("Added $n") }
    }

    /** Removes an endpoint and its records (asked first in the UI); files are never touched. */
    fun removeEndpoint(e: EndpointEntity) { Trace.tap("removeEndpoint") { "place ${e.id}" }; if (act(app.softfog.tbdm.remote.Act.RemoveEndpoint(e.id))) return
        scope.launch {
            val recs = repo.savedNow().filter { it.endpointId == e.id }
            repo.deleteEndpoint(e.id)
            offerUndo(LibraryViewModel.Undoable("Removed ${e.name} and its ${recs.size} record(s)") {
                scope.launch { repo.insertEndpoints(listOf(e)); repo.putSaved(recs) }
            })
        }
    }

    // ---- records

    /** Forget: removes the records, never the files; Undo puts them back. */
    fun forget(recs: List<SavedFileEntity>) {
        Trace.tap("forget") { "${recs.size} file(s)" }
        if (recs.isEmpty()) return
        if (act(app.softfog.tbdm.remote.Act.ForgetSaved(recs))) return
        scope.launch {
            repo.forgetSaved(recs)
            AppLog.i("Saved") { "Forgot ${recs.size} record(s)" }
            offerUndo(LibraryViewModel.Undoable("Forgot ${recs.size} saved record(s); files are untouched") { scope.launch { repo.putSaved(recs) } })
        }
    }

    fun openRelink(r: SavedFileEntity) { _relinking.value = r }
    fun closeRelink() { _relinking.value = null }

    /** "Moved to…" an endpoint: looks on that volume by name and size, then by content (same place first). */
    fun relinkTo(r: SavedFileEntity, e: EndpointEntity) {
        Trace.tap("relinkTo") { "torrent ${r.torrentId}, file ${r.fileId}, place ${e.id}" }
        if (host != null) { _relinking.value = null; act(app.softfog.tbdm.remote.Act.RelinkTo(r, e.id)); return }
        val root = e.volumeId?.let { _mounted.value[it]?.root }
        if (root == null) { say("${e.name} isn't mounted here, so its files can't be checked"); return }
        val same = File(root, r.relPath)
        relinkIn(r, if (same.parentFile?.isDirectory == true) same.parentFile!! else root, searchRoot = root)
    }

    /** "Find it…": looks in the folder the user picked (and below) by name and size, then by content. */
    fun relinkIn(r: SavedFileEntity, folder: File, searchRoot: File = folder) {
        Trace.tap("relinkIn") { "torrent ${r.torrentId}, file ${r.fileId}" }
        _relinking.value = null
        if (act(app.softfog.tbdm.remote.Act.RelinkIn(r, folder.path, searchRoot.path))) return
        scope.launch {
            val name = r.path.substringAfterLast('/')
            val hit = withContext(Dispatchers.IO) { search(folder, r) ?: if (searchRoot != folder) search(searchRoot, r) else null }
            if (hit == null) { say("No $name of ${app.softfog.tbdm.download.formatBytes(r.size)} in ${folder.path}, and no file with the same content"); return@launch }
            if (!moveRecord(r, hit)) { say("${hit.path} isn't on a storage volume TBxDM knows"); return@launch }
            AppLog.i("Saved") { "Relinked ${r.path} -> ${hit.path}" }
            say("Relinked $name")
            // Other missing files of the same torrent: offer to look in the same folder.
            val siblings = records.value.filter {
                it.torrentKey == r.torrentKey && !(it.endpointId == r.endpointId && it.relPath == r.relPath) &&
                    _states.value[SavedPaths.recordKey(it)] == SavedState.Missing
            }
            // Siblings are looked for in the folder searched, or beside the file when it was found elsewhere on the volume.
            val base = if (hit.path.startsWith(folder.path.trimEnd('/') + "/")) folder else hit.parentFile ?: folder
            if (siblings.isNotEmpty()) _rebaseAsk.value = RebaseAsk(base, r.path.substringBefore('/'), siblings)
        }
    }

    /**
     * "Somewhere this device can't see" (D-064): the copy now lives on another device or a card that is
     * out. The record moves there and shows as away; nothing is checked or downloaded.
     */
    fun markElsewhere(r: SavedFileEntity, e: EndpointEntity) {
        Trace.tap("markElsewhere") { "torrent ${r.torrentId}, file ${r.fileId}, place ${e.id}" }
        _relinking.value = null
        if (act(app.softfog.tbdm.remote.Act.MarkElsewhere(r, e.id))) return
        scope.launch {
            val moved = r.copy(endpointId = e.id, relPath = if (e.volumeId == null) r.path else r.relPath, source = "marked")
            repo.moveSaved(r, moved)
            AppLog.i("Saved") { "Marked ${r.path} as saved on ${e.name}" }
            offerUndo(LibraryViewModel.Undoable("${r.path.substringAfterLast('/')} is saved on ${e.name}") { scope.launch { repo.moveSaved(moved, r) } })
        }
    }

    /** Names a new device and marks [r] as saved there. */
    fun addDeviceAndMark(r: SavedFileEntity, name: String) {
        Trace.tap("addDeviceAndMark") { "torrent ${r.torrentId}, file ${r.fileId}" }
        val n = name.trim()
        if (n.isEmpty()) { say("A name can't be empty"); return }
        if (host != null) { _relinking.value = null; act(app.softfog.tbdm.remote.Act.AddDeviceAndMark(r, n)); return }
        scope.launch { markElsewhere(r, repo.addDeviceEndpoint(n)) }
    }

    /** Rebase: looks for each sibling in the same folder, the same way. */
    fun confirmRebase() { Trace.tap("confirmRebase"); if (act(app.softfog.tbdm.remote.Act.ConfirmRebase)) { _rebaseAsk.value = null; return }
        val ask = _rebaseAsk.value ?: return
        _rebaseAsk.value = null
        scope.launch {
            var done = 0
            withContext(Dispatchers.IO) {
                for (r in ask.records) {
                    val hit = search(ask.folder, r) ?: continue
                    if (moveRecord(r, hit)) done++
                }
            }
            say(if (done == ask.records.size) "Relinked all $done" else "Relinked $done of ${ask.records.size}; the rest stay missing")
        }
    }

    fun cancelRebase() { Trace.tap("cancelRebase"); _rebaseAsk.value = null; act(app.softfog.tbdm.remote.Act.CancelRebase) }

    /** The copy of [r] in [folder]: by name and size, else by the fingerprint recorded for it or given by TorBox. */
    private suspend fun search(folder: File, r: SavedFileEntity): File? =
        SavedPaths.find(folder, SavedPaths.namesOf(r), r.size, r.fingerprint ?: Fingerprint.fromTorBox(repo.file(r.torrentId, r.fileId)?.takeIf { it.path == r.path }?.osHash))

    private suspend fun moveRecord(r: SavedFileEntity, at: File): Boolean {
        val loc = SavedPaths.locate(at.path, app.softfog.tbdm.storage.SafBackend.primaryRoot.path) ?: return false
        val (e, _) = repo.ensureVolumeEndpoint(loc.volumeId)
        repo.moveSaved(r, r.copy(endpointId = e.id, relPath = loc.relPath))
        return true
    }

    // ---- "Saved on…" (copies made outside TBxDM)

    fun askMarkSaved(files: List<Node.File>) { if (files.isNotEmpty()) _markAsk.value = MarkSavedAsk(files) }
    fun cancelMarkSaved() { _markAsk.value = null }

    /**
     * Records the asked files as saved on [e]. On a mounted volume each is looked up by name and
     * size (its destination first) and only found ones are recorded; on another device or an
     * unmounted card they are recorded at their TorBox path, as "away".
     */
    fun markSavedOn(e: EndpointEntity, defaultDestination: String) {
        Trace.tap("markSavedOn") { "place ${e.id}" }
        val ask = _markAsk.value ?: return
        _markAsk.value = null
        if (act(app.softfog.tbdm.remote.Act.MarkSavedOn(ask.files.map { it.ref() }, e.id))) return
        scope.launch {
            val keys = repo.torrentKeys()
            val now = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
            val root = e.volumeId?.let { _mounted.value[it]?.root }
            val resolve = repo.resolver(defaultDestination)
            val rows = withContext(Dispatchers.IO) {
                ask.files.mapNotNull { f ->
                    val tk = keys[f.torrentId] ?: "id:${f.torrentId}"
                    val row = repo.file(f.torrentId, f.fileId)
                    val raw = row?.path ?: f.path
                    if (root == null) return@mapNotNull SavedFileEntity(e.id, raw, tk, raw, f.torrentId, f.fileId, f.size, now, "marked")
                    val dest = resolve(QueueItemEntity(f.torrentId, f.fileId, 0, raw, f.size)).file(raw)
                    val hit = dest.takeIf { it.isFile && it.length() == f.size && it.path.startsWith(root.path) } ?: SavedPaths.find(root, setOf(f.name, dest.name), f.size, Fingerprint.fromTorBox(row?.osHash))
                    val loc = hit?.let { SavedPaths.locate(it.path, app.softfog.tbdm.storage.SafBackend.primaryRoot.path) } ?: return@mapNotNull null
                    SavedFileEntity(e.id, loc.relPath, tk, raw, f.torrentId, f.fileId, f.size, now, "marked", runCatching { Fingerprint.of(hit, f.size) }.getOrNull())
                }
            }
            repo.putSaved(rows)
            val missed = ask.files.size - rows.size
            AppLog.i("Saved") { "Marked ${rows.size} file(s) saved on ${e.name}; $missed not found" }
            val text = "Marked ${rows.size} file(s) saved on ${e.name}" + if (missed > 0) "; $missed not found there by name and size" else ""
            offerUndo(LibraryViewModel.Undoable(text) { scope.launch { repo.forgetSaved(rows) } })
        }
    }

    // ---- watched

    /** Marks [files] watched; nothing clears the mark but the user (D-063). Undo offered. */
    fun markWatched(files: List<Node.File>) { Trace.tap("markWatched") { "${files.size} file(s)" }; changeWatched(files, watched = true) }

    fun clearWatched(files: List<Node.File>) { Trace.tap("clearWatched") { "${files.size} file(s)" }; changeWatched(files, watched = false) }

    private fun changeWatched(files: List<Node.File>, watched: Boolean) {
        if (files.isEmpty()) return
        if (act(app.softfog.tbdm.remote.Act.Watched(files.map { it.ref() }, watched))) return
        scope.launch {
            val keys = repo.torrentKeys()
            val now = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
            val have = repo.watchedNow().mapTo(HashSet()) { watchedKey(it) }
            val rows = files.map { f -> WatchedEntity(keys[f.torrentId] ?: "id:${f.torrentId}", repo.file(f.torrentId, f.fileId)?.path ?: f.path, now) }
            val changed = rows.filter { (watchedKey(it) in have) != watched }
            if (changed.isEmpty()) { say(if (watched) "Already watched" else "None of them are marked watched"); return@launch }
            if (watched) repo.addWatched(changed) else repo.clearWatched(changed.map { it.torrentKey to it.path })
            // No Undo (D-130): the eye on each row shows it, and the same Watched toggle reverses it.
        }
    }
}

/** A library file as an action names it (D-114), and back. */
fun Node.File.ref() = app.softfog.tbdm.remote.FileRef(torrentId, fileId, name, path, size)
fun app.softfog.tbdm.remote.FileRef.node() = Node.File(torrent, file, name, path, size)

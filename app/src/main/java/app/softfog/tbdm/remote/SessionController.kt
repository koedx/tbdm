package app.softfog.tbdm.remote

import android.content.Context
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.download.DownloadService
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.storage.Volumes
import app.softfog.tbdm.ui.saved.node
import app.softfog.tbdm.ui.tree.LibraryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The host's session controller for one attached device (D-114, spec 18-sessions.md, Session
 * controller). It is this device's own view model, run without a screen ([LibraryViewModel] with
 * `headless`), so an action from the device goes through the same code as a tap here: the same
 * checks, messages, moves and Undo. What it says goes to that device only ([send]); its moves, adds
 * and Saved checks go out as [ControlState].
 */
internal class SessionController(
    private val context: Context,
    private val graph: AppGraph,
    profile: Profile,
    /** Sends a frame to the device; false when the connection is gone. */
    private val send: (Frame) -> Boolean,
    scope: CoroutineScope,
) {
    private val repo: LibraryRepository = graph.library(profile)
    private val vm = LibraryViewModel(
        repo,
        graph.downloads,
        graph.profiles.destination,
        graph.storage,
        pauseRun = { DownloadService.pause(context) },
        volumes = { Volumes.mounted(context) },
        setDefault = { graph.profiles.setDestination(it) },
        headless = true,
    )
    private val undoIds = AtomicInteger(1)
    private val undos = ConcurrentHashMap<Int, () -> Unit>()
    private val jobs: List<Job>

    init {
        jobs = listOf(
            scope.launch { vm.messages.collect { send(Notice(it)) } },
            scope.launch {
                vm.undoable.collect { u ->
                    val id = undoIds.getAndIncrement()
                    undos[id] = u.undo
                    // Only the last few stay undoable, as with the snackbar here.
                    undos.keys.filter { it < id - UNDO_KEEP }.forEach { undos.remove(it) }
                    send(UndoFrame(id, u.text))
                }
            },
            scope.launch {
                val saved = vm.saved
                combine(vm.moveState, vm.manage.addRun, saved.states, saved.mounted, saved.checking) { move, add, states, mounted, checking ->
                    ControlState(
                        move = move,
                        addRun = add,
                        saved = states,
                        mounted = mounted.values.map { VolumeRow(it.volumeId, it.root.path, it.description, it.removable) },
                        checking = checking,
                    )
                }.combine(saved.rebaseAsk) { c, r -> c.copy(rebase = r?.let { RebaseRow(it.folder.path, it.torrentName, it.records) }) }
                    .distinctUntilChanged()
                    .conflate()
                    // At most once a second (10 s in battery saver), always the latest, like the run (D-076).
                    .collect { c -> if (!send(ControlFrame(c))) return@collect; delay(if (graph.power.saver.value) 10_000 else 1000) }
            },
        )
    }

    /** Runs [a] for the device as a tap here would. Most answers arrive as notices; some come in the reply. */
    suspend fun run(id: Int, a: Act, who: String): Reply = withContext(Dispatchers.Main) {
        AppLog.i("Remote") { "$who: ${a::class.simpleName}" }
        val ok = Reply(id, true)
        val saved = vm.saved
        when (a) {
            is Act.SetAutoSort -> { vm.setAutoSort(a.on); ok }
            is Act.SetShowFolders -> { vm.setShowFolders(a.on); ok }
            is Act.SetShows -> { vm.applyShowsFromSession(a); ok }
            is Act.RestoreNames -> { vm.restoreFromSession(a); ok }
            is Act.RestartFromZero -> { graph.downloads.restartFromZero(a.torrent, a.file); Reply(id, true, "The file starts again from zero on its next turn") }
            Act.RetryNow -> { vm.retryNow(); ok }
            Act.RescanQueue -> { vm.rescanQueue(); ok }
            is Act.DownloadAgain -> { vm.downloadAgain(a.record); ok }
            is Act.SetDestination -> { vm.applyFromSession(a); ok }
            is Act.Relocate -> vm.relocateFromSession(a)?.let { Reply(id, false, it) } ?: ok
            Act.CancelMove -> { vm.cancelMove(); ok }
            is Act.Undo -> undos.remove(a.id)?.let { it(); ok } ?: Reply(id, false, "That can't be undone any more")

            Act.RecheckSaved -> { saved.recheck(); ok }
            is Act.RenameEndpoint -> endpoint(id, a.endpoint) { saved.rename(it, a.name) }
            is Act.KeepSuggestedName -> endpoint(id, a.endpoint) { saved.keepSuggestedName(it) }
            is Act.AddDevice -> { saved.addDevice(a.name); ok }
            is Act.RemoveEndpoint -> endpoint(id, a.endpoint) { saved.removeEndpoint(it) }
            is Act.ForgetSaved -> { saved.forget(a.records); ok }
            is Act.RelinkTo -> endpoint(id, a.endpoint) { saved.relinkTo(a.record, it) }
            is Act.RelinkIn -> {
                val folder = File(a.folder)
                val root = File(a.searchRoot)
                if (!onStorage(folder) || !onStorage(root)) Reply(id, false, "${a.folder} isn't on a storage of this device")
                else { saved.relinkIn(a.record, folder, root); ok }
            }
            is Act.MarkElsewhere -> endpoint(id, a.endpoint) { saved.markElsewhere(a.record, it) }
            is Act.AddDeviceAndMark -> { saved.addDeviceAndMark(a.record, a.name); ok }
            Act.ConfirmRebase -> { saved.confirmRebase(); ok }
            Act.CancelRebase -> { saved.cancelRebase(); ok }
            is Act.MarkSavedOn -> endpoint(id, a.endpoint) { e ->
                saved.askMarkSaved(a.files.map { it.node() })
                saved.markSavedOn(e, vm.destination.value)
            }
            is Act.Watched -> {
                val files = a.files.map { it.node() }
                if (a.on) saved.markWatched(files) else saved.clearWatched(files)
                ok
            }

            is Act.AddTorrents -> vm.manage.addFromSession(a)?.let { Reply(id, true, left = it) } ?: Reply(id, false, "Nothing to add")
            is Act.RemoveTorrents -> Reply(id, true, vm.manage.removeFromSession(a.ids, a.archive))
            is Act.RestoreTorrent -> Reply(id, true, vm.manage.restoreFromSession(a.key))
            is Act.ForgetArchived -> {
                val r = repo.records.first().firstOrNull { it.torrentKey == a.key }
                if (r == null) Reply(id, false, "That torrent is no longer in the Archive")
                else { vm.manage.askForget(r); vm.manage.confirmForget(); ok }
            }
        }
    }

    private suspend fun endpoint(id: Int, endpointId: String, then: (app.softfog.tbdm.data.EndpointEntity) -> Unit): Reply {
        val e = repo.endpointsNow().firstOrNull { it.id == endpointId } ?: return Reply(id, false, "That storage or device is no longer listed")
        then(e)
        return Reply(id, true)
    }

    /** Whether [f] is on one of this device's mounted storages (the folder browser shows only those). */
    private fun onStorage(f: File): Boolean = Volumes.mounted(context).any { v -> f.path == v.root.path || f.path.startsWith(v.root.path.trimEnd('/') + "/") }

    fun close() {
        jobs.forEach { it.cancel() }
        undos.clear()
        vm.close()
    }

    companion object {
        private const val UNDO_KEEP = 8
    }
}

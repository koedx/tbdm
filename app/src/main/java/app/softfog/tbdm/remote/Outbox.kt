package app.softfog.tbdm.remote

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * Staged actions (D-124, spec 18-sessions.md, Offline): while an attached session is not connected,
 * a request that states an intent the host can check again later is kept here, in order, and sent
 * when the connection is back. The host checks each one as if it were tapped there; a refusal is
 * reported, nothing is retried silently. Requests that need an answer from the host first (moving
 * started files, relink, the folder browser, removing torrents, Start and Pause, updates) are
 * never staged: they say why they need the host.
 */
object Staging {
    /** Queue and run requests that are plain intents. */
    val STAGED_OPS = setOf(Op.ADD, Op.REMOVE, Op.MOVE, Op.SKIP, Op.UNSKIP, Op.SPEED_CAP, Op.CLEAR_COMPLETED, Op.SETTING)

    /** Requests that need the host now: reads, the run, questions, updates. Every [Op] is in one of the two sets (`OutboxTest`). */
    val LIVE_OPS = setOf(
        Op.START, Op.PAUSE, Op.LIBRARY, Op.FILES, Op.REFRESH, Op.LOG, Op.LOG_LEVEL, Op.POWER, Op.SAVER,
        Op.SELF_CHECK, Op.DIRS, Op.UPDATE, Op.ACCOUNT,
        // D-122: links expire in hours and answer the host's `need` at once, so neither waits in the outbox;
        // Queue on another device connects for the send and says so when it can't.
        Op.GUEST_ADD, Op.LINKS,
    )

    /** True when [r] can wait for the host. */
    fun stageable(r: Req): Boolean = when (r.op) {
        in STAGED_OPS -> true
        Op.ACT -> r.act?.let(::stageable) ?: false
        else -> false
    }

    /**
     * Each action's decision, with no `else`: a new [Act] doesn't compile until it is decided here
     * (the drift guard, as `SessionParity` is for screens and operations).
     */
    fun stageable(a: Act): Boolean = when (a) {
        // Intents the host checks again when they arrive.
        is Act.Watched, is Act.ForgetSaved, is Act.MarkSavedOn, is Act.SetDestination, is Act.SetAutoSort,
        is Act.SetShowFolders, is Act.SetShows, is Act.RestoreNames,
        is Act.DownloadAgain, is Act.RenameEndpoint, is Act.KeepSuggestedName, is Act.AddDevice,
        is Act.MarkElsewhere, is Act.AddDeviceAndMark -> true
        // Need the host's storage or an answer first, are hard to undo, or are about the moment.
        is Act.Relocate, Act.CancelMove, is Act.Undo, Act.RecheckSaved, is Act.RemoveEndpoint, is Act.RelinkTo,
        is Act.RelinkIn, Act.ConfirmRebase, Act.CancelRebase, is Act.AddTorrents, is Act.RemoveTorrents,
        is Act.RestoreTorrent, is Act.ForgetArchived, is Act.RestartFromZero, Act.RetryNow, Act.RescanQueue -> false
    }

    /** The library files [r] touches, as tree keys ("f<torrent>:<file>"), for the rows' "waiting" mark. */
    fun fileKeys(r: Req): Set<String> {
        val out = HashSet<String>()
        r.keys?.forEach { out += "f${it.torrent}:${it.file}" }
        if (r.torrent != null) r.files?.forEach { out += "f${r.torrent}:$it" }
        when (val a = r.act) {
            is Act.Watched -> a.files.forEach { out += "f${it.torrent}:${it.file}" }
            is Act.MarkSavedOn -> a.files.forEach { out += "f${it.torrent}:${it.file}" }
            is Act.ForgetSaved -> a.records.forEach { out += "f${it.torrentId}:${it.fileId}" }
            else -> Unit
        }
        return out
    }

    /** A short line for the outbox list: what the change does. */
    fun describe(r: Req): String {
        val n = fileKeys(r).size
        val files = if (n == 1) "1 file" else "$n files"
        return when (r.op) {
            Op.ADD -> "Add $files to the queue"
            Op.REMOVE -> "Remove $files from the queue"
            Op.MOVE -> "Move $files to position ${r.position ?: "?"}"
            Op.SKIP -> "Skip $files"
            Op.UNSKIP -> "Stop skipping $files"
            Op.SPEED_CAP -> "Speed limit " + (r.value?.takeIf { it > 0 }?.let { "${it / 1024} KiB/s" } ?: "off")
            Op.CLEAR_COMPLETED -> "Clear completed"
            Op.SETTING -> "Change ${r.setting ?: "a setting"}"
            Op.ACT -> when (val a = r.act) {
                is Act.Watched -> (if (a.on) "Mark $files watched" else "Clear watched on $files")
                is Act.ForgetSaved -> "Forget $files saved"
                is Act.MarkSavedOn -> "Mark $files saved on another place"
                is Act.SetDestination -> "Change where files save"
                is Act.SetAutoSort -> "Turn auto-sorting " + (if (a.on) "on" else "off")
                is Act.SetShowFolders -> "Turn show folders " + (if (a.on) "on" else "off")
                is Act.SetShows -> "Change show folders: ${a.label}"
                is Act.RestoreNames -> "Restore original names: ${a.label}"
                is Act.DownloadAgain -> "Download ${a.record.path.substringAfterLast('/')} again"
                is Act.RenameEndpoint -> "Rename a place to ${a.name}"
                is Act.KeepSuggestedName -> "Keep a place's name"
                is Act.AddDevice -> "Add the device ${a.name}"
                is Act.MarkElsewhere, is Act.AddDeviceAndMark -> "Mark a file saved elsewhere"
                else -> r.op
            }
            else -> r.op
        }
    }
}

/**
 * What the host holds now, read from its fresh mirror after a reconnect (D-124 review): its queue
 * (tree key → state), the files marked watched, and its session settings (registry id → value).
 */
data class HostNow(
    val queued: Map<String, app.softfog.tbdm.data.JobState>,
    val watched: Set<String>,
    val settings: Map<String, String>,
)

/** A staged change the host may have moved past: [text] says how; [stale] ones start unticked. */
data class DriftNote(val text: String, val stale: Boolean)

/**
 * Drift checks for the reconnect review (D-124): before anything staged is sent, each change is
 * compared with what the host holds now, so the user can see what changed there meanwhile. Best
 * effort: queue changes, watched and settings; other changes get no note. A change is [DriftNote.stale]
 * when the host has already moved past all of it (every file affected, or the setting already so).
 */
object Drift {
    fun check(r: Req, now: HostNow, host: String): DriftNote? {
        val keys = Staging.fileKeys(r)
        val n = keys.size
        fun note(k: Int, some: String, all: String) = when {
            k == 0 -> null
            k == n -> DriftNote(all, stale = true)
            else -> DriftNote(some.replace("#", "$k"), stale = false)
        }
        val inQueue = keys.count { it in now.queued }
        val finished = keys.count { now.queued[it] == app.softfog.tbdm.data.JobState.Completed }
        return when (r.op) {
            Op.ADD -> note(inQueue, "# already in $host's queue", if (n == 1) "Already in $host's queue" else "All already in $host's queue")
            Op.REMOVE -> note(finished, "$host already finished #", if (n == 1) "$host already finished it" else "$host already finished them")
                ?: note(n - inQueue, "# no longer in $host's queue", "No longer in $host's queue")
            Op.MOVE, Op.SKIP, Op.UNSKIP -> note(finished, "$host already finished #", if (n == 1) "$host already finished it" else "$host already finished them")
                ?: note(n - inQueue, "# no longer in $host's queue", "No longer in $host's queue")
            Op.SETTING -> {
                val id = r.setting ?: return null
                val there = now.settings[id] ?: return null
                if (there == r.text) DriftNote("Already so on $host", stale = true) else DriftNote("Now $there on $host", stale = false)
            }
            Op.ACT -> when (val a = r.act) {
                is Act.Watched -> {
                    val done = keys.count { (it in now.watched) == a.on }
                    if (a.on) note(done, "# already watched on $host", "Already watched on $host")
                    else note(done, "# not watched on $host any more", "Not watched on $host any more")
                }
                else -> null
            }
            else -> null
        }
    }
}

/** One staged request: [req] as it will be sent (its id is set again then), and when it was staged (UTC). */
@Serializable
data class Staged(val req: Req, val at: String)

/**
 * The outbox of one host, kept in [file] (app-private, beside the mirror) so a restart doesn't
 * lose it. Forget deletes it with the mirror.
 */
class Outbox(private val file: File) {
    private val serializer = ListSerializer(Staged.serializer())
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<Staged>> = _items.asStateFlow()

    @Synchronized fun add(r: Req, at: String) = save(_items.value + Staged(r.copy(id = 0), at))

    /** Drops the item at [index] (the user's Undo for a staged change). */
    @Synchronized fun drop(index: Int) = save(_items.value.filterIndexed { i, _ -> i != index })

    /** Puts dropped items back in time order (Undo of a drop). */
    @Synchronized fun restore(list: List<Staged>) = save((_items.value + list).sortedBy { it.at })

    /** Takes [s] off (sent, or dropped by the user); the first equal item only. */
    @Synchronized fun remove(s: Staged) {
        val i = _items.value.indexOf(s)
        if (i >= 0) drop(i)
    }

    /** Takes the oldest item off, once it has been sent. */
    @Synchronized fun pop(): Staged? = _items.value.firstOrNull()?.also { save(_items.value.drop(1)) }

    @Synchronized fun peek(): Staged? = _items.value.firstOrNull()

    private fun load(): List<Staged> = runCatching {
        if (file.isFile) Wire.json.decodeFromString(serializer, file.readText()) else emptyList()
    }.getOrDefault(emptyList())

    private fun save(list: List<Staged>) {
        _items.value = list
        runCatching {
            if (list.isEmpty()) file.delete()
            else file.writeText(Wire.json.encodeToString(serializer, list))
        }
    }
}

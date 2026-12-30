package app.softfog.tbdm.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The session protocol (spec 18-sessions.md, Connection; D-076): one JSON object per line,
 * its type in "t". Version [PROTOCOL]; unknown fields are ignored so either side can add some.
 */
const val PROTOCOL = 5
/** Hosts on protocol 5 and later take jobs from a device's own accounts and private jobs (`guestAdd`, `need`, `links`; D-122). */
const val GUEST_PROTOCOL = 5
/** Hosts on protocol 3 and later send `rows` (the mirror, D-111). */
const val SYNC_PROTOCOL = 3
/** Hosts on protocol 4 and later run actions through their session controller (`act`, `ctl`, `undo`; D-114). */
const val CONTROL_PROTOCOL = 4
/** Pairing needs protocol 2 (commitment step, D-085); paired devices on protocol 1 still attach. */
const val PAIRING_PROTOCOL = 2
const val DEFAULT_PORT = 47811

@Serializable
sealed interface Frame

/** A job, as the host's Transfers shows it. [state] is a JobState name. */
@Serializable
data class JobKey(val torrent: Long, val file: Long)

@Serializable
data class RemoteJob(
    val torrent: Long,
    val file: Long,
    val position: Int,
    val path: String,
    val size: Long,
    val state: String,
    val reason: String? = null,
    val bytes: Long = 0,
    val changedAt: String? = null,
    /** The device that added it (D-122), null for the host's own. */
    val owner: String? = null,
    val ownerName: String? = null,
) {
    val key get() = JobKey(torrent, file)
    val name get() = path.substringAfterLast('/')
}

/** The host's download run (RunState, without the per-file list). */
@Serializable
data class RemoteRun(
    val running: Boolean = false,
    val paused: Boolean = false,
    val index: Int = 0,
    val count: Int = 0,
    val current: JobKey? = null,
    val currentPath: String? = null,
    val done: Long = 0,
    val total: Long = 0,
    val bytesPerSecond: Long = 0,
    val etaSeconds: Long? = null,
    val message: String? = null,
    val finished: Int = 0,
    val problems: Int = 0,
    /** What the run waits for, in words (D-104); null when it isn't waiting. Protocol 3. */
    val waiting: String? = null,
    val waitingUntil: Long? = null,
) {
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

@Serializable
data class AttachedDevice(val fp: String, val name: String, val ip: String, val since: String)

@Serializable
data class HostInfo(
    val name: String,
    val account: String? = null,
    val destination: String? = null,
    val speedCap: Long = 0,
    val attached: List<AttachedDevice> = emptyList(),
    val logLevel: String? = null,
    val version: String? = null,
    /** The host's battery saver (D-102). */
    val saver: Boolean = false,
    /** The host's battery level in % and whether it is charging (D-103); null if unknown. */
    val battery: Int? = null,
    val charging: Boolean = false,
    /**
     * Session settings an Owner may change here (D-109): registry id → value as text
     * ([app.softfog.tbdm.ui.settings.SettingValues]). The keys are the settings this host supports;
     * null from hosts before 0.6.17.
     */
    val settings: Map<String, String>? = null,
    /** Download location choices: each mounted storage's `Download/torbox`, with free space (D-109). */
    val storages: List<StorageChoice>? = null,
    /** The host's updater (D-116); null from hosts before 0.7.2, which can't be updated from here. */
    val update: HostUpdate? = null,
    /** The host's TorBox accounts, without keys (D-118); null from hosts before 0.7.4. */
    val accounts: List<app.softfog.tbdm.data.AccountTag>? = null,
    /** The profile id of the account the host's Library shows (D-118). */
    val activeAccount: String? = null,
)

@Serializable
data class StorageChoice(val path: String, val name: String, val free: Long? = null)

@Serializable
data class TorrentRow(val id: Long, val name: String, val size: Long, val createdAt: Long? = null, val fileCount: Int = 0)

@Serializable
data class FileRow(val torrent: Long, val file: Long, val path: String, val size: Long, val queued: Boolean = false)

// Attaching device → host

@Serializable @SerialName("hello")
data class Hello(val name: String, val version: String, val proto: Int = PROTOCOL, val probe: Boolean = false) : Frame

@Serializable @SerialName("req")
data class Req(
    val id: Int,
    val op: String,
    val keys: List<JobKey>? = null,
    val torrent: Long? = null,
    val files: List<Long>? = null,
    val position: Int? = null,
    val value: Long? = null,
    val text: String? = null,
    /** Set when the user confirmed a question the host asked in a reply ([Reply.ask]). */
    val confirm: Boolean = false,
    /** [Op.SETTING]: the registry id of the setting; its new value is in [text] (D-109). [Op.SELF_CHECK]: the one check to run; null = all. */
    val setting: String? = null,
    /** [Op.ACT]: the action the host's session controller runs for this device (D-114). */
    val act: Act? = null,
    /** [Op.GUEST_ADD]: jobs from this device's own accounts (D-122). */
    val jobs: List<GuestJob>? = null,
    /** [Op.LINKS]: fresh download links the host asked for with [NeedLinks]. */
    val links: List<GuestLink>? = null,
) : Frame

/**
 * The stream groups the attaching device wants now and the version of each stream it holds
 * (D-111). Sent after `welcome` and whenever the open screen changes. Protocol 3.
 */
@Serializable @SerialName("sub")
data class Sub(val groups: List<String>, val have: Map<String, String> = emptyMap()) : Frame

@Serializable @SerialName("ping")
data object Ping : Frame

/** Pairing (D-085): the attaching device's nonce, sent after the host's commitment. */
@Serializable @SerialName("pairNonce")
data class PairNonce(val nonce: String) : Frame

/** Pairing (D-085): the host reveals the nonce it committed to. */
@Serializable @SerialName("pairReveal")
data class PairReveal(val nonce: String) : Frame

// Host → attaching device

@Serializable @SerialName("welcome")
data class Welcome(
    val name: String, val status: String, val version: String? = null, val commit: String? = null, val proto: Int = 2,
    /** This device's [Role] on the host (D-120); null from hosts before 0.7.6, which treat everyone as an Owner. */
    val role: String? = null,
) : Frame {
    companion object {
        const val OK = "ok"
        const val PAIRING = "pairing"
        const val PROBE = "probe"
    }
}

@Serializable @SerialName("queue")
data class QueueFrame(val jobs: List<RemoteJob>) : Frame

@Serializable @SerialName("run")
data class RunFrame(val run: RemoteRun) : Frame

@Serializable @SerialName("info")
data class InfoFrame(val info: HostInfo) : Frame

@Serializable @SerialName("reply")
data class Reply(
    val id: Int,
    val ok: Boolean,
    val message: String? = null,
    /** A question to confirm; the device sends the same request again with confirm = true. */
    val ask: String? = null,
    val torrents: List<TorrentRow>? = null,
    val files: List<FileRow>? = null,
    val log: String? = null,
    /** Self-check results (D-105). */
    val checks: List<app.softfog.tbdm.diag.CheckResult>? = null,
    /** [Op.DIRS]: the folders in the asked folder, or the storage roots (D-114). */
    val dirs: List<DirEntry>? = null,
    /** [Op.ACT] on [Act.AddTorrents]: what is left in the Add sheet after the run. */
    val left: AddLeft? = null,
) : Frame

/** A folder in the host's folder browser: [path] is absolute on the host. */
@Serializable
data class DirEntry(val name: String, val path: String, val free: Long? = null)

/** The Add sheet after adding on the host: what failed stays, so a retry sends only that; [run] has each result. */
@Serializable
data class AddLeft(val text: String, val keepFile: Boolean, val run: app.softfog.tbdm.ui.addtorrent.AddRun? = null)

/**
 * The host's side of one attached device's session (D-114), from the session controller it runs
 * for that device: progress and questions that come from the host's storage or from TorBox.
 * Sent when it changes, at most once a second (10 s in battery saver), always the latest.
 */
@Serializable
data class ControlState(
    /** A file move the device asked for, in progress. */
    val move: app.softfog.tbdm.ui.tree.MoveState? = null,
    /** Adding torrents the device asked for: i/N and the results. */
    val addRun: app.softfog.tbdm.ui.addtorrent.AddRun? = null,
    /** Saved: each record's state on the host, by record key, and the host's mounted storages. */
    val saved: Map<String, app.softfog.tbdm.data.SavedState> = emptyMap(),
    val mounted: List<VolumeRow> = emptyList(),
    val checking: Boolean = false,
    /** Saved: after a relink, other missing files of the torrent to look for in [RebaseRow.folder]. */
    val rebase: RebaseRow? = null,
)

/** A mounted storage volume of the host ([app.softfog.tbdm.storage.MountedVolume]). */
@Serializable
data class VolumeRow(val volumeId: String, val root: String, val description: String, val removable: Boolean)

@Serializable
data class RebaseRow(val folder: String, val torrentName: String, val records: List<app.softfog.tbdm.data.SavedFileEntity>)

/** A file of the library, as an action names it. */
@Serializable
data class FileRef(val torrent: Long, val file: Long, val name: String, val path: String, val size: Long)

/**
 * An action the host's session controller runs for an attached device (D-114). The device asks
 * its questions itself, from its mirror; the action carries the answer, and the host checks again
 * against its own data and storage before it acts. `SessionParityTest` ties each to its entry.
 */
@Serializable
sealed interface Act {
    @Serializable @SerialName("setAutoSort") data class SetAutoSort(val on: Boolean) : Act
    @Serializable @SerialName("setShowFolders") data class SetShowFolders(val on: Boolean) : Act
    /**
     * Show folders chosen for torrents (D-137): [shows] by torrent id; [rules], when set, replace the
     * smart show folders first (Collect into show…). [move] answers "move started files?".
     */
    @Serializable @SerialName("setShows") data class SetShows(
        val shows: Map<Long, app.softfog.tbdm.data.ShowChoice>, val rules: List<app.softfog.tbdm.data.ShowRule>?, val label: String, val move: Boolean,
        /** Organize Shows (D-139): remove the folders the moves leave empty; older peers send none. */
        val tidy: Boolean = false,
    ) : Act
    /** Restore original names of one torrent; [move] answers "move finished files?". */
    @Serializable @SerialName("restoreNames") data class RestoreNames(val torrent: Long, val label: String, val move: Boolean) : Act
    @Serializable @SerialName("restartFromZero") data class RestartFromZero(val torrent: Long, val file: Long) : Act
    @Serializable @SerialName("retryNow") data object RetryNow : Act
    @Serializable @SerialName("rescanQueue") data object RescanQueue : Act
    @Serializable @SerialName("downloadAgain") data class DownloadAgain(val record: app.softfog.tbdm.data.SavedFileEntity) : Act
    /** A destination rule ([destination], null = inherit) or a sorting folder ([category]) for [rel] of [torrent]; [move] answers "move started files?". */
    @Serializable @SerialName("setDestination") data class SetDestination(
        val torrent: Long, val rel: String, val label: String, val destination: String?, val category: app.softfog.tbdm.data.Category?, val move: Boolean,
        /** Also drop the rules of folders and files inside [rel], so they follow it (D-132); older peers send none. */
        val bringInside: Boolean = false,
    ) : Act
    /** A new default folder ([newDefault]) or Move to… [target] for [keys] (null = every job), with the dialog's choices. */
    @Serializable @SerialName("relocate") data class Relocate(
        val target: String, val newDefault: String?, val keys: List<JobKey>?, val moveActive: Boolean, val moveCompleted: Boolean, val keepFiles: Boolean,
    ) : Act
    @Serializable @SerialName("cancelMove") data object CancelMove : Act
    /** Undo of a change the host offered it for ([UndoFrame]). */
    @Serializable @SerialName("undo") data class Undo(val id: Int) : Act

    @Serializable @SerialName("recheckSaved") data object RecheckSaved : Act
    @Serializable @SerialName("renameEndpoint") data class RenameEndpoint(val endpoint: String, val name: String) : Act
    @Serializable @SerialName("keepSuggestedName") data class KeepSuggestedName(val endpoint: String) : Act
    @Serializable @SerialName("addDevice") data class AddDevice(val name: String) : Act
    @Serializable @SerialName("removeEndpoint") data class RemoveEndpoint(val endpoint: String) : Act
    @Serializable @SerialName("forgetSaved") data class ForgetSaved(val records: List<app.softfog.tbdm.data.SavedFileEntity>) : Act
    @Serializable @SerialName("relinkTo") data class RelinkTo(val record: app.softfog.tbdm.data.SavedFileEntity, val endpoint: String) : Act
    @Serializable @SerialName("relinkIn") data class RelinkIn(val record: app.softfog.tbdm.data.SavedFileEntity, val folder: String, val searchRoot: String) : Act
    @Serializable @SerialName("markElsewhere") data class MarkElsewhere(val record: app.softfog.tbdm.data.SavedFileEntity, val endpoint: String) : Act
    @Serializable @SerialName("addDeviceAndMark") data class AddDeviceAndMark(val record: app.softfog.tbdm.data.SavedFileEntity, val name: String) : Act
    @Serializable @SerialName("confirmRebase") data object ConfirmRebase : Act
    @Serializable @SerialName("cancelRebase") data object CancelRebase : Act
    @Serializable @SerialName("markSavedOn") data class MarkSavedOn(val files: List<FileRef>, val endpoint: String) : Act
    @Serializable @SerialName("watched") data class Watched(val files: List<FileRef>, val on: Boolean) : Act

    /** The Add sheet's text and `.torrent` file (base64), with the name and seeding choices. */
    @Serializable @SerialName("addTorrents") data class AddTorrents(
        val text: String, val fileName: String? = null, val file: String? = null, val name: String? = null, val seed: Int? = null,
    ) : Act
    @Serializable @SerialName("removeTorrents") data class RemoveTorrents(val ids: List<Long>, val archive: Boolean) : Act
    @Serializable @SerialName("restoreTorrent") data class RestoreTorrent(val key: String) : Act
    @Serializable @SerialName("forgetArchived") data class ForgetArchived(val key: String) : Act
}

/**
 * Rows of one synced stream (D-111): a full snapshot, or what changed since the last `rows` of this
 * stream on this connection ([rows] upserted, [gone] removed, both as JSON objects). A body over
 * [Sync.DEFLATE_OVER] bytes travels in [z] instead: deflated, base64, of a [RowsBody]. Protocol 3.
 */
@Serializable @SerialName("rows")
data class Rows(
    val stream: String,
    val version: String,
    val full: Boolean,
    val rows: List<kotlinx.serialization.json.JsonObject>? = null,
    val gone: List<kotlinx.serialization.json.JsonObject>? = null,
    val z: String? = null,
) : Frame

@Serializable
data class RowsBody(val rows: List<kotlinx.serialization.json.JsonObject> = emptyList(), val gone: List<kotlinx.serialization.json.JsonObject> = emptyList())

/** The host's side of this device's session (D-114). Protocol 4. */
@Serializable @SerialName("ctl")
data class ControlFrame(val state: ControlState) : Frame

/** A change the host made for this device that can be undone: Undo sends [Act.Undo] with [id]. Protocol 4. */
@Serializable @SerialName("undo")
data class UndoFrame(val id: Int, val text: String) : Frame

/**
 * A job a device adds to the host from its own TorBox account (D-122). The host gets the download
 * link, never the key. A private job carries no names: [path] is ignored and the host shows
 * "Private · <device>"; [key] is the data key the host encrypts the file's ends with, [id] the
 * file id (hex) and [trailer] (base64) the sealed manifest it appends when the file is complete.
 */
@Serializable
data class GuestJob(
    val torrent: Long,
    val file: Long,
    val size: Long,
    val private: Boolean,
    val link: String,
    /** "<torrent name>/<path>" for a job that isn't private. */
    val path: String? = null,
    val key: String? = null,
    val id: String? = null,
    val trailer: String? = null,
)

@Serializable
data class GuestLink(val torrent: Long, val file: Long, val link: String)

/** Host → the device that added these jobs: fresh links, please (their turn is near and the old ones expired). Protocol 5. */
@Serializable @SerialName("need")
data class NeedLinks(val keys: List<JobKey>) : Frame

@Serializable @SerialName("notice")
data class Notice(val text: String) : Frame

@Serializable @SerialName("pong")
data object Pong : Frame

@Serializable @SerialName("bye")
data class Bye(val reason: String) : Frame

/** Request operations ([Req.op]). */
object Op {
    const val START = "start"
    const val PAUSE = "pause"
    const val SKIP = "skip"
    const val UNSKIP = "unskip"
    const val REMOVE = "remove"
    const val MOVE = "move"
    const val CLEAR_COMPLETED = "clearCompleted"
    const val SPEED_CAP = "speedCap"
    const val LIBRARY = "library"
    const val FILES = "files"
    const val ADD = "add"
    const val REFRESH = "refresh"
    const val LOG = "log"
    const val LOG_LEVEL = "logLevel"
    /** The host's power records, one summary line each, newest first, in `log` (D-102). */
    const val POWER = "power"
    /** Battery saver on the host: text "on" or "off" (D-102). */
    const val SAVER = "saver"
    /** Runs the host's self-check; text = a headless fix's name applies it first (D-105). */
    const val SELF_CHECK = "selfCheck"
    /** Changes one session setting on the host: [Req.setting] and the value in [Req.text] (D-109). */
    const val SETTING = "setting"
    /** Runs [Req.act] in the host's session controller for this device (D-114). */
    const val ACT = "act"
    /** Lists the folders in [Req.text] on the host, or its storage roots when null (D-114). */
    const val DIRS = "dirs"
    /** The host's in-app updater (D-116): text [HostUpdate.CHECK], [HostUpdate.INSTALL] + tag, or [HostUpdate.CANCEL]. */
    const val UPDATE = "update"
    /** Switches the account the host's Library shows (D-118): text = one of [HostInfo.accounts]' ids. */
    const val ACCOUNT = "account"
    /** Adds [Req.jobs] from the device's own accounts (D-122). */
    const val GUEST_ADD = "guestAdd"
    /** Answers [NeedLinks] with [Req.links] (D-122). */
    const val LINKS = "links"
}

object Wire {
    val json = Json {
        classDiscriminator = "t"
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    fun encode(f: Frame): String = json.encodeToString(Frame.serializer(), f)
    fun decode(line: String): Frame = json.decodeFromString(Frame.serializer(), line)
}

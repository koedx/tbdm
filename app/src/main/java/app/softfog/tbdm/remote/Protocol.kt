package app.softfog.tbdm.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The session protocol (spec 18-sessions.md, Connection; D-076): one JSON object per line,
 * its type in "t". Version [PROTOCOL]; unknown fields are ignored so either side can add some.
 */
const val PROTOCOL = 3
/** Hosts on protocol 3 and later send `rows` (the mirror, D-111). */
const val SYNC_PROTOCOL = 3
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
    /** [Op.SETTING]: the registry id of the setting; its new value is in [text] (D-109). */
    val setting: String? = null,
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
data class Welcome(val name: String, val status: String, val version: String? = null, val commit: String? = null, val proto: Int = 2) : Frame {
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
) : Frame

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

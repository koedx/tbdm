package app.softfog.tbdm.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a paired device may do on this host (D-081, D-120; spec 18-sessions.md, Roles), chosen by
 * the host when it accepts the pairing and changeable in Remote access. Devices paired before
 * roles existed are Owners, as they were.
 */
@Serializable
enum class Role(val label: String, val blurb: String) {
    Owner("Owner", "Everything this device's own screens can do. For your own devices."),
    Guest("Guest", "Sees the queue's progress with other people's file names hidden. Never sees your TorBox accounts, library, History or Saved."),
    Viewer("Viewer", "Sees everything an Owner sees, read only: it can't change anything.");

    /** Shown in the session strip of the attached device. */
    val strip: String get() = when (this) {
        Owner -> ""
        Guest -> " · Guest"
        Viewer -> " · View only"
    }

    companion object {
        /** The role a host sent in `welcome`; null (hosts before 0.7.6) means Owner. */
        fun of(name: String?): Role = entries.firstOrNull { it.name == name } ?: Owner
    }
}

/**
 * The rules of each role, in one place: the host checks every request against them, and the
 * attaching device checks the same rules first so a refused tap says why at once (never silent).
 */
object Roles {
    /** Requests that only read the host's state, which a Viewer may send. */
    private val reads = setOf(Op.LIBRARY, Op.FILES, Op.LOG, Op.POWER, Op.DIRS)

    /** Requests a Guest may send whatever it names: adding its own jobs, their links, and Start (the queue runs in order on the host). */
    private val guestOps = setOf(Op.GUEST_ADD, Op.LINKS, Op.START)
    /** Requests a Guest may send for jobs that are all its own (D-122). */
    private val guestOwnOps = setOf(Op.SKIP, Op.UNSKIP, Op.REMOVE)

    /** [owns] tells whether every job named is the device's own; the host knows, the device assumes so and the host checks. */
    fun allows(role: Role, r: Req, owns: (List<JobKey>) -> Boolean = { true }): Boolean = when (role) {
        Role.Owner -> true
        // Self-check without a fix only reads.
        Role.Viewer -> r.op in reads || (r.op == Op.SELF_CHECK && r.text == null)
        // A Guest controls only its own jobs (D-081), which it adds from its own accounts (D-122).
        Role.Guest -> r.op in guestOps || (r.op in guestOwnOps && !r.keys.isNullOrEmpty() && owns(r.keys))
    }

    /** Why [role] can't do it, for the snackbar. */
    fun refusal(role: Role, host: String): String = when (role) {
        Role.Owner -> "$host refused it"
        Role.Viewer -> "View only: $host lets this device look, not change"
        Role.Guest -> "As a guest on $host, this device can only change its own jobs"
    }

    /** Whether [role] gets the host's session controller (D-114), which runs actions. */
    fun controls(role: Role) = role == Role.Owner

    /**
     * The synced streams [role] receives (D-111). A Guest gets only the queue, with other people's
     * jobs redacted ([redactJob]): no library, History, Saved or host meta.
     */
    fun streams(role: Role): (String) -> Boolean = when (role) {
        Role.Guest -> { id -> id == "queue" }
        else -> { _ -> true }
    }

    /** Whether [role] hears what other devices change (`notice`): those name files. */
    fun hearsChanges(role: Role) = role != Role.Guest

    /** What a Guest sees of a job that isn't its own: its size, state and progress, and who added it. */
    fun redactedName(addedBy: String) = "Added by $addedBy"

    /** A queue row as a Guest receives it (sync): the name and reason hidden, no account. */
    fun redactJob(row: JsonObject, addedBy: String): JsonObject = JsonObject(row.toMutableMap().apply {
        put("path", JsonPrimitive(redactedName(addedBy)))
        if (containsKey("reason")) put("reason", JsonNull)
        if (containsKey("account")) put("account", JsonNull)
    })

    /**
     * A queue row as [role] at device [fp] receives it (D-120, D-122): what only the host keeps
     * (`guest`: links, sealed keys) never leaves it; a Guest sees its own jobs whole and the rest
     * as "Added by <who>".
     */
    fun queueRow(row: JsonObject, role: Role, fp: String, host: String): JsonObject {
        val base = if (row["guest"].let { it == null || it is JsonNull }) row else JsonObject(row.toMutableMap().apply { put("guest", JsonNull) })
        if (role != Role.Guest) return base
        val owner = (base["owner"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (owner == fp) return base
        val name = (base["ownerName"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: host
        return redactJob(base, name)
    }

    /** A job of the `queue` frame as a Guest at [fp] receives it. */
    fun redactJob(j: RemoteJob, addedBy: String, fp: String? = null) =
        if (fp != null && j.owner == fp) j else j.copy(path = redactedName(j.ownerName ?: addedBy), reason = null)

    /** The run as a Guest receives it: the current file's name hidden. */
    fun redactRun(r: RemoteRun, addedBy: String) = r.copy(currentPath = r.currentPath?.let { redactedName(addedBy) }, message = null)

    /** The host's details as a Guest receives them: no accounts, folders, settings or updater. */
    fun redactInfo(i: HostInfo) = i.copy(
        account = null, destination = null, logLevel = null, settings = null, storages = null,
        update = null, accounts = null, activeAccount = null,
    )
}

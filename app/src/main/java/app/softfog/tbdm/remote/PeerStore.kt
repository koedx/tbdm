package app.softfog.tbdm.remote

import android.content.Context
import android.os.Build
import app.softfog.tbdm.log.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * A device this one knows (spec 18-sessions.md): a host it attaches to ([Kind.Host]) or a device
 * paired to attach here ([Kind.Client]). Keyed by kind and fingerprint, never by IP.
 */
@Serializable
data class Peer(
    val kind: Kind,
    /** Certificate fingerprint; empty for a host added by address and not yet connected. */
    val fp: String = "",
    /** The name the device advertises (updates on every connection). */
    val advertised: String = "",
    /** This side's own label, overriding [advertised] here only. */
    val nickname: String? = null,
    val note: String? = null,
    val address: String = "",
    val port: Int = DEFAULT_PORT,
    /** UTC, ISO with Z. */
    val lastSeen: String? = null,
    val lastIp: String? = null,
    val pairedAt: String? = null,
    /** Local id for the drawer (stable while fp is still unknown). */
    val id: String = java.util.UUID.randomUUID().toString(),
    /**
     * [Kind.Client]: what this device lets it do (D-120). [Kind.Host]: the role that host gave this
     * device, from its last `welcome`. Devices paired before roles are Owners.
     */
    val role: Role = Role.Owner,
) {
    enum class Kind { Host, Client }

    val display: String get() = nickname?.takeIf { it.isNotBlank() } ?: advertised.ifBlank { address }
    /** The advertised name, shown as secondary text when a nickname hides it. */
    val secondary: String? get() = advertised.takeIf { nickname?.isNotBlank() == true && it.isNotBlank() && it != nickname }
    val paired: Boolean get() = fp.isNotEmpty() && pairedAt != null
}

/** Settings and known devices, in app-private storage (never backed up). */
class PeerStore(context: Context) {
    private val file = File(context.filesDir, "remote/peers.json")
    private val prefs = context.getSharedPreferences("remote", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val list = ListSerializer(Peer.serializer())

    private val _peers = MutableStateFlow(load())
    val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

    private val _hosting = MutableStateFlow(prefs.getBoolean("hosting", false))
    val hosting: StateFlow<Boolean> = _hosting.asStateFlow()
    private val _port = MutableStateFlow(prefs.getInt("port", DEFAULT_PORT))
    val port: StateFlow<Int> = _port.asStateFlow()
    private val _name = MutableStateFlow(prefs.getString("name", null)?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "TBxDM")
    val deviceName: StateFlow<String> = _name.asStateFlow()

    fun setHosting(on: Boolean) { prefs.edit().putBoolean("hosting", on).apply(); _hosting.value = on }
    fun setPort(p: Int) { prefs.edit().putInt("port", p).apply(); _port.value = p }
    fun setDeviceName(n: String) {
        val v = n.trim().ifBlank { Build.MODEL ?: "TBxDM" }.take(40)
        prefs.edit().putString("name", v).apply(); _name.value = v
    }
    /** Asked Android for the battery optimisation exemption already (asked once). */
    var askedBattery: Boolean
        get() = prefs.getBoolean("askedBattery", false)
        set(v) { prefs.edit().putBoolean("askedBattery", v).apply() }

    private fun load(): List<Peer> = runCatching {
        if (file.isFile) json.decodeFromString(list, file.readText()) else emptyList()
    }.getOrElse { e -> AppLog.e("Remote", e) { "Couldn't read known devices: ${e.message}" }; emptyList() }

    @Synchronized
    private fun save(peers: List<Peer>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(list, peers))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    fun update(transform: (List<Peer>) -> List<Peer>) {
        _peers.update { old -> transform(old).also { save(it) } }
    }

    fun host(id: String) = _peers.value.firstOrNull { it.kind == Peer.Kind.Host && it.id == id }
    fun client(fp: String) = _peers.value.firstOrNull { it.kind == Peer.Kind.Client && it.fp == fp && it.paired }

    fun upsert(p: Peer) = update { all -> if (all.any { it.id == p.id }) all.map { if (it.id == p.id) p else it } else all + p }
    fun remove(id: String) = update { all -> all.filterNot { it.id == id } }

    companion object {
        fun now(): String = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
    }
}

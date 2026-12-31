package app.softfog.tbdm.remote

import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import android.content.Context
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.DownloadAgain
import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.tag
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.download.DownloadService
import app.softfog.tbdm.download.RunState
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.power.PowerMonitor
import app.softfog.tbdm.log.LogLevel
import app.softfog.tbdm.ui.tree.computePreflight
import app.softfog.tbdm.data.Relocation
import app.softfog.tbdm.data.TreePaths
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.storage.Volumes
import app.softfog.tbdm.storage.writeAtomically
import app.softfog.tbdm.ui.common.TBXDM_ROOT
import app.softfog.tbdm.ui.settings.SettingValues
import app.softfog.tbdm.ui.settings.SettingsRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import app.softfog.core.update.ShizukuStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/** A device asking to pair, shown on the host with the code to compare (D-075). */
data class PairRequest(val fp: String, val name: String, val ip: String, val code: String, internal val answer: CompletableDeferred<Role?>)

/**
 * The host side of a session (spec 18-sessions.md, Hosting): listens on the port, pairs new
 * devices, sends the queue, run and host info to every attached device, and runs their requests
 * against the active account's queue, as this device's own screens would.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HostServer(private val context: Context, private val graph: AppGraph, private val store: PeerStore) {
    private var scope: CoroutineScope? = null
    private var server: ServerSocket? = null
    private val conns = ConcurrentHashMap<String, Conn>()
    private val queueLock = Mutex()

    private val _attached = MutableStateFlow<List<AttachedDevice>>(emptyList())
    val attached: StateFlow<List<AttachedDevice>> = _attached.asStateFlow()
    private val _pairRequest = MutableStateFlow<PairRequest?>(null)
    val pairRequest: StateFlow<PairRequest?> = _pairRequest.asStateFlow()
    /** Why hosting isn't listening (port in use, …), or null. */
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem.asStateFlow()
    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    /** Called on a new attach, for the notification. */
    var onAttach: (AttachedDevice) -> Unit = {}
    var onPairRequest: (PairRequest) -> Unit = {}

    private val infoTick = MutableStateFlow(0)
    @Volatile private var lastQueue: List<RemoteJob> = emptyList()
    @Volatile private var lastRun: RemoteRun = RemoteRun()
    @Volatile private var lastInfo: HostInfo? = null
    private lateinit var repo: StateFlow<LibraryRepository?>

    private inner class Conn(val link: Link, val fp: String, val name: String, val since: String, val proto: Int = 1, val role: Role = Role.Owner) {
        val device get() = AttachedDevice(fp, name, link.ip, since)
        /** Stream groups the device wants now and the versions it holds (D-111). */
        val groups = MutableStateFlow(setOf(Sync.Group.CORE))
        @Volatile var have: Map<String, String> = emptyMap()
        /** Runs this device's actions (D-114), for the active account; protocol 4 and later. */
        @Volatile var controller: SessionController? = null
    }

    @Synchronized
    fun start(port: Int) {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = s
        repo = graph.profiles.activeProfile.map { p -> p?.let { graph.library(it) } }
            .stateIn(s, SharingStarted.Eagerly, null)
        s.launch { listen(port) }
        s.launch {
            repo.flatMapLatest { it?.queue ?: flowOf(emptyList()) }
                .map { list -> list.map { it.toRemote() } }
                .distinctUntilChanged()
                .collect { q -> lastQueue = q; conns.values.forEach { c -> if (!c.link.trySend(queueFor(c))) c.link.close() } }
        }
        s.launch {
            // At most once a second, always the latest (D-076): little traffic on Bluetooth. In
            // battery saver every 10 s (D-096); the latest state always gets through.
            graph.downloads.state.map { it.toRemote() }.distinctUntilChanged().conflate().collect { r ->
                lastRun = r; conns.values.forEach { c -> if (!c.link.trySend(runFor(c))) c.link.close() }; delay(if (graph.power.saver.value) 10_000 else 1000)
            }
        }
        s.launch {
            combine(graph.profiles.activeProfile, graph.profiles.destination, graph.speedCap.limit, _attached, store.deviceName) { p, d, cap, att, name ->
                HostInfo(name, p?.label, d, cap, att, AppLog.level.name, "${AppInfo.APP_VERSION}")
            }.combine(infoTick) { i, _ -> i.copy(logLevel = AppLog.level.name) }
                .combine(graph.power.saver) { i, saver -> i.copy(saver = saver) }
                .combine(batteryFlow()) { i, b -> i.copy(battery = b.first, charging = b.second) }
                .combine(settingsFlow()) { i, s -> i.copy(settings = s) }
                .combine(storagesFlow()) { i, st -> i.copy(storages = st) }
                .combine(updateFlow()) { i, u -> i.copy(update = u) }
                // The accounts, without keys, for an attached device's account switcher (D-118).
                .combine(graph.profiles.profiles) { i, ps -> i.copy(accounts = ps.map { it.tag() }) }
                .combine(graph.profiles.activeProfile) { i, p -> i.copy(activeAccount = p?.id) }
                .distinctUntilChanged()
                .collect { i -> lastInfo = i; conns.values.forEach { c -> if (!c.link.trySend(infoFor(c, i))) c.link.close() } }
        }
    }

    /** The host's updater for attached devices (D-116), sent in `info`. */
    private fun updateFlow(): Flow<HostUpdate> {
        val updater = app.softfog.core.SoftFog.updater
        val state = combine(updater.state, updater.silentProblem) { st, problem -> st to problem }
        return combine(state, updater.offer, store.deviceName, updater.store.data, shizukuFlow()) { (st, problem), offer, name, data, shizuku ->
            HostUpdate.of(st, offer.available?.tag, offer.available?.label, name, data.shizuku, shizuku, problem)
        }.distinctUntilChanged()
    }

    /** Shizuku's state here, read again every minute while a device is attached: Shizuku doesn't announce it. */
    private fun shizukuFlow(): Flow<ShizukuStatus?> = combine(infoTick, flow { while (true) { emit(Unit); delay(60_000) } }) { _, _ -> shizukuNow() }
        .distinctUntilChanged()

    private fun shizukuNow(): ShizukuStatus? = runCatching { app.softfog.core.SoftFog.updater.shizukuStatus() }.getOrNull()

    /**
     * An attached Owner checks for, starts or cancels this device's update (D-116). The updater
     * runs as if started here (busy hook, delta, SHA-256). Unless Shizuku installs it silently,
     * Android then needs a tap on this device's screen to confirm, which no session can give.
     */
    private suspend fun update(c: Conn, r: Req): Reply {
        val updater = app.softfog.core.SoftFog.updater
        val host = store.deviceName.value
        val text = r.text.orEmpty()
        return when {
            text == HostUpdate.CHECK -> {
                updater.checkNow()
                Reply(r.id, true, "Checking for updates on $host")
            }
            text == HostUpdate.CANCEL -> {
                updater.cancel()
                changed(c, "cancelled the update")
                Reply(r.id, true, "Update cancelled on $host")
            }
            text.startsWith(HostUpdate.INSTALL) -> {
                val tag = text.removePrefix(HostUpdate.INSTALL)
                val rel = updater.offer.value.available
                when {
                    updater.state.value.active -> Reply(r.id, false, "$host is already updating")
                    rel == null || rel.tag != tag -> Reply(r.id, false, "$host no longer offers that build; check again")
                    else -> {
                        updater.install(rel)
                        changed(c, "started the update to ${rel.label}")
                        Reply(r.id, true, HostUpdate.started(rel.label, host, updater.store.current().shizuku, shizukuNow()))
                    }
                }
            }
            else -> Reply(r.id, false, "Unknown update request on $host")
        }
    }

    /** The remote session settings' values by registry id (D-109), sent in `info`. */
    private fun settingsFlow(): Flow<Map<String, String>> {
        val autoSort = repo.flatMapLatest { it?.autoSort ?: flowOf(true) }
        val showFolders = repo.flatMapLatest { it?.showFolders ?: flowOf(true) }
        val local = combine(graph.speedCap.limit, graph.retrySettings.policy, autoSort, graph.power.saver, graph.profiles.destination) { cap, retry, sort, saver, dest ->
            mapOf(
                "speedLimit" to SettingValues.speed(cap),
                "retries" to SettingValues.retries(retry),
                "autoSort" to SettingValues.onOff(sort),
                "batterySaver" to SettingValues.onOff(saver),
                "downloadLocation" to dest,
            )
        }.combine(showFolders) { m, shows -> m + ("showFolders" to SettingValues.onOff(shows)) }
            .combine(app.softfog.core.SoftFog.updater.store.data) { m, u -> m + ("silentInstall" to SettingValues.onOff(u.shizuku)) }
        return local.combine(infoTick) { m, _ -> m + ("diagnostics" to SettingValues.logLevel(AppLog.level)) }
            .map { m -> m.filterKeys { id -> SettingsRegistry.all.any { it.id == id && it.remote } } }
    }

    /** The host's storages, read again when the default folder, the queue's jobs or the attached devices change: a card may have gone in or out since. */
    private fun storagesFlow(): Flow<List<StorageChoice>> {
        val jobs = repo.flatMapLatest { it?.queue ?: flowOf(emptyList()) }.map { q -> q.map { it.torrentId to it.fileId } }.distinctUntilChanged()
        return combine(graph.profiles.destination, jobs, _attached) { _, _, _ -> }.map { storageChoices() }
    }

    /** Each mounted storage's `Download/torbox`, with its free space: the remote Download location choices (D-109). */
    private fun storageChoices(): List<StorageChoice> = Volumes.mounted(context).map { v ->
        val path = java.io.File(v.root, TBXDM_ROOT).path
        StorageChoice(path, if (v.removable) "SD card (${v.description})" else "Internal storage", StorageAccess.freeBytes(path))
    }

    /**
     * Applies one session setting from an attached device (D-109), checked against the registry and
     * the values the host's own screen offers. Only Owners get here (D-120).
     */
    private suspend fun setSetting(c: Conn, r: Req, repo: LibraryRepository): Reply {
        val def = SettingsRegistry.all.firstOrNull { it.id == r.setting }
            ?: return Reply(r.id, false, "${store.deviceName.value} doesn't know the setting ${r.setting}; update TBxDM there")
        if (!def.remote) return Reply(r.id, false, "${def.title} can only be changed on ${store.deviceName.value}")
        val bad = Reply(r.id, false, "${def.title}: ${r.text} isn't a valid value")
        val shown: String = when (def.id) {
            "speedLimit" -> SettingValues.parseSpeed(r.text)?.let { graph.speedCap.set(it); if (it > 0) "${formatBytes(it)}/s" else "no limit" } ?: return bad
            "retries" -> SettingValues.parseRetries(r.text)?.let { graph.retrySettings.set(it); "${it.retries} retries, ${it.maxWaitSeconds} s, ${it.lazyRounds} rounds" } ?: return bad
            "autoSort" -> SettingValues.parseOnOff(r.text)?.let { repo.setAutoSort(it); SettingValues.onOff(it) } ?: return bad
            "showFolders" -> SettingValues.parseOnOff(r.text)?.let { repo.setShowFolders(it); SettingValues.onOff(it) } ?: return bad
            "batterySaver" -> SettingValues.parseOnOff(r.text)?.let { graph.power.setSaver(it); SettingValues.onOff(it) } ?: return bad
            "silentInstall" -> SettingValues.parseOnOff(r.text)?.let { on ->
                val updater = app.softfog.core.SoftFog.updater
                updater.setShizuku(on).join()
                val now = shizukuNow()
                // Shizuku's own dialog opens on this device; the row follows once it is answered.
                if (on && now == ShizukuStatus.NoPermission) scope?.launch { runCatching { updater.requestShizuku() }; infoTick.update { n -> n + 1 } }
                infoTick.update { n -> n + 1 }
                when {
                    !on -> "off"
                    now == null || now == ShizukuStatus.Ready -> "on"
                    now == ShizukuStatus.NoPermission -> "on, but TBxDM isn't allowed in Shizuku yet. Allow it on ${store.deviceName.value}"
                    else -> "on, but ${HostUpdate.shizukuText(now)}; until then Android asks as usual"
                }
            } ?: return bad
            "diagnostics" -> SettingValues.parseLogLevel(r.text)?.let { AppLog.level = it; infoTick.update { n -> n + 1 }; "log detail ${it.label}" } ?: return bad
            "downloadLocation" -> {
                val target = r.text?.takeIf { t -> storageChoices().any { it.path == t } } ?: return bad
                val problem = changeDefault(repo, target)
                if (problem != null) return Reply(r.id, false, problem)
                target
            }
            else -> return Reply(r.id, false, "${def.title} can't be changed from another device yet")
        }
        changed(c, "set ${def.title} to $shown")
        return Reply(r.id, true, "${def.title} on ${store.deviceName.value}: $shown")
    }

    /**
     * A new default download folder from an attached device (D-109). Only when nothing would move:
     * moving files asks questions the host's own screen answers (D-069, D-071), so then it says so.
     */
    private suspend fun changeDefault(repo: LibraryRepository, target: String): String? {
        val current = graph.profiles.destination.first()
        if (java.io.File(current).path == java.io.File(target).path) return null
        val resolve = repo.resolver(current)
        val names = repo.torrentNames()
        val jobs = repo.queueNow().map { Relocation.Job(it, TreePaths.of(names[it.torrentId] ?: "", it.path), resolve(it)) }
        if (jobs.any { it.onDisk > 0 || (!it.completed && it.ownRule) }) {
            return "${store.deviceName.value} has files in Transfers that would move with the download location. Change it on ${store.deviceName.value}, where it asks what to move."
        }
        val dir = java.io.File(target)
        runCatching {
            val backend = graph.storage.backendFor(dir)
            backend.mkdirs(dir)
            val probe = java.io.File(dir, ".tbdm-probe-${System.currentTimeMillis()}")
            backend.writeAtomically(probe, "tbdm")
            backend.delete(probe)
        }.onFailure { return "Can't write to $target on ${store.deviceName.value}: ${it.message ?: it.javaClass.simpleName}" + (graph.storage.grantHint(dir, store.deviceName.value)?.let { h -> ". $h" } ?: "") }
        graph.profiles.setDestination(target)
        AppLog.i("Destination") { "Default download folder set to $target from another device" }
        return null
    }

    /**
     * The host's battery level and charging state (D-103), from Android's battery broadcast while
     * hosting; only changes of the whole percent or of charging go out.
     */
    private fun batteryFlow(): Flow<Pair<Int?, Boolean>> = callbackFlow {
        fun read(i: Intent): Pair<Int?, Boolean> {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val pct = if (level >= 0 && scale > 0) level * 100 / scale else null
            return pct to (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) { trySend(read(intent)) }
        }
        val sticky = ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(sticky?.let(::read) ?: (null to false))
        awaitClose { runCatching { context.unregisterReceiver(receiver) } }
    }.distinctUntilChanged()

    @Synchronized
    fun stop() {
        conns.values.forEach { it.link.trySend(Bye("Hosting turned off")); it.link.close() }
        conns.clear()
        _attached.value = emptyList()
        _pairRequest.value?.answer?.complete(null)
        _pairRequest.value = null
        runCatching { server?.close() }
        server = null
        scope?.cancel()
        scope = null
        _listening.value = false
        AppLog.i("Remote") { "Hosting stopped" }
    }

    private suspend fun listen(port: Int) {
        val ctx = DeviceIdentity.tlsContext { /* any certificate: who may stay is decided after the handshake */ }
        val ss = try {
            (ctx.serverSocketFactory.createServerSocket(port) as SSLServerSocket).apply {
                needClientAuth = true
                reuseAddress = true
            }
        } catch (e: Exception) {
            AppLog.e("Remote", e) { "Can't listen on port $port: ${e.message}" }
            _problem.value = "Can't listen on port $port: ${e.message}"
            return
        }
        server = ss
        _problem.value = null
        _listening.value = true
        AppLog.i("Remote") { "Hosting on port $port as ${store.deviceName.value} (${Pairing.pretty(DeviceIdentity.fingerprint)})" }
        while (scope != null) {
            val sock = try { ss.accept() as SSLSocket } catch (e: Exception) { if (scope != null) AppLog.d("Remote") { "accept: ${e.message}" }; break }
            scope?.launch { handle(sock) }
        }
    }

    private suspend fun handle(sock: SSLSocket) {
        val link = Link(sock)
        var conn: Conn? = null
        try {
            sock.soTimeout = 60_000
            sock.startHandshake()
            val fp = DeviceIdentity.peerFingerprint(sock)
            val hello = link.receive() as? Hello ?: return
            val name = hello.name.take(40).ifBlank { "Device" }
            val hostName = store.deviceName.value
            if (hello.probe) { link.trySend(Welcome(hostName, Welcome.PROBE, AppInfo.APP_VERSION)); return }
            if (store.client(fp) == null) {
                if (hello.proto < PAIRING_PROTOCOL) { link.trySend(Bye("Update TBxDM on $name to pair with $hostName")); return }
                if (!pair(link, fp, name)) return
            }
            store.update { all -> all.map { if (it.kind == Peer.Kind.Client && it.fp == fp) it.copy(advertised = name, lastSeen = PeerStore.now(), lastIp = link.ip) else it } }
            val role = store.client(fp)?.role ?: Role.Owner
            val c = Conn(link, fp, name, PeerStore.now(), hello.proto, role)
            conns.put(fp, c)?.let { old -> old.link.trySend(Bye("Attached again from ${link.ip}")); old.link.close() }
            conn = c
            link.send(Welcome(hostName, Welcome.OK, AppInfo.APP_VERSION, proto = PROTOCOL, role = role.name))
            lastInfo?.let { link.send(infoFor(c, it)) }
            link.send(queueFor(c))
            link.send(runFor(c))
            refreshAttached()
            AppLog.i("Remote") { "$name attached from ${link.ip} as ${role.label}" }
            onAttach(c.device)
            broadcast(Notice("$name attached"), except = fp)
            val sync = if (hello.proto >= SYNC_PROTOCOL) scope?.let { startSync(c, it) } else null
            val control = if (hello.proto >= CONTROL_PROTOCOL && Roles.controls(role)) scope?.let { startController(c, it) } else null
            if (hello.proto >= GUEST_PROTOCOL) scope?.launch { askStaleLinks(c) }
            try {
            while (true) {
                val f = try { link.receive() } catch (_: SocketTimeoutException) { AppLog.i("Remote") { "$name: no ping for 60 s" }; null } ?: break
                when (f) {
                    is Ping -> link.trySend(Pong)
                    is Req -> scope?.launch { link.trySend(runCatching { serve(c, f) }.getOrElse { e -> AppLog.e("Remote", e) { "${c.name}: ${f.op} failed" }; Reply(f.id, false, e.message ?: e.toString()) }) }
                    is Sub -> { c.have = f.have; c.groups.value = f.groups.toSet() + Sync.Group.CORE }
                    else -> Unit
                }
            }
            } finally {
                sync?.forEach { it.cancel() }
                control?.cancel()
                c.controller?.close()
                c.controller = null
            }
        } catch (e: Exception) {
            AppLog.d("Remote") { "Connection from ${link.ip} ended: ${e.message}" }
        } finally {
            link.close()
            conn?.let { c ->
                if (conns.remove(c.fp, c)) {
                    refreshAttached()
                    AppLog.i("Remote") { "${c.name} detached" }
                    broadcast(Notice("${c.name} detached"))
                }
            }
        }
    }

    /**
     * Sends each synced table to [c] while its group is wanted (D-111): whole when the device
     * doesn't hold this version, then only what changed, at most once a second (10 s in battery
     * saver), always the latest.
     */
    private fun startSync(c: Conn, s: CoroutineScope): List<Job> = Sync.streams.filter { Roles.streams(c.role)(it.id) }.map { spec ->
        // Queue rows never carry what only this device keeps (links, keys); a Guest's come with other
        // people's names hidden (D-120, D-122). Versions are of what the device gets.
        val redact: ((Sync.Snapshot) -> Sync.Snapshot)? = if (spec.id == "queue") { snap ->
            Sync.Snapshot(snap.rows.mapValues { Roles.queueRow(it.value, c.role, c.fp, store.deviceName.value) })
        } else null
        s.launch {
            c.groups.map { spec.group == Sync.Group.CORE || spec.group in it }.distinctUntilChanged().collectLatest { on ->
                if (!on) return@collectLatest
                var last: Sync.Snapshot? = null
                repo.flatMapLatest { r -> r?.let { spec.snapshots(it.mirror) } ?: flowOf(Sync.Snapshot.EMPTY) }
                    .map { redact?.invoke(it) ?: it }
                    .conflate()
                    .collect { snap ->
                        val prev = last
                        val sent = when {
                            prev == null -> c.have[spec.id] == snap.version ||
                                c.link.trySend(Sync.frame(spec.id, snap.version, true, snap.rows.values.toList(), emptyList()))
                            prev.version == snap.version -> true
                            else -> snap.since(prev).let { (rows, gone) -> c.link.trySend(Sync.frame(spec.id, snap.version, false, rows, gone)) }
                        }
                        if (!sent) { c.link.close(); return@collect }
                        last = snap
                        delay(if (graph.power.saver.value) 10_000 else 1000)
                    }
            }
        }
    }

    /**
     * The session controller for [c] (D-114), one per account: a change of the active account
     * starts a new one, so the device's actions always go to the account its mirror shows.
     */
    private fun startController(c: Conn, s: CoroutineScope): Job = s.launch {
        graph.profiles.activeProfile.distinctUntilChanged { a, b -> a?.id == b?.id }.collect { p ->
            c.controller?.close()
            c.controller = p?.let { prof -> withContext(Dispatchers.Main) { SessionController(context, graph, prof, c.link::trySend, s) } }
        }
    }

    /** The host folder browser (D-114): storage roots, or the folders in one folder on them. */
    private fun dirs(r: Req): Reply {
        val vols = Volumes.mounted(context).sortedBy { it.removable }
        val path = r.text ?: return Reply(r.id, true, dirs = vols.map { v ->
            DirEntry(if (v.removable) "SD card (${v.description})" else "Internal storage", v.root.path, StorageAccess.freeBytes(v.root.path))
        })
        val dir = java.io.File(path)
        if (vols.none { v -> dir.path == v.root.path || dir.path.startsWith(v.root.path.trimEnd('/') + "/") }) {
            return Reply(r.id, false, "$path isn't on a storage of ${store.deviceName.value}")
        }
        val list = dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() }
            ?: return Reply(r.id, false, "Can't list $path on ${store.deviceName.value}", dirs = emptyList())
        return Reply(r.id, true, dirs = list.map { DirEntry(it.name, it.path) })
    }

    /** Asks the user here; true when accepted (D-075). */
    private suspend fun pair(link: Link, fp: String, name: String): Boolean {
        // Commit, receive theirs, reveal (D-085): neither side can pick its nonce after seeing the other's.
        val mine = Pairing.nonce()
        link.send(Welcome(store.deviceName.value, Welcome.PAIRING, AppInfo.APP_VERSION, commit = Pairing.commit(mine)))
        val theirs = (link.receive() as? PairNonce)?.nonce
        if (!Pairing.validNonce(theirs)) { link.trySend(Bye("Pairing failed: no valid nonce")); return false }
        link.send(PairReveal(mine))
        val code = Pairing.code(DeviceIdentity.fingerprint, fp, mine, theirs!!)
        val req = PairRequest(fp, name, link.ip, code, CompletableDeferred())
        _pairRequest.value?.answer?.complete(null)
        _pairRequest.value = req
        AppLog.i("Remote") { "$name (${link.ip}) asks to pair, code $code" }
        onPairRequest(req)
        val role = withTimeoutOrNull(120_000) { req.answer.await() }
        _pairRequest.update { if (it === req) null else it }
        if (role == null) {
            AppLog.i("Remote") { "Pairing with $name refused" }
            link.trySend(Bye("Pairing refused on ${store.deviceName.value}"))
            return false
        }
        val now = PeerStore.now()
        store.update { all -> all.filterNot { it.kind == Peer.Kind.Client && it.fp == fp } + Peer(Peer.Kind.Client, fp, name, address = link.ip, lastIp = link.ip, lastSeen = now, pairedAt = now, role = role) }
        AppLog.i("Remote") { "Paired with $name (${Pairing.pretty(fp)}) as ${role.label}" }
        return true
    }

    /** Accepts the pairing with [role], or denies it (null). */
    fun answerPairing(role: Role?) { _pairRequest.value?.answer?.complete(role) }

    /**
     * Changes what a paired device may do here (D-120). An attached one is disconnected and
     * reconnects by itself under its new role, so everything it holds is sent again as that role allows.
     */
    fun setRole(peer: Peer, role: Role) {
        if (peer.role == role) return
        store.update { all -> all.map { if (it.kind == Peer.Kind.Client && it.fp == peer.fp) it.copy(role = role) else it } }
        AppLog.i("Remote") { "${peer.display} is now ${role.label}" }
        disconnect(peer.fp, "Your role on ${store.deviceName.value} changed to ${role.label}; reconnecting")
    }

    fun disconnect(fp: String, reason: String = "Disconnected by ${store.deviceName.value}") {
        conns.remove(fp)?.let { it.link.trySend(Bye(reason)); it.link.close(); refreshAttached() }
    }

    /** Remove a paired device: it must pair again. */
    fun unpair(peer: Peer) {
        store.remove(peer.id)
        disconnect(peer.fp, "Access removed on ${store.deviceName.value}")
        AppLog.i("Remote") { "Removed paired device ${peer.display}" }
    }

    private fun refreshAttached() { _attached.value = conns.values.sortedBy { it.since }.map { it.device } }

    private fun broadcast(f: Frame, except: String? = null) {
        conns.values.forEach { c -> if (c.fp != except && !c.link.trySend(f)) c.link.close() }
    }

    /**
     * An attached Owner picks the account the Library shows (D-118): the host's own switcher
     * changes too, as one shared session does (tmux-like, D-110). Keys never cross.
     */
    private suspend fun switchAccount(c: Conn, r: Req): Reply {
        val target = graph.profiles.profiles.first().firstOrNull { it.id == r.text }
            ?: return Reply(r.id, false, "That account isn't on ${store.deviceName.value} any more")
        graph.profiles.setActive(target.id)
        changed(c, "switched the Library to ${target.label}")
        return Reply(r.id, true, "Library shows ${target.label}")
    }

    /** Logs a change made by an attached device and tells the others. */
    private fun changed(c: Conn, what: String) {
        AppLog.i("Remote") { "${c.name}: $what" }
        // Guests don't hear what others change: it names files and accounts (D-120).
        val n = Notice("${c.name}: $what")
        conns.values.forEach { o -> if (o.fp != c.fp && Roles.hearsChanges(o.role) && !o.link.trySend(n)) o.link.close() }
    }

    /** The queue, run and host details as [c]'s role lets it see them (D-120). */
    private fun queueFor(c: Conn): QueueFrame =
        if (c.role == Role.Guest) QueueFrame(lastQueue.map { Roles.redactJob(it, store.deviceName.value, c.fp) }) else QueueFrame(lastQueue)

    private fun runFor(c: Conn): RunFrame {
        if (c.role != Role.Guest) return RunFrame(lastRun)
        // A Guest sees the name of the current file only when it is its own (D-122).
        val cur = lastRun.current?.let { k -> lastQueue.firstOrNull { it.key == k } }
        return if (cur != null && cur.owner == c.fp) RunFrame(lastRun) else RunFrame(Roles.redactRun(lastRun, cur?.ownerName ?: store.deviceName.value))
    }

    private fun infoFor(c: Conn, i: HostInfo): InfoFrame = InfoFrame(if (c.role == Role.Guest) Roles.redactInfo(i) else i)

    private suspend fun serve(c: Conn, r: Req): Reply {
        // Every request is checked against the device's role here, whatever the device itself checked (D-120).
        val owns: (List<JobKey>) -> Boolean = { keys -> keys.all { k -> lastQueue.any { it.key == k && it.owner == c.fp } } }
        if (!Roles.allows(c.role, r, owns)) {
            AppLog.i("Remote") { "${c.name} (${c.role.label}) asked for ${r.op}: refused" }
            return Reply(r.id, false, Roles.refusal(c.role, store.deviceName.value))
        }
        // Updating needs no TorBox account (D-116).
        if (r.op == Op.UPDATE) return update(c, r)
        if (r.op == Op.ACCOUNT) return switchAccount(c, r)
        val repo = repo.value ?: return Reply(r.id, false, "No TorBox account on ${store.deviceName.value}")
        val keys = r.keys.orEmpty().map { it.torrent to it.file }.toSet()
        return when (r.op) {
            Op.START -> {
                if (graph.downloads.state.value.running) return Reply(r.id, true, "Already downloading")
                val p = computePreflight(repo, graph.profiles.destination.first())
                if (!p.fits) return Reply(r.id, false, p.problem)
                if (p.large && !r.confirm) return Reply(r.id, false, ask = "Download ${formatBytes(p.total)} on ${store.deviceName.value}? ${p.free?.let { formatBytes(it) + " free" } ?: ""}".trim())
                DownloadService.start(context)
                changed(c, "started downloads")
                Reply(r.id, true, "Starting on ${store.deviceName.value}")
            }
            Op.PAUSE -> { DownloadService.pause(context); changed(c, "paused downloads"); Reply(r.id, true, "Pausing") }
            Op.SKIP, Op.UNSKIP -> queueLock.withLock {
                val jobs = repo.queueNow().filter { (it.torrentId to it.fileId) in keys }
                var n = 0
                for (j in jobs) {
                    if (r.op == Op.SKIP && j.job != JobState.Completed && j.job != JobState.Skipped) { repo.setJob(j.torrentId, j.fileId, JobState.Skipped, "Skipped by ${c.name}", j.bytesOnDisk); n++ }
                    if (r.op == Op.UNSKIP && j.job == JobState.Skipped) { repo.setJob(j.torrentId, j.fileId, JobState.Queued, null, j.bytesOnDisk); n++ }
                }
                val verb = if (r.op == Op.SKIP) "skipped" else "set to download again"
                if (n > 0) changed(c, "$verb ${what(jobs, n)}")
                Reply(r.id, n > 0, if (n > 0) "${what(jobs, n).replaceFirstChar { it.uppercase() }} $verb" else "Nothing to change")
            }
            Op.REMOVE -> queueLock.withLock {
                val jobs = repo.queueNow().filter { (it.torrentId to it.fileId) in keys }
                repo.dequeue(keys)
                if (jobs.isNotEmpty()) changed(c, "removed ${what(jobs, jobs.size)} from the queue")
                Reply(r.id, true, "Removed ${jobs.size} job(s); files stay on disk")
            }
            Op.MOVE -> queueLock.withLock {
                val n = repo.queueNow().size.coerceAtLeast(1)
                val target = (r.position ?: 1).coerceIn(1, n)
                val jobs = repo.queueNow().filter { (it.torrentId to it.fileId) in keys }
                // Several jobs keep their order: placed from the last one up.
                jobs.asReversed().forEach { repo.moveTo(it.torrentId, it.fileId, target) }
                if (jobs.isNotEmpty()) changed(c, "moved ${what(jobs, jobs.size)} to #$target")
                Reply(r.id, true, null)
            }
            Op.CLEAR_COMPLETED -> queueLock.withLock {
                val done = repo.queueNow().filter { it.job == JobState.Completed }
                repo.dequeue(done.mapTo(HashSet()) { it.torrentId to it.fileId })
                if (done.isNotEmpty()) changed(c, "cleared ${done.size} completed job(s)")
                Reply(r.id, true, "Cleared ${done.size} completed")
            }
            Op.SPEED_CAP -> {
                val v = (r.value ?: 0).coerceAtLeast(0)
                graph.speedCap.set(v)
                changed(c, if (v > 0) "set the speed limit to ${formatBytes(v)}/s" else "turned the speed limit off")
                Reply(r.id, true, null)
            }
            Op.LIBRARY -> {
                val t = repo.torrents.first().sortedByDescending { it.createdAt ?: 0 }
                Reply(r.id, true, torrents = t.map { TorrentRow(it.id, it.name, it.size, it.createdAt, it.fileCount) })
            }
            Op.FILES -> {
                val tid = r.torrent ?: return Reply(r.id, false, "No torrent")
                val queued = repo.queueNow().mapTo(HashSet()) { it.torrentId to it.fileId }
                val files = repo.filesNow().filter { it.torrentId == tid }.sortedBy { it.path }
                Reply(r.id, true, files = files.map { FileRow(it.torrentId, it.fileId, it.path, it.size, (it.torrentId to it.fileId) in queued) })
            }
            Op.ADD -> queueLock.withLock {
                val tid = r.torrent ?: return@withLock Reply(r.id, false, "No torrent")
                val wanted = r.files.orEmpty().toSet()
                val have = repo.queueNow().mapTo(HashSet()) { it.torrentId to it.fileId }
                val add = repo.filesNow().filter { it.torrentId == tid && it.fileId in wanted && (tid to it.fileId) !in have }.sortedBy { it.path }
                val default = graph.profiles.destination.first()
                val moved = DownloadAgain.message(repo.enqueueToDownload(add.map { QueueItemEntity(it.torrentId, it.fileId, 0, it.path, it.size) }, default), default)
                if (add.isNotEmpty()) changed(c, "queued ${add.size} file(s) (${formatBytes(add.sumOf { it.size })})")
                Reply(r.id, true, if (add.isEmpty()) "Already queued" else listOfNotNull("Queued ${add.size} file(s) on ${store.deviceName.value}", moved).joinToString(". "))
            }
            Op.REFRESH -> {
                val res = repo.refresh(bypassCache = false) { _, _ -> }
                changed(c, "refreshed the library")
                Reply(r.id, true, res.summary)
            }
            Op.LOG -> {
                val text = AppLog.lines().joinToString("\n")
                Reply(r.id, true, log = if (text.length > LOG_CHARS) text.takeLast(LOG_CHARS) else text)
            }
            Op.LOG_LEVEL -> {
                AppLog.level = LogLevel.of(r.text)
                infoTick.update { it + 1 }
                changed(c, "set the log level to ${AppLog.level.label}")
                Reply(r.id, true, null)
            }
            Op.POWER -> {
                val recs = graph.powerMonitor.records()
                Reply(r.id, true, log = recs.joinToString("\n") { PowerMonitor.summary(it) })
            }
            Op.SAVER -> {
                val on = r.text == "on"
                graph.power.setSaver(on)
                changed(c, if (on) "turned battery saver on" else "turned battery saver off")
                Reply(r.id, true, if (on) "Battery saver on, on ${store.deviceName.value}" else "Battery saver off, on ${store.deviceName.value}")
            }
            Op.SELF_CHECK -> {
                val checks = app.softfog.tbdm.diag.SelfChecks(context, graph)
                // Only fixes that need no screen can be applied from another device.
                val fix = r.text?.let { t -> app.softfog.tbdm.diag.FixKind.entries.firstOrNull { it.name == t } }
                val said = when {
                    r.text == null -> null
                    fix == null || !fix.headless -> "That fix opens on ${store.deviceName.value} itself"
                    else -> checks.fix(fix).also { changed(c, "applied the self-check fix ${fix.label}") }
                }
                // One check at a time ([Req.setting]) lets the device show each result as it is found.
                Reply(r.id, true, said, checks = checks.run(only = r.setting))
            }
            Op.SETTING -> setSetting(c, r, repo)
            Op.ACT -> {
                val a = r.act ?: return Reply(r.id, false, "No action")
                val ctl = c.controller ?: return Reply(r.id, false, "${store.deviceName.value} is still getting ready; try again")
                ctl.run(r.id, a, c.name)
            }
            Op.DIRS -> dirs(r)
            Op.GUEST_ADD -> guestAdd(c, r, repo)
            Op.LINKS -> links(c, r, repo)
            else -> Reply(r.id, false, "Unknown request ${r.op}; update TBxDM on both devices")
        }
    }

    /** Can the run ask [fp] for a link now (D-122)? It is attached on protocol 5 or later. */
    fun canAsk(fp: String): Boolean = conns[fp]?.let { it.proto >= GUEST_PROTOCOL && it.role != Role.Viewer } == true

    /** Links the run waits for, by job. */
    private val linkWaiters = ConcurrentHashMap<Pair<Long, Long>, CompletableDeferred<String>>()

    /** Asks the device that added [item] for a fresh link and waits up to 45 s (D-122). */
    suspend fun askLink(fp: String, item: QueueItemEntity): String? {
        val c = conns[fp]?.takeIf { it.proto >= GUEST_PROTOCOL } ?: return null
        val key = item.torrentId to item.fileId
        val d = linkWaiters.getOrPut(key) { CompletableDeferred() }
        if (!c.link.trySend(NeedLinks(listOf(JobKey(item.torrentId, item.fileId))))) { linkWaiters.remove(key, d); return null }
        AppLog.i("Remote") { "Asked ${c.name} for a fresh link" }
        return withTimeoutOrNull(45_000) { d.await() }.also { linkWaiters.remove(key, d) }
    }

    /** On attach, asks a device for fresh links of its next few jobs whose links expired (D-122), so the run can go on after it leaves. */
    private suspend fun askStaleLinks(c: Conn) {
        val repo = repo.value ?: return
        val stale = repo.queueNow().filter { it.owner == c.fp && it.job.pending && !app.softfog.tbdm.data.GuestMeta.of(it.guest).fresh() }.take(5)
        if (stale.isEmpty()) return
        AppLog.i("Remote") { "Asking ${c.name} for ${stale.size} fresh link(s)" }
        c.link.trySend(NeedLinks(stale.map { JobKey(it.torrentId, it.fileId) }))
    }

    /**
     * Jobs from the device's own accounts (D-122): links, never keys; a private job arrives without
     * names, with the data key (sealed here by Keystore at once) and the trailer its device built.
     */
    private suspend fun guestAdd(c: Conn, r: Req, repo: LibraryRepository): Reply = queueLock.withLock {
        val jobs = r.jobs.orEmpty()
        if (jobs.isEmpty() || jobs.size > 5000) return@withLock Reply(r.id, false, "Nothing to add")
        val host = store.deviceName.value
        val have = repo.queueNow().associateBy { it.torrentId to it.fileId }
        val now = System.currentTimeMillis()
        val date = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString()
        val rnd = java.security.SecureRandom()
        val add = ArrayList<QueueItemEntity>()
        var taken = 0
        var bad = 0
        for (j in jobs) {
            val existing = have[j.torrent to j.file]
            if (existing != null) { if (existing.owner != c.fp) taken++; continue }
            if (j.link.isBlank() || j.size < 0 || !j.link.startsWith("https://")) { bad++; continue }
            val meta = if (j.private) {
                val key = runCatching { java.util.Base64.getDecoder().decode(j.key) }.getOrNull()
                val id = j.id?.takeIf { it.length == PrivateBlob.ID_BYTES * 2 && it.all { ch -> ch in "0123456789abcdef" } }
                val trailerOk = runCatching { java.util.Base64.getDecoder().decode(j.trailer).size in 1..65536 }.getOrDefault(false)
                if (key == null || key.size != 32 || id == null || !trailerOk) { bad++; continue }
                val random = ByteArray(3).also(rnd::nextBytes).joinToString("") { "%02x".format(it) }
                app.softfog.tbdm.data.GuestMeta(j.link, now, graph.guestJobs.sealKey(key), id, PrivateBlob.fileName(c.name, date, random), j.trailer)
            } else app.softfog.tbdm.data.GuestMeta(j.link, now)
            val path = if (j.private) "Private · ${c.name}" else safePath(j.path) ?: "${j.torrent}/${j.file}"
            add += QueueItemEntity(j.torrent, j.file, 0, path, j.size, owner = c.fp, ownerName = c.name, private = j.private, guest = meta.encode())
        }
        repo.enqueue(add)
        if (add.isNotEmpty()) {
            val priv = add.count { it.private }
            changed(c, "queued ${add.size} file(s) of its own (${formatBytes(add.sumOf { it.size })})" + if (priv > 0) ", $priv private" else "")
        }
        val notes = listOfNotNull(
            taken.takeIf { it > 0 }?.let { "$it already queued by someone else" },
            bad.takeIf { it > 0 }?.let { "$it couldn't be read" },
        ).joinToString("; ")
        Reply(r.id, add.isNotEmpty(), (if (add.isEmpty()) "Nothing new to queue on $host" else "Queued ${add.size} file(s) on $host") + if (notes.isNotEmpty()) " ($notes)" else "")
    }

    /** A path from another device, kept below its folder: no absolute paths, no "..". */
    private fun safePath(p: String?): String? = p?.split('/')?.filter { it.isNotBlank() && it != "." }?.map { if (it == "..") "_" else PrivateBlob.safe(it).ifBlank { "_" } }
        ?.takeIf { it.isNotEmpty() }?.joinToString("/")

    /** Fresh links the device sent after [NeedLinks] (D-122); jobs waiting for it can go. */
    private suspend fun links(c: Conn, r: Req, repo: LibraryRepository): Reply {
        val now = System.currentTimeMillis()
        val queue = repo.queueNow().associateBy { it.torrentId to it.fileId }
        var n = 0
        var waited = false
        for (l in r.links.orEmpty()) {
            val job = queue[l.torrent to l.file]?.takeIf { it.owner == c.fp } ?: continue
            if (!l.link.startsWith("https://")) continue
            repo.setGuest(l.torrent, l.file, app.softfog.tbdm.data.GuestMeta.of(job.guest).copy(link = l.link, linkAt = now).encode())
            linkWaiters.remove(l.torrent to l.file)?.complete(l.link)
            if (job.job.pending && job.reason?.startsWith("Waiting for") == true) waited = true
            n++
        }
        if (n > 0) AppLog.i("Remote") { "${c.name} sent $n fresh link(s)" }
        // A run that ended with jobs waiting for this device goes on now (D-122, "it resumes when that device attaches"),
        // but only a run that ended in this process: after an app restart, the user starts downloads (D-144).
        val s = graph.downloads.state.value
        if (waited && s.ended && !s.running && !s.paused) {
            AppLog.i("Remote") { "Jobs that waited for ${c.name} can go: starting downloads" }
            DownloadService.start(context)
        }
        return Reply(r.id, true, null)
    }

    private fun what(jobs: List<QueueItemEntity>, n: Int) = if (n == 1 && jobs.size == 1) jobs.first().path.substringAfterLast('/') else "$n job(s)"

    private fun QueueItemEntity.toRemote() = RemoteJob(torrentId, fileId, position, path, size, state, reason, bytesOnDisk, changedAt, owner, ownerName)

    private fun RunState.toRemote() = RemoteRun(
        running, paused, index, count, current?.let { JobKey(it.torrentId, it.fileId) }, current?.path,
        done, total, bytesPerSecond, etaSeconds, message, finished, problems.size,
        waiting?.text, waiting?.untilEpochMillis,
    )

    companion object {
        const val LOG_CHARS = 100_000
    }
}

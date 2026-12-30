package app.softfog.tbdm.remote

import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.log.AppLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.cert.CertificateException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocket

/** Where an attached session's connection stands, for the session strip (spec 18-sessions.md). */
sealed interface ConnState {
    data object Connecting : ConnState
    data class Pairing(val code: String) : ConnState
    data object Connected : ConnState
    data class Reconnecting(val why: String, val inSeconds: Int) : ConnState
    /** Won't retry by itself: refused, removed, another device answering (without a redirect). */
    data class Failed(val why: String) : ConnState
}

/** Another device answered at the host's address (D-135); [seen] is its fingerprint. */
private class OtherDevice(val seen: String) : CertificateException("another device answered")
private class Refused(message: String) : Exception(message)

/**
 * The attaching side of a session (spec 18-sessions.md): one connection to [peer], reconnecting
 * by itself while open, keeping the host's last queue, run and info so the screen shows them
 * even while the connection is down.
 */
class RemoteClient(
    initial: Peer,
    private val store: PeerStore,
    private val discovery: Discovery,
    private val context: android.content.Context,
    /** Another device answered at this host's address (D-135): its fingerprint. Null: fail instead. */
    private val onOtherDevice: ((from: Peer, seen: String) -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    @Volatile private var link: Link? = null
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<Reply>>()

    private val _peer = MutableStateFlow(initial)
    val peer: StateFlow<Peer> = _peer.asStateFlow()
    private val _state = MutableStateFlow<ConnState>(ConnState.Connecting)
    val state: StateFlow<ConnState> = _state.asStateFlow()
    private val _queue = MutableStateFlow<List<RemoteJob>?>(null)
    val queue: StateFlow<List<RemoteJob>?> = _queue.asStateFlow()
    private val _run = MutableStateFlow(RemoteRun())
    val run: StateFlow<RemoteRun> = _run.asStateFlow()
    private val _info = MutableStateFlow<HostInfo?>(null)
    val info: StateFlow<HostInfo?> = _info.asStateFlow()
    /** When the last frame arrived (epoch ms), for "last seen". */
    private val _receivedAt = MutableStateFlow<Long?>(null)
    val receivedAt: StateFlow<Long?> = _receivedAt.asStateFlow()
    /** The host's protocol, once welcomed; below [SYNC_PROTOCOL] there is no mirror view. */
    private val _hostProto = MutableStateFlow<Int?>(null)
    val hostProto: StateFlow<Int?> = _hostProto.asStateFlow()
    /** This device's role on the host (D-120), from its last `welcome`. */
    private val _role = MutableStateFlow(initial.role)
    val role: StateFlow<Role> = _role.asStateFlow()
    /** The mirror's profile id (D-111), known once the host's fingerprint is. */
    private val _mirrorId = MutableStateFlow(initial.fp.takeIf { it.isNotEmpty() }?.let(::mirrorIdFor))
    val mirrorId: StateFlow<String?> = _mirrorId.asStateFlow()
    /** The stream groups the open screen needs; sent to the host as `sub`. */
    private val groups = MutableStateFlow(Sync.Group.ALL.toSet())
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val notices: SharedFlow<String> = _notices.asSharedFlow()
    /** The host's side of this session (D-114): moves, adds, Saved checks it runs for this device. */
    private val _control = MutableStateFlow<ControlState?>(null)
    val control: StateFlow<ControlState?> = _control.asStateFlow()
    /**
     * Staged actions (D-124): requests made while not connected that can wait, kept per host
     * (by fingerprint) and sent in order when the connection is back.
     */
    private var outboxFp: String? = null
    private var outboxNow: Outbox? = null
    private val _outbox = MutableStateFlow<List<Staged>>(emptyList())
    val outbox: StateFlow<List<Staged>> = _outbox.asStateFlow()
    private val outboxWatch = MutableStateFlow<Outbox?>(null)

    /** The outbox of the host as known now; null before its fingerprint is (never paired). */
    @Synchronized
    private fun outbox(): Outbox? {
        val fp = _peer.value.fp.takeIf { it.isNotEmpty() } ?: return null
        if (fp != outboxFp) {
            outboxFp = fp
            outboxNow = Outbox(outboxFile(context, fp))
            outboxWatch.value = outboxNow
        }
        return outboxNow
    }

    /** Drops staged changes (the user's Undo, or "Drop unticked" in the review). */
    fun dropStaged(items: List<Staged>) { outbox()?.let { box -> items.forEach(box::remove) } }

    /** Puts dropped changes back (Undo of a drop), oldest first. */
    fun restoreStaged(items: List<Staged>) { outbox()?.restore(items) }

    /**
     * Sends the staged changes the user chose in the review (D-124), oldest first. Nothing is
     * sent on reconnect by itself: the host may have changed meanwhile, so the user looks first.
     * Each refusal is said, and the rest still go; a lost connection keeps the rest waiting.
     */
    fun sendStaged(items: List<Staged>) {
        val box = outbox() ?: return
        scope.launch {
            var sent = 0
            for (s in items) {
                if (_state.value != ConnState.Connected) break
                val r = request({ s.req.copy(id = it) }, stage = false)
                if (r.id == -1 && !r.ok) break // the connection went again: keep the rest for next time
                box.remove(s)
                if (r.ok) sent++
                else _notices.tryEmit("${_peer.value.display} didn't do \"${Staging.describe(s.req)}\": ${r.message ?: r.ask ?: "refused"}")
            }
            if (sent > 0) _notices.tryEmit("Sent $sent waiting change${if (sent == 1) "" else "s"} to ${_peer.value.display}")
        }
    }

    /** Changes the host made for this device that can be undone. */
    private val _undos = MutableSharedFlow<UndoFrame>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val undos: SharedFlow<UndoFrame> = _undos.asSharedFlow()

    init {
        scope.launch { outboxWatch.collectLatest { box -> box?.items?.collect { _outbox.value = it } ?: run { _outbox.value = emptyList() } } }
        outbox()
    }

    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch { connectLoop() }
    }

    /** Reconnect now (Refresh, or after a failure the user wants to retry). */
    fun reconnect() {
        loop?.cancel()
        link?.close()
        _state.value = ConnState.Connecting
        loop = scope.launch { connectLoop() }
    }

    fun close() {
        link?.close()
        scope.cancel()
        pending.values.forEach { it.cancel() }
    }

    private suspend fun connectLoop() {
        var backoff = 2
        while (scope.isActive) {
            try {
                session { backoff = 2 }
                _state.value = ConnState.Reconnecting("Connection closed", backoff)
            } catch (e: Exception) {
                val root = generateSequence<Throwable>(e) { it.cause }.toList()
                when {
                    root.any { it is OtherDevice } -> {
                        val seen = root.firstNotNullOf { it as? OtherDevice }.seen
                        val from = _peer.value
                        AppLog.i("Remote") { "Another device answered at ${from.address} for ${from.display}: ${seen.take(16)}" }
                        val redirect = onOtherDevice
                        if (redirect != null) { redirect(from, seen); return }
                        fail("Another device answers at ${from.address} now, not ${from.display}. Add it from Sessions to pair it")
                        return
                    }
                    e is Refused -> { fail(e.message ?: "Refused"); return }
                    else -> {
                        AppLog.d("Remote") { "Connection to ${_peer.value.address}: ${e.message}" }
                        _state.value = ConnState.Reconnecting(e.message ?: e.toString(), backoff)
                    }
                }
            } finally {
                link?.close()
                link = null
                pending.values.forEach { it.complete(Reply(-1, false, "Connection lost")) }
                pending.clear()
            }
            delay(backoff * 1000L)
            backoff = (backoff * 2).coerceAtMost(30)
            _state.value = ConnState.Connecting
        }
    }

    private fun fail(why: String) {
        AppLog.i("Remote") { "Session ${_peer.value.display}: $why" }
        _state.value = ConnState.Failed(why)
    }

    /** One connection, from connect to close. [onConnected] resets the backoff. */
    private suspend fun session(onConnected: () -> Unit) = withContext(Dispatchers.IO) {
        val p = _peer.value
        _state.value = ConnState.Connecting
        val plain = discovery.connect(p.address, p.port, 8_000)
        val ctx = DeviceIdentity.tlsContext { fp -> if (HostMatch.isElsewhere(store.peers.value, p, fp)) throw OtherDevice(fp) }
        val sock = ctx.socketFactory.createSocket(plain, p.address, p.port, true) as SSLSocket
        val l = Link(sock)
        link = l
        sock.soTimeout = 60_000
        sock.startHandshake()
        val hostFp = DeviceIdentity.peerFingerprint(sock)
        l.send(Hello(store.deviceName.value, AppInfo.APP_VERSION))
        val first = l.receive() ?: throw Exception("Closed before welcome")
        if (first is Bye) throw Refused(first.reason)
        var w: Frame = first
        if (first is Welcome && first.status == Welcome.PAIRING) {
            val commit = first.commit ?: throw Refused("${p.display} runs an older TBxDM: update it to pair")
            val mine = Pairing.nonce()
            l.send(PairNonce(mine))
            val reveal = l.receive() as? PairReveal ?: throw Refused("Pairing with ${p.display} stopped")
            // A reveal that doesn't match the commitment means something in between changed it.
            if (!Pairing.validNonce(reveal.nonce) || Pairing.commit(reveal.nonce) != commit) throw Refused("Pairing check failed: the answer didn't match what ${p.display} promised. Someone may be in between; try again.")
            val code = Pairing.code(DeviceIdentity.fingerprint, hostFp, reveal.nonce, mine)
            _state.value = ConnState.Pairing(code)
            val hostName = first.name
            AppLog.i("Remote") { "Pairing with $hostName at ${p.address}, code $code" }
            sock.soTimeout = 150_000
            val next = l.receive() ?: throw Refused("${p.display} closed the connection while pairing")
            if (next is Bye) throw Refused(next.reason)
            w = next
            sock.soTimeout = 60_000
        }
        val welcome = w as? Welcome
        if (welcome == null || welcome.status != Welcome.OK) throw Exception("Unexpected answer from ${p.address}")
        val now = PeerStore.now()
        _hostProto.value = welcome.proto
        val role = Role.of(welcome.role)
        val roleChanged = role != _peer.value.role && _peer.value.fp == hostFp
        _role.value = role
        _mirrorId.value = mirrorIdFor(hostFp)
        val updated = _peer.value.copy(fp = hostFp, advertised = welcome.name, lastSeen = now, lastIp = p.address, pairedAt = _peer.value.pairedAt ?: now, role = role)
        _peer.value = updated
        store.upsert(updated)
        _state.value = ConnState.Connected
        onConnected()
        outbox()
        AppLog.i("Remote") { "Attached to ${updated.display} at ${p.address}:${p.port}" }
        val pinger = scope.launch { while (true) { delay(20_000); if (!l.trySend(Ping)) break } }
        val db = if (welcome.proto >= SYNC_PROTOCOL) app.softfog.tbdm.data.LibraryDb.open(context, mirrorIdFor(hostFp)) else null
        // A new role sees other things (D-120): what the mirror holds from the old one goes, and the host sends again what the new one may see.
        if (roleChanged && db != null) {
            AppLog.i("Remote") { "Role on ${welcome.name} is now ${role.label}; clearing its synced copy" }
            runCatching { Sync.clearAll(db) }.onFailure { e -> AppLog.e("Remote", e) { "Couldn't clear the synced copy" } }
        }
        val subs = db?.let { d -> scope.launch { groups.collect { g -> l.trySend(Sub(g.toList(), versions(d))) } } }
        try {
            while (true) {
                val f = l.receive() ?: break
                _receivedAt.value = System.currentTimeMillis()
                when (f) {
                    is QueueFrame -> {
                        _queue.value = f.jobs
                        // What the host no longer queues is forgotten here too (D-122).
                        val mine = f.jobs.filter { it.owner == DeviceIdentity.fingerprint }.mapTo(HashSet()) { it.torrent to it.file }
                        runCatching { graph.sentJobs.keepOnly(hostFp, mine) }
                    }
                    is Rows -> if (db != null) {
                        runCatching { Sync.applyTo(db, f) { stream, row -> ownName(hostFp, stream, row) } }.onFailure { e -> AppLog.e("Remote", e) { "Sync of ${f.stream} failed" } }
                    }
                    is NeedLinks -> scope.launch { sendLinks(l, hostFp, f.keys) }
                    is RunFrame -> _run.value = f.run
                    is InfoFrame -> _info.value = f.info
                    is Reply -> pending.remove(f.id)?.complete(f)
                    is Notice -> _notices.tryEmit(f.text)
                    is ControlFrame -> _control.value = f.state
                    is UndoFrame -> _undos.tryEmit(f)
                    is Bye -> {
                        if ("removed" in f.reason || "refused" in f.reason) throw Refused(f.reason)
                        _notices.tryEmit(f.reason)
                        break
                    }
                    else -> Unit
                }
            }
        } finally {
            pinger.cancel()
            subs?.cancel()
            store.upsert(_peer.value.copy(lastSeen = PeerStore.now()))
        }
    }

    private val graph get() = (context.applicationContext as app.softfog.tbdm.TbdmApp).graph

    /** This device's own jobs on the host show their real names here, private ones included (D-122). */
    private fun ownName(hostFp: String, stream: String, row: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
        if (stream != "queue") return row
        val owner = (row["owner"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        if (owner != DeviceIdentity.fingerprint) return row
        val t = (row["torrentId"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: return row
        val f = (row["fileId"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: return row
        val sent = graph.sentJobs.find(hostFp, t, f) ?: return row
        return kotlinx.serialization.json.JsonObject(row.toMutableMap().apply {
            put("path", kotlinx.serialization.json.JsonPrimitive(if (sent.private) "${PrivateBlob.MARK} ${sent.name}" else sent.name))
        })
    }

    /** The host asks for fresh links of this device's jobs (D-122): resolved here with this device's own key, which never leaves it. */
    private suspend fun sendLinks(l: Link, hostFp: String, keys: List<JobKey>) {
        val links = keys.mapNotNull { k ->
            val sent = graph.sentJobs.find(hostFp, k.torrent, k.file) ?: return@mapNotNull null
            val repo = graph.profiles.profiles.first().firstOrNull { it.id == sent.account }?.let { graph.library(it) } ?: return@mapNotNull null
            runCatching { GuestLink(k.torrent, k.file, repo.downloadUrl(k.torrent, k.file)) }
                .onFailure { e -> AppLog.e("Remote", e) { "Couldn't get a link for ${_peer.value.display}: ${e.message}" } }.getOrNull()
        }
        if (links.isEmpty()) return
        AppLog.i("Remote") { "Sent ${links.size} fresh link(s) to ${_peer.value.display}" }
        val id = nextId.getAndIncrement()
        l.trySend(Req(id, Op.LINKS, links = links))
    }

    /** Adds jobs from this device's own accounts to the host (D-122). */
    suspend fun guestAdd(jobs: List<GuestJob>): Reply {
        val proto = _hostProto.value
        if (proto != null && proto < GUEST_PROTOCOL) return Reply(-1, false, "Update TBxDM on ${_peer.value.display} to queue your own files there")
        return request({ Req(it, Op.GUEST_ADD, jobs = jobs) }, 60_000)
    }

    /** The stream groups the open screen needs (D-111); core is always sent. */
    fun want(g: Set<String>) { groups.value = g + Sync.Group.CORE }

    private suspend fun versions(db: app.softfog.tbdm.data.LibraryDb): Map<String, String> =
        Sync.streams.mapNotNull { s -> db.dao().metaNow(Sync.versionKey(s.id))?.let { s.id to it } }.toMap()

    /**
     * Sends a request and waits for its reply; a reply with ok=false says why. While not connected,
     * a stageable request goes to the outbox when [stage] (D-124).
     */
    suspend fun request(r: (id: Int) -> Req, timeoutMs: Long = 30_000, stage: Boolean = true): Reply {
        val l = link
        if (l == null || _state.value != ConnState.Connected) {
            // Not connected (D-124): an intent the host can check later waits in the outbox; the rest need the host now.
            val staged = r(0)
            val box = outbox()
            return if (stage && box != null && Staging.stageable(staged) && Roles.allows(_role.value, staged)) {
                box.add(staged, java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString())
                Reply(-1, true, "Waiting for ${_peer.value.display}: you review it before it's sent")
            } else Reply(-1, false, "Needs ${_peer.value.display} connected")
        }
        val id = nextId.getAndIncrement()
        val req = r(id)
        // The host checks the role too; checking here says why at once (D-120).
        if (!Roles.allows(_role.value, req)) return Reply(id, false, Roles.refusal(_role.value, _peer.value.display))
        val d = CompletableDeferred<Reply>()
        pending[id] = d
        val sent = withContext(Dispatchers.IO) { l.trySend(req) }
        if (!sent) { pending.remove(id); return Reply(id, false, "Not connected to ${_peer.value.display}") }
        return withTimeoutOrNull(timeoutMs) { d.await() } ?: Reply(id, false, "${_peer.value.display} didn't answer").also { pending.remove(id) }
    }

    suspend fun op(op: String, keys: List<JobKey>? = null, position: Int? = null, value: Long? = null, text: String? = null, torrent: Long? = null, files: List<Long>? = null, confirm: Boolean = false, setting: String? = null, timeoutMs: Long = 30_000) =
        request({ Req(it, op, keys, torrent, files, position, value, text, confirm, setting) }, timeoutMs)

    /**
     * Runs [a] in the host's session controller (D-114). Hosts before 0.7.1 don't know it: the
     * answer says to update. Adding torrents and moving files can take a while, hence the timeout.
     */
    suspend fun act(a: Act, timeoutMs: Long = 120_000): Reply {
        val proto = _hostProto.value
        if (proto != null && proto < CONTROL_PROTOCOL) return Reply(-1, false, "Update TBxDM on ${_peer.value.display} to do this from here")
        return request({ Req(it, Op.ACT, act = a) }, timeoutMs)
    }

    /** The folders in [path] on the host, or its storage roots when null (D-114). */
    suspend fun dirs(path: String?): Reply = request({ Req(it, Op.DIRS, text = path) })

    /** Changes one of the host's session settings (D-109); the host answers with ok and why not. */
    suspend fun setSetting(id: String, value: String) = request({ Req(it, Op.SETTING, text = value, setting = id) })

    /** Checks for, starts ([HostUpdate.INSTALL] + tag) or cancels the host's update (D-116). */
    suspend fun update(text: String) = request({ Req(it, Op.UPDATE, text = text) })

    companion object {
        /** Where a host's staged changes are kept (D-124): app-private, beside its mirror. */
        fun outboxFile(context: android.content.Context, fp: String) = java.io.File(context.filesDir, "outbox-${fp.take(16).lowercase()}.json")

        /** The mirror database's profile id for a host fingerprint (D-111). */
        fun mirrorIdFor(fp: String) = "remote-" + fp.take(16).lowercase()

        /** Asks [address]:[port] for its name without pairing (the network scan). Null if it isn't a TBxDM. */
        suspend fun probe(store: PeerStore, discovery: Discovery, address: String, port: Int): String? = withContext(Dispatchers.IO) {
            runCatching {
                val plain = discovery.connect(address, port, 2_000)
                val sock = DeviceIdentity.tlsContext { }.socketFactory.createSocket(plain, address, port, true) as SSLSocket
                Link(sock).use { l ->
                    sock.soTimeout = 4_000
                    sock.startHandshake()
                    l.send(Hello(store.deviceName.value, AppInfo.APP_VERSION, probe = true))
                    (l.receive() as? Welcome)?.name
                }
            }.getOrNull()
        }
    }
}

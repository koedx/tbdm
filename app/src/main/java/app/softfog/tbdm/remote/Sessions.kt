package app.softfog.tbdm.remote

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which session the app shows (spec 18-sessions.md, Sessions drawer): this device's (null) or an
 * attached host's. This device's own session keeps running either way.
 */
class Sessions(context: Context, private val store: PeerStore) {
    private val appContext = context.applicationContext
    val discovery = Discovery(context.applicationContext)
    private val _current = MutableStateFlow<RemoteClient?>(null)
    val current: StateFlow<RemoteClient?> = _current.asStateFlow()
    /** The open remote session's peer id (the drawer's highlight), null for this device. */
    private val _currentId = MutableStateFlow<String?>(null)
    val currentId: StateFlow<String?> = _currentId.asStateFlow()

    fun open(peer: Peer) {
        val now = _current.value
        if (now != null && now.peer.value.id == peer.id) { now.reconnect(); return }
        now?.close()
        _current.value = RemoteClient(peer, store, discovery, appContext, onOtherDevice = ::otherDevice).also { it.start() }
        _currentId.value = peer.id
    }

    /**
     * Another device answered at [from]'s address (D-135): open the entry with its key (paired
     * before, now at this address) or an unpaired entry there, which pairs it. [from] stays as it
     * is (that device may come back), unless it was an unpaired entry that reached a known device.
     */
    private fun otherDevice(from: Peer, seen: String) {
        val to = HostMatch.redirect(store.peers.value, from, seen)
        store.upsert(to)
        if (from.fp.isEmpty() && from.pairedAt == null) store.remove(from.id)
        if (_currentId.value == from.id || _current.value?.peer?.value?.id == from.id) open(to)
    }

    /** Back to this device's own session. */
    fun openLocal() {
        _current.value?.close()
        _current.value = null
        _currentId.value = null
    }

    /** Remembers a host by address and opens it (pairing happens on the first connection). */
    fun add(address: String, port: Int, name: String? = null): Peer {
        val existing = store.peers.value.firstOrNull { it.kind == Peer.Kind.Host && it.address == address && it.port == port }
        val p = existing ?: Peer(Peer.Kind.Host, advertised = name ?: "", address = address, port = port).also { store.upsert(it) }
        open(p)
        return p
    }

    fun forget(peer: Peer) {
        if (_current.value?.peer?.value?.id == peer.id) openLocal()
        store.remove(peer.id)
        // Its mirror goes with it (D-111).
        if (peer.fp.isNotEmpty()) app.softfog.tbdm.data.LibraryDb.delete(appContext, RemoteClient.mirrorIdFor(peer.fp))
        // And its staged changes (D-124).
        if (peer.fp.isNotEmpty()) RemoteClient.outboxFile(appContext, peer.fp).delete()
    }
}

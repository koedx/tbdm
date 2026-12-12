package app.softfog.tbdm.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import app.softfog.tbdm.log.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * Whether the device can reach the internet, from Android's own network events (D-104, spec
 * 08-downloads.md, Offline). No polling: Android calls back when the default network appears,
 * changes or goes, so waiting for a connection costs nothing.
 *
 * Online = the default network has INTERNET and VALIDATED (Android has checked it really reaches
 * the internet). That catches Bluetooth tethering that stays connected while the phone sharing
 * it has no mobile data. Requests are evidence too: one that gets an answer marks the device
 * online whatever the callback last said, because Android's view can lag.
 */
class NetworkMonitor(context: Context) {
    enum class Status { Online, Limited, Offline }

    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val _status = MutableStateFlow(read())

    /** Online, Limited (a network without verified internet), or Offline (no network). */
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _changes = MutableStateFlow(0)

    /** Counts network changes (a network came, went or changed): a sign a skipped download may work now. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    val online: Boolean get() = _status.value == Status.Online

    init {
        runCatching {
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = changed("available")
                override fun onLost(network: Network) = changed("lost")
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = changed(null)
            })
        }.onFailure { e -> AppLog.e("Network", e) { "Couldn't listen for network changes; assuming online" } }
    }

    private fun changed(event: String?) {
        val now = read()
        val before = _status.value
        if (now != before || event != null) {
            _status.value = now
            _changes.update { it + 1 }
            if (now != before) AppLog.i("Network") { "Network ${event ?: "changed"}: $before -> $now" }
        }
    }

    /** A request got an answer: the internet works, whatever Android last said. */
    fun reportReachable() {
        if (_status.value != Status.Online) {
            AppLog.i("Network") { "A request got through: online" }
            _status.value = Status.Online
            _changes.update { it + 1 }
        }
    }

    /** Suspends until Android reports a verified connection (or a request gets through). */
    suspend fun awaitOnline() { status.first { it == Status.Online } }

    private fun read(): Status {
        val c = cm ?: return Status.Online
        val caps = runCatching { c.getNetworkCapabilities(c.activeNetwork) }.getOrNull() ?: return Status.Offline
        return when {
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> Status.Offline
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> Status.Online
            else -> Status.Limited
        }
    }
}

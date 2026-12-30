package app.softfog.tbdm.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import app.softfog.tbdm.log.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** A local network, not a VPN: its own IPv4 address, prefix and gateway. */
data class LanInfo(val network: Network, val name: String, val address: String, val prefix: Int, val gateway: String?)

/**
 * Finding hosts without mDNS (spec 18-sessions.md, D-076): gateways of non-VPN networks, a /24
 * scan, and sockets bound to the network that holds the host's address, so a VPN like
 * SocksDroid on this device doesn't swallow LAN traffic where it allows bypass.
 */
class Discovery(context: Context) {
    companion object {
        /** This device's own local addresses with their interface ("192.168.44.1 (bt-pan)"), without mobile data and VPNs: how a device that shares its internet is reached. */
        fun sharedAddresses(): List<String> = runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().toList()
                .filter { i -> i.isUp && !i.isLoopback && !i.isPointToPoint && NOT_LOCAL.none { i.name.startsWith(it) } }
                .flatMap { i -> i.inetAddresses.toList().filter { it is Inet4Address && it.isSiteLocalAddress }.map { "${it.hostAddress} (${i.name})" } }
        }.getOrDefault(emptyList())

        private val NOT_LOCAL = listOf("rmnet", "ccmni", "tun", "ppp", "dummy", "v4-")
    }

    private val cm = context.getSystemService(ConnectivityManager::class.java)

    @Suppress("DEPRECATION")  // allNetworks: the only way on API 29 to see every network, not just the default.
    fun lans(): List<LanInfo> = runCatching {
        cm.allNetworks.mapNotNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            val lp = cm.getLinkProperties(n) ?: return@mapNotNull null
            val v4 = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return@mapNotNull null
            val gw = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
            val kind = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "Bluetooth"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
                else -> "Network"
            }
            LanInfo(n, lp.interfaceName?.let { "$kind ($it)" } ?: kind, v4.address.hostAddress ?: return@mapNotNull null, v4.prefixLength, gw)
        }.filter { !it.name.startsWith("Mobile") }
    }.getOrElse { e -> AppLog.e("Remote", e) { "Couldn't list networks: ${e.message}" }; emptyList() }

    /** The non-VPN network whose /24 holds [host], if any. */
    private fun networkFor(host: String): Network? {
        val ip = runCatching { InetAddress.getByName(host) }.getOrNull() as? Inet4Address ?: return null
        val prefix = ip.hostAddress?.substringBeforeLast('.') ?: return null
        return lans().firstOrNull { it.address.substringBeforeLast('.') == prefix }?.network
    }

    /** A plain TCP socket to [host]:[port], through the LAN that holds it where possible. */
    fun connect(host: String, port: Int, timeoutMs: Int): Socket {
        val net = networkFor(host)
        // Binding a socket to the LAN fails at once (EPERM) while a VPN such as SocksDroid is on and
        // doesn't allow apps to bypass it (D-136): fall through to the default route, as for a failed connect.
        val bound = net?.let { n ->
            runCatching { n.socketFactory.createSocket() }.onFailure { e ->
                AppLog.i("Remote") { "Can't bind to the LAN for $host (${e.message}): a VPN is probably on and doesn't allow bypass; using the default route" }
            }.getOrNull()
        }
        val s = bound ?: Socket()
        try {
            s.connect(InetSocketAddress(host, port), timeoutMs)
        } catch (e: Exception) {
            runCatching { s.close() }
            if (bound == null) throw e
            // The LAN route failed (a VPN without bypass, for one): try the default route.
            AppLog.d("Remote") { "LAN-bound connect to $host failed (${e.message}); trying the default route" }
            return Socket().apply { connect(InetSocketAddress(host, port), timeoutMs) }
        }
        return s
    }

    /** Addresses on each LAN's /24 with [port] open (32 at a time, [timeoutMs] each). */
    suspend fun scan(port: Int, timeoutMs: Int = 400, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<String> = withContext(Dispatchers.IO) {
        val targets = lans().filter { it.prefix >= 16 }.flatMap { lan -> Subnet.hostsOf24(lan.address).map { it to lan.network } }.distinctBy { it.first }
        val gate = Semaphore(32)
        var done = 0
        coroutineScope {
            targets.map { (host, net) ->
                async {
                    gate.withPermit {
                        val open = runCatching {
                            (net.socketFactory.createSocket()).use { it.connect(InetSocketAddress(host, port), timeoutMs) }
                            true
                        }.getOrDefault(false)
                        synchronized(this@Discovery) { done++; onProgress(done, targets.size) }
                        host.takeIf { open }
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }
}

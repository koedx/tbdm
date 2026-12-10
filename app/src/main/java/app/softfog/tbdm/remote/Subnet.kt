package app.softfog.tbdm.remote

/** Address helpers for the network scan (spec 18-sessions.md). Pure. */
object Subnet {
    /** Every host address of the /24 that holds [ipv4] (x.y.z.1 .. x.y.z.254), except [ipv4] itself. */
    fun hostsOf24(ipv4: String): List<String> {
        val parts = ipv4.split('.')
        require(parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) { "Not an IPv4 address: $ipv4" }
        val base = parts.take(3).joinToString(".")
        return (1..254).map { "$base.$it" }.filter { it != ipv4 }
    }

    /** Parses "host", "host:port" or "[v6]:port"; port defaults to [defaultPort]. Null if unusable. */
    fun parseAddress(text: String, defaultPort: Int): Pair<String, Int>? {
        val t = text.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        if (t.startsWith("[")) {
            val end = t.indexOf(']')
            if (end < 0) return null
            val host = t.substring(1, end)
            val rest = t.substring(end + 1)
            val port = if (rest.isEmpty()) defaultPort else rest.removePrefix(":").toIntOrNull() ?: return null
            return if (port in 1..65535) host to port else null
        }
        val colons = t.count { it == ':' }
        if (colons == 1) {
            val host = t.substringBefore(':')
            val port = t.substringAfter(':').toIntOrNull() ?: return null
            return if (host.isNotEmpty() && port in 1..65535) host to port else null
        }
        return t to defaultPort
    }
}

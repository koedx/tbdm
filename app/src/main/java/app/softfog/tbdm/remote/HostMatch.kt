package app.softfog.tbdm.remote

/**
 * Which known host a connection reached (D-135). A device is its key's fingerprint, never its
 * address: a tether gateway such as `192.168.44.1` is whichever phone shares its internet now, so an
 * address is only where to look. When the device answering there isn't the one the entry expected,
 * the session goes to the entry that has its fingerprint (paired before, at any address), or to an
 * unpaired entry at that address, which pairs it.
 */
object HostMatch {
    /** The paired host with fingerprint [fp], if any. */
    fun known(peers: List<Peer>, fp: String): Peer? =
        peers.firstOrNull { it.kind == Peer.Kind.Host && it.fp == fp && it.paired }

    /**
     * True when [seen] answered for [expected] but belongs elsewhere: a paired entry expecting
     * another key, or an unpaired entry reaching a device already paired under another entry.
     */
    fun isElsewhere(peers: List<Peer>, expected: Peer, seen: String): Boolean = when {
        expected.fp.isNotEmpty() -> seen != expected.fp
        else -> known(peers, seen)?.let { it.id != expected.id } == true
    }

    /**
     * The entry to open when [seen] answered at [from]'s address: the paired entry with that key,
     * now at this address; else an unpaired entry at this address (an existing one, or a new one),
     * whose first connection pairs.
     */
    fun redirect(peers: List<Peer>, from: Peer, seen: String): Peer =
        known(peers, seen)?.copy(address = from.address, port = from.port)
            ?: peers.firstOrNull { it.kind == Peer.Kind.Host && it.fp.isEmpty() && it.address == from.address && it.port == from.port }
            ?: Peer(Peer.Kind.Host, address = from.address, port = from.port)
}

package app.softfog.tbdm.data

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * What the Add torrent sheet accepts (spec 10-torrent-management.md): magnet links and bare info
 * hashes (40 hex characters, or 32 base32 characters as some sites print them), any mix, one per
 * line or separated by spaces. Pure functions, so they are unit-tested.
 */
object TorrentInput {
    /** One recognised item: a magnet as given (with its trackers) and its info hash, if it has one. */
    sealed interface Item {
        /** Lowercase hex info hash, or null for a magnet without a BitTorrent v1 hash. */
        val hash: String?
        /** The magnet to send to TorBox. */
        val magnet: String
        /** The name to show before TorBox answers. */
        val label: String

        data class Magnet(override val magnet: String, override val hash: String?, val name: String?) : Item {
            override val label: String get() = name ?: hash ?: "magnet link"
        }

        data class Hash(override val hash: String) : Item {
            override val magnet: String get() = magnetFor(hash, null)
            override val label: String get() = hash
        }
    }

    data class Parsed(val items: List<Item>, val unrecognised: List<String>) {
        val magnets: Int get() = items.count { it is Item.Magnet }
        val hashes: Int get() = items.count { it is Item.Hash }

        /** "2 magnets, 1 hash" for the sheet; empty when nothing was recognised. */
        val summary: String get() = listOfNotNull(
            magnets.takeIf { it > 0 }?.let { "$it magnet" + if (it == 1) "" else "s" },
            hashes.takeIf { it > 0 }?.let { "$it hash" + if (it == 1) "" else "es" },
        ).joinToString(", ")
    }

    private val HEX40 = Regex("^[0-9a-fA-F]{40}$")
    private val BASE32 = Regex("^[A-Za-z2-7]{32}$")

    /**
     * Splits [text] into items. Duplicates (same hash, or same magnet) are kept once, in order.
     * Items are separated by whitespace, but a magnet copied from a web page often holds raw spaces
     * in its name (`dn=The Show 2020&tr=…`): on the same line, words after a magnet that are neither
     * a magnet nor a hash belong to it and are joined back with `%20`, so they aren't reported as
     * "not recognised" (D-121).
     */
    fun parse(text: String): Parsed {
        val tokens = ArrayList<String>()
        for (line in text.lines()) {
            var magnetOpen = false
            for (token in line.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }) {
                val isMagnet = token.startsWith("magnet:?", ignoreCase = true)
                if (magnetOpen && !isMagnet && normaliseHash(token) == null) {
                    val prev = tokens.removeAt(tokens.lastIndex)
                    val glue = if (prev.endsWith('&') || prev.endsWith('=') || token.startsWith('&')) "" else "%20"
                    tokens += prev + glue + token
                    continue
                }
                magnetOpen = isMagnet
                tokens += token
            }
        }
        val items = ArrayList<Item>()
        val bad = ArrayList<String>()
        val seen = HashSet<String>()
        for (token in tokens) {
            val item = when {
                token.startsWith("magnet:?", ignoreCase = true) -> Item.Magnet(token, hashOf(token), nameOf(token))
                else -> normaliseHash(token)?.let { Item.Hash(it) }
            }
            if (item == null) { bad += token; continue }
            if (seen.add(item.hash ?: item.magnet)) items += item
        }
        return Parsed(items, bad)
    }

    /** A bare info hash as lowercase hex, or null if [token] isn't one. */
    fun normaliseHash(token: String): String? = when {
        HEX40.matches(token) -> token.lowercase()
        BASE32.matches(token) -> base32ToHex(token)
        else -> null
    }

    /** The v1 info hash of a magnet (`xt=urn:btih:`), lowercase hex, or null. */
    fun hashOf(magnet: String): String? = params(magnet)
        .filter { it.first.equals("xt", true) || it.first.matches(Regex("(?i)xt\\.\\d+")) }
        .map { it.second }
        .firstOrNull { it.startsWith("urn:btih:", ignoreCase = true) }
        ?.substring("urn:btih:".length)
        ?.let(::normaliseHash)

    /** The display name of a magnet (`dn=`), or null. */
    fun nameOf(magnet: String): String? = params(magnet).firstOrNull { it.first.equals("dn", true) }?.second?.takeIf { it.isNotBlank() }

    /** How many trackers a magnet lists (`tr=`); 0 for one rebuilt from a hash. */
    fun trackers(magnet: String): Int = params(magnet).count { it.first.equals("tr", true) }

    /** A magnet from an info hash alone, with the name when known. TorBox adds it if it has it cached. */
    fun magnetFor(hash: String, name: String?): String =
        "magnet:?xt=urn:btih:${hash.lowercase()}" + (name?.takeIf { it.isNotBlank() }?.let { "&dn=" + URLEncoder.encode(it, "UTF-8").replace("+", "%20") } ?: "")

    private fun params(magnet: String): List<Pair<String, String>> =
        magnet.substringAfter('?', "").split('&').mapNotNull { p ->
            val k = p.substringBefore('=', "")
            if (k.isEmpty()) null else k to runCatching { URLDecoder.decode(p.substringAfter('='), "UTF-8") }.getOrDefault(p.substringAfter('='))
        }

    private fun base32ToHex(s: String): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val out = StringBuilder(40)
        var buffer = 0L
        var bits = 0
        for (c in s.uppercase()) {
            buffer = (buffer shl 5) or alphabet.indexOf(c).toLong()
            bits += 5
            while (bits >= 4) {
                bits -= 4
                out.append("0123456789abcdef"[((buffer shr bits) and 0xF).toInt()])
            }
        }
        return out.toString()
    }
}

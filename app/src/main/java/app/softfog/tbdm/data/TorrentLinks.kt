package app.softfog.tbdm.data

/**
 * What Copy magnet link and Copy hash put on the clipboard for torrents in the library (spec
 * 10-torrent-management.md): one per line, which the Add torrent sheet reads back, so a torrent can
 * be added to another account. Pure functions, so they are unit-tested.
 */
object TorrentLinks {
    /** [lines] to copy, for [found] of the [asked] torrents: one TorBox gave no usable hash for has none. */
    data class Links(val lines: List<String>, val asked: Int) {
        val found: Int get() = lines.size
        val text: String get() = lines.joinToString("\n")

        /** The menu item: "Copy hash", "Copy 3 hashes", "Copy 2 of 3 hashes"; says so when there is nothing to copy. */
        fun label(one: String, many: String): String = when {
            found == 0 -> "Copy $one (none known)"
            asked == 1 -> "Copy $one"
            found < asked -> "Copy $found of $asked $many"
            else -> "Copy $found $many"
        }

        /** What was copied, for the confirmation: "the hash", "3 hashes". */
        fun what(one: String, many: String): String = if (found == 1) "the $one" else "$found $many"
    }

    fun hashes(torrents: List<TorrentEntity>): Links = Links(torrents.mapNotNull(::hash), torrents.size)

    /**
     * Magnet links. [records] are the torrents' records by torrent key: a magnet the torrent was
     * added with keeps its trackers, so it goes first; otherwise one is built from the hash and name.
     */
    fun magnets(torrents: List<TorrentEntity>, records: Map<String, TorrentRecordEntity>): Links = Links(
        torrents.mapNotNull { t ->
            records[SavedPaths.torrentKey(t.hash, t.id)]?.magnet ?: hash(t)?.let { TorrentInput.magnetFor(it, t.name) }
        },
        torrents.size,
    )

    private fun hash(t: TorrentEntity): String? = t.hash?.trim()?.let(TorrentInput::normaliseHash)
}

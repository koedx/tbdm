package app.softfog.tbdm.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TorrentLinksTest {
    private val a = "a".repeat(40)
    private val b = "b".repeat(40)
    private fun torrent(id: Long, hash: String?, name: String = "The Show (2026)") =
        TorrentEntity(id = id, name = name, size = 1, createdAt = null, hash = hash, downloadState = null, downloadFinished = true, fileCount = 1)
    private fun record(hash: String, magnet: String?) =
        TorrentRecordEntity(hash, hash, "N", 1, 1, "2026-01-01T00:00:00Z", TorrentRecordEntity.SOURCE_TBDM, magnet = magnet)

    @Test fun `without a saved magnet it is built from the hash and name`() {
        val l = TorrentLinks.magnets(listOf(torrent(1, a.uppercase())), mapOf(a to record(a, null)))
        assertEquals("magnet:?xt=urn:btih:$a&dn=The%20Show%20%282026%29", l.text)
        assertEquals("Copy magnet link", l.label("magnet link", "magnet links"))
        assertEquals("the magnet link", l.what("magnet link", "magnet links"))
    }

    @Test fun `the magnet it was added with keeps its trackers`() {
        val saved = "magnet:?xt=urn:btih:$a&tr=udp%3A%2F%2Ft.example%3A1337"
        assertEquals(saved, TorrentLinks.magnets(listOf(torrent(1, a)), mapOf(a to record(a, saved))).text)
    }

    @Test fun `several are one per line and the Add sheet reads them back`() {
        val list = listOf(torrent(1, a), torrent(2, b, "Other & more"))
        val hashes = TorrentLinks.hashes(list)
        assertEquals("$a\n$b", hashes.text)
        assertEquals("Copy 2 hashes", hashes.label("hash", "hashes"))
        for (text in listOf(hashes.text, TorrentLinks.magnets(list, emptyMap()).text)) {
            val parsed = TorrentInput.parse(text)
            assertEquals(listOf(a, b), parsed.items.map { it.hash })
            assertEquals(emptyList<String>(), parsed.unrecognised)
        }
        assertEquals("Other & more", TorrentInput.nameOf(TorrentLinks.magnets(list, emptyMap()).lines[1]))
    }

    @Test fun `torrents without a usable hash are counted, not dropped silently`() {
        val some = TorrentLinks.hashes(listOf(torrent(1, a), torrent(2, null), torrent(3, "")))
        assertEquals(a, some.text)
        assertEquals("Copy 1 of 3 hashes", some.label("hash", "hashes"))
        val none = TorrentLinks.magnets(listOf(torrent(2, null)), emptyMap())
        assertEquals(0, none.found)
        assertEquals("Copy magnet link (none known)", none.label("magnet link", "magnet links"))
    }
}

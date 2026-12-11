package app.softfog.tbdm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentRecordsTest {
    private val now = "2026-12-10T22:00:00Z"
    private fun live(key: String, id: Long, created: String? = "2026-12-01T00:00:00Z") =
        RecordSync.Live(key, key, id, "T $key", 100, 2, created, null)

    @Test fun `first sight takes TorBox's added date`() {
        val r = RecordSync.changes(listOf(live("aa", 1)), emptyMap(), now).single()
        assertEquals("2026-12-01T00:00:00Z", r.firstAddedAt)
        assertEquals(TorrentRecordEntity.SOURCE_TORBOX, r.firstAddedSource)
        assertNull(r.archivedAt)
    }

    @Test fun `known torrents keep their first-added date and leave the Archive when back`() {
        val old = TorrentRecordEntity(
            "aa", "aa", "T aa", 100, 2, firstAddedAt = "2024-01-01T00:00:00Z", firstAddedSource = TorrentRecordEntity.SOURCE_TBDM,
            torboxId = 1, archivedAt = "2026-06-01T00:00:00Z", filesJson = TorrentRecordEntity.filesJson(listOf(ArchiveFile("T aa/x", 100))),
        )
        val r = RecordSync.changes(listOf(live("aa", 9, "2026-12-09T00:00:00Z")), mapOf("aa" to old), now).single()
        assertEquals("2024-01-01T00:00:00Z", r.firstAddedAt)
        assertEquals(9L, r.torboxId)
        assertNull(r.archivedAt)
        assertNull(r.filesJson)
    }

    @Test fun `unchanged torrents write nothing`() {
        val first = RecordSync.changes(listOf(live("aa", 1)), emptyMap(), now)
        assertTrue(RecordSync.changes(listOf(live("aa", 1)), first.associateBy { it.torrentKey }, now).isEmpty())
    }

    @Test fun `archive file round trip keeps dates, files and the torrent file`() {
        val r = TorrentRecordEntity(
            "aa", "aa", "Name", 300, 2, "2024-01-01T00:00:00Z", TorrentRecordEntity.SOURCE_TBDM,
            torrentFile = byteArrayOf(100, 1, 2), torrentFileName = "n.torrent", archivedAt = "2026-06-01T00:00:00Z",
            filesJson = TorrentRecordEntity.filesJson(listOf(ArchiveFile("Name/a", 100), ArchiveFile("Name/b", 200))),
        )
        val live = r.copy(torrentKey = "bb", archivedAt = null)
        val doc = ArchiveFileDoc.of(7, now, listOf(r, live))
        assertEquals(1, doc.torrents.size)
        val text = ArchiveFileDoc.JSON.encodeToString(ArchiveFileDoc.serializer(), doc)
        val back = ArchiveFileDoc.JSON.decodeFromString(ArchiveFileDoc.serializer(), text).toRecords().single()
        assertEquals(r, back)
        assertEquals(2, back.files.size)
        assertEquals("magnet:?xt=urn:btih:aa&dn=Name", back.restoreMagnet)
    }
}

package app.softfog.tbdm.storage

import app.softfog.tbdm.data.ArchiveFileDoc
import app.softfog.tbdm.download.QueueBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class BackupFolderTest {
    @get:Rule val tmp = TemporaryFolder()

    private val name = QueueBackup.fileName(7)
    private val oldName = QueueBackup.oldFileName(7)
    private fun copy() = BackupFolder.copies(tmp.root, tmp.root, name).single()

    @Test fun `internal storage first, then the default folder when it is elsewhere`() {
        val card = File("/storage/1234-ABCD/Download/torbox")
        assertEquals(listOf("/int/.tbdm/queue-7.json", "$card/.tbdm/queue-7.json"), BackupFolder.copies(File("/int"), card, name).map { it.path })
        assertEquals(1, BackupFolder.copies(File("/int"), File("/int/x/.."), name).size)
    }

    @Test fun `the old names are the ones 0_7_41 wrote`() {
        assertEquals(File(tmp.root, ".tbdm-queue-7.json"), BackupFolder.oldPlace(copy(), oldName))
        assertEquals("tbdm-archive-7.json", ArchiveFileDoc.oldFileName(7))
        assertEquals("tbdm-archive-local.json", ArchiveFileDoc.oldFileName(null))
        assertEquals(".tbdm-queue-unchecked.json", QueueBackup.oldFileName(null))
    }

    @Test fun `a write replaces the old file, once`() {
        val old = File(tmp.root, oldName).apply { writeText("old") }
        assertEquals(BackupFolder.Written(null, old), BackupFolder.write(PlainBackend, copy(), "new", oldName))
        assertEquals("new", copy().readText())
        assertFalse(old.exists())
        assertEquals(BackupFolder.Written(null, null), BackupFolder.write(PlainBackend, copy(), "newer", oldName))
        assertEquals(listOf(name), File(tmp.root, BackupFolder.DIR).list()!!.toList())
    }

    @Test fun `the old file stays when the new one can't be written or read back`() {
        val old = File(tmp.root, oldName).apply { writeText("old") }
        val noFolder = object : Backend by PlainBackend { override fun mkdirs(dir: File) = throw IOException("no") }
        assertThrows(IOException::class.java) { BackupFolder.write(noFolder, copy(), "new", oldName) }
        assertEquals("old", old.readText())
        val corrupting = object : Backend by PlainBackend {
            override fun replace(from: File, to: File) { from.delete(); to.writeText("half") }
        }
        assertThrows(IOException::class.java) { BackupFolder.write(corrupting, copy(), "new", oldName) }
        assertEquals("old", old.readText())
    }

    @Test fun `an old file that won't go is no failure`() {
        File(tmp.root, oldName).writeText("old")
        val keeping = object : Backend by PlainBackend { override fun delete(file: File): Boolean = throw IOException("no") }
        assertNull(BackupFolder.write(keeping, copy(), "new", oldName).removedOld)
        assertEquals("new", copy().readText())
    }

    @Test fun `removing a copy takes the folder only when it is empty`() {
        BackupFolder.write(PlainBackend, copy(), "q", oldName)
        val other = File(copy().parentFile, "archive-7.json").apply { writeText("a") }
        assertTrue(BackupFolder.remove(PlainBackend, copy()))
        assertTrue(other.exists())
        assertTrue(BackupFolder.remove(PlainBackend, other))
        assertFalse(other.parentFile!!.exists())
    }

    @Test fun `restore takes the newest readable copy, old places included`() {
        fun backup(at: String) = QueueBackup(accountId = 7, writtenAt = at, jobs = emptyList()).encode()
        val old = File(tmp.root, oldName).apply { writeText(backup("2026-12-30T09:00:00Z")) }
        copy().parentFile!!.mkdirs()
        copy().writeText("not json")
        val files = listOf(copy(), BackupFolder.oldPlace(copy(), oldName))
        assertEquals(old, BackupFolder.newest(files, QueueBackup::decode) { it.writtenAt }?.first)
        copy().writeText(backup("2026-12-30T10:00:00Z"))
        assertEquals(copy(), BackupFolder.newest(files, QueueBackup::decode) { it.writtenAt }?.first)
        assertNull(BackupFolder.newest(listOf(File(tmp.root, "none")), QueueBackup::decode) { it.writtenAt })
    }
}

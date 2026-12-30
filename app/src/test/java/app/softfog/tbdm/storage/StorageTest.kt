package app.softfog.tbdm.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class StorageTest {
    @get:Rule val tmp = TemporaryFolder()

    private val primary = File("/storage/emulated/0")
    private val card = GrantedFolder("content://x/tree/1234-ABCD%3ATV", "1234-ABCD:TV", File("/storage/1234-ABCD/TV"))
    private val cardRoot = GrantedFolder("content://x/tree/1234-ABCD%3A", "1234-ABCD:", File("/storage/1234-ABCD"))

    @Test fun `isUnder needs a whole path segment`() {
        assertTrue(File("/storage/1234-ABCD/TV/a.mkv").isUnder(File("/storage/1234-ABCD/TV")))
        assertTrue(File("/storage/1234-ABCD/TV").isUnder(File("/storage/1234-ABCD/TV/")))
        assertFalse(File("/storage/1234-ABCD/TVshows/a.mkv").isUnder(File("/storage/1234-ABCD/TV")))
    }

    @Test fun `document ids follow the external storage provider layout`() {
        assertEquals("1234-ABCD:TV/Show/S01/e1.mkv", documentIdFor(card, File("/storage/1234-ABCD/TV/Show/S01/e1.mkv")))
        assertEquals("1234-ABCD:TV", documentIdFor(card, File("/storage/1234-ABCD/TV")))
        assertEquals("1234-ABCD:Movies/m.mkv", documentIdFor(cardRoot, File("/storage/1234-ABCD/Movies/m.mkv")))
    }

    @Test fun `tree ids map back to plain paths`() {
        assertEquals(File("/storage/1234-ABCD/TV"), pathForDocumentId("1234-ABCD:TV", primary))
        assertEquals(File("/storage/1234-ABCD"), pathForDocumentId("1234-ABCD:", primary))
        assertEquals(File("/storage/emulated/0/Download"), pathForDocumentId("primary:Download", primary))
        assertNull(pathForDocumentId("raw-thing", primary))
    }

    @Test fun `router writes internal storage directly and the card through the closest grant`() {
        val saf = object : Backend by PlainBackend { override val label = "saf" }
        val router = StorageRouter(primary, { listOf(cardRoot, card) }, { g -> if (g == card) saf else PlainBackend })
        assertSame(PlainBackend, router.backendFor(File("/storage/emulated/0/Download/torbox/a")))
        assertSame(saf, router.backendFor(File("/storage/1234-ABCD/TV/Show/e1.mkv")))
        assertSame(PlainBackend, router.backendFor(File("/storage/9999-0000/x")))
    }

    @Test fun `with All files access the card is written directly even with a grant`() {
        val saf = object : Backend by PlainBackend { override val label = "saf" }
        val router = StorageRouter(primary, { listOf(card) }, { saf }, directEverywhere = { true })
        assertEquals(false, router.needsGrant(File("/storage/9999-9999/TV")))
        val android10 = StorageRouter(primary, { listOf(card) }, { saf })
        assertEquals(true, android10.needsGrant(File("/storage/9999-9999/TV")))
        assertEquals(false, android10.needsGrant(card.root))
        assertEquals(false, android10.needsGrant(File(primary, "Download")))
        assertSame(PlainBackend, router.backendFor(File("/storage/1234-ABCD/TV/Show/e1.mkv")))
    }

    @Test fun `plain open never truncates and seeks to append`() {
        val f = tmp.newFile("a.bin")
        PlainBackend.open(f).use { it.write(ByteArray(10) { 1 }) }
        PlainBackend.open(f).use { it.seek(f.length()); it.write(ByteArray(5) { 2 }); it.sync() }
        val bytes = f.readBytes()
        assertEquals(15, bytes.size)
        assertEquals(1.toByte(), bytes[9])
        assertEquals(2.toByte(), bytes[10])
    }

    @Test fun `atomic write replaces the old text and leaves no temp file`() {
        val f = File(tmp.root, "x.tbdm")
        PlainBackend.writeAtomically(f, "a much longer first version")
        PlainBackend.writeAtomically(f, "short")
        assertEquals("short", f.readText())
        assertFalse(File(f.path + ".tmp").exists())
    }

    @Test fun `mkdirs reports a folder it can't make`() {
        val blocker = tmp.newFile("blocker")
        try {
            PlainBackend.mkdirs(File(blocker, "sub"))
            error("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Can't create folder"))
        }
    }

    @Test fun `volume check passes on a plain folder and cleans up`() {
        val steps = VolumeCheck.run(tmp.root, PlainBackend)
        assertTrue(steps.joinToString("\n"), steps.all { it.passed })
        assertEquals(8, steps.size)
        assertFalse(File(tmp.root, VolumeCheck.DIR).exists())
    }

    @Test fun `a size that comes late passes with a note`() {
        var calls = 0
        val steps = VolumeCheck.run(tmp.root, PlainBackend) { f -> if (calls++ < 3) 0 else f.length() }
        assertTrue(steps.joinToString("\n"), steps.all { it.passed })
        assertTrue(steps.first { it.name == "Write 64 KiB" }.note!!.startsWith("Android reported 0 bytes right after the write"))
    }

    @Test fun `a size that stays wrong fails and says whether the data is there`() {
        val bad = VolumeCheck.run(tmp.root, PlainBackend, waitMs = 60) { 0 }.first { !it.passed }
        assertEquals("Write 64 KiB", bad.name)
        assertTrue(bad.detail, bad.detail.endsWith("The data is there, but Android reports the wrong size"))
    }

    @Test fun `volume check stops at the failing step and still cleans up`() {
        val failing = object : Backend by PlainBackend {
            override fun replace(from: File, to: File) = throw IOException("rename refused")
        }
        val steps = VolumeCheck.run(tmp.root, failing)
        val bad = steps.first { !it.passed }
        assertEquals("Rename", bad.name)
        assertEquals("rename refused", bad.detail)
        assertTrue(steps.last().passed)
        assertFalse(File(tmp.root, VolumeCheck.DIR).exists())
    }

    @Test fun `writeAtomically writes in place when the rename is refused and leaves no tmp`() {
        val refusing = object : Backend by PlainBackend {
            override fun replace(from: File, to: File) = throw IOException("rename refused")
        }
        val file = File(tmp.root, ".tbdm-queue-1.json")
        file.writeText("old and longer content")
        assertEquals("rename refused", refusing.writeAtomically(file, "new"))
        assertEquals("new", file.readText())
        assertFalse(File(file.path + ".tmp").exists())
        // A plain folder renames as usual.
        assertNull(PlainBackend.writeAtomically(file, "again"))
        assertEquals("again", file.readText())
    }
}

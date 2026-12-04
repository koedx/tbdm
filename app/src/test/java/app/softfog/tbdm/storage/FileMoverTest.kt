package app.softfog.tbdm.storage

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileMoverTest {
    @get:Rule val tmp = TemporaryFolder()
    private val mover = FileMover(StorageRouter.plain)
    private val data = ByteArray(700_000) { (it * 7 % 251).toByte() }

    private fun file(name: String, bytes: ByteArray = data) = File(tmp.root, name).apply { parentFile!!.mkdirs(); writeBytes(bytes) }

    @Test fun `moves a finished file and reports progress`() = runBlocking {
        val src = file("old/T/f.bin")
        val dst = File(tmp.root, "new/T/f.bin")
        var last = 0L
        val r = mover.move(src, dst) { d, _ -> last = d }
        assertEquals(MoveResult.Moved, r)
        assertArrayEquals(data, dst.readBytes())
        assertFalse(src.exists())
        assertEquals(data.size.toLong(), last)
        assertFalse(File(dst.path + ".tbdm.move").exists())
    }

    @Test fun `a partial file takes its sidecar along`() = runBlocking {
        val src = file("old/T/f.bin", data.copyOf(300_000))
        File(src.path + ".tbdm").writeText("{\"x\":1}")
        val dst = File(tmp.root, "new/T/f.bin")
        assertEquals(MoveResult.Moved, mover.move(src, dst) { _, _ -> })
        assertEquals(300_000L, dst.length())
        assertEquals("{\"x\":1}", File(dst.path + ".tbdm").readText())
        assertFalse(src.exists())
        assertFalse(File(src.path + ".tbdm").exists())
    }

    @Test fun `never overwrites a file at the target`() = runBlocking {
        val src = file("old/f.bin")
        val dst = file("new/f.bin", ByteArray(3))
        val r = mover.move(src, dst) { _, _ -> }
        assertTrue(r is MoveResult.Failed)
        assertTrue(src.exists())
        assertEquals(3L, dst.length())
    }

    @Test fun `nothing to move when the source is missing or the same`() = runBlocking {
        assertEquals(MoveResult.NothingToMove, mover.move(File(tmp.root, "none"), File(tmp.root, "x")) { _, _ -> })
        val f = file("a/f.bin")
        assertEquals(MoveResult.NothingToMove, mover.move(f, f) { _, _ -> })
        assertTrue(f.exists())
    }
}

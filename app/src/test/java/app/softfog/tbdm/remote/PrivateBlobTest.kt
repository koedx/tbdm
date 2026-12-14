package app.softfog.tbdm.remote

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** The private file format (D-122): ends encrypted, middle plain, resumable at any offset, trailer only for its owner. */
class PrivateBlobTest {
    private val bundle = ByteArray(32) { it.toByte() }
    private val other = ByteArray(32) { (it + 1).toByte() }

    @Test fun rangesCoverTheEndsOrAllOfASmallFile() {
        assertEquals(listOf(0L until 1000L), PrivateBlob.ranges(1000))
        val big = 100L * 1024 * 1024
        assertEquals(listOf(0L until PrivateBlob.HEAD, (big - PrivateBlob.TAIL) until big), PrivateBlob.ranges(big))
    }

    @Test fun scramblingInPiecesMatchesScramblingAtOnceAndUndoesItself() {
        val size = PrivateBlob.HEAD + PrivateBlob.TAIL + 300_000L
        val plain = Random(1).nextBytes(size.toInt())
        val id = PrivateBlob.newId()
        val s = PrivateBlob.Scrambler(PrivateBlob.dataKey(bundle, id), id, size)
        val whole = plain.copyOf().also { s.apply(it, 0, it.size, 0) }
        // As a download writes: odd-sized pieces, resumed at an offset not on a block boundary.
        val pieces = plain.copyOf()
        var at = 0
        val r = Random(2)
        while (at < pieces.size) {
            val n = minOf(1 + r.nextInt(70_000), pieces.size - at)
            s.apply(pieces, at, n, at.toLong())
            at += n
        }
        assertArrayEquals(whole, pieces)
        // The middle stays plain, the ends don't.
        val mid = PrivateBlob.HEAD.toInt() + 10
        assertEquals(plain[mid], whole[mid])
        assertFalse(plain.copyOfRange(0, 64).contentEquals(whole.copyOfRange(0, 64)))
        assertFalse(plain.copyOfRange(plain.size - 64, plain.size).contentEquals(whole.copyOfRange(whole.size - 64, whole.size)))
        s.apply(whole, 0, whole.size, 0)
        assertArrayEquals(plain, whole)
    }

    @Test fun trailerOpensOnlyWithTheRightKey() {
        val dir = createTempDirLike()
        val f = File(dir, "x.tbx")
        val id = PrivateBlob.newId()
        val m = PrivateBlob.Manifest("Show", "Show/S01E01.mkv", 7, 3, 5000, "p1", "2026-12-13T00:00:00Z")
        f.writeBytes(ByteArray(5000))
        assertFalse(PrivateBlob.isSealed(f, 5000))
        f.appendBytes(PrivateBlob.trailer(bundle, id, m))
        assertTrue(PrivateBlob.isSealed(f, 5000))
        val tail = PrivateBlob.readTail(f)
        assertNotNull(tail)
        assertArrayEquals(id, tail!!.id)
        assertEquals(5000L, tail.size)
        assertEquals(m, PrivateBlob.open(tail, bundle))
        assertNull(PrivateBlob.open(tail, other))
        // The manifest key isn't the data key the host gets.
        assertFalse(PrivateBlob.dataKey(bundle, id).contentEquals(PrivateBlob.manifestKey(bundle, id)))
        dir.deleteRecursively()
    }

    @Test fun safeNamesAndKeyExport() {
        assertEquals("a_b_c", PrivateBlob.safe("a/b:c"))
        assertEquals("Device", PrivateBlob.safe(".."))
        val text = KeyExport.seal(bundle, "correct horse".toCharArray())
        assertTrue(text.startsWith("tbdm-key1."))
        assertArrayEquals(bundle, KeyExport.open(text, "correct horse".toCharArray()))
        assertNull(KeyExport.open(text, "wrong".toCharArray()))
        assertNull(KeyExport.open("nonsense", "x".toCharArray()))
    }

    private fun createTempDirLike(): File = kotlin.io.path.createTempDirectory("blob").toFile()
}

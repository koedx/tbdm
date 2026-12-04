package app.softfog.tbdm.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UpdateLogicTest {
    // ---- releases

    private fun rel(tag: String, name: String = "tbdm-0.4.2-abc1234.apk", digest: String? = "sha256:" + "a".repeat(64), draft: Boolean = false) =
        """{"tag_name":"$tag","draft":$draft,"prerelease":true,"assets":[{"name":"$name","size":100,"digest":${digest?.let { "\"$it\"" } ?: "null"},"browser_download_url":"https://x/$tag/$name","other":1}],"id":5}"""

    @Test fun `newest run number wins and unusable releases are skipped`() {
        val body = "[" + listOf(
            rel("dev-aaaaaaa-run12"),
            rel("dev-bbbbbbb-run19"),
            rel("dev-ccccccc-run25", digest = null),
            rel("dev-ddddddd-run30", draft = true),
            rel("v1.0.0"),
            rel("dev-eeeeeee-run21", name = "other.apk"),
        ).joinToString(",") + "]"
        val r = Releases.latest(body)!!
        assertEquals("dev-bbbbbbb-run19", r.tag)
        assertEquals(19, r.run)
        assertEquals("0.4.2", r.versionName)
        assertEquals("a".repeat(64), r.sha256)
        assertNull(Releases.latest("[]"))
    }

    @Test fun `newer by run number when the build knows its run, else by version`() {
        val r = UpdateRelease("dev-x-run20", 20, "tbdm-0.4.3-x.apk", 1, "a".repeat(64), "u")
        assertTrue(Releases.isNewer(r, installedRun = 19, installedVersion = "9.9.9"))
        assertTrue(!Releases.isNewer(r, installedRun = 20, installedVersion = "0.0.1"))
        assertTrue(Releases.isNewer(r, installedRun = 0, installedVersion = "0.4.2"))
        assertTrue(!Releases.isNewer(r, installedRun = 0, installedVersion = "0.4.3"))
        assertTrue(Releases.compareVersions("0.10.0", "0.9.9") > 0)
    }

    // ---- limits

    private val t0 = 1_000_000_000_000L
    private fun min(n: Int) = n * 60_000L

    @Test fun `silent checks keep a gap of 15 minutes`() {
        val s = CheckLimits.recordRequest(t0, LimitState(), silent = true)
        assertTrue(CheckLimits.silent(t0 + min(1), s, UpdateSchedule.OnOpen) is Gate.Wait)
        assertTrue(CheckLimits.silent(t0 + min(14), s, UpdateSchedule.OnOpen) is Gate.Wait)
        assertEquals(Gate.Go, CheckLimits.silent(t0 + min(15), s, UpdateSchedule.OnOpen))
    }

    @Test fun `ten silent checks an hour at most`() {
        var s = LimitState()
        // Ten checks spread across the hour, ignoring the gap by seeding the history directly.
        s = s.copy(silentAts = (0 until 10).map { t0 + min(it * 4) }, lastSilentAt = t0 + min(36))
        val at = t0 + min(52)             // the 15 minute gap is over, but all 10 checks are inside the hour
        val g = CheckLimits.silent(at, s, UpdateSchedule.OnOpen) as Gate.Wait
        assertEquals(t0 + min(60), g.untilMs)
        assertEquals(Gate.Go, CheckLimits.silent(t0 + min(61), s, UpdateSchedule.OnOpen))
    }

    @Test fun `silent checks stop when GitHub has few requests left, manual ones do not`() {
        val s = LimitState(remaining = 14, resetAtSec = (t0 + min(30)) / 1000)
        assertTrue(CheckLimits.silent(t0, s, UpdateSchedule.OnOpen) is Gate.Wait)
        assertEquals(Gate.Go, CheckLimits.manual(t0, s))
        assertEquals(Gate.Go, CheckLimits.silent(t0 + min(31), s, UpdateSchedule.OnOpen))
        val none = s.copy(remaining = 0)
        assertEquals(Gate.Wait(t0 + min(30), "GitHub's limit of requests is used up for now"), CheckLimits.manual(t0, none))
        assertEquals(Gate.Go, CheckLimits.manual(t0 + min(31), none))
    }

    @Test fun `daily weekly and never schedules`() {
        val done = LimitState(lastCheckAt = t0)
        assertTrue(CheckLimits.silent(t0 + min(60), done, UpdateSchedule.Daily) is Gate.Wait)
        assertEquals(Gate.Go, CheckLimits.silent(t0 + 24 * min(60), done, UpdateSchedule.Daily))
        assertTrue(CheckLimits.silent(t0 + 24 * min(60), done, UpdateSchedule.Weekly) is Gate.Wait)
        assertEquals(Gate.Go, CheckLimits.silent(t0 + 7 * 24 * min(60), done, UpdateSchedule.Weekly))
        assertTrue(CheckLimits.silent(t0 + 99 * 24 * min(60), done, UpdateSchedule.Never) is Gate.Wait)
    }

    @Test fun `a clock set back does not block checks`() {
        val s = LimitState(lastSilentAt = t0 + 10 * 24 * min(60), lastCheckAt = t0 + 10 * 24 * min(60))
        assertEquals(Gate.Go, CheckLimits.silent(t0, s, UpdateSchedule.OnOpen))
    }

    @Test fun `manual checks are not counted as silent ones`() {
        val s = CheckLimits.recordRequest(t0, LimitState(), silent = false)
        assertEquals(LimitState(), s)
    }

    // ---- delta planner

    private class Mem(val bytes: ByteArray) : ByteSource {
        override val size get() = bytes.size.toLong()
        override fun read(start: Long, length: Int) = bytes.copyOfRange(start.toInt(), start.toInt() + length)
    }

    private fun zip(entries: List<Pair<String, ByteArray>>, signingBlock: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.setLevel(0)
            for ((n, d) in entries) {
                val e = ZipEntry(n).apply { method = ZipEntry.STORED; size = d.size.toLong(); compressedSize = d.size.toLong(); crc = java.util.zip.CRC32().also { it.update(d) }.value; time = 0 }
                z.putNextEntry(e); z.write(d); z.closeEntry()
            }
        }
        val raw = out.toByteArray()
        if (signingBlock == 0) return raw
        // Insert a fake APK Signing Block before the central directory and fix the EOCD offset.
        val eocd = raw.size - 22
        val cdOff = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).getInt(eocd + 16)
        val total = signingBlock                              // whole block, both size fields and the magic included
        val blockSize = (total - 8).toLong()                   // the size field counts everything after the first one
        val block = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        block.putLong(0, blockSize)
        block.putLong(total - 24, blockSize)
        for ((i, c) in "APK Sig Block 42".withIndex()) block.put(total - 16 + i, c.code.toByte())
        val res = ByteArrayOutputStream()
        res.write(raw, 0, cdOff); res.write(block.array()); res.write(raw, cdOff, raw.size - cdOff)
        val b = res.toByteArray()
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).putInt(b.size - 22 + 16, cdOff + block.capacity())
        return b
    }

    private fun data(seed: Int, n: Int) = ByteArray(n).also { Random(seed.toLong()).nextBytes(it) }

    private val big1 = data(1, 300_000)
    private val big2 = data(2, 200_000)
    private val small = data(3, 1_000)

    @Test fun `parses entries and finds the signing block`() {
        val z = zip(listOf("a.dex" to big1, "b.so" to big2), signingBlock = 1000)
        val l = DeltaPlanner.parseZip(Mem(z))
        assertEquals(setOf("a.dex", "b.so"), l.entries.keys)
        val a = l.entries.getValue("a.dex")
        assertEquals(0L, a.off)
        assertEquals(l.entries.getValue("b.so").off, a.end)
        assertEquals(l.entries.getValue("b.so").end, l.regionEnd)
        assertEquals(l.cdOffset - 1000, l.regionEnd)
    }

    @Test fun `unchanged big entries are copied and the rest fetched, rebuilding the file exactly`() {
        val seed = zip(listOf("a.dex" to big1, "b.so" to big2, "c.txt" to small), signingBlock = 800)
        val new = zip(listOf("a.dex" to big1, "b.so" to data(9, 200_000), "c.txt" to small, "d.bin" to data(7, 5_000)), signingBlock = 900)
        val seedL = DeltaPlanner.parseZip(Mem(seed))
        val newL = DeltaPlanner.parseZip(Mem(new))
        val segs = DeltaPlanner.plan(newL, seedL, new.size.toLong())
        // a.dex is identical and sits at the same place: one Copy run from 0.
        assertEquals(Segment(SegmentKind.Copy, 0, newL.entries.getValue("a.dex").end, 0), segs.first())
        assertTrue(DeltaPlanner.fetchBytes(segs) < new.size / 2)
        // Rebuild and compare.
        val out = ByteArrayOutputStream()
        for (s in segs) {
            when (s.kind) {
                SegmentKind.Copy -> out.write(seed, s.seedOff.toInt(), s.length.toInt())
                SegmentKind.Fetch -> out.write(new, s.start.toInt(), s.length.toInt())
            }
        }
        assertTrue(out.toByteArray().contentEquals(new))
        // Segments are contiguous and cover the file.
        assertEquals(0L, segs.first().start)
        segs.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
        assertEquals(new.size.toLong(), segs.last().end)
    }

    @Test fun `small identical entries are fetched, not copied`() {
        val seed = zip(listOf("c.txt" to small))
        val new = zip(listOf("c.txt" to small))
        val segs = DeltaPlanner.plan(DeltaPlanner.parseZip(Mem(new)), DeltaPlanner.parseZip(Mem(seed)), new.size.toLong())
        assertEquals(listOf(Segment(SegmentKind.Fetch, 0, new.size.toLong())), segs)
    }

    @Test fun `garbage is reported not crashed on`() {
        try { DeltaPlanner.parseZip(Mem(ByteArray(100))); error("expected UpdateException") }
        catch (e: UpdateException) { assertTrue(e.message!!.contains("zip")) }
    }
}

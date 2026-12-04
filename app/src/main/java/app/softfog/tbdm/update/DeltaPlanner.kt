package app.softfog.tbdm.update

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A readable byte range source: the installed APK, or the release asset through range requests. */
interface ByteSource {
    val size: Long
    /** Exactly [length] bytes from [start], or throws. */
    fun read(start: Long, length: Int): ByteArray
}

/** A problem with an update that the user should read (never silent). */
class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** One zip entry as the central directory describes it, plus where its bytes end in the file. */
data class ZipEntryInfo(
    val flags: Int, val method: Int, val crc: Long, val csize: Long, val usize: Long,
    val off: Long,
    /** Start of the next entry (or of the signing block / central directory). */
    val end: Long,
)

data class ZipLayout(val entries: Map<String, ZipEntryInfo>, val cdOffset: Long, val regionEnd: Long)

enum class SegmentKind { Copy, Fetch }

/** [seedOff] is where a Copy segment starts in the installed APK; -1 for Fetch. */
data class Segment(val kind: SegmentKind, val start: Long, val end: Long, val seedOff: Long = -1) {
    val length: Long get() = end - start
}

/**
 * Rebuilds a new APK from the installed one plus only what changed (apkdelta's method,
 * spec 12-updates.md): zip entries whose checksum, sizes and settings are identical are copied from
 * the installed APK; everything else (new entries, the signing block, the central directory)
 * is fetched with range requests. The result is checked against the release's SHA-256 afterwards.
 */
object DeltaPlanner {
    /** Copy runs smaller than this are cheaper to fetch than to plan around. */
    const val MIN_COPY = 64L * 1024

    fun parseZip(src: ByteSource): ZipLayout {
        val size = src.size
        try {
            val n = minOf(size, 65535L + 22).toInt()
            val tail = src.read(size - n, n)
            var i = n - 22
            while (i >= 0 && !(tail[i] == 0x50.toByte() && tail[i + 1] == 0x4B.toByte() && tail[i + 2] == 5.toByte() && tail[i + 3] == 6.toByte())) i--
            if (i < 0) throw UpdateException("The APK has no zip end record")
            val eocd = ByteBuffer.wrap(tail, i, 22).order(ByteOrder.LITTLE_ENDIAN)
            val nent = eocd.getShort(i + 10).toInt() and 0xFFFF
            val cdSize = eocd.getInt(i + 12).toLong() and 0xFFFFFFFFL
            val cdOff = eocd.getInt(i + 16).toLong() and 0xFFFFFFFFL
            if (cdOff == 0xFFFFFFFFL || nent == 0xFFFF) throw UpdateException("Zip64 APKs aren't supported by the updater")
            if (cdOff + cdSize > size) throw UpdateException("The APK's central directory is outside the file")
            val cd = ByteBuffer.wrap(src.read(cdOff, cdSize.toInt())).order(ByteOrder.LITTLE_ENDIAN)
            class Raw(val name: String, val flags: Int, val method: Int, val crc: Long, val csize: Long, val usize: Long, val off: Long)
            val raw = ArrayList<Raw>(nent)
            var p = 0
            repeat(nent) {
                if (cd.getInt(p) != 0x02014B50) throw UpdateException("Damaged APK central directory")
                val nl = cd.getShort(p + 28).toInt() and 0xFFFF
                val el = cd.getShort(p + 30).toInt() and 0xFFFF
                val cl = cd.getShort(p + 32).toInt() and 0xFFFF
                val name = String(cd.array(), p + 46, nl, Charsets.ISO_8859_1)
                raw += Raw(
                    name,
                    cd.getShort(p + 8).toInt() and 0xFFFF,
                    cd.getShort(p + 10).toInt() and 0xFFFF,
                    cd.getInt(p + 16).toLong() and 0xFFFFFFFFL,
                    cd.getInt(p + 20).toLong() and 0xFFFFFFFFL,
                    cd.getInt(p + 24).toLong() and 0xFFFFFFFFL,
                    cd.getInt(p + 42).toLong() and 0xFFFFFFFFL,
                )
                p += 46 + nl + el + cl
            }
            // The APK Signing Block sits between the last entry and the central directory.
            var regionEnd = cdOff
            if (cdOff >= 24) {
                val tl = src.read(cdOff - 24, 24)
                if (String(tl, 8, 16, Charsets.ISO_8859_1) == "APK Sig Block 42") {
                    val blockSize = ByteBuffer.wrap(tl, 0, 8).order(ByteOrder.LITTLE_ENDIAN).long
                    regionEnd = cdOff - blockSize - 8
                    if (regionEnd < 0 || regionEnd > cdOff - 32) throw UpdateException("Bad APK signing block size")
                }
            }
            val offs = raw.map { it.off }.sorted()
            val next = HashMap<Long, Long>()
            offs.forEachIndexed { k, o -> next[o] = if (k + 1 < offs.size) offs[k + 1] else regionEnd }
            val map = HashMap<String, ZipEntryInfo>(raw.size)
            for (r in raw) map[r.name] = ZipEntryInfo(r.flags, r.method, r.crc, r.csize, r.usize, r.off, next.getValue(r.off))
            return ZipLayout(map, cdOff, regionEnd)
        } catch (e: IndexOutOfBoundsException) {
            throw UpdateException("Damaged APK structure", e)
        }
    }

    /** Ordered segments covering [0, newSize): Copy from the installed APK, or Fetch from the release. */
    fun plan(new: ZipLayout, seed: ZipLayout, newSize: Long): List<Segment> {
        val reuse = new.entries.entries.sortedBy { it.value.off }.mapNotNull { (name, e) ->
            val s = seed.entries[name] ?: return@mapNotNull null
            val same = s.crc == e.crc && s.csize == e.csize && s.usize == e.usize && s.method == e.method &&
                s.flags == e.flags && s.end - s.off == e.end - e.off
            if (same) Triple(e.off, e.end, s.off) else null
        }
        // Coalesce runs that are contiguous in both files.
        val runs = ArrayList<LongArray>()
        for ((a, b, c) in reuse) {
            val last = runs.lastOrNull()
            if (last != null && last[1] == a && last[2] + (last[1] - last[0]) == c) last[1] = b else runs += longArrayOf(a, b, c)
        }
        val segs = ArrayList<Segment>()
        var pos = 0L
        for (r in runs.filter { it[1] - it[0] >= MIN_COPY }) {
            if (r[0] > pos) segs += Segment(SegmentKind.Fetch, pos, r[0])
            segs += Segment(SegmentKind.Copy, r[0], r[1], r[2])
            pos = r[1]
        }
        if (pos < newSize) segs += Segment(SegmentKind.Fetch, pos, newSize)
        return segs
    }

    /** Everything fetched: the fallback when the delta can't be planned or doesn't verify. */
    fun full(newSize: Long) = listOf(Segment(SegmentKind.Fetch, 0, newSize))

    fun fetchBytes(segs: List<Segment>) = segs.filter { it.kind == SegmentKind.Fetch }.sumOf { it.length }
}

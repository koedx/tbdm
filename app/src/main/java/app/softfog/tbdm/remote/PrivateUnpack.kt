package app.softfog.tbdm.remote

import android.content.Context
import app.softfog.tbdm.data.Categorizer
import app.softfog.tbdm.data.Category
import app.softfog.tbdm.data.TreePaths
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.storage.StorageRouter
import app.softfog.tbdm.storage.Volumes
import app.softfog.tbdm.ui.common.TBXDM_ROOT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile

/**
 * Finds and unpacks private files made for this person (D-122, spec 19-private-jobs.md,
 * Unpacking). Unpacking works in place, so it needs no spare room: the decrypted ends are first
 * written to a small journal beside the blob (at most 5 MiB), then into the blob, the trailer is
 * cut, and the file is moved (renamed, never copied) into `Download/torbox` on the same storage,
 * sorted like a download. A journal left by an interruption is finished on the next unpack.
 */
class PrivateUnpack(private val context: Context, private val storage: StorageRouter, private val keys: PrivateKeys) {
    data class Mine(val blob: File, val manifest: PrivateBlob.Manifest, val tail: PrivateBlob.Tail?)

    data class Found(val mine: List<Mine>, val others: Int, val othersBytes: Long, val unfinished: Int) {
        val mineBytes: Long get() = mine.sumOf { it.manifest.size }
    }

    @Serializable
    private data class Journal(val manifest: PrivateBlob.Manifest, val ranges: List<Long>)

    private val json = Json { ignoreUnknownKeys = true }

    /** Every `.tbx` under each mounted storage's `Download/torbox/Private`, tried with this person's key (trailer only). */
    suspend fun scan(): Found = withContext(Dispatchers.IO) {
        val bundle = keys.bundle()
        val mine = ArrayList<Mine>()
        var others = 0
        var othersBytes = 0L
        var unfinished = 0
        for (v in Volumes.mounted(context)) {
            val dir = File(v.root, "$TBXDM_ROOT/${GuestJobs.PRIVATE}")
            dir.walkTopDown().maxDepth(3).filter { it.isFile && it.name.endsWith(".${PrivateBlob.EXTENSION}") }.forEach { f ->
                val journal = journalOf(f)
                if (journal.isFile) {
                    readJournal(journal)?.let { mine += Mine(f, it.manifest, null) } ?: run { unfinished++ }
                    return@forEach
                }
                val tail = PrivateBlob.readTail(f)
                if (tail == null) { unfinished++; return@forEach }
                val m = PrivateBlob.open(tail, bundle)
                if (m != null) mine += Mine(f, m, tail) else { others++; othersBytes += tail.size }
            }
        }
        AppLog.i("Private") { "Found ${mine.size} private file(s) for this device, $others for others, $unfinished unfinished" }
        Found(mine, others, othersBytes, unfinished)
    }

    /** Unpacks [items], reporting "i/N name"; returns a sentence per problem (empty = all done). */
    suspend fun unpack(items: List<Mine>, sort: Boolean, progress: (String) -> Unit): List<String> = withContext(Dispatchers.IO) {
        val bundle = keys.bundle()
        // A torrent's sorting folder comes from all of its files being unpacked, as a download decides it from the whole torrent.
        val categories = items.groupBy { it.manifest.torrentId to it.manifest.torrentName }.mapValues { (_, l) ->
            if (!sort) Category.None else Categorizer.classify(l.map { Categorizer.Entry(it.manifest.path, it.manifest.size) })
        }
        val problems = ArrayList<String>()
        items.forEachIndexed { i, item ->
            val m = item.manifest
            val name = m.path.substringAfterLast('/')
            progress("Unpacking ${i + 1}/${items.size}: $name")
            runCatching {
                val root = rootOf(item.blob) ?: error("${item.blob.path} isn't under Download/torbox")
                val folder = categories[m.torrentId to m.torrentName]?.folder
                val target = File(if (folder != null) File(root, folder) else root, TreePaths.of(m.torrentName, m.path))
                if (target.exists()) error("$name: a file is already at ${target.path}; the private file is left as it is")
                restore(item, bundle)
                storage.backendFor(target).moveWithin(item.blob, target)
                storage.backendFor(journalOf(item.blob)).delete(journalOf(item.blob))
                AppLog.i("Private") { "Unpacked a private file to ${target.parent}" }
            }.onFailure { e ->
                AppLog.e("Private", e) { "Unpack failed: ${e.message}" }
                problems += e.message ?: "$name: ${e.javaClass.simpleName}"
            }
        }
        problems
    }

    /** Decrypts the ends in place and cuts the trailer, through the journal so an interruption can't double-decrypt. */
    private fun restore(item: Mine, bundle: ByteArray) {
        val blob = item.blob
        val journal = journalOf(blob)
        val backend = storage.backendFor(blob)
        val size = item.manifest.size
        val parts = PrivateBlob.ranges(size)
        val plain: List<ByteArray>
        if (journal.isFile) {
            // An earlier unpack stopped after the journal: its bytes are already decrypted.
            plain = readJournalBytes(journal, parts)
        } else {
            val tail = item.tail ?: error("${blob.name}: no trailer and no journal")
            val s = PrivateBlob.Scrambler(PrivateBlob.dataKey(bundle, tail.id), tail.id, size)
            plain = RandomAccessFile(blob, "r").use { raf ->
                parts.map { r ->
                    val b = ByteArray((r.last - r.first + 1).toInt())
                    raf.seek(r.first); raf.readFully(b)
                    s.apply(b, 0, b.size, r.first)
                    b
                }
            }
            val head = json.encodeToString(Journal.serializer(), Journal(item.manifest, parts.flatMap { listOf(it.first, it.last) })).toByteArray()
            val tmp = File(journal.path + ".tmp")
            backend.open(tmp).use { h ->
                h.setLength(0)
                h.write(java.nio.ByteBuffer.allocate(4).putInt(head.size).array())
                h.write(head)
                plain.forEach { h.write(it) }
                h.sync()
            }
            backend.replace(tmp, journal)
        }
        backend.open(blob).use { h ->
            parts.forEachIndexed { k, r -> h.seek(r.first); h.write(plain[k]) }
            h.setLength(size)
            h.sync()
        }
        if (blob.length() != size) error("${blob.name}: is ${blob.length()} bytes after unpacking, expected $size")
    }

    private fun journalOf(blob: File) = File(blob.path + ".unpack")

    private fun readJournal(f: File): Journal? = runCatching {
        RandomAccessFile(f, "r").use { raf ->
            val n = raf.readInt()
            if (n <= 0 || n > 64 * 1024) return null
            val b = ByteArray(n); raf.readFully(b)
            json.decodeFromString(Journal.serializer(), String(b))
        }
    }.getOrNull()

    private fun readJournalBytes(f: File, parts: List<LongRange>): List<ByteArray> = RandomAccessFile(f, "r").use { raf ->
        val n = raf.readInt()
        raf.seek(4L + n)
        val need = parts.sumOf { it.last - it.first + 1 }
        if (raf.length() != 4L + n + need) error("${f.name}: the unpack journal is incomplete")
        parts.map { r -> ByteArray((r.last - r.first + 1).toInt()).also { raf.readFully(it) } }
    }

    /** The `Download/torbox` folder that holds [blob] (its storage's TBxDM root). */
    private fun rootOf(blob: File): File? {
        var d: File? = blob.parentFile
        while (d != null) {
            if (d.name == GuestJobs.PRIVATE && d.parentFile?.path?.endsWith(TBXDM_ROOT) == true) return d.parentFile
            d = d.parentFile
        }
        return null
    }
}

package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.data.LibraryRepository
import app.softfog.tbdm.data.volumeKey
import app.softfog.tbdm.download.Sidecar
import app.softfog.tbdm.download.StorageAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Free-space preflight (spec 08-downloads.md): bytes still to write for the whole queue (partials
 * count only their missing part, finished files nothing) against free space at each destination
 * volume. Shared by the Start button and a Start from an attached device (18-sessions.md).
 */
suspend fun computePreflight(repo: LibraryRepository, destination: String): Preflight = withContext(Dispatchers.IO) {
    val resolve = repo.resolver(destination)
    val need = LinkedHashMap<String, Long>()
    val sample = HashMap<String, String>()
    for (item in repo.queueNow().filter { it.job.pending }) {
        val r = resolve(item)
        val dest = r.destination
        val target = r.file(item.path)
        val bytes = when {
            !target.exists() -> item.size
            Sidecar.fileFor(target).exists() -> (item.size - target.length()).coerceAtLeast(0)
            else -> 0
        }
        val key = volumeKey(dest)
        need[key] = (need[key] ?: 0) + bytes
        sample.putIfAbsent(key, dest)
    }
    // A card that is out: said as such, before any figure (its free space can't be known).
    need.keys.firstOrNull { need.getValue(it) > 0 && !StorageAccess.attached(sample.getValue(it)) }?.let { k ->
        return@withContext Preflight(need.getValue(k), null, sample.getValue(k), total = need.values.sum(), attached = false)
    }
    val volumes = need.map { (k, n) -> Triple(sample.getValue(k), n, StorageAccess.freeBytes(sample.getValue(k))) }
    val short = volumes.filter { (_, n, f) -> f != null && n + Preflight.MARGIN > f }.maxByOrNull { (_, n, f) -> n - f!! }
    val shown = short ?: volumes.maxByOrNull { it.second }
    Preflight(shown?.second ?: 0, shown?.third, shown?.first ?: destination, total = need.values.sum())
}

/**
 * One storage volume in the storage line (D-138): its free and total bytes and what the queue still
 * needs there. [sample] is a destination on it, for its name and glyph. [total] is null when it
 * can't be read (an attached session knows only the host's free space). [attached] is false for a
 * card that is out: the files that go there can't download until it is back or they are moved.
 */
data class StorageUse(val sample: String, val volume: String, val free: Long?, val total: Long?, val need: Long, val attached: Boolean = true) {
    enum class Level { Ok, Low, Short }

    /** Short: the storage isn't attached, or the queue doesn't fit (Start's own rule, with its margin); Low: under 1 GiB would be left. */
    val level: Level get() = when {
        !attached -> Level.Short
        free == null -> Level.Ok
        need + Preflight.MARGIN > free -> Level.Short
        need > 0 && free - need < Preflight.GIB -> Level.Low
        free < Preflight.GIB -> Level.Low
        else -> Level.Ok
    }

    /** Shares of the bar: used now, and the queue's need on top of it, each 0..1. */
    val usedShare: Float get() = if (total == null || total <= 0 || free == null) 0f else ((total - free).toFloat() / total).coerceIn(0f, 1f)
    val needShare: Float get() = if (total == null || total <= 0) 0f else (need.toFloat() / total).coerceIn(0f, 1f - usedShare)
}

/**
 * The storage line's volumes (D-138): the default destination's volume first, then every other
 * volume a queued job goes to, each with what the queue still needs there (as [computePreflight]
 * counts it). [freeOf], [totalOf] and [attachedOf] read a volume; an attached session passes the host's figures.
 */
suspend fun computeStorageUse(
    repo: LibraryRepository,
    destination: String,
    freeOf: (String) -> Long? = StorageAccess::freeBytes,
    totalOf: (String) -> Long? = StorageAccess::totalBytes,
    attachedOf: (String) -> Boolean = StorageAccess::attached,
    onDisk: Boolean = true,
): List<StorageUse> = withContext(Dispatchers.IO) {
    val resolve = repo.resolver(destination)
    val need = LinkedHashMap<String, Long>()
    val sample = HashMap<String, String>()
    if (destination.isNotEmpty()) { need[volumeKey(destination)] = 0; sample[volumeKey(destination)] = destination }
    for (item in repo.queueNow().filter { it.job.pending && it.owner == null }) {
        val r = resolve(item)
        val bytes = if (!onDisk) (item.size - item.bytesOnDisk).coerceAtLeast(0) else {
            val target = r.file(item.path)
            when {
                !target.exists() -> item.size
                Sidecar.fileFor(target).exists() -> (item.size - target.length()).coerceAtLeast(0)
                else -> 0
            }
        }
        val key = volumeKey(r.destination)
        need[key] = (need[key] ?: 0) + bytes
        sample.putIfAbsent(key, r.destination)
    }
    need.map { (k, n) -> val at = sample.getValue(k); StorageUse(at, k, freeOf(at), totalOf(at), n, attachedOf(at)) }
}

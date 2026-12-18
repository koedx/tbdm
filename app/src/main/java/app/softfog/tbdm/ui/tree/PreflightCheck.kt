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
    val volumes = need.map { (k, n) -> Triple(sample.getValue(k), n, StorageAccess.freeBytes(sample.getValue(k))) }
    val short = volumes.filter { (_, n, f) -> f != null && n + Preflight.MARGIN > f }.maxByOrNull { (_, n, f) -> n - f!! }
    val shown = short ?: volumes.maxByOrNull { it.second }
    Preflight(shown?.second ?: 0, shown?.third, shown?.first ?: destination, total = need.values.sum())
}

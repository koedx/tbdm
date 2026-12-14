package app.softfog.tbdm.remote

import android.content.Context
import app.softfog.tbdm.log.AppLog
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Jobs this device added to hosts from its own accounts (D-122), in app-private storage: what the
 * host doesn't know (the real names of private jobs) and what it needs from here (the account to
 * resolve fresh links with). Never backed up.
 */
class SentJobs(context: Context) {
    @Serializable
    data class Sent(
        /** The host's fingerprint. */
        val host: String,
        val torrent: Long,
        val file: Long,
        /** "<torrent name>/<path>", as this device shows it. */
        val name: String,
        val size: Long,
        val private: Boolean,
        /** The profile that resolves its links. */
        val account: String,
        val sentAt: String,
    )

    private val file = File(context.filesDir, "remote/sent-jobs.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val list = ListSerializer(Sent.serializer())
    @Volatile private var cache: List<Sent>? = null

    @Synchronized
    fun all(): List<Sent> = cache ?: runCatching { if (file.isFile) json.decodeFromString(list, file.readText()) else emptyList() }
        .getOrElse { e -> AppLog.e("Private", e) { "Couldn't read sent jobs: ${e.message}" }; emptyList() }
        .also { cache = it }

    fun forHost(fp: String) = all().filter { it.host == fp }

    fun find(host: String, torrent: Long, file: Long) = all().firstOrNull { it.host == host && it.torrent == torrent && it.file == file }

    @Synchronized
    fun add(rows: List<Sent>) {
        val keys = rows.mapTo(HashSet()) { Triple(it.host, it.torrent, it.file) }
        save(all().filterNot { Triple(it.host, it.torrent, it.file) in keys } + rows)
    }

    /** Forgets what a host no longer has in its queue. */
    @Synchronized
    fun keepOnly(host: String, keys: Set<Pair<Long, Long>>) {
        val now = all()
        val kept = now.filter { it.host != host || (it.torrent to it.file) in keys }
        if (kept.size != now.size) save(kept)
    }

    private fun save(rows: List<Sent>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(list, rows))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        cache = rows
    }
}

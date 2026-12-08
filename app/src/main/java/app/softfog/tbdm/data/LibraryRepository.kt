package app.softfog.tbdm.data

import android.content.Context
import app.softfog.tbdm.api.TorBoxApi
import app.softfog.tbdm.api.TorrentDto
import app.softfog.tbdm.api.parseTorBoxTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import app.softfog.tbdm.storage.Volumes
import okhttp3.OkHttpClient
import java.time.Instant
import java.time.temporal.ChronoUnit

/** What a refresh changed, for the snackbar ("3 new torrents, 1 removed"). */
data class RefreshResult(val total: Int, val added: Int, val removed: Int) {
    val summary: String get() = when {
        added == 0 && removed == 0 -> "Library up to date ($total torrents)"
        else -> listOfNotNull(
            added.takeIf { it > 0 }?.let { "$it new torrent" + if (it == 1) "" else "s" },
            removed.takeIf { it > 0 }?.let { "$it removed" },
        ).joinToString(", ")
    }
}

/** The cached library of one profile, and its refresh from TorBox (spec 04-library-cache.md). */
class LibraryRepository(
    private val context: Context,
    private val profile: Profile,
    private val profiles: ProfileStore,
    private val http: OkHttpClient,
) {
    private val db = LibraryDb.open(context, profile.id)
    private val dao = db.dao()

    val torrents: Flow<List<TorrentEntity>> = dao.torrents()
    val files: Flow<List<FileEntity>> = dao.files()
    val refreshedAt: Flow<String?> = dao.meta(LibraryDao.META_REFRESHED_AT)

    /**
     * Fetches the whole library and replaces the cache in one transaction. A key saved
     * offline is checked first, and its profile gets its account email. Throws
     * [app.softfog.tbdm.api.TorBoxException] on failure, leaving the cache untouched.
     */
    suspend fun refresh(bypassCache: Boolean, onProgress: (pages: Int, torrents: Int) -> Unit): RefreshResult {
        // Re-read the profile: its key may have been replaced since this screen opened.
        val current = profiles.profiles.first().firstOrNull { it.id == profile.id } ?: profile
        val api = TorBoxApi(http, profiles.apiKey(current))
        if (current.checkedAt == null) {
            val me = api.me()
            profiles.markChecked(current.id, me.id, me.email, me.plan)
        }
        val before = dao.torrentIds().toSet()
        val list = api.allTorrents(bypassCache = bypassCache, onPage = onProgress)
        val torrents = list.map { it.toEntity() }
        val files = list.flatMap { t -> t.files.map { f -> FileEntity(t.id, f.id, f.name, f.shortName ?: f.name.substringAfterLast('/'), f.size, f.mimetype) } }
        dao.replaceLibrary(torrents, files, Instant.now().truncatedTo(ChronoUnit.SECONDS).toString())
        val after = torrents.map { it.id }.toSet()
        return RefreshResult(total = after.size, added = (after - before).size, removed = (before - after).size)
    }

    val queue: Flow<List<QueueItemEntity>> = dao.queue()

    suspend fun enqueue(items: List<QueueItemEntity>) = dao.enqueue(items)
    suspend fun dequeue(keys: Set<Pair<Long, Long>>) = dao.dequeue(keys)
    suspend fun moveTo(torrentId: Long, fileId: Long, position: Int) = dao.moveTo(torrentId, fileId, position)

    val rules: Flow<List<DestinationRuleEntity>> = dao.destinationRules()
    suspend fun rulesNow(): List<DestinationRuleEntity> = dao.rulesNow()
    /** The destination of each queue item under the current rules, for [defaultDestination] (D-034). */
    suspend fun resolver(defaultDestination: String, rules: List<DestinationRuleEntity>? = null): (QueueItemEntity) -> Resolved {
        val index = RuleIndex(rules ?: dao.rulesNow())
        val names = dao.torrentNames().associate { it.id to it.name }
        return { item -> index.resolve(item.torrentId, TreePaths.of(names[item.torrentId] ?: "", item.path), defaultDestination) }
    }

    /** The tree path of each file, by torrent name, for rules set on nodes. */
    suspend fun torrentName(id: Long): String? = dao.torrentNames().firstOrNull { it.id == id }?.name

    suspend fun setRule(torrentId: Long, relPath: String, destination: String) = dao.putRule(DestinationRuleEntity(torrentId, relPath, destination))
    suspend fun clearRule(torrentId: Long, relPath: String) = dao.deleteRule(torrentId, relPath)

    /** Records a job's state (D-033); [bytes] null keeps the stored bytes on disk. */
    suspend fun setJob(torrentId: Long, fileId: Long, state: JobState, reason: String? = null, bytes: Long? = null) =
        dao.setJob(torrentId, fileId, state.name, reason, bytes, java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString())

    suspend fun queueNow(): List<QueueItemEntity> = dao.queueNow()

    /** The download journal (D-059): append one finished download; the newest entry per file. */
    suspend fun addJournal(entry: JournalEntity) = dao.addJournal(entry)
    val latestJournal: Flow<List<JournalEntity>> = dao.latestJournal()
    val journal: Flow<List<JournalEntity>> = dao.journal()
    suspend fun filesNow(): List<FileEntity> = dao.filesNow()
    suspend fun fileByPath(path: String): FileEntity? = dao.fileByPath(path)
    suspend fun file(torrentId: Long, fileId: Long): FileEntity? = dao.file(torrentId, fileId)

    /** A fresh download link for one file, resolved right before its turn. */
    suspend fun downloadUrl(torrentId: Long, fileId: Long): String {
        val current = profiles.profiles.first().firstOrNull { it.id == profile.id } ?: profile
        return TorBoxApi(http, profiles.apiKey(current)).downloadUrl(torrentId, fileId)
    }

    val accountId: Long? get() = profile.accountId

    // ---- saved copies, endpoints and watched (D-063, spec 16-saved.md) ----

    val endpoints: Flow<List<EndpointEntity>> = dao.endpoints()
    val saved: Flow<List<SavedFileEntity>> = dao.saved()
    val watched: Flow<List<WatchedEntity>> = dao.watched()

    suspend fun endpointsNow(): List<EndpointEntity> = dao.endpointsNow()
    suspend fun savedNow(): List<SavedFileEntity> = dao.savedNow()
    suspend fun watchedNow(): List<WatchedEntity> = dao.watchedNow()

    /** Each torrent's key for saved and watched records: its info hash, else "id:<id>". */
    suspend fun torrentKeys(): Map<Long, String> = dao.torrentHashes().associate { it.id to SavedPaths.torrentKey(it.hash, it.id) }

    /**
     * The endpoint of a volume, created on first sight: internal storage is named at once ("Internal
     * (Score 7T)"); a card gets a suggested name and [EndpointEntity.named] false, so the app asks
     * for a name once. Returns the endpoint and whether it was just created.
     */
    suspend fun ensureVolumeEndpoint(volumeId: String): Pair<EndpointEntity, Boolean> {
        val id = SavedPaths.volumeEndpointId(volumeId)
        dao.endpointsNow().firstOrNull { it.id == id }?.let { return it to false }
        val description = runCatching { Volumes.mounted(context).firstOrNull { it.volumeId == volumeId }?.description }.getOrNull()
        val e = EndpointEntity(id, Volumes.suggestedName(volumeId, description), volumeId, named = volumeId == SavedPaths.PRIMARY, createdAt = nowUtc())
        val created = dao.insertEndpoint(e) != -1L
        return (dao.endpointsNow().firstOrNull { it.id == id } ?: e) to created
    }

    suspend fun addDeviceEndpoint(name: String): EndpointEntity {
        val e = EndpointEntity("dev:" + java.util.UUID.randomUUID().toString().take(8), name, null, named = true, createdAt = nowUtc())
        dao.insertEndpoint(e)
        return e
    }

    suspend fun renameEndpoint(id: String, name: String) = dao.renameEndpoint(id, name)
    suspend fun deleteEndpoint(id: String) = dao.deleteEndpoint(id)
    suspend fun insertEndpoints(rows: List<EndpointEntity>) = rows.forEach { dao.insertEndpoint(it) }

    /**
     * Records a finished copy of a file at [absolute] (a download, a file found complete, or one the
     * user marked). Null when the path isn't on a storage volume TBxDM knows. Returns the endpoint
     * and whether it is new.
     */
    suspend fun recordSaved(
        torrentId: Long, fileId: Long, path: String, size: Long, absolute: java.io.File, source: String, torrentKey: String? = null,
    ): Pair<EndpointEntity, Boolean>? {
        val loc = SavedPaths.locate(absolute.path, app.softfog.tbdm.storage.SafBackend.primaryRoot.path) ?: return null
        val (endpoint, created) = ensureVolumeEndpoint(loc.volumeId)
        val key = torrentKey ?: torrentKeys()[torrentId] ?: "id:$torrentId"
        dao.putSaved(listOf(SavedFileEntity(endpoint.id, loc.relPath, key, path, torrentId, fileId, size, nowUtc(), source)))
        return endpoint to created
    }

    suspend fun putSaved(rows: List<SavedFileEntity>) = dao.putSaved(rows)
    suspend fun addSavedIfAbsent(rows: List<SavedFileEntity>) = dao.addSavedIfAbsent(rows)
    suspend fun forgetSaved(rows: List<SavedFileEntity>) = rows.forEach { dao.deleteSaved(it.endpointId, it.relPath) }
    suspend fun moveSaved(old: SavedFileEntity, new: SavedFileEntity) = dao.moveSaved(old, new)

    suspend fun addWatched(rows: List<WatchedEntity>) = dao.addWatched(rows)
    suspend fun clearWatched(keys: List<Pair<String, String>>) = dao.clearWatched(keys)

    /** The database stays open: it is shared with the download service (see [LibraryDb.open]). */
    fun close() = Unit

    private fun nowUtc(): String = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()

    private fun TorrentDto.toEntity() = TorrentEntity(
        id = id,
        name = name,
        size = size,
        createdAt = parseTorBoxTime(createdAt)?.toEpochMilli(),
        hash = hash,
        downloadState = downloadState,
        downloadFinished = downloadFinished == true,
        fileCount = files.size,
        cachedAt = parseTorBoxTime(cachedAt)?.toEpochMilli(),
    )
}

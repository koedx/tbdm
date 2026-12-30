package app.softfog.tbdm.data

import android.content.Context
import app.softfog.tbdm.api.TorBoxApi
import app.softfog.tbdm.api.TorrentDto
import app.softfog.tbdm.api.parseTorBoxTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import app.softfog.tbdm.storage.BackupFolder
import app.softfog.tbdm.storage.Volumes
import okhttp3.OkHttpClient
import java.time.Instant
import java.time.temporal.ChronoUnit

/** What a refresh changed, for the footer ("+3 new, 1 removed", D-092). */
data class RefreshResult(val total: Int, val added: Int, val removed: Int) {
    /** A short note when torrents came or went; null when nothing changed. */
    val change: String? get() = if (added == 0 && removed == 0) null else listOfNotNull(
        added.takeIf { it > 0 }?.let { "+$it new" },
        removed.takeIf { it > 0 }?.let { "$it removed" },
    ).joinToString(", ")

    val summary: String get() = when {
        added == 0 && removed == 0 -> "Library up to date ($total torrents)"
        else -> listOfNotNull(
            added.takeIf { it > 0 }?.let { "$it new torrent" + if (it == 1) "" else "s" },
            removed.takeIf { it > 0 }?.let { "$it removed" },
        ).joinToString(", ")
    }
}

/**
 * The cached library of one profile, in its own database, and its refresh from TorBox (spec
 * 04-library-cache.md). The app reads every profile together through [LibraryRepository] (D-118).
 */
class AccountLibrary(
    private val context: Context,
    private val profile: Profile,
    private val profiles: ProfileStore,
    private val http: OkHttpClient,
) {
    private val db = LibraryDb.open(context, profile.id)
    internal val dao = db.dao()

    /** The profile, for the reader of every account. */
    val owner: Profile get() = profile

    /** Whole-table access for session sync (D-111): the host reads it, a mirror is written through it. */
    val mirror: MirrorDao get() = db.mirror()
    val database: LibraryDb get() = db

    /** The profile this cache belongs to. */
    val profileId: String get() = profile.id

    /**
     * The library, with each torrent's [TorrentEntity.createdAt] set to when the user first added it
     * (D-098): a torrent restored or re-added keeps its original date, so "Date added" sorts and
     * shows the user's date. TorBox's own date for this copy is in [torboxAddedAt].
     */
    val torrents: Flow<List<TorrentEntity>> = kotlinx.coroutines.flow.combine(dao.torrents(), dao.records()) { list, records ->
        val first = records.associate { it.torrentKey to it.firstAddedAt }
        list.map { t ->
            val at = first[SavedPaths.torrentKey(t.hash, t.id)]?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            if (at != null && (t.createdAt == null || at < t.createdAt)) t.copy(createdAt = at) else t
        }
    }

    /** TorBox's added date of each torrent as it is in the account now (this copy), by torrent id. */
    val torboxAddedAt: Flow<Map<Long, Long?>> = dao.torrents().map { l -> l.associate { it.id to it.createdAt } }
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
        val files = list.flatMap { t -> t.files.map { f -> FileEntity(t.id, f.id, f.name, f.shortName ?: f.name.substringAfterLast('/'), f.size, f.mimetype, f.osHash) } }
        dao.replaceLibrary(torrents, files, Instant.now().truncatedTo(ChronoUnit.SECONDS).toString())
        syncRecords(list)
        val after = torrents.map { it.id }.toSet()
        return RefreshResult(total = after.size, added = (after - before).size, removed = (before - after).size)
    }

    val queue: Flow<List<QueueItemEntity>> = dao.queue()

    suspend fun enqueue(items: List<QueueItemEntity>) = dao.enqueue(items)
    suspend fun dequeue(keys: Set<Pair<Long, Long>>) = dao.dequeue(keys)
    suspend fun moveTo(torrentId: Long, fileId: Long, position: Int) = dao.moveTo(torrentId, fileId, position)

    val rules: Flow<List<DestinationRuleEntity>> = dao.destinationRules()
    suspend fun rulesNow(): List<DestinationRuleEntity> = dao.rulesNow()
    /**
     * The destination of each queue item under the current rules, for [defaultDestination] (D-034),
     * with its torrent's sorting folder (D-066) and show folder (D-137). [rows] replace stored
     * `torrent_category` rows by key, to see where files would go after a change.
     */
    suspend fun resolver(
        defaultDestination: String,
        rules: List<DestinationRuleEntity>? = null,
        rows: Map<String, TorrentCategoryEntity>? = null,
    ): suspend (QueueItemEntity) -> Resolved {
        val p = placement(defaultDestination, rules, rows)
        return { item -> p.resolve(item, defaultDestination) }
    }

    /** What [resolver] uses: this account's rules, categories, settings and smart show folders. */
    suspend fun placement(
        defaultDestination: String,
        rules: List<DestinationRuleEntity>? = null,
        rows: Map<String, TorrentCategoryEntity>? = null,
    ): Placement {
        if (defaultDestination.isNotEmpty()) seedCategories(defaultDestination)
        return Placement(
            RuleIndex(rules ?: dao.rulesNow()), dao.torrentNames().associate { it.id to it.name }, torrentKeys(),
            dao.categoriesNow().associateBy { it.torrentKey } + rows.orEmpty(),
            autoSortNow(), showFoldersNow(), showRulesNow(), ::detect, ::categoryFiles, ::hasStarted, ::fileNames,
        )
    }

    /** Smart rename (D-143): the torrent's stored file names by TorBox path (not the decision row). */
    suspend fun fileNames(key: String): Map<String, String> = dao.fileNamesOf(key).filter { it.path.isNotEmpty() }.associate { it.path to it.name }
    suspend fun fileNameRows(key: String): List<FileNameEntity> = dao.fileNamesOf(key)
    suspend fun putFileNames(rows: List<FileNameEntity>) = dao.putFileNames(rows)
    suspend fun allFileNames(): List<FileNameEntity> = dao.allFileNames()

    /** Whether any file of the torrent has started (D-140): on disk, finished, saved or in the journal. */
    suspend fun hasStarted(torrentId: Long): Boolean = dao.hasStarted(torrentId, torrentKeys()[torrentId] ?: "id:$torrentId")

    /** The row [setCategory] would store, for a change's preview (D-137). */
    suspend fun categoryRow(torrentId: Long, category: Category): TorrentCategoryEntity {
        val key = torrentKeys()[torrentId] ?: "id:$torrentId"
        val detected = if (autoSortNow()) detect(torrentId) else null
        return withCategory(dao.categoriesNow().firstOrNull { it.torrentKey == key }, key, category, if (category == detected) SOURCE_AUTO else SOURCE_USER)
    }

    // ---- auto-sorting (D-066, spec 17-auto-sorting.md) ----

    val categories: Flow<List<TorrentCategoryEntity>> = dao.categories()
    /** View options kept per profile in the meta table (D-090, D-091). */
    fun viewPref(key: String): Flow<String?> = dao.meta(key)
    suspend fun setViewPref(key: String, value: String) = dao.putMeta(MetaEntity(key, value))

    val autoSort: Flow<Boolean> = dao.meta(LibraryDao.META_AUTO_SORT).map { it != "0" }

    suspend fun autoSortNow(): Boolean = dao.metaNow(LibraryDao.META_AUTO_SORT) != "0"
    suspend fun setAutoSort(on: Boolean) = dao.putMeta(MetaEntity(LibraryDao.META_AUTO_SORT, if (on) "1" else "0"))

    /** Smart rename (D-143): ask, always or never; ask unless set. */
    val smartRename: Flow<String> = dao.meta(LibraryDao.META_SMART_RENAME).map { it ?: SmartRename.ASK }
    suspend fun smartRenameNow(): String = dao.metaNow(LibraryDao.META_SMART_RENAME) ?: SmartRename.ASK
    suspend fun setSmartRename(mode: String) = dao.putMeta(MetaEntity(LibraryDao.META_SMART_RENAME, mode))

    /**
     * Smart rename's suggestions for a torrent's files not started yet (D-143), or empty when it
     * has none or the torrent's decision is stored (asked once).
     */
    suspend fun renameSuggestions(torrentId: Long, defaultDestination: String): List<SmartRename.Suggestion> {
        val key = torrentKeys()[torrentId] ?: "id:$torrentId"
        if (dao.fileNamesOf(key).any { it.path.isEmpty() }) return emptyList()
        val p = placement(defaultDestination)
        val started = dao.queueNow().filter { it.torrentId == torrentId && (it.bytesOnDisk > 0 || it.state == JobState.Completed.name) }.mapTo(HashSet()) { it.path }
        val name = dao.torrentNames().firstOrNull { it.id == torrentId }?.name.orEmpty()
        return SmartRename.suggest(categoryFiles(torrentId).map { it.path }, p.category(torrentId), p.show(torrentId), name).filter { it.path !in started }
    }

    /** Stores [picked] new names and the torrent's decision ("smart", or "kept" when none). */
    suspend fun storeRenames(torrentId: Long, picked: List<SmartRename.Suggestion>) {
        val key = torrentKeys()[torrentId] ?: "id:$torrentId"
        val now = nowUtc()
        val rows = picked.filter { it.new != null }.map { FileNameEntity(key, it.path, it.new!!, SmartRename.SOURCE, now) }
        dao.putFileNames(rows + FileNameEntity(key, "", "", if (rows.isEmpty()) SmartRename.KEPT else SmartRename.SOURCE, now))
    }

    // ---- show folders (D-137) ----

    val showFolders: Flow<Boolean> = dao.meta(LibraryDao.META_SHOW_FOLDERS).map { it != "0" }
    suspend fun showFoldersNow(): Boolean = dao.metaNow(LibraryDao.META_SHOW_FOLDERS) != "0"
    suspend fun setShowFolders(on: Boolean) = dao.putMeta(MetaEntity(LibraryDao.META_SHOW_FOLDERS, if (on) "1" else "0"))

    val showRules: Flow<List<ShowRule>> = dao.meta(LibraryDao.META_SHOW_RULES).map { ShowFolders.decodeRules(it) }
    suspend fun showRulesNow(): List<ShowRule> = ShowFolders.decodeRules(dao.metaNow(LibraryDao.META_SHOW_RULES))
    suspend fun setShowRules(rules: List<ShowRule>) = dao.putMeta(MetaEntity(LibraryDao.META_SHOW_RULES, ShowFolders.encodeRules(rules)))

    /** Stores show folders as the user chose them (Collect into show…, Not part of a show, Automatic), keeping each row's category or setting it to Shows. */
    suspend fun putShows(changes: Map<String, ShowChoice>) {
        if (changes.isEmpty()) return
        val stored = dao.categoriesNow().associateBy { it.torrentKey }
        dao.putCategories(changes.mapNotNull { (key, c) -> c.applyTo(stored[key], key, nowUtc()) })
        // Restore original names: smart rename's names go too, and it doesn't ask again.
        changes.filterValues { it.restore }.keys.forEach { key ->
            dao.forgetFileNames(key)
            dao.putFileNames(listOf(FileNameEntity(key, "", "", SmartRename.KEPT, nowUtc())))
        }
    }

    private suspend fun storedCategories(): Map<String, Category> =
        dao.categoriesNow().mapNotNull { r -> Category.of(r.category)?.let { r.torrentKey to it } }.toMap()

    /** What the rules make of a torrent's files as TorBox lists them. */
    suspend fun detect(torrentId: Long): Category = Categorizer.classify(categoryFiles(torrentId))

    /** A torrent's files as the rules see them (D-066, D-127). */
    suspend fun categoryFiles(torrentId: Long): List<Categorizer.Entry> =
        dao.filesOf(torrentId).map { Categorizer.Entry(it.path, it.size) }

    /** A torrent's stored category, if any, and the one the rules detect. */
    suspend fun categoryInfo(torrentId: Long): Pair<TorrentCategoryEntity?, Category> {
        val key = torrentKeys()[torrentId] ?: "id:$torrentId"
        return dao.categoriesNow().firstOrNull { it.torrentKey == key } to detect(torrentId)
    }

    /**
     * Decides a torrent's category for good, right before its first file downloads: from then on
     * its files stay where they are, whatever the setting or the rules later say.
     */
    suspend fun freezeCategory(torrentId: Long, defaultDestination: String) {
        seedCategories(defaultDestination)
        val key = torrentKeys()[torrentId] ?: "id:$torrentId"
        // Smart rename set to Always (D-143): the torrent's undecided names are decided now, before its first file.
        if (smartRenameNow() == SmartRename.ALWAYS) renameSuggestions(torrentId, defaultDestination).takeIf { it.isNotEmpty() }?.let { s -> storeRenames(torrentId, s.filter { it.ok }) }
        val row = dao.categoriesNow().firstOrNull { it.torrentKey == key }
        // Tidy paths (D-142) are decided with the category: on when nothing of the torrent has started.
        val tidy = row?.tidy ?: !hasStarted(torrentId)
        // With the rules of today; a row tidied before 0.7.41 keeps null, read as the first ones.
        val tidyRules = if (row?.tidy == null && tidy) TidyPaths.CURRENT else row?.tidyRules
        // A pre-schema-10 "none" (D-140) is decided now when nothing of the torrent has started.
        if (row?.show != null && !(row.legacyNone && !hasStarted(torrentId))) {
            if (row.tidy == null) dao.putCategories(listOf(row.copy(tidy = tidy, tidyRules = tidyRules)))
            return
        }
        // The show folder is decided with the category (D-137); a row the user set earlier gets its show now.
        val p = placement(defaultDestination)
        val c = p.category(torrentId)
        val show = p.show(torrentId)
        val base = row ?: TorrentCategoryEntity(key, c.name, SOURCE_AUTO, nowUtc())
        dao.putCategories(listOf(base.copy(show = show?.folder ?: "", showFlat = show?.flat == true, showSource = ShowFolders.SOURCE_AUTO, showRule = show?.rule, tidy = tidy, tidyRules = tidyRules)))
    }

    /**
     * The user's pick in Sort into. Picking the folder auto-sorting detects fixes it as detected
     * (shown "auto" with a lock), not as the user's own ("set"), so the caption says where it came
     * from (D-130).
     */
    suspend fun setCategory(torrentId: Long, category: Category) {
        val key = torrentKeys()[torrentId] ?: "id:$torrentId"
        val detected = if (autoSortNow()) detect(torrentId) else null
        val source = if (category == detected) SOURCE_AUTO else SOURCE_USER
        val old = dao.categoriesNow().firstOrNull { it.torrentKey == key }
        dao.putCategories(listOf(withCategory(old, key, category, source)))
    }

    /**
     * [old] (or a new row) with [category]. A show folder the user chose stays; otherwise it is
     * detected now and fixed with the category (D-137), the same as a change's preview works it out.
     */
    internal suspend fun withCategory(old: TorrentCategoryEntity?, key: String, category: Category, source: String): TorrentCategoryEntity {
        val now = nowUtc()
        val kept = old?.takeIf { it.showSource == ShowFolders.SOURCE_USER && it.category == category.name }
        val row = (old ?: TorrentCategoryEntity(key, category.name, source, now)).copy(category = category.name, source = source, setAt = now)
        if (kept != null) return row
        val undecided = row.copy(show = null, showFlat = false, showSource = null, showRule = null)
        val id = torrentKeys().entries.firstOrNull { it.value == key }?.key ?: key.removePrefix("id:").toLongOrNull()
        val show = if (id != null && category == Category.Shows) placement("", rows = mapOf(key to undecided)).show(id) else null
        return undecided.copy(show = show?.folder ?: "", showFlat = show?.flat == true, showSource = ShowFolders.SOURCE_AUTO, showRule = show?.rule)
    }

    suspend fun putCategories(rows: List<TorrentCategoryEntity>) = dao.putCategories(rows)
    suspend fun categoriesNow(): List<TorrentCategoryEntity> = dao.categoriesNow()

    /** Keeps the given torrents unsorted where they have no category yet (files from before auto-sorting). */
    suspend fun keepUnsorted(torrentKeys: Collection<String>) {
        if (torrentKeys.isEmpty()) return
        val at = nowUtc()
        dao.addCategoriesIfAbsent(torrentKeys.distinct().map { TorrentCategoryEntity(it, Category.None.name, SOURCE_KEPT, at, show = "") })
    }

    private val seedLock = kotlinx.coroutines.sync.Mutex()

    /**
     * Once per library (the first start with auto-sorting): torrents that already have files on
     * disk, saved records or downloads in the journal stay unsorted, so nothing moves and no
     * partial file starts again from zero.
     */
    internal suspend fun seed(defaultDestination: String) = seedCategories(defaultDestination)

    private suspend fun seedCategories(defaultDestination: String) = seedLock.withLock {
        if (dao.metaNow(LibraryDao.META_CATEGORIES_SEEDED) != null) return@withLock
        val keys = torrentKeys()
        val index = RuleIndex(dao.rulesNow())
        val names = dao.torrentNames().associate { it.id to it.name }
        val kept = HashSet<String>()
        for (item in dao.queueNow()) {
            val started = item.job == JobState.Completed || item.bytesOnDisk > 0 || run {
                val target = java.io.File(index.resolve(item.torrentId, TreePaths.of(names[item.torrentId] ?: "", item.path), defaultDestination).base, item.path)
                target.exists() || app.softfog.tbdm.download.Sidecar.fileFor(target).exists()
            }
            if (started) kept += keys[item.torrentId] ?: "id:${item.torrentId}"
        }
        dao.savedNow().mapTo(kept) { it.torrentKey }
        dao.journalTorrentIds().mapTo(kept) { keys[it] ?: "id:$it" }
        keepUnsorted(kept)
        dao.putMeta(MetaEntity(LibraryDao.META_CATEGORIES_SEEDED, nowUtc()))
    }

    /** The tree path of each file, by torrent name, for rules set on nodes. */
    suspend fun torrentName(id: Long): String? = dao.torrentNames().firstOrNull { it.id == id }?.name
    suspend fun torrentNames(): Map<Long, String> = dao.torrentNames().associate { it.id to it.name }

    suspend fun setRule(torrentId: Long, relPath: String, destination: String) = dao.putRule(DestinationRuleEntity(torrentId, relPath, destination))
    suspend fun clearRule(torrentId: Long, relPath: String) = dao.deleteRule(torrentId, relPath)

    /** Records a job's state (D-033); [bytes] null keeps the stored bytes on disk. */
    suspend fun setJob(torrentId: Long, fileId: Long, state: JobState, reason: String? = null, bytes: Long? = null) =
        dao.setJob(torrentId, fileId, state.name, reason, bytes, java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString())

    suspend fun queueNow(): List<QueueItemEntity> = dao.queueNow()

    /** Renumbers a queue from 0.6.6 or earlier once: finished and skipped jobs give up their numbers (D-089). */
    suspend fun normalizeQueue() = dao.normalizeQueue()

    /** The download journal (D-059): append one finished download; the newest entry per file. */
    suspend fun addJournal(entry: JournalEntity) = dao.addJournal(entry)
    val latestJournal: Flow<List<JournalEntity>> = dao.latestJournal()
    val journal: Flow<List<JournalEntity>> = dao.journal()
    suspend fun filesNow(): List<FileEntity> = dao.filesNow()
    /**
     * Gives jobs and saved records TorBox's own path where an older version stored the display name
     * in front. A saved record says where its copy is, so it is only recognised again. A started
     * job's place is worked out from its path, so it changes only for [moving] torrents, whose files
     * move with it. Returns how many jobs changed.
     */
    suspend fun correctPaths(moving: Set<Long>): Int {
        for (r in dao.savedNow()) {
            val real = TreePaths.real(r.path, dao.file(r.torrentId, r.fileId)?.path)
            if (real != r.path) dao.setSavedPath(r.torrentId, r.fileId, r.path, real)
        }
        var n = 0
        for (q in dao.queueNow()) {
            if (q.owner != null || (q.torrentId !in moving && (q.bytesOnDisk > 0 || q.job == JobState.Completed || q.job == JobState.Downloading))) continue
            val real = TreePaths.real(q.path, dao.file(q.torrentId, q.fileId)?.path)
            if (real != q.path) { dao.setQueuePath(q.torrentId, q.fileId, real); n++ }
        }
        return n
    }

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
        torrentId: Long, fileId: Long, stored: String, size: Long, absolute: java.io.File, source: String, torrentKey: String? = null,
    ): Pair<EndpointEntity, Boolean>? {
        val path = TreePaths.real(stored, dao.file(torrentId, fileId)?.path)
        val loc = SavedPaths.locate(absolute.path, app.softfog.tbdm.storage.SafBackend.primaryRoot.path) ?: return null
        val (endpoint, created) = ensureVolumeEndpoint(loc.volumeId)
        val key = torrentKey ?: torrentKeys()[torrentId] ?: "id:$torrentId"
        val fresh = SavedFileEntity(endpoint.id, loc.relPath, key, path, torrentId, fileId, size, nowUtc(), source, withContext(Dispatchers.IO) { runCatching { Fingerprint.of(absolute, size) }.getOrNull() })
        // A download replaces a copy of the same file that can't be found on an attached storage
        // (Relink's Download again, D-130): that record is kept until now, then becomes this one.
        if (source == "download") replacedStale(key, path, size, loc)?.let { stale -> dao.moveSaved(stale, fresh); return endpoint to created }
        dao.putSaved(listOf(fresh))
        return endpoint to created
    }

    /** A record of this file whose storage is attached but whose copy isn't there (D-130); [SavedPaths.stale] decides. */
    private suspend fun replacedStale(key: String, path: String, size: Long, at: VolumePath): SavedFileEntity? {
        val copies = dao.savedNow().filter { it.torrentKey == key && it.path == path }
        if (copies.isEmpty()) return null
        val eps = dao.endpointsNow().associateBy { it.id }
        val primary = app.softfog.tbdm.storage.SafBackend.primaryRoot
        val roots = eps.values.mapNotNull { it.volumeId }.distinct()
            .associateWith { v -> if (v == SavedPaths.PRIMARY) primary else java.io.File("/storage/$v") }
            .filterValues { it.isDirectory }
        return SavedPaths.stale(copies, { r -> SavedPaths.state(r, eps[r.endpointId], roots) { f -> if (f.isFile) f.length() else null } }, at, size)
    }

    suspend fun setFingerprints(found: Map<SavedFileEntity, String>) = dao.setFingerprints(found)
    suspend fun putSaved(rows: List<SavedFileEntity>) = dao.putSaved(rows)
    suspend fun addSavedIfAbsent(rows: List<SavedFileEntity>) = dao.addSavedIfAbsent(rows)
    suspend fun forgetSaved(rows: List<SavedFileEntity>) = rows.forEach { dao.deleteSaved(it.endpointId, it.relPath) }
    suspend fun moveSaved(old: SavedFileEntity, new: SavedFileEntity) = dao.moveSaved(old, new)

    /**
     * A file TBxDM moved from [from] to [to] (D-086): its saved record moves with it, so the
     * Library, Transfers and Saved keep seeing it. Returns false when there was no record to move
     * or [to] isn't on a storage volume TBxDM knows.
     */
    suspend fun followMove(from: java.io.File, to: java.io.File): Boolean {
        val root = app.softfog.tbdm.storage.SafBackend.primaryRoot.path
        val loc = SavedPaths.locate(to.path, root) ?: return false
        val records = dao.savedNow()
        if (SavedPaths.recordAt(records, from.path, root) == null) return false
        val (endpoint, _) = ensureVolumeEndpoint(loc.volumeId)
        val (old, new) = SavedPaths.followMove(records, from.path, endpoint.id, loc.relPath, root) ?: return false
        dao.moveSaved(old, new)
        return true
    }

    suspend fun addWatched(rows: List<WatchedEntity>) = dao.addWatched(rows)
    suspend fun clearWatched(keys: List<Pair<String, String>>) = dao.clearWatched(keys)

    // ---- adding, removing and the Archive (D-097..D-100, spec 10-torrent-management.md) ----

    /** Archived torrents (removed from TorBox with "Keep a copy in Archive"). */
    val archive: Flow<List<TorrentRecordEntity>> = dao.archived()
    /** Every record, live and archived, for first-added dates. */
    val records: Flow<List<TorrentRecordEntity>> = dao.records()

    private suspend fun api(): TorBoxApi {
        val current = profiles.profiles.first().firstOrNull { it.id == profile.id } ?: profile
        return TorBoxApi(http, profiles.apiKey(current))
    }

    /** What to add: a magnet (or a hash made into one), or a `.torrent` file. */
    sealed interface AddSource {
        val hash: String?
        val label: String
        data class Magnet(val magnet: String, override val hash: String?, override val label: String) : AddSource
        data class File(val fileName: String, val bytes: ByteArray, override val label: String) : AddSource {
            override val hash: String? get() = null
            override fun equals(other: Any?) = other is File && other.fileName == fileName && other.bytes.contentEquals(bytes)
            override fun hashCode() = fileName.hashCode()
        }
    }

    /** One add's result, for the sheet's result list. */
    @kotlinx.serialization.Serializable
    data class AddOutcome(val label: String, val ok: Boolean, val cached: Boolean, val message: String)

    /**
     * Adds one torrent to TorBox (online) and writes its record: first added now, unless TBxDM
     * already knew it (a restore, or a re-add of a torrent it saw before), whose date is kept.
     * [restoring] is the Archive entry being restored: it leaves the Archive on success, or
     * keeps the reason on failure.
     */
    suspend fun addTorrent(source: AddSource, name: String?, seed: Int?, restoring: TorrentRecordEntity? = null): AddOutcome {
        val result = try {
            when (source) {
                is AddSource.Magnet -> api().addMagnet(source.magnet, name, seed)
                is AddSource.File -> api().addTorrentFile(source.fileName, source.bytes, name, seed)
            }
        } catch (e: app.softfog.tbdm.api.TorBoxException) {
            val why = e.message ?: "TorBox refused it"
            restoring?.let { dao.putRecords(listOf(it.copy(restoreError = why))) }
            app.softfog.tbdm.log.AppLog.i("Torrents") { "Add failed: $why" }
            return AddOutcome(source.label, ok = false, cached = false, message = why)
        }
        val hash = result.created.hash?.let(TorrentInput::normaliseHash) ?: source.hash ?: restoring?.hash
        val key = hash ?: result.created.torrentId?.let { "id:$it" }
        var leftArchive = restoring != null
        if (key != null) {
            val known = dao.record(key) ?: restoring
            if (known?.archived == true) leftArchive = true
            val magnet = (source as? AddSource.Magnet)?.magnet
            dao.putRecords(listOf(TorrentRecordEntity(
                torrentKey = key, hash = hash,
                name = result.created.name ?: known?.name ?: name ?: source.label,
                size = known?.size ?: 0, fileCount = known?.fileCount ?: 0,
                firstAddedAt = known?.firstAddedAt ?: nowUtc(),
                firstAddedSource = known?.firstAddedSource ?: TorrentRecordEntity.SOURCE_TBDM,
                // A magnet with trackers is worth keeping; one rebuilt from the hash adds nothing.
                magnet = magnet?.takeIf { TorrentInput.trackers(it) > 0 } ?: known?.magnet,
                torrentFile = (source as? AddSource.File)?.bytes ?: known?.torrentFile,
                torrentFileName = (source as? AddSource.File)?.fileName ?: known?.torrentFileName,
                torboxId = result.created.torrentId ?: known?.torboxId, cachedAt = known?.cachedAt,
            )))
            if (restoring != null && restoring.torrentKey != key) dao.deleteRecord(restoring.torrentKey)
        }
        if (leftArchive) writeArchiveFile()
        val label = result.created.name ?: source.label
        app.softfog.tbdm.log.AppLog.i("Torrents") { "Added ${if (restoring != null) "back " else ""}$label (${result.detail ?: "no detail"})" }
        return AddOutcome(
            label, ok = true, cached = result.cached,
            message = if (result.cached) "Cached, ready to download" else result.detail ?: "Added, TorBox is fetching it",
        )
    }

    /**
     * Removes a torrent from TorBox (online), then from the cache and the queue (jobs not
     * finished yet; finished ones stay in Transfers → Completed until cleared). With [archive]
     * its record keeps a snapshot of its files and goes to the Archive; without, the record is
     * forgotten. Throws [app.softfog.tbdm.api.TorBoxException] when TorBox refuses: then nothing
     * changes here.
     */
    suspend fun removeTorrent(torrentId: Long, archive: Boolean) {
        val torrent = dao.torrentsNow().firstOrNull { it.id == torrentId } ?: return
        val key = SavedPaths.torrentKey(torrent.hash, torrent.id)
        val files = dao.filesOf(torrentId)
        val known = dao.record(key)
        val api = api()
        // The full magnet, with trackers, if TorBox will export it (UNVERIFIED for cached torrents).
        val exported = if (archive && known?.magnet == null && known?.torrentFile == null) {
            runCatching { kotlinx.coroutines.withTimeout(15_000) { api.exportMagnet(torrentId) } }.getOrNull()?.takeIf { it.startsWith("magnet:", true) }
        } else null
        api.deleteTorrent(torrentId)
        if (archive) {
            dao.putRecords(listOf(TorrentRecordEntity(
                torrentKey = key, hash = torrent.hash?.lowercase(), name = torrent.name, size = torrent.size, fileCount = files.size,
                firstAddedAt = known?.firstAddedAt ?: torrent.createdAt?.let { Instant.ofEpochMilli(it).toString() } ?: nowUtc(),
                firstAddedSource = known?.firstAddedSource ?: TorrentRecordEntity.SOURCE_TORBOX,
                magnet = known?.magnet ?: exported, torrentFile = known?.torrentFile, torrentFileName = known?.torrentFileName,
                torboxId = torrentId, cachedAt = torrent.cachedAt ?: known?.cachedAt,
                archivedAt = nowUtc(),
                filesJson = TorrentRecordEntity.filesJson(files.sortedBy { it.path }.map { ArchiveFile(it.path, it.size) }),
            )))
        } else {
            dao.deleteRecord(key)
        }
        // Without renumbering: the positions count across every account, and the caller renumbers (D-118).
        dao.queueNow().filter { it.torrentId == torrentId && it.job != JobState.Completed }.forEach { dao.deleteJob(it.torrentId, it.fileId) }
        dao.deleteTorrent(torrentId)
        writeArchiveFile()
        app.softfog.tbdm.log.AppLog.i("Torrents") {
            "Removed ${torrent.name} from TorBox" + if (archive) " and archived it (magnet: ${if (known?.magnet != null || exported != null) "kept" else "hash only"})" else " permanently"
        }
    }

    /** Takes a torrent out of the Archive for good (asked first). */
    suspend fun forgetArchived(key: String) {
        dao.deleteRecord(key)
        writeArchiveFile()
    }

    /** Puts entries back into the Archive (Undo, or an import). Never replaces a live record. */
    suspend fun putArchived(rows: List<TorrentRecordEntity>) {
        val live = dao.recordsNow().filter { !it.archived }.map { it.torrentKey }.toSet()
        dao.putRecords(rows.filter { it.torrentKey !in live })
        writeArchiveFile()
    }

    private val internalRoot get() = java.io.File(app.softfog.tbdm.storage.SafBackend.primaryRoot, app.softfog.tbdm.ui.common.TBXDM_ROOT)

    /** The archive file in internal storage (D-099); [archiveFiles] lists its copies. */
    fun archiveFile(): java.io.File = BackupFolder.copies(internalRoot, internalRoot, ArchiveFileDoc.fileName(profile.accountId)).first()

    /** Every copy of the archive file, internal storage's first, for the default download folder [destination]. */
    fun archiveFiles(destination: String): List<java.io.File> =
        BackupFolder.copies(internalRoot, java.io.File(destination), ArchiveFileDoc.fileName(profile.accountId))

    /** The newest archive file's contents, when this profile's Archive is empty and the file holds entries (offered for import). */
    suspend fun archiveFileOffer(): ArchiveFileDoc? = withContext(Dispatchers.IO) {
        if (dao.recordsNow().any { it.archived }) return@withContext null
        // Each storage's own root too: after a reinstall the default starts on internal storage.
        val roots = runCatching { Volumes.mounted(context) }.getOrDefault(emptyList()).map { java.io.File(it.root, app.softfog.tbdm.ui.common.TBXDM_ROOT) }
        val copies = archiveFiles(profiles.destination.first()) + roots.map { java.io.File(java.io.File(it, BackupFolder.DIR), ArchiveFileDoc.fileName(profile.accountId)) }
        val files = copies.flatMap { listOf(it, BackupFolder.oldPlace(it, ArchiveFileDoc.oldFileName(profile.accountId))) }
        BackupFolder.newest(files, ArchiveFileDoc::decode) { it.writtenAt }?.second?.takeIf { it.torrents.isNotEmpty() }
    }

    private val archiveLock = kotlinx.coroutines.sync.Mutex()

    /** Rewrites the archive file from the database now (self-check's fix, D-105). */
    suspend fun rewriteArchiveFile() = writeArchiveFile()

    /**
     * Keeps the archive file's copies in place: at start and when the default download folder changes
     * to [destination], a copy that is missing, unreadable or still at its old place is written again,
     * and the one in the [previous] default folder goes.
     */
    suspend fun keepArchiveFiles(previous: String?, destination: String) {
        val files = archiveFiles(destination)
        val missing = withContext(Dispatchers.IO) {
            files.any { f -> BackupFolder.oldPlace(f, ArchiveFileDoc.oldFileName(profile.accountId)).isFile || !f.isFile || ArchiveFileDoc.decode(f.readText()) == null }
        }
        // An empty Archive writes nothing here: a file from before a reinstall may still be offered.
        if (missing && dao.recordsNow().any { it.archived }) writeArchiveFile(destination)
        if (previous == null) return
        withContext(Dispatchers.IO) {
            if (files.first().isFile) (archiveFiles(previous) - files.toSet()).filter { it.isFile }.forEach { old ->
                runCatching { BackupFolder.remove(storage.backendFor(old), old) }
                    .onFailure { e -> app.softfog.tbdm.log.AppLog.e("Torrents", e) { "Couldn't remove the old archive file ${old.path}: ${e.message}" } }
            }
        }
    }

    private val storage by lazy { app.softfog.tbdm.storage.SafBackend.router(context) }

    /** Rewrites every copy of the archive file atomically (temp + fsync + rename); logged, never fatal. */
    private suspend fun writeArchiveFile(destination: String? = null) = archiveLock.withLock {
        withContext(Dispatchers.IO) {
            val oldName = ArchiveFileDoc.oldFileName(profile.accountId)
            val files = archiveFiles(destination ?: profiles.destination.first())
            val records = dao.recordsNow()
            // Nothing archived and no file yet: nothing to write (no empty files left behind).
            // An existing file is rewritten even when empty, so it never offers torrents
            // that were restored or deleted from the Archive since.
            if (records.none { it.archived } && files.none { it.exists() || BackupFolder.oldPlace(it, oldName).exists() }) return@withContext
            val text = ArchiveFileDoc.JSON.encodeToString(ArchiveFileDoc.serializer(), ArchiveFileDoc.of(profile.accountId, nowUtc(), records))
            for (file in files) runCatching { BackupFolder.write(storage.backendFor(file), file, text, oldName) }
                .onSuccess { w -> w.removedOld?.let { old -> app.softfog.tbdm.log.AppLog.i("Torrents") { "The archive file is now ${file.path}; removed ${old.path}" } } }
                .onFailure { e -> app.softfog.tbdm.log.AppLog.e("Torrents", e) { "Archive file ${file.path} not written: ${e.message}" } }
        }
    }

    /** A refresh's effect on the records (D-098): first sight, new ids, archived torrents back in TorBox. */
    private suspend fun syncRecords(list: List<TorrentDto>) {
        val existing = dao.recordsNow().associateBy { it.torrentKey }
        val live = list.map { t ->
            RecordSync.Live(
                SavedPaths.torrentKey(t.hash, t.id), t.hash?.lowercase(), t.id, t.name, t.size, t.files.size,
                parseTorBoxTime(t.createdAt)?.truncatedTo(ChronoUnit.SECONDS)?.toString(), parseTorBoxTime(t.cachedAt)?.toEpochMilli(),
                t.magnet?.takeIf { it.startsWith("magnet:", true) },
            )
        }
        val changes = RecordSync.changes(live, existing, nowUtc())
        if (changes.isEmpty()) return
        dao.putRecords(changes)
        if (changes.any { existing[it.torrentKey]?.archived == true }) writeArchiveFile()
    }

    /** The database stays open: it is shared with the download service (see [LibraryDb.open]). */
    fun close() = Unit

    companion object {
        const val SOURCE_AUTO = "auto"
        const val SOURCE_USER = "user"
        const val SOURCE_KEPT = "kept"
    }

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

package app.softfog.tbdm.data

import android.content.Context
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient

/**
 * Every TorBox account read together (D-080, D-118, spec 03-accounts-onboarding.md).
 *
 * Each profile keeps its own database ([AccountLibrary]). This reads them as one:
 * - The Library (torrents, files, refresh, adding and removing torrents, the Archive, view
 *   preferences) is the browsing profile's, [profile].
 * - The queue is one list for every account: its positions count across all of them, so the run
 *   and Transfers see one order. Each job carries its profile in [QueueItemEntity.account].
 * - History, Saved, Watched, sorting folders and destination rules show every account.
 * - Writes go to the profile that owns the torrent. Torrent ids are taken to be unique across
 *   accounts (TorBox's own ids, UNVERIFIED); the browsing profile wins if two ever matched.
 *
 * A session's mirror ([single]) is one database holding the host's accounts together, already
 * marked by the host; its Library shows the host's browsing profile ([LibraryDao.META_ACTIVE_ACCOUNT]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryRepository(
    private val context: Context,
    private val profile: Profile,
    private val profiles: ProfileStore,
    private val http: OkHttpClient,
    /** A session's mirror: one database, nothing else to read with it. */
    private val single: Boolean = false,
) {
    private val active = AccountLibrary(context, profile, profiles, http)
    private val opened = HashMap<String, AccountLibrary>().apply { put(profile.id, active) }

    @Synchronized
    private fun member(p: Profile): AccountLibrary = opened.getOrPut(p.id) { AccountLibrary(context, p, profiles, http) }

    /** Each account's library, the browsing one first. */
    val members: Flow<List<AccountLibrary>> =
        if (single) flowOf(listOf(active))
        else profiles.profiles.map { list -> listOf(active) + list.filter { it.id != profile.id }.map(::member) }
            .distinctUntilChanged { a, b -> a.map { it.owner.id } == b.map { it.owner.id } }

    private suspend fun all(): List<AccountLibrary> = members.first()

    private fun <T> merged(read: (AccountLibrary) -> Flow<List<T>>): Flow<List<T>> =
        members.flatMapLatest { ms -> ms.map(read).reduce { a, b -> combine(a, b) { x, y -> x + y } } }

    private fun QueueItemEntity.of(m: AccountLibrary) = if (account == null) copy(account = m.owner.id) else this
    private fun TorrentEntity.of(m: AccountLibrary) = if (account == null) copy(account = m.owner.id) else this
    private fun JournalEntity.of(m: AccountLibrary) =
        copy(id = AccountMarkers.journalId(m.owner.ordinal, id), account = account ?: m.owner.id)
    private fun SessionEntity.of(m: AccountLibrary) =
        copy(id = AccountMarkers.journalId(m.owner.ordinal, id), account = account ?: m.owner.id)

    /** The account that owns a torrent: the browsing one if it knows it, else the first that does. */
    private suspend fun ownerOf(torrentId: Long): AccountLibrary {
        val ms = all()
        if (ms.size == 1) return ms[0]
        return ms.firstOrNull { it.dao.knowsTorrent(torrentId) } ?: active
    }

    /** The account that owns a torrent key (hash, or "id:<id>"). */
    private suspend fun ownerOfKey(key: String): AccountLibrary {
        val ms = all()
        if (ms.size == 1) return ms[0]
        return ms.firstOrNull { m -> key in m.torrentKeys().values || m.dao.knowsKey(key) } ?: active
    }

    /** The profile id a torrent's jobs download with. */
    suspend fun accountOf(torrentId: Long): String = ownerOf(torrentId).owner.id

    /** The TorBox account id of the profile that owns a torrent, for sidecars (spec 08-downloads.md). */
    suspend fun accountIdFor(torrentId: Long): Long? = ownerOf(torrentId).accountId

    // ---- the browsing profile ----

    /** Whole-table access for session sync (D-111): every account together on a host; a mirror is written through its own database. */
    val mirror: MirrorDao get() = if (single) active.mirror else UnionMirror()
    val database: LibraryDb get() = active.database
    val profileId: String get() = profile.id
    val accountId: Long? get() = profile.accountId

    /** The profile whose Library a mirror shows: the host's browsing profile. */
    private val shownAccount: Flow<String?> =
        if (single) active.viewPref(LibraryDao.META_ACTIVE_ACCOUNT) else flowOf(profile.id)

    /** The Library's torrents: the browsing profile's. */
    val torrents: Flow<List<TorrentEntity>> =
        combine(active.torrents, shownAccount) { list, shown ->
            list.map { it.of(active) }.filter { shown == null || it.account == shown || (single && it.account == profile.id) }
        }

    /** Every account's torrents, for names and keys of jobs from any account. */
    val allTorrents: Flow<List<TorrentEntity>> = merged { m -> m.torrents.map { l -> l.map { it.of(m) } } }

    val torboxAddedAt: Flow<Map<Long, Long?>> = active.torboxAddedAt

    /** The Library's files: the browsing profile's. */
    val files: Flow<List<FileEntity>> =
        if (!single) active.files
        else combine(active.files, torrents) { f, t -> val ids = t.mapTo(HashSet()) { it.id }; if (ids.size == 0) f else f.filter { it.torrentId in ids } }

    /** Every account's files, to tell which jobs' files are still on TorBox. */
    val allFiles: Flow<List<FileEntity>> = if (single) active.files else merged { it.files }

    val refreshedAt: Flow<String?> = active.refreshedAt

    suspend fun refresh(bypassCache: Boolean, onProgress: (pages: Int, torrents: Int) -> Unit): RefreshResult =
        active.refresh(bypassCache, onProgress)

    fun viewPref(key: String): Flow<String?> = active.viewPref(key)
    suspend fun setViewPref(key: String, value: String) = active.setViewPref(key, value)

    val autoSort: Flow<Boolean> = active.autoSort
    suspend fun autoSortNow(): Boolean = active.autoSortNow()
    /** One setting for every account (a session setting, D-108). */
    suspend fun setAutoSort(on: Boolean) = all().forEach { it.setAutoSort(on) }

    /** Smart rename (D-143), a session setting for every account like auto-sorting. */
    val smartRename: Flow<String> = active.smartRename
    suspend fun smartRenameNow(): String = active.smartRenameNow()
    suspend fun setSmartRename(mode: String) = all().forEach { it.setSmartRename(mode) }
    suspend fun renameSuggestions(torrentId: Long, defaultDestination: String) = ownerOf(torrentId).renameSuggestions(torrentId, defaultDestination)
    suspend fun storeRenames(torrentId: Long, picked: List<SmartRename.Suggestion>) = ownerOf(torrentId).storeRenames(torrentId, picked)

    // ---- the one queue (D-080) ----

    private val queueLock = Mutex()

    val queue: Flow<List<QueueItemEntity>> =
        merged { m -> m.queue.map { l -> l.map { it.of(m) } } }.map { l -> if (single) l else l.sortedBy { it.position } }

    private suspend fun queueAll(): List<QueueItemEntity> {
        val ms = all()
        return ms.flatMap { m -> m.dao.queueNow().map { it.of(m) } }.let { if (ms.size == 1) it else it.sortedBy { q -> q.position } }
    }

    /** Writes the queue back numbered 1..N across every account, jobs still to download first (D-089). */
    private suspend fun writeQueue(ordered: List<QueueItemEntity>) {
        val numbered = queueOrder(ordered).mapIndexed { i, q -> q.copy(position = i + 1) }
        val ms = all()
        if (ms.size == 1) { ms[0].dao.replaceQueue(numbered); return }
        val by = numbered.groupBy { q -> ms.firstOrNull { it.owner.id == q.account } ?: active }
        ms.forEach { m ->
            val rows = by[m].orEmpty().map { it.copy(account = m.owner.id) }
            if (m.dao.queueNow() != rows) m.dao.replaceQueue(rows)
        }
    }

    suspend fun queueNow(): List<QueueItemEntity> = queueAll()

    /** Appends files not already queued, in the given order; each to the account that owns its torrent. */
    suspend fun enqueue(items: List<QueueItemEntity>) = queueLock.withLock {
        val current = queueAll()
        val have = current.mapTo(HashSet()) { it.torrentId to it.fileId }
        val added = items.filter { have.add(it.torrentId to it.fileId) }
        if (added.isEmpty()) return@withLock
        val owners = HashMap<Long, String>()
        writeQueue(current + added.map { q -> q.copy(account = q.account ?: owners.getOrPut(q.torrentId) { accountOf(q.torrentId) }) })
    }

    /**
     * Queues [items] for the user's own add. Files whose destination is on storage that
     * isn't attached follow the default folder from now on ([DownloadAgain]). Returns those files.
     */
    suspend fun enqueueToDownload(items: List<QueueItemEntity>, defaultDestination: String): List<DownloadAgain.Released> {
        val real = items.map { it.copy(path = realPath(it)) }
        val released = releaseDetached(real, defaultDestination)
        enqueue(real)
        return released
    }

    /** TorBox's own path of a job's file ([TreePaths.real]). */
    suspend fun realPath(item: QueueItemEntity): String = if (item.owner != null) item.path else TreePaths.real(item.path, file(item.torrentId, item.fileId)?.path)

    /** [AccountLibrary.correctPaths] for every account. */
    suspend fun correctPaths(moving: Set<Long> = emptySet()): Int = queueLock.withLock { all().sumOf { it.correctPaths(moving) } }

    /** The rule change of [enqueueToDownload] alone, for a job already in the queue. */
    suspend fun releaseDetached(items: List<QueueItemEntity>, defaultDestination: String): List<DownloadAgain.Released> {
        if (items.isEmpty()) return emptyList()
        val names = torrentNames()
        val rules = RuleIndex(rulesNow())
        val attached = app.softfog.tbdm.download.StorageAccess::attached
        val again = items.map { DownloadAgain.Item(it.torrentId, TreePaths.of(names[it.torrentId] ?: "", it.path)) }
        val released = DownloadAgain.release(again, rules, defaultDestination, attached)
        DownloadAgain.kept(again, released, rules, defaultDestination, attached).forEach { line -> app.softfog.tbdm.log.AppLog.i("Destination") { line } }
        released.forEach { r ->
            setRule(r.torrentId, r.treePath, FOLLOW_DEFAULT)
            app.softfog.tbdm.log.AppLog.i("Destination") { "${r.treePath}: ${r.from} isn't attached; follows the default folder $defaultDestination" }
        }
        return released
    }

    suspend fun dequeue(keys: Set<Pair<Long, Long>>) = queueLock.withLock {
        val current = queueAll()
        val kept = current.filterNot { (it.torrentId to it.fileId) in keys }
        if (kept.size != current.size) writeQueue(kept)
    }

    /** Moves one job to [position] (1-based) in the one queue; jobs of any account reflow. */
    suspend fun moveTo(torrentId: Long, fileId: Long, position: Int) = queueLock.withLock {
        val current = queueAll().toMutableList()
        val from = current.indexOfFirst { it.torrentId == torrentId && it.fileId == fileId }
        if (from < 0) return@withLock
        val item = current.removeAt(from)
        current.add((position - 1).coerceIn(0, current.size), item)
        writeQueue(current)
    }

    /** Renumbers the queue: once after an upgrade, and when accounts' queues meet for the first time. */
    suspend fun normalizeQueue() = queueLock.withLock {
        val current = queueAll()
        if (current != queueOrder(current).mapIndexed { i, q -> q.copy(position = i + 1) }) writeQueue(current)
    }

    /**
     * Records a job's state (D-033); [bytes] null keeps the stored bytes on disk. A job that
     * finishes or is skipped gives up its number; one to download again joins the end (D-089).
     */
    suspend fun setJob(torrentId: Long, fileId: Long, state: JobState, reason: String? = null, bytes: Long? = null) = queueLock.withLock {
        val before = queueAll()
        val old = before.firstOrNull { it.torrentId == torrentId && it.fileId == fileId } ?: return@withLock
        val owner = all().firstOrNull { it.owner.id == old.account } ?: ownerOf(torrentId)
        owner.dao.setJobRow(torrentId, fileId, state.name, reason, bytes, java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString())
        if (old.job.pending == state.pending) return@withLock
        val now = queueAll()
        val item = now.first { it.torrentId == torrentId && it.fileId == fileId }
        val rest = now - item
        writeQueue(if (state.pending) rest.filter { it.job.pending } + item + rest.filterNot { it.job.pending } else now)
    }

    /** Stores what only this device keeps for another device's job (D-122): a fresh link, say. */
    suspend fun setGuest(torrentId: Long, fileId: Long, guest: String?) = queueLock.withLock {
        val old = queueAll().firstOrNull { it.torrentId == torrentId && it.fileId == fileId } ?: return@withLock
        val owner = all().firstOrNull { it.owner.id == old.account } ?: ownerOf(torrentId)
        owner.dao.setGuestRow(torrentId, fileId, guest)
    }

    /** Renumbers after an account changed its own share of the queue (removing a torrent). */
    private suspend fun renumber() = normalizeQueue()

    // ---- destinations and sorting folders, every account ----

    val rules: Flow<List<DestinationRuleEntity>> = merged { it.rules }
    suspend fun rulesNow(): List<DestinationRuleEntity> = all().flatMap { it.rulesNow() }
    suspend fun setRule(torrentId: Long, relPath: String, destination: String) = ownerOf(torrentId).setRule(torrentId, relPath, destination)
    suspend fun clearRule(torrentId: Long, relPath: String) = ownerOf(torrentId).clearRule(torrentId, relPath)

    /**
     * The destination of each job under the current rules, for [defaultDestination] (D-034), with
     * its torrent's sorting folder (D-066) and show folder (D-137), for jobs of every account.
     * [rows] replace stored `torrent_category` rows by key, to preview a change.
     */
    suspend fun resolver(
        defaultDestination: String,
        rules: List<DestinationRuleEntity>? = null,
        rows: Map<String, TorrentCategoryEntity>? = null,
        plainNames: Set<String> = emptySet(),
    ): suspend (QueueItemEntity) -> Resolved {
        val p = placement(defaultDestination, rules, rows, plainNames)
        return { item -> p.resolve(item, defaultDestination) }
    }

    /** Every account's placement in one; the shown account's settings and smart show folders decide. */
    suspend fun placement(
        defaultDestination: String,
        rules: List<DestinationRuleEntity>? = null,
        rows: Map<String, TorrentCategoryEntity>? = null,
        /** Torrent keys to work out as if smart rename had stored no names. */
        plainNames: Set<String> = emptySet(),
    ): Placement {
        all().forEach { it.seed(defaultDestination) }
        return Placement(
            RuleIndex(rules ?: rulesNow()), torrentNames(), torrentKeys(),
            categoriesNow().associateBy { it.torrentKey } + rows.orEmpty(),
            autoSortNow(), showFoldersNow(), showRulesNow(), ::detect, ::categoryFiles, ::hasStarted, { k -> if (k in plainNames) emptyMap() else fileNames(k) },
        )
    }

    val categories: Flow<List<TorrentCategoryEntity>> = merged { it.categories }
    suspend fun categoriesNow(): List<TorrentCategoryEntity> = all().flatMap { it.categoriesNow() }
    suspend fun detect(torrentId: Long): Category = ownerOf(torrentId).detect(torrentId)
    suspend fun categoryFiles(torrentId: Long): List<Categorizer.Entry> = ownerOf(torrentId).categoryFiles(torrentId)
    /** Whether any file of the torrent has started (D-140). */
    suspend fun hasStarted(torrentId: Long): Boolean = ownerOf(torrentId).hasStarted(torrentId)

    /** Smart rename (D-143): stored names by TorBox path, the torrent's rows, and writing them. */
    suspend fun fileNames(key: String): Map<String, String> = ownerOfKey(key).fileNames(key)
    suspend fun fileNameCount(): Int = all().sumOf { m -> m.allFileNames().count { it.path.isNotEmpty() } }
    suspend fun fileNameRows(key: String): List<FileNameEntity> = ownerOfKey(key).fileNameRows(key)
    suspend fun putFileNames(rows: List<FileNameEntity>) = rows.groupBy { it.torrentKey }.forEach { (k, l) -> ownerOfKey(k).putFileNames(l) }
    suspend fun categoryInfo(torrentId: Long): Pair<TorrentCategoryEntity?, Category> = ownerOf(torrentId).categoryInfo(torrentId)
    suspend fun freezeCategory(torrentId: Long, defaultDestination: String) = ownerOf(torrentId).freezeCategory(torrentId, defaultDestination)
    suspend fun setCategory(torrentId: Long, category: Category) = ownerOf(torrentId).setCategory(torrentId, category)
    suspend fun categoryRow(torrentId: Long, category: Category): TorrentCategoryEntity = ownerOf(torrentId).categoryRow(torrentId, category)

    // ---- show folders (D-137): the setting and smart folders are the shown account's, like auto-sorting ----

    val showFolders: Flow<Boolean> = active.showFolders
    suspend fun showFoldersNow(): Boolean = active.showFoldersNow()
    suspend fun setShowFolders(on: Boolean) = all().forEach { it.setShowFolders(on) }
    val showRules: Flow<List<ShowRule>> = active.showRules
    suspend fun showRulesNow(): List<ShowRule> = active.showRulesNow()
    suspend fun setShowRules(rules: List<ShowRule>) = all().forEach { it.setShowRules(rules) }

    /** Stores the user's show folder choices (D-137), by torrent id, each in its own account. */
    suspend fun putShows(changes: Map<Long, ShowChoice>) {
        val keys = torrentKeys()
        changes.entries.groupBy { ownerOf(it.key) }.forEach { (m, l) -> m.putShows(l.associate { (keys[it.key] ?: "id:${it.key}") to it.value }) }
    }

    suspend fun putCategories(rows: List<TorrentCategoryEntity>) =
        rows.groupBy { ownerOfKey(it.torrentKey) }.forEach { (m, r) -> m.putCategories(r) }

    suspend fun keepUnsorted(torrentKeys: Collection<String>) =
        torrentKeys.distinct().groupBy { ownerOfKey(it) }.forEach { (m, k) -> m.keepUnsorted(k) }

    suspend fun torrentName(id: Long): String? = ownerOf(id).torrentName(id)
    /** Every account's torrent names; the shown account's win if an id were in two. */
    suspend fun torrentNames(): Map<Long, String> = HashMap<Long, String>().also { acc -> all().asReversed().forEach { acc.putAll(it.torrentNames()) } }
    suspend fun torrentKeys(): Map<Long, String> = HashMap<Long, String>().also { acc -> all().asReversed().forEach { acc.putAll(it.torrentKeys()) } }

    // ---- downloads ----

    suspend fun addJournal(entry: JournalEntity) = ownerOf(entry.torrentId).let { m -> m.addJournal(entry.copy(id = 0, account = m.owner.id)) }
    val latestJournal: Flow<List<JournalEntity>> = merged { m -> m.latestJournal.map { l -> l.map { it.of(m) } } }
    val journal: Flow<List<JournalEntity>> = merged { m -> m.journal.map { l -> l.map { it.of(m) } } }
        .map { l -> l.sortedWith(compareByDescending<JournalEntity> { it.finishedAt }.thenByDescending { it.id }) }

    /**
     * Download sessions (D-141). [addSession] returns the id stored in the owning account's
     * database, which [updateSession] takes back; the merged [sessions] carry account-marked ids.
     */
    suspend fun addSession(row: SessionEntity): Long = ownerOf(row.torrentId).let { m -> m.dao.addSession(row.copy(id = 0, account = m.owner.id)) }
    suspend fun updateSession(row: SessionEntity) = ownerOf(row.torrentId).let { m -> m.dao.updateSession(row.copy(account = m.owner.id)) }
    val sessions: Flow<List<SessionEntity>> = merged { m -> m.dao.sessions().map { l -> l.map { it.of(m) } } }

    suspend fun filesNow(): List<FileEntity> = all().flatMap { it.filesNow() }
    suspend fun fileByPath(path: String): FileEntity? = all().firstNotNullOfOrNull { it.fileByPath(path) }
    suspend fun file(torrentId: Long, fileId: Long): FileEntity? = ownerOf(torrentId).file(torrentId, fileId)

    /** A fresh link with the key of the account that owns the torrent, right before its turn. */
    suspend fun downloadUrl(torrentId: Long, fileId: Long): String = ownerOf(torrentId).downloadUrl(torrentId, fileId)

    // ---- saved copies, endpoints and watched: every account (D-063) ----

    /** Storage endpoints are places, the same for every account: kept in each database, shown once. */
    val endpoints: Flow<List<EndpointEntity>> = merged { it.endpoints }.map { l -> l.distinctBy { it.id }.sortedBy { it.createdAt } }
    val saved: Flow<List<SavedFileEntity>> = merged { it.saved }.map { l -> l.distinctBy { it.endpointId to it.relPath } }
    val watched: Flow<List<WatchedEntity>> = merged { it.watched }.map { l -> l.distinctBy { it.torrentKey to it.path } }

    suspend fun endpointsNow(): List<EndpointEntity> = all().flatMap { it.endpointsNow() }.distinctBy { it.id }
    suspend fun savedNow(): List<SavedFileEntity> = all().flatMap { it.savedNow() }.distinctBy { it.endpointId to it.relPath }
    suspend fun watchedNow(): List<WatchedEntity> = all().flatMap { it.watchedNow() }.distinctBy { it.torrentKey to it.path }

    suspend fun ensureVolumeEndpoint(volumeId: String): Pair<EndpointEntity, Boolean> {
        val mine = active.ensureVolumeEndpoint(volumeId)
        others().forEach { it.insertEndpoints(listOf(mine.first)) }
        return mine
    }

    suspend fun addDeviceEndpoint(name: String): EndpointEntity =
        active.addDeviceEndpoint(name).also { e -> others().forEach { it.insertEndpoints(listOf(e)) } }

    suspend fun renameEndpoint(id: String, name: String) = all().forEach { it.renameEndpoint(id, name) }
    suspend fun deleteEndpoint(id: String) = all().forEach { it.deleteEndpoint(id) }
    suspend fun insertEndpoints(rows: List<EndpointEntity>) = all().forEach { it.insertEndpoints(rows) }

    private suspend fun others() = all().filter { it !== active }

    suspend fun recordSaved(
        torrentId: Long, fileId: Long, path: String, size: Long, absolute: java.io.File, source: String, torrentKey: String? = null,
    ): Pair<EndpointEntity, Boolean>? {
        val owner = ownerOf(torrentId)
        val r = owner.recordSaved(torrentId, fileId, path, size, absolute, source, torrentKey) ?: return null
        all().filter { it !== owner }.forEach { it.insertEndpoints(listOf(r.first)) }
        return r
    }

    suspend fun setFingerprints(found: Map<SavedFileEntity, String>) = all().forEach { it.setFingerprints(found) }
    suspend fun putSaved(rows: List<SavedFileEntity>) = rows.groupBy { ownerOf(it.torrentId) }.forEach { (m, r) -> m.putSaved(r) }
    suspend fun addSavedIfAbsent(rows: List<SavedFileEntity>) = rows.groupBy { ownerOf(it.torrentId) }.forEach { (m, r) -> m.addSavedIfAbsent(r) }
    suspend fun forgetSaved(rows: List<SavedFileEntity>) = all().forEach { it.forgetSaved(rows) }
    suspend fun moveSaved(old: SavedFileEntity, new: SavedFileEntity) {
        val m = all().firstOrNull { a -> a.savedNow().any { it.endpointId == old.endpointId && it.relPath == old.relPath } } ?: ownerOf(old.torrentId)
        m.moveSaved(old, new)
    }

    /** A file TBxDM moved (D-086): its saved record moves with it, in whichever account holds it. */
    suspend fun followMove(from: java.io.File, to: java.io.File): Boolean {
        var moved = false
        all().forEach { if (it.followMove(from, to)) moved = true }
        return moved
    }

    suspend fun addWatched(rows: List<WatchedEntity>) = rows.groupBy { ownerOfKey(it.torrentKey) }.forEach { (m, r) -> m.addWatched(r) }
    suspend fun clearWatched(keys: List<Pair<String, String>>) = all().forEach { it.clearWatched(keys) }

    // ---- adding, removing and the Archive: the browsing profile (D-097..D-100) ----

    val archive: Flow<List<TorrentRecordEntity>> = active.archive
    val records: Flow<List<TorrentRecordEntity>> = active.records

    suspend fun addTorrent(source: AccountLibrary.AddSource, name: String?, seed: Int?, restoring: TorrentRecordEntity? = null): AccountLibrary.AddOutcome =
        active.addTorrent(source, name, seed, restoring)

    suspend fun removeTorrent(torrentId: Long, archive: Boolean) {
        ownerOf(torrentId).removeTorrent(torrentId, archive)
        renumber()
    }

    suspend fun forgetArchived(key: String) = active.forgetArchived(key)
    suspend fun putArchived(rows: List<TorrentRecordEntity>) = active.putArchived(rows)
    fun archiveFile(): java.io.File = active.archiveFile()
    fun archiveFiles(destination: String): List<java.io.File> = active.archiveFiles(destination)
    suspend fun archiveFileOffer(): ArchiveFileDoc? = active.archiveFileOffer()
    suspend fun rewriteArchiveFile() = active.rewriteArchiveFile()

    /** The databases stay open: they are shared with the download service (see [LibraryDb.open]). */
    fun close() = Unit

    /**
     * Every account's tables for session sync (D-111, D-118): the queue, History, Saved, rules,
     * sorting folders and every account's torrents and files, each row marked with its profile;
     * the Archive and the meta values are the browsing profile's, plus which profile that is.
     * Read only: nothing writes a host's tables through it.
     */
    private inner class UnionMirror : MirrorDao {
        override fun queue() = this@LibraryRepository.queue
        override fun meta(keys: List<String>): Flow<List<MetaEntity>> = active.mirror.meta(keys).map { l ->
            if (LibraryDao.META_ACTIVE_ACCOUNT in keys) l + MetaEntity(LibraryDao.META_ACTIVE_ACCOUNT, profile.id) else l
        }
        override fun torrents() = allTorrents
        override fun files(): Flow<List<FileEntity>> = merged { it.files }
        override fun records() = active.records
        override fun categories() = this@LibraryRepository.categories.map { l -> l.distinctBy { it.torrentKey } }
        override fun rules() = this@LibraryRepository.rules
        override fun journal() = this@LibraryRepository.journal
        override fun sessions() = this@LibraryRepository.sessions
        override fun fileNames(): Flow<List<FileNameEntity>> = merged { it.mirror.fileNames() }
        override fun endpoints() = this@LibraryRepository.endpoints
        override fun saved() = this@LibraryRepository.saved
        override fun watched() = this@LibraryRepository.watched

        private fun ro(): Nothing = error("A host's tables are read through sync, never written")
        override suspend fun putQueue(rows: List<QueueItemEntity>) = ro()
        override suspend fun putMeta(rows: List<MetaEntity>) = ro()
        override suspend fun putTorrents(rows: List<TorrentEntity>) = ro()
        override suspend fun putFiles(rows: List<FileEntity>) = ro()
        override suspend fun putRecords(rows: List<TorrentRecordEntity>) = ro()
        override suspend fun putCategories(rows: List<TorrentCategoryEntity>) = ro()
        override suspend fun putRules(rows: List<DestinationRuleEntity>) = ro()
        override suspend fun putJournal(rows: List<JournalEntity>) = ro()
        override suspend fun putSessions(rows: List<SessionEntity>) = ro()
        override suspend fun putFileNames(rows: List<FileNameEntity>) = ro()
        override suspend fun putEndpoints(rows: List<EndpointEntity>) = ro()
        override suspend fun putSaved(rows: List<SavedFileEntity>) = ro()
        override suspend fun putWatched(rows: List<WatchedEntity>) = ro()
        override suspend fun dropQueue(rows: List<QueueItemEntity>) = ro()
        override suspend fun dropMeta(rows: List<MetaEntity>) = ro()
        override suspend fun dropTorrents(rows: List<TorrentEntity>) = ro()
        override suspend fun dropFiles(rows: List<FileEntity>) = ro()
        override suspend fun dropRecords(rows: List<TorrentRecordEntity>) = ro()
        override suspend fun dropCategories(rows: List<TorrentCategoryEntity>) = ro()
        override suspend fun dropRules(rows: List<DestinationRuleEntity>) = ro()
        override suspend fun dropJournal(rows: List<JournalEntity>) = ro()
        override suspend fun dropSessions(rows: List<SessionEntity>) = ro()
        override suspend fun dropFileNames(rows: List<FileNameEntity>) = ro()
        override suspend fun dropEndpoints(rows: List<EndpointEntity>) = ro()
        override suspend fun dropSaved(rows: List<SavedFileEntity>) = ro()
        override suspend fun dropWatched(rows: List<WatchedEntity>) = ro()
        override suspend fun clearQueue() = ro()
        override suspend fun clearMeta(keys: List<String>) = ro()
        override suspend fun clearTorrents() = ro()
        override suspend fun clearFiles() = ro()
        override suspend fun clearRecords() = ro()
        override suspend fun clearCategories() = ro()
        override suspend fun clearRules() = ro()
        override suspend fun clearJournal() = ro()
        override suspend fun clearSessions() = ro()
        override suspend fun clearFileNames() = ro()
        override suspend fun clearEndpoints() = ro()
        override suspend fun clearSaved() = ro()
        override suspend fun clearWatched() = ro()
    }

    companion object {
        const val SOURCE_AUTO = AccountLibrary.SOURCE_AUTO
        const val SOURCE_USER = AccountLibrary.SOURCE_USER
        const val SOURCE_KEPT = AccountLibrary.SOURCE_KEPT
    }
}

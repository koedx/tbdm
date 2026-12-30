package app.softfog.tbdm.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** A torrent as cached for offline browsing (spec 04-library-cache.md). */
@Entity(tableName = "torrent")
@kotlinx.serialization.Serializable
data class TorrentEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val size: Long,
    /** When the torrent was added to this account: epoch milliseconds (UTC), null if unreadable. Sort key for "new". */
    val createdAt: Long?,
    val hash: String?,
    val downloadState: String?,
    val downloadFinished: Boolean,
    val fileCount: Int,
    /** When TorBox first cached it (any user), epoch milliseconds. Shown in the info pane only. Added in schema 2. */
    val cachedAt: Long? = null,
    /**
     * The profile whose library this is (D-118). Each profile keeps its own database, so it is
     * null there and filled in when the accounts are read together; a session's mirror stores the
     * host's value. Added in schema 8.
     */
    val account: String? = null,
)

/**
 * A file of a torrent. TorBox file ids are only unique within their torrent (they start
 * at 0), so the key is the pair. [path] is TorBox's `name`: torrent folder / sub-folders / file.
 */
@Entity(
    tableName = "file",
    primaryKeys = ["torrentId", "fileId"],
    indices = [Index("path")],
)
@kotlinx.serialization.Serializable
data class FileEntity(
    val torrentId: Long,
    val fileId: Long,
    val path: String,
    val shortName: String,
    val size: Long,
    val mimetype: String?,
    /** TorBox's `opensubtitles_hash` (schema 14), given for videos: recognises the file on disk ([Fingerprint]). */
    val osHash: String? = null,
)

/**
 * One job: a marked file. Marked means queued (spec 07-queue.md). A job stays until the user
 * removes it, finished or not (D-033). [path] and [size] are kept so an item whose file has
 * disappeared from TorBox can still be shown and flagged.
 */
/** Jobs still to download first, in their order, then the rest in theirs (D-089). */
fun queueOrder(items: List<QueueItemEntity>): List<QueueItemEntity> {
    val (pending, done) = items.partition { it.job.pending }
    return pending + done
}

@Entity(tableName = "queue_item", primaryKeys = ["torrentId", "fileId"], indices = [Index("position")])
@kotlinx.serialization.Serializable
data class QueueItemEntity(
    val torrentId: Long,
    val fileId: Long,
    /**
     * 1-based download order, kept dense (1..N) by every change. Jobs still to download come first,
     * so their position is the number the user sees (D-089); finished and skipped jobs follow and
     * show no number.
     */
    val position: Int,
    val path: String,
    val size: Long,
    /** [JobState] name. Added in schema 3. */
    @ColumnInfo(defaultValue = "Queued") val state: String = JobState.Queued.name,
    /** Why the job needs attention or was skipped, for the user. */
    val reason: String? = null,
    /** Bytes of the file on disk, from the run or the reconcile scan. */
    @ColumnInfo(defaultValue = "0") val bytesOnDisk: Long = 0,
    /** UTC time of the last state change. */
    val changedAt: String? = null,
    /** The profile the job downloads with (D-118); see [TorrentEntity.account]. Added in schema 8. */
    val account: String? = null,
    /**
     * A job another device added from its own TorBox account (D-122): that device's fingerprint,
     * or null for this device's own jobs. Added in schema 9.
     */
    val owner: String? = null,
    /** The adding device's name when it added the job, for "Added by" and "Private · <name>". */
    val ownerName: String? = null,
    /** A private job (D-082, D-122): [path] is only "Private · <name>"; the real names stay on the adding device. */
    @ColumnInfo(defaultValue = "0") val private: Boolean = false,
    /**
     * What only this device keeps for a guest job ([app.softfog.tbdm.remote.GuestMeta] as JSON): its
     * download link, the Keystore-sealed file key, the blob's name and trailer. Never synced or backed up.
     */
    val guest: String? = null,
) {
    val job: JobState get() = JobState.of(state)
}

/**
 * One finished download, appended when a run completes a file (D-059). Append-only and kept
 * forever (about 200 bytes each), separate from the queue: removing or clearing jobs never
 * touches it. The Completed tab shows each file's latest entry; History (a later build) all of
 * them. Times are UTC ISO-8601 with Z. Speeds are of the final session: a file paused and
 * resumed records only the bytes fetched after the resume ([resumed] is then true). Added in
 * schema 4.
 */
@Entity(tableName = "download_journal", indices = [Index("torrentId", "fileId")])
@kotlinx.serialization.Serializable
data class JournalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val torrentId: Long,
    val fileId: Long,
    val path: String,
    val size: Long,
    /** The folder the file was written under (the resolved destination). */
    val destination: String,
    val startedAt: String,
    val finishedAt: String,
    /** Seconds spent downloading in the final session. */
    val seconds: Long,
    /** Bytes fetched over the network in the final session. */
    val bytesFetched: Long,
    val avgBytesPerSecond: Long,
    val peakBytesPerSecond: Long,
    val resumed: Boolean,
    /** The profile it downloaded with (D-118); see [TorrentEntity.account]. Added in schema 8. */
    val account: String? = null,
)

/**
 * One network session of one file (D-141): from the moment bytes start to arrive until the
 * download stops (finished, paused, offline, failed or switched to another file). A file paused
 * and resumed has one row per session; its journal entry, written when it finishes, is the root
 * the History log hangs them under. The runner writes the row once bytes arrive and checkpoints
 * it about once a minute, so a crash loses a minute at most ([outcome] stays "running" then).
 * The usage chart spreads each session's bytes evenly over its time. Times are UTC ISO-8601 with
 * Z. Added in schema 11.
 */
@Entity(tableName = "download_session", indices = [Index("torrentId", "fileId")])
@kotlinx.serialization.Serializable
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val torrentId: Long,
    val fileId: Long,
    val path: String,
    val size: Long,
    val startedAt: String,
    val endedAt: String,
    /** Bytes on disk when the session started and at its last checkpoint or end. */
    val startBytes: Long,
    val endBytes: Long,
    /** Seconds spent downloading. */
    val seconds: Long,
    val peakBytesPerSecond: Long,
    /** running, finished, paused, offline, retry, failed or switched ([SessionOutcome]). */
    val outcome: String,
    /** The profile it downloaded with; see [TorrentEntity.account]. */
    val account: String? = null,
) {
    val fetched: Long get() = (endBytes - startBytes).coerceAtLeast(0)
}

/**
 * A file's name on disk when it isn't TorBox's (D-143, smart rename), by torrent key and TorBox
 * path; [Placement] reads it, so every place that works out a location agrees. A row with path ""
 * records the torrent's decision: [source] "kept" (Keep names) or "smart" (renamed), so it is
 * asked once. Only files not started are renamed. Added in schema 13.
 */
@Entity(tableName = "file_name", primaryKeys = ["torrentKey", "path"])
@kotlinx.serialization.Serializable
data class FileNameEntity(
    val torrentKey: String,
    val path: String,
    val name: String,
    /** "smart" (smart rename) or "kept" (on the decision row). */
    val source: String,
    /** UTC, ISO-8601 with Z. */
    val setAt: String,
)

/** How a download session ended (D-141). */
object SessionOutcome {
    const val RUNNING = "running"
    const val FINISHED = "finished"
    /** Paused by the user, an update or the app stopping: never merged with the next session. */
    const val PAUSED = "paused"
    const val OFFLINE = "offline"
    const val RETRY = "retry"
    const val FAILED = "failed"
    const val SWITCHED = "switched"
}

/**
 * Where a torrent, folder or file downloads to (D-034). [relPath] is the TorBox path of the
 * folder or file, or "" for the whole torrent. Used from 0.4.1. Added in schema 3.
 */
@Entity(tableName = "destination_rule", primaryKeys = ["torrentId", "relPath"])
@kotlinx.serialization.Serializable
data class DestinationRuleEntity(
    override val torrentId: Long,
    override val relPath: String,
    override val destination: String,
) : RuleLike

/**
 * A storage endpoint (D-063, spec 16-saved.md): one place the user keeps files, named by the user.
 * A volume of this device ([volumeId] "primary" for internal storage, else the card's volume id,
 * as in /storage/1A2B-3C4D) or another device ([volumeId] null), which TBxDM never sees.
 * [id] is "vol:<volume id>" or "dev:<random>". [named] is false until the user named it (a card
 * found by a download gets a suggested name and is offered for naming once). Added in schema 5.
 */
@Entity(tableName = "endpoint")
@kotlinx.serialization.Serializable
data class EndpointEntity(
    @PrimaryKey val id: String,
    val name: String,
    val volumeId: String?,
    @ColumnInfo(defaultValue = "1") val named: Boolean = true,
    /** UTC, ISO-8601 with Z. */
    val createdAt: String,
) {
    val isDevice: Boolean get() = volumeId == null
}

/**
 * One saved copy (D-063): TBxDM recorded a finished file at [relPath] below the root of
 * [endpointId]. Saved changes only through the user or a finished download; whether the copy is
 * visible now is checked separately and never erases the record. The file is identified by its
 * torrent ([torrentKey]: the info hash, else "id:<torrent id>") and TorBox path, so a re-added
 * torrent still matches; [torrentId] and [fileId] are the last known ids. [source] is "download",
 * "found" (same name and size at its destination) or "marked" (the user's "Saved on…"). Added in
 * schema 5.
 */
@Entity(tableName = "saved_file", primaryKeys = ["endpointId", "relPath"], indices = [Index("torrentKey", "path")])
@kotlinx.serialization.Serializable
data class SavedFileEntity(
    val endpointId: String,
    val relPath: String,
    val torrentKey: String,
    /** TorBox's path of the file (torrent folder / sub-folders / file). */
    val path: String,
    val torrentId: Long,
    val fileId: Long,
    val size: Long,
    /** UTC, ISO-8601 with Z. */
    val finishedAt: String,
    val source: String,
    /** [Fingerprint] of the copy (schema 14), so Relink finds it under another name; null until its file was read. */
    val fingerprint: String? = null,
)

/**
 * The Watched mark (D-063): kept until the user clears it, by torrent key and TorBox path, so it
 * survives deleting the file or re-adding the torrent. Added in schema 5.
 */
@Entity(tableName = "watched", primaryKeys = ["torrentKey", "path"])
@kotlinx.serialization.Serializable
data class WatchedEntity(
    val torrentKey: String,
    val path: String,
    /** UTC, ISO-8601 with Z. */
    val markedAt: String,
)

/**
 * A torrent's auto-sorting folder (D-066, spec 17-auto-sorting.md), by torrent key (info hash, else
 * "id:<id>") so it survives a re-add. Stored when the torrent's first file starts downloading
 * ([source] "auto"), when the user chooses one ("user"), or for torrents with files from before
 * auto-sorting ("kept", always [Category.None]); until then it is decided anew. [category] is a
 * [Category] name. Added in schema 6.
 */
@Entity(tableName = "torrent_category")
@kotlinx.serialization.Serializable
data class TorrentCategoryEntity(
    @PrimaryKey val torrentKey: String,
    val category: String,
    val source: String,
    /** UTC, ISO-8601 with Z. */
    val setAt: String,
    /**
     * Its show folder below `Shows/` (D-137, schema 10): null while not decided (detected anew), ""
     * for none (its own torrent folder, as before show folders), else a path such as
     * "Severance (2022)/Season 02". Rows from before schema 10 read "", so nothing already sorted moves.
     */
    @androidx.room.ColumnInfo(defaultValue = "") val show: String? = null,
    /** A single episode: TorBox's torrent folder is left out below [show]. */
    @androidx.room.ColumnInfo(defaultValue = "0") val showFlat: Boolean = false,
    /** "auto" (decided when the first file started) or "user" (Collect into show…, Not part of a show). */
    val showSource: String? = null,
    /** The smart folder ([ShowRule.id]) that placed it, if any. */
    val showRule: Long? = null,
    /**
     * Tidy paths (D-142, schema 12): true when its files go to their tidied paths, false when they
     * keep TorBox's folders, null while not decided (rows from before 0.7.29: decided at the first
     * download, tidied only if nothing of the torrent has started).
     */
    val tidy: Boolean? = null,
    /**
     * Which tidy rules its paths were decided with (schema 14): [TidyPaths.V1] … [TidyPaths.CURRENT].
     * Null on a tidied row from before 0.7.41 means [TidyPaths.V1]; its files stay found there.
     */
    val tidyRules: Int? = null,
) {
    /** The decided show folder: null while undecided, else a place (null place for "none"). */
    val showPlace: ShowPlace? get() = show?.takeIf { it.isNotEmpty() }?.let { ShowPlace(it, showFlat, showRule) }

    /**
     * "No show folder" read from a row of before schema 10 (D-137): nobody decided it, so it holds
     * only while files of the torrent have started; otherwise the show folder is decided anew (D-140).
     */
    val legacyNone: Boolean get() = show == "" && showSource == null && category == Category.Shows.name
}

/** Just a torrent's id and name, for turning file paths into tree paths. */
data class TorrentName(val id: Long, val name: String)

/** Just a torrent's id and info hash, for saved and watched keys (D-063). */
data class TorrentHash(val id: Long, val hash: String?)

/** Small key/value facts about the cache: last refresh time, account id. */
@Entity(tableName = "meta")
@kotlinx.serialization.Serializable
data class MetaEntity(@PrimaryKey val key: String, val value: String)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM torrent")
    fun torrents(): Flow<List<TorrentEntity>>

    @Query("SELECT * FROM file")
    fun files(): Flow<List<FileEntity>>

    @Query("SELECT * FROM file")
    suspend fun filesNow(): List<FileEntity>

    @Query("SELECT id FROM torrent")
    suspend fun torrentIds(): List<Long>

    @Query("SELECT value FROM meta WHERE `key` = :key")
    fun meta(key: String): Flow<String?>

    @Query("SELECT value FROM meta WHERE `key` = :key")
    suspend fun metaNow(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMeta(meta: MetaEntity)

    @Query("DELETE FROM torrent")
    suspend fun clearTorrents()

    @Query("DELETE FROM file")
    suspend fun clearFiles()

    @Insert
    suspend fun insertTorrents(rows: List<TorrentEntity>)

    @Insert
    suspend fun insertFiles(rows: List<FileEntity>)

    @Query("DELETE FROM torrent WHERE id = :id")
    suspend fun deleteTorrentRow(id: Long)

    @Query("DELETE FROM file WHERE torrentId = :id")
    suspend fun deleteFilesOf(id: Long)

    /** Replaces the whole library in one transaction: a half-finished refresh changes nothing. */
    @Transaction
    suspend fun replaceLibrary(torrents: List<TorrentEntity>, files: List<FileEntity>, refreshedAt: String) {
        clearFiles()
        clearTorrents()
        insertTorrents(torrents)
        files.chunked(500).forEach { insertFiles(it) }
        putMeta(MetaEntity(META_REFRESHED_AT, refreshedAt))
    }

    // ---- queue (marks) ----

    @Query("SELECT * FROM queue_item ORDER BY position")
    fun queue(): Flow<List<QueueItemEntity>>

    @Query("SELECT * FROM queue_item ORDER BY position")
    suspend fun queueNow(): List<QueueItemEntity>

    @Query("DELETE FROM queue_item")
    suspend fun clearQueue()

    /**
     * Whether any file of the torrent has started: bytes on disk or finished in the queue, a saved
     * copy, or a journal entry. A show folder row from before schema 10 only holds for such a
     * torrent; one with nothing started has its show folder decided anew (D-140).
     */
    @Query("SELECT EXISTS(SELECT 1 FROM queue_item WHERE torrentId = :torrentId AND (bytesOnDisk > 0 OR state = 'Completed')) OR EXISTS(SELECT 1 FROM saved_file WHERE torrentKey = :key) OR EXISTS(SELECT 1 FROM download_journal WHERE torrentId = :torrentId)")
    suspend fun hasStarted(torrentId: Long, key: String): Boolean

    // ---- download journal (D-059) ----

    @Insert
    suspend fun addJournal(entry: JournalEntity)

    // ---- download sessions (D-141) ----

    @Insert
    suspend fun addSession(row: SessionEntity): Long

    @androidx.room.Update
    suspend fun updateSession(row: SessionEntity)

    @Query("SELECT * FROM download_session ORDER BY startedAt DESC, id DESC")
    fun sessions(): Flow<List<SessionEntity>>

    // ---- file names (D-143) ----

    @Query("SELECT * FROM file_name WHERE torrentKey = :key")
    suspend fun fileNamesOf(key: String): List<FileNameEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFileNames(rows: List<FileNameEntity>)

    /** Restore original names: the torrent's new names go; its decision row stays. */
    @Query("DELETE FROM file_name WHERE torrentKey = :key AND path != ''")
    suspend fun forgetFileNames(key: String)

    /** Fills in a saved copy's fingerprint, if the record is still that copy's. */
    @Query("UPDATE saved_file SET fingerprint = :fingerprint WHERE endpointId = :endpointId AND relPath = :relPath AND size = :size")
    suspend fun setFingerprint(endpointId: String, relPath: String, size: Long, fingerprint: String)

    /** All at once, so watchers of the records are told once. */
    @Transaction
    suspend fun setFingerprints(found: Map<SavedFileEntity, String>) = found.forEach { (r, f) -> setFingerprint(r.endpointId, r.relPath, r.size, f) }

    @Query("SELECT * FROM file_name")
    suspend fun allFileNames(): List<FileNameEntity>

    /** The newest entry of each file. */
    @Query("SELECT * FROM download_journal WHERE id IN (SELECT MAX(id) FROM download_journal GROUP BY torrentId, fileId)")
    fun latestJournal(): Flow<List<JournalEntity>>

    /** Every entry, newest first: History (D-062). */
    @Query("SELECT * FROM download_journal ORDER BY finishedAt DESC, id DESC")
    fun journal(): Flow<List<JournalEntity>>

    @Insert
    suspend fun insertQueue(rows: List<QueueItemEntity>)

    /**
     * Writes [ordered] back with positions 1..N, jobs still to download first in their given order,
     * then finished and skipped ones (D-089). So a finished job releases its number, the ones
     * below move up, and a new job is numbered right after the last one still to download.
     */
    @Transaction
    suspend fun rewriteQueue(ordered: List<QueueItemEntity>) {
        clearQueue()
        insertQueue(queueOrder(ordered).mapIndexed { i, q -> q.copy(position = i + 1) })
    }

    /**
     * Writes [rows] with the positions they carry: this profile's share of the one queue of every
     * account, whose positions are numbered across all of them (D-118).
     */
    @Transaction
    suspend fun replaceQueue(rows: List<QueueItemEntity>) {
        clearQueue()
        insertQueue(rows)
    }

    @Query("DELETE FROM queue_item WHERE torrentId = :torrentId AND fileId = :fileId")
    suspend fun deleteJob(torrentId: Long, fileId: Long)

    /** Whether this profile's database knows the torrent: its library, queue, rules or journal (D-118). */
    @Query("SELECT EXISTS(SELECT 1 FROM torrent WHERE id = :id) OR EXISTS(SELECT 1 FROM queue_item WHERE torrentId = :id) OR EXISTS(SELECT 1 FROM destination_rule WHERE torrentId = :id) OR EXISTS(SELECT 1 FROM download_journal WHERE torrentId = :id)")
    suspend fun knowsTorrent(id: Long): Boolean

    /** Whether this profile's database has records under a torrent key (saved, watched, sorting folder or torrent record). */
    @Query("SELECT EXISTS(SELECT 1 FROM saved_file WHERE torrentKey = :key) OR EXISTS(SELECT 1 FROM watched WHERE torrentKey = :key) OR EXISTS(SELECT 1 FROM torrent_category WHERE torrentKey = :key) OR EXISTS(SELECT 1 FROM torrent_record WHERE torrentKey = :key)")
    suspend fun knowsKey(key: String): Boolean

    /** Renumbers a queue stored by 0.6.6 or earlier, where finished jobs kept their places. */
    @Transaction
    suspend fun normalizeQueue() {
        val current = queueNow()
        if (current != queueOrder(current).mapIndexed { i, q -> q.copy(position = i + 1) }) rewriteQueue(current)
    }

    /** Appends files not already queued, in the given order. */
    @Transaction
    suspend fun enqueue(items: List<QueueItemEntity>) {
        val current = queueNow()
        val have = current.mapTo(HashSet()) { it.torrentId to it.fileId }
        val added = items.filter { have.add(it.torrentId to it.fileId) }
        if (added.isNotEmpty()) rewriteQueue(current + added)
    }

    @Transaction
    suspend fun dequeue(keys: Set<Pair<Long, Long>>) {
        val current = queueNow()
        val kept = current.filterNot { (it.torrentId to it.fileId) in keys }
        if (kept.size != current.size) rewriteQueue(kept)
    }

    /** Moves one item to [position] (1-based, already clamped by the caller); items below reflow. */
    @Transaction
    suspend fun moveTo(torrentId: Long, fileId: Long, position: Int) {
        val current = queueNow().toMutableList()
        val from = current.indexOfFirst { it.torrentId == torrentId && it.fileId == fileId }
        if (from < 0) return
        val item = current.removeAt(from)
        current.add((position - 1).coerceIn(0, current.size), item)
        rewriteQueue(current)
    }

    @Query("UPDATE queue_item SET state = :state, reason = :reason, bytesOnDisk = COALESCE(:bytes, bytesOnDisk), changedAt = :at WHERE torrentId = :torrentId AND fileId = :fileId")
    suspend fun setJobRow(torrentId: Long, fileId: Long, state: String, reason: String?, bytes: Long?, at: String)

    /** TorBox's own path for a job or saved record that held a display name's folder too ([TreePaths.real]); the file on disk isn't touched. */
    @Query("UPDATE queue_item SET path = :path WHERE torrentId = :torrentId AND fileId = :fileId AND owner IS NULL")
    suspend fun setQueuePath(torrentId: Long, fileId: Long, path: String)

    @Query("UPDATE saved_file SET path = :path WHERE torrentId = :torrentId AND fileId = :fileId AND path = :old")
    suspend fun setSavedPath(torrentId: Long, fileId: Long, old: String, path: String)

    /** Another device's job: its link, key and blob details (D-122). */
    @Query("UPDATE queue_item SET guest = :guest WHERE torrentId = :torrentId AND fileId = :fileId")
    suspend fun setGuestRow(torrentId: Long, fileId: Long, guest: String?)

    /**
     * Records a job's state; [bytes] null keeps the stored bytes on disk. A job that finishes or is
     * skipped releases its number; one that is to download again (unskip, Download again) joins
     * the end of the queue (D-089).
     */
    @Transaction
    suspend fun setJob(torrentId: Long, fileId: Long, state: String, reason: String?, bytes: Long?, at: String) {
        val before = queueNow()
        val old = before.firstOrNull { it.torrentId == torrentId && it.fileId == fileId } ?: return
        setJobRow(torrentId, fileId, state, reason, bytes, at)
        val pending = JobState.of(state).pending
        if (old.job.pending == pending) return
        val now = queueNow()
        val item = now.first { it.torrentId == torrentId && it.fileId == fileId }
        val rest = now - item
        rewriteQueue(if (pending) rest.filter { it.job.pending } + item + rest.filterNot { it.job.pending } else now)
    }

    @Query("SELECT * FROM destination_rule")
    fun destinationRules(): Flow<List<DestinationRuleEntity>>

    @Query("SELECT id, name FROM torrent")
    suspend fun torrentNames(): List<TorrentName>

    @Query("SELECT id, hash FROM torrent")
    suspend fun torrentHashes(): List<TorrentHash>

    @Query("SELECT * FROM destination_rule")
    suspend fun rulesNow(): List<DestinationRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRule(rule: DestinationRuleEntity)

    @Query("DELETE FROM destination_rule WHERE torrentId = :torrentId AND relPath = :relPath")
    suspend fun deleteRule(torrentId: Long, relPath: String)

    @Query("SELECT * FROM file WHERE torrentId = :torrentId AND fileId = :fileId")
    suspend fun file(torrentId: Long, fileId: Long): FileEntity?

    @Query("SELECT * FROM file WHERE path = :path LIMIT 1")
    suspend fun fileByPath(path: String): FileEntity?

    // ---- saved copies, endpoints, watched (D-063) ----

    @Query("SELECT * FROM endpoint ORDER BY createdAt")
    fun endpoints(): Flow<List<EndpointEntity>>

    @Query("SELECT * FROM endpoint")
    suspend fun endpointsNow(): List<EndpointEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEndpoint(e: EndpointEntity): Long

    @Query("UPDATE endpoint SET name = :name, named = 1 WHERE id = :id")
    suspend fun renameEndpoint(id: String, name: String)

    @Query("DELETE FROM endpoint WHERE id = :id")
    suspend fun deleteEndpointRow(id: String)

    @Query("SELECT * FROM saved_file")
    fun saved(): Flow<List<SavedFileEntity>>

    @Query("SELECT * FROM saved_file")
    suspend fun savedNow(): List<SavedFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSaved(rows: List<SavedFileEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSavedIfAbsent(rows: List<SavedFileEntity>)

    @Query("DELETE FROM saved_file WHERE endpointId = :endpointId AND relPath = :relPath")
    suspend fun deleteSaved(endpointId: String, relPath: String)

    @Query("DELETE FROM saved_file WHERE endpointId = :endpointId")
    suspend fun deleteSavedOn(endpointId: String)

    /** Relink (D-063): the record moves to its new place in one step. */
    @Transaction
    suspend fun moveSaved(old: SavedFileEntity, new: SavedFileEntity) {
        deleteSaved(old.endpointId, old.relPath)
        putSaved(listOf(new))
    }

    @Transaction
    suspend fun deleteEndpoint(id: String) {
        deleteSavedOn(id)
        deleteEndpointRow(id)
    }

    @Query("SELECT * FROM watched")
    fun watched(): Flow<List<WatchedEntity>>

    @Query("SELECT * FROM watched")
    suspend fun watchedNow(): List<WatchedEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addWatched(rows: List<WatchedEntity>)

    @Query("DELETE FROM watched WHERE torrentKey = :torrentKey AND path = :path")
    suspend fun deleteWatched(torrentKey: String, path: String)

    @Transaction
    suspend fun clearWatched(rows: List<Pair<String, String>>) { rows.forEach { (k, p) -> deleteWatched(k, p) } }

    // ---- auto-sorting (D-066) ----

    @Query("SELECT * FROM torrent_category")
    fun categories(): Flow<List<TorrentCategoryEntity>>

    @Query("SELECT * FROM torrent_category")
    suspend fun categoriesNow(): List<TorrentCategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCategories(rows: List<TorrentCategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addCategoriesIfAbsent(rows: List<TorrentCategoryEntity>)

    @Query("SELECT DISTINCT torrentId FROM download_journal")
    suspend fun journalTorrentIds(): List<Long>

    @Query("SELECT * FROM file WHERE torrentId = :torrentId")
    suspend fun filesOf(torrentId: Long): List<FileEntity>

    @Transaction
    suspend fun deleteTorrent(id: Long) {
        deleteFilesOf(id)
        deleteTorrentRow(id)
    }

    // ---- torrent records and the Archive (D-097, schema 7) ----

    @Query("SELECT * FROM torrent")
    suspend fun torrentsNow(): List<TorrentEntity>

    @Query("SELECT * FROM torrent_record WHERE archivedAt IS NOT NULL")
    fun archived(): Flow<List<TorrentRecordEntity>>

    @Query("SELECT * FROM torrent_record")
    fun records(): Flow<List<TorrentRecordEntity>>

    @Query("SELECT * FROM torrent_record")
    suspend fun recordsNow(): List<TorrentRecordEntity>

    @Query("SELECT * FROM torrent_record WHERE torrentKey = :key")
    suspend fun record(key: String): TorrentRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRecords(rows: List<TorrentRecordEntity>)

    @Query("DELETE FROM torrent_record WHERE torrentKey = :key")
    suspend fun deleteRecord(key: String)

    companion object {
        const val META_REFRESHED_AT = "refreshed_at"
        /** In a session's mirror: the host's profile its Library shows (D-118). Never stored on a host. */
        const val META_ACTIVE_ACCOUNT = "active_account"
        /** Auto-sorting on ("1", the default when absent) or off ("0") (D-066). */
        const val META_AUTO_SORT = "auto_sort"
        /** Smart rename (D-143): "ask" (default), "always" or "never". */
        const val META_SMART_RENAME = "smart_rename"
        /** "0" when show folders are off (D-137); absent = on. */
        const val META_SHOW_FOLDERS = ShowFolders.META_ON
        /** The smart show folders (D-137), JSON ([ShowFolders.decodeRules]). */
        const val META_SHOW_RULES = ShowFolders.META_RULES
        /** Set once torrents with files from before auto-sorting were kept unsorted (D-066). */
        const val META_CATEGORIES_SEEDED = "categories_seeded"
        /** The Completed tab's view options (D-090), CompletedView.encode(). */
        const val META_COMPLETED_VIEW = "completed_view"
        /** "1" while the Library shows category sections (D-091). */
        const val META_LIBRARY_CATEGORIES = "library_categories"
    }
}

@Database(
    entities = [TorrentEntity::class, FileEntity::class, MetaEntity::class, QueueItemEntity::class, DestinationRuleEntity::class, JournalEntity::class,
        EndpointEntity::class, SavedFileEntity::class, WatchedEntity::class, TorrentCategoryEntity::class, TorrentRecordEntity::class, SessionEntity::class, FileNameEntity::class],
    version = 14,
    exportSchema = true,
    // Schema JSON lives in app/schemas/ (committed; CI warns when one isn't); each new version adds an automatic migration here.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9), AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11), AutoMigration(from = 11, to = 12), AutoMigration(from = 12, to = 13), AutoMigration(from = 13, to = 14)],
)
abstract class LibraryDb : RoomDatabase() {
    abstract fun dao(): LibraryDao
    /** Whole-table reads and writes for session sync (D-111); same schema, no migration. */
    abstract fun mirror(): MirrorDao

    companion object {
        private val open = HashMap<String, LibraryDb>()

        /**
         * One database per profile, so switching accounts never mixes libraries. One instance
         * per process: the screens and the download service must share it, or one wouldn't
         * see the other's changes.
         */
        @Synchronized
        fun open(context: Context, profileId: String): LibraryDb =
            open.getOrPut(profileId) {
                Room.databaseBuilder(context.applicationContext, LibraryDb::class.java, "library-$profileId.db").build()
            }

        /** Closes and deletes a database (a forgotten host's mirror, D-111). */
        @Synchronized
        fun delete(context: Context, profileId: String) {
            open.remove(profileId)?.close()
            context.applicationContext.deleteDatabase("library-$profileId.db")
        }
    }
}

/**
 * Whole tables, for session sync (D-111, spec 18-sessions.md, Sync): the host observes them and
 * an attaching device writes them into its mirror of that host. Nothing else writes a mirror.
 */
@Dao
interface MirrorDao {
    @Query("SELECT * FROM queue_item") fun queue(): Flow<List<QueueItemEntity>>
    @Query("SELECT * FROM meta WHERE `key` IN (:keys)") fun meta(keys: List<String>): Flow<List<MetaEntity>>
    @Query("SELECT * FROM torrent") fun torrents(): Flow<List<TorrentEntity>>
    @Query("SELECT * FROM file") fun files(): Flow<List<FileEntity>>
    @Query("SELECT * FROM torrent_record") fun records(): Flow<List<TorrentRecordEntity>>
    @Query("SELECT * FROM torrent_category") fun categories(): Flow<List<TorrentCategoryEntity>>
    @Query("SELECT * FROM destination_rule") fun rules(): Flow<List<DestinationRuleEntity>>
    @Query("SELECT * FROM download_journal") fun journal(): Flow<List<JournalEntity>>
    @Query("SELECT * FROM download_session") fun sessions(): Flow<List<SessionEntity>>
    @Query("SELECT * FROM file_name") fun fileNames(): Flow<List<FileNameEntity>>
    @Query("SELECT * FROM endpoint") fun endpoints(): Flow<List<EndpointEntity>>
    @Query("SELECT * FROM saved_file") fun saved(): Flow<List<SavedFileEntity>>
    @Query("SELECT * FROM watched") fun watched(): Flow<List<WatchedEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putQueue(rows: List<QueueItemEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMeta(rows: List<MetaEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTorrents(rows: List<TorrentEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putFiles(rows: List<FileEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRecords(rows: List<TorrentRecordEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCategories(rows: List<TorrentCategoryEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRules(rows: List<DestinationRuleEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putJournal(rows: List<JournalEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSessions(rows: List<SessionEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putFileNames(rows: List<FileNameEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putEndpoints(rows: List<EndpointEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSaved(rows: List<SavedFileEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putWatched(rows: List<WatchedEntity>)

    @androidx.room.Delete suspend fun dropQueue(rows: List<QueueItemEntity>)
    @androidx.room.Delete suspend fun dropMeta(rows: List<MetaEntity>)
    @androidx.room.Delete suspend fun dropTorrents(rows: List<TorrentEntity>)
    @androidx.room.Delete suspend fun dropFiles(rows: List<FileEntity>)
    @androidx.room.Delete suspend fun dropRecords(rows: List<TorrentRecordEntity>)
    @androidx.room.Delete suspend fun dropCategories(rows: List<TorrentCategoryEntity>)
    @androidx.room.Delete suspend fun dropRules(rows: List<DestinationRuleEntity>)
    @androidx.room.Delete suspend fun dropJournal(rows: List<JournalEntity>)
    @androidx.room.Delete suspend fun dropSessions(rows: List<SessionEntity>)
    @androidx.room.Delete suspend fun dropFileNames(rows: List<FileNameEntity>)
    @androidx.room.Delete suspend fun dropEndpoints(rows: List<EndpointEntity>)
    @androidx.room.Delete suspend fun dropSaved(rows: List<SavedFileEntity>)
    @androidx.room.Delete suspend fun dropWatched(rows: List<WatchedEntity>)

    @Query("DELETE FROM queue_item") suspend fun clearQueue()
    @Query("DELETE FROM meta WHERE `key` IN (:keys)") suspend fun clearMeta(keys: List<String>)
    @Query("DELETE FROM torrent") suspend fun clearTorrents()
    @Query("DELETE FROM file") suspend fun clearFiles()
    @Query("DELETE FROM torrent_record") suspend fun clearRecords()
    @Query("DELETE FROM torrent_category") suspend fun clearCategories()
    @Query("DELETE FROM destination_rule") suspend fun clearRules()
    @Query("DELETE FROM download_journal") suspend fun clearJournal()
    @Query("DELETE FROM download_session") suspend fun clearSessions()
    @Query("DELETE FROM file_name") suspend fun clearFileNames()
    @Query("DELETE FROM endpoint") suspend fun clearEndpoints()
    @Query("DELETE FROM saved_file") suspend fun clearSaved()
    @Query("DELETE FROM watched") suspend fun clearWatched()
}

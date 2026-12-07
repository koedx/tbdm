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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** A torrent as cached for offline browsing (spec 04-library-cache.md). */
@Entity(tableName = "torrent")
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
data class FileEntity(
    val torrentId: Long,
    val fileId: Long,
    val path: String,
    val shortName: String,
    val size: Long,
    val mimetype: String?,
)

/**
 * One job: a marked file. Marked means queued (spec 07-queue.md). A job stays until the user
 * removes it, finished or not (D-033). [path] and [size] are kept so an item whose file has
 * disappeared from TorBox can still be shown and flagged.
 */
@Entity(tableName = "queue_item", primaryKeys = ["torrentId", "fileId"], indices = [Index("position")])
data class QueueItemEntity(
    val torrentId: Long,
    val fileId: Long,
    /** 1-based download order. Kept dense (1..N) by every change. */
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
)

/**
 * Where a torrent, folder or file downloads to (D-034). [relPath] is the TorBox path of the
 * folder or file, or "" for the whole torrent. Used from 0.4.1. Added in schema 3.
 */
@Entity(tableName = "destination_rule", primaryKeys = ["torrentId", "relPath"])
data class DestinationRuleEntity(
    override val torrentId: Long,
    override val relPath: String,
    override val destination: String,
) : RuleLike

/** Just a torrent's id and name, for turning file paths into tree paths. */
data class TorrentName(val id: Long, val name: String)

/** Small key/value facts about the cache: last refresh time, account id. */
@Entity(tableName = "meta")
data class MetaEntity(@PrimaryKey val key: String, val value: String)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM torrent")
    fun torrents(): Flow<List<TorrentEntity>>

    @Query("SELECT * FROM file")
    fun files(): Flow<List<FileEntity>>

    @Query("SELECT id FROM torrent")
    suspend fun torrentIds(): List<Long>

    @Query("SELECT value FROM meta WHERE `key` = :key")
    fun meta(key: String): Flow<String?>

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

    // ---- download journal (D-059) ----

    @Insert
    suspend fun addJournal(entry: JournalEntity)

    /** The newest entry of each file. */
    @Query("SELECT * FROM download_journal WHERE id IN (SELECT MAX(id) FROM download_journal GROUP BY torrentId, fileId)")
    fun latestJournal(): Flow<List<JournalEntity>>

    @Insert
    suspend fun insertQueue(rows: List<QueueItemEntity>)

    /** Writes [ordered] back with positions 1..N. */
    @Transaction
    suspend fun rewriteQueue(ordered: List<QueueItemEntity>) {
        clearQueue()
        insertQueue(ordered.mapIndexed { i, q -> q.copy(position = i + 1) })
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

    /** Records a job's state; [bytes] null keeps the stored bytes on disk. */
    @Query("UPDATE queue_item SET state = :state, reason = :reason, bytesOnDisk = COALESCE(:bytes, bytesOnDisk), changedAt = :at WHERE torrentId = :torrentId AND fileId = :fileId")
    suspend fun setJob(torrentId: Long, fileId: Long, state: String, reason: String?, bytes: Long?, at: String)

    @Query("SELECT * FROM destination_rule")
    fun destinationRules(): Flow<List<DestinationRuleEntity>>

    @Query("SELECT id, name FROM torrent")
    suspend fun torrentNames(): List<TorrentName>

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

    @Transaction
    suspend fun deleteTorrent(id: Long) {
        deleteFilesOf(id)
        deleteTorrentRow(id)
    }

    companion object {
        const val META_REFRESHED_AT = "refreshed_at"
    }
}

@Database(
    entities = [TorrentEntity::class, FileEntity::class, MetaEntity::class, QueueItemEntity::class, DestinationRuleEntity::class, JournalEntity::class],
    version = 4,
    exportSchema = true,
    // Schema JSON lives in app/schemas/. 3 -> 4 is a manual migration (MIGRATION_3_4): schema 3's
    // JSON was never committed, and an automatic migration needs it.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class LibraryDb : RoomDatabase() {
    abstract fun dao(): LibraryDao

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
                Room.databaseBuilder(context.applicationContext, LibraryDb::class.java, "library-$profileId.db")
                    .addMigrations(MIGRATION_3_4)
                    .build()
            }
    }
}

/** Schema 4 adds the download journal (D-059). The SQL is what Room generates for [JournalEntity]. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `download_journal` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`torrentId` INTEGER NOT NULL, `fileId` INTEGER NOT NULL, `path` TEXT NOT NULL, `size` INTEGER NOT NULL, " +
                "`destination` TEXT NOT NULL, `startedAt` TEXT NOT NULL, `finishedAt` TEXT NOT NULL, `seconds` INTEGER NOT NULL, " +
                "`bytesFetched` INTEGER NOT NULL, `avgBytesPerSecond` INTEGER NOT NULL, `peakBytesPerSecond` INTEGER NOT NULL, " +
                "`resumed` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_journal_torrentId_fileId` ON `download_journal` (`torrentId`, `fileId`)")
    }
}

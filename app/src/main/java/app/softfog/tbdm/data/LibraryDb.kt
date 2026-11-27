package app.softfog.tbdm.data

import android.content.Context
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
data class TorrentEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val size: Long,
    /** Epoch milliseconds (UTC), or null when TorBox's timestamp couldn't be read. */
    val createdAt: Long?,
    val hash: String?,
    val downloadState: String?,
    val downloadFinished: Boolean,
    val fileCount: Int,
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

    @Transaction
    suspend fun deleteTorrent(id: Long) {
        deleteFilesOf(id)
        deleteTorrentRow(id)
    }

    companion object {
        const val META_REFRESHED_AT = "refreshed_at"
    }
}

@Database(entities = [TorrentEntity::class, FileEntity::class, MetaEntity::class], version = 1, exportSchema = true)
abstract class LibraryDb : RoomDatabase() {
    abstract fun dao(): LibraryDao

    companion object {
        /** One database per profile, so switching accounts never mixes libraries. */
        fun open(context: Context, profileId: String): LibraryDb =
            Room.databaseBuilder(context.applicationContext, LibraryDb::class.java, "library-$profileId.db").build()
    }
}

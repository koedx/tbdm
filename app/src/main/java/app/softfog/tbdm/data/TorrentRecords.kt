package app.softfog.tbdm.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * What TBxDM remembers about a torrent beyond TorBox's own list (D-097, spec 10-torrent-management.md):
 * when the user first added it, and enough to add it back. One row per torrent key of this
 * profile's account (the info hash, else `id:<torrent id>`, as for saved records). A torrent removed
 * with "Keep a copy in Archive" keeps its row with [archivedAt] set and a snapshot of its files: that
 * is the Archive (a tombstone, in database terms). Added in schema 7.
 */
@Entity(tableName = "torrent_record")
@kotlinx.serialization.Serializable
data class TorrentRecordEntity(
    @PrimaryKey val torrentKey: String,
    /** Lowercase hex info hash; null when TorBox gave none. */
    val hash: String?,
    val name: String,
    val size: Long,
    val fileCount: Int,
    /** UTC, ISO-8601 with Z: when the user first added it. Survives removal and restore. */
    val firstAddedAt: String,
    /** [SOURCE_TBDM] (added through TBxDM: exact) or [SOURCE_TORBOX] (TorBox's added date when TBxDM first saw it). */
    val firstAddedSource: String,
    /** The magnet it was added with, or one TorBox exported; null when only the hash is known. */
    val magnet: String? = null,
    /** The `.torrent` file it was added with, if any (usually under 100 KB). */
    @kotlinx.serialization.Transient val torrentFile: ByteArray? = null,
    val torrentFileName: String? = null,
    /** TorBox's id for it the last time it was in the library. Changes on every re-add. */
    val torboxId: Long? = null,
    /** When TorBox first cached it (any user), epoch ms, from the last refresh. */
    val cachedAt: Long? = null,
    /** UTC with Z when removed with "Keep a copy in Archive"; null while it is in TorBox. */
    val archivedAt: String? = null,
    /** Files at archive time: JSON list of [ArchiveFile]. */
    val filesJson: String? = null,
    /** Why the last restore failed, for the Archive row; cleared on success. */
    val restoreError: String? = null,
) {
    val archived: Boolean get() = archivedAt != null
    val files: List<ArchiveFile> get() = ArchiveFiles.decode(filesJson)

    /** The magnet to add it back with: the saved one, else one rebuilt from the hash. */
    val restoreMagnet: String? get() = magnet ?: hash?.let { TorrentInput.magnetFor(it, name) }

    override fun equals(other: Any?): Boolean = other is TorrentRecordEntity && other.torrentKey == torrentKey &&
        other.archivedAt == archivedAt && other.firstAddedAt == firstAddedAt && other.name == name && other.restoreError == restoreError &&
        other.magnet == magnet && other.torboxId == torboxId && other.size == size && other.filesJson == filesJson &&
        (other.torrentFile?.contentEquals(torrentFile ?: ByteArray(0)) ?: (torrentFile == null))

    override fun hashCode(): Int = torrentKey.hashCode() * 31 + (archivedAt?.hashCode() ?: 0)

    companion object {
        const val SOURCE_TBDM = "tbdm"
        const val SOURCE_TORBOX = "torbox"

        fun filesJson(files: List<ArchiveFile>): String = ArchiveFiles.encode(files)
    }
}

/**
 * The files snapshot's JSON. Kept outside the entity: Room's processor runs before the
 * serialization plugin, so it can't see the generated serializer types in the entity class.
 */
object ArchiveFiles {
    private val serializer = ListSerializer(ArchiveFile.serializer())
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    fun encode(files: List<ArchiveFile>): String = json.encodeToString(serializer, files)
    fun decode(text: String?): List<ArchiveFile> = text?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() } ?: emptyList()
}

/** One file of an archived torrent: TorBox's path (torrent folder / … / file) and size. */
@Serializable
data class ArchiveFile(val path: String, val size: Long)

/**
 * `.tbdm/archive-<account>.json` in internal storage's `Download/torbox`, and in the default download
 * folder when that is elsewhere (D-099, [app.softfog.tbdm.storage.BackupFolder]): every archived
 * torrent, readable by a person, written after each change so the Archive survives a reinstall
 * or cleared app data. TBxDM offers to import it when its own Archive is empty.
 */
@Serializable
data class ArchiveFileDoc(
    val version: Int = 1,
    val accountId: Long? = null,
    /** UTC with Z. */
    val writtenAt: String,
    val torrents: List<Torrent>,
) {
    @Serializable
    data class Torrent(
        val name: String,
        val hash: String? = null,
        val size: Long,
        val firstAddedAt: String,
        val firstAddedBy: String,
        val archivedAt: String,
        val magnet: String? = null,
        /** Base64 of the `.torrent` file, when it was added from one. */
        val torrentFile: String? = null,
        val torrentFileName: String? = null,
        val cachedAt: Long? = null,
        val files: List<ArchiveFile> = emptyList(),
        val torrentKey: String,
    )

    fun toRecords(): List<TorrentRecordEntity> = torrents.map { t ->
        TorrentRecordEntity(
            torrentKey = t.torrentKey, hash = t.hash, name = t.name, size = t.size, fileCount = t.files.size,
            firstAddedAt = t.firstAddedAt, firstAddedSource = t.firstAddedBy, magnet = t.magnet,
            torrentFile = t.torrentFile?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() },
            torrentFileName = t.torrentFileName, cachedAt = t.cachedAt, archivedAt = t.archivedAt,
            filesJson = TorrentRecordEntity.filesJson(t.files),
        )
    }

    companion object {
        fun fileName(accountId: Long?) = "archive-${accountId ?: "local"}.json"

        /** Its name in the download folder itself, before 0.7.42. */
        fun oldFileName(accountId: Long?) = "tbdm-${fileName(accountId)}"

        fun decode(text: String): ArchiveFileDoc? = runCatching { JSON.decodeFromString(serializer(), text) }.getOrNull()

        fun of(accountId: Long?, writtenAt: String, records: List<TorrentRecordEntity>) = ArchiveFileDoc(
            accountId = accountId,
            writtenAt = writtenAt,
            torrents = records.filter { it.archived }.sortedBy { it.archivedAt }.map { r ->
                Torrent(
                    name = r.name, hash = r.hash, size = r.size, firstAddedAt = r.firstAddedAt, firstAddedBy = r.firstAddedSource,
                    archivedAt = r.archivedAt!!, magnet = r.magnet,
                    torrentFile = r.torrentFile?.let { Base64.getEncoder().encodeToString(it) }, torrentFileName = r.torrentFileName,
                    cachedAt = r.cachedAt, files = r.files, torrentKey = r.torrentKey,
                )
            },
        )

        val JSON = Json { prettyPrint = true; ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    }
}

/**
 * How a refresh updates the records (D-098): a torrent seen for the first time gets a record with
 * TorBox's added date (it was added outside TBxDM); a known one keeps its first-added date and
 * gets its current id; an archived one that is back in TorBox (re-added anywhere) leaves the
 * Archive. Returns only the rows that change.
 */
object RecordSync {
    data class Live(val key: String, val hash: String?, val id: Long, val name: String, val size: Long, val fileCount: Int, val createdAtUtc: String?, val cachedAt: Long?, val magnet: String? = null)

    fun changes(live: List<Live>, existing: Map<String, TorrentRecordEntity>, nowUtc: String): List<TorrentRecordEntity> = live.mapNotNull { t ->
        val r = existing[t.key]
        when {
            r == null -> TorrentRecordEntity(
                torrentKey = t.key, hash = t.hash, name = t.name, size = t.size, fileCount = t.fileCount,
                firstAddedAt = t.createdAtUtc ?: nowUtc, firstAddedSource = TorrentRecordEntity.SOURCE_TORBOX,
                torboxId = t.id, cachedAt = t.cachedAt, magnet = t.magnet,
            )
            r.torboxId != t.id || r.archived || (r.magnet == null && t.magnet != null) || r.name != t.name || r.size != t.size || r.fileCount != t.fileCount || r.cachedAt != t.cachedAt ->
                r.copy(
                    hash = r.hash ?: t.hash, magnet = r.magnet ?: t.magnet, name = t.name, size = t.size, fileCount = t.fileCount, torboxId = t.id, cachedAt = t.cachedAt ?: r.cachedAt,
                    archivedAt = null, filesJson = null, restoreError = null,
                )
            else -> null
        }
    }
}

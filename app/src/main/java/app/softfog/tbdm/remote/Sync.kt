package app.softfog.tbdm.remote

import androidx.room.withTransaction
import app.softfog.tbdm.data.DestinationRuleEntity
import app.softfog.tbdm.data.EndpointEntity
import app.softfog.tbdm.data.FileEntity
import app.softfog.tbdm.data.FileNameEntity
import app.softfog.tbdm.data.JournalEntity
import app.softfog.tbdm.data.LibraryDao
import app.softfog.tbdm.data.LibraryDb
import app.softfog.tbdm.data.MetaEntity
import app.softfog.tbdm.data.MirrorDao
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.data.SessionEntity
import app.softfog.tbdm.data.TorrentCategoryEntity
import app.softfog.tbdm.data.TorrentEntity
import app.softfog.tbdm.data.TorrentRecordEntity
import app.softfog.tbdm.data.WatchedEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Session sync (D-111, spec 18-sessions.md, Sync): the host's tables, sent as streams of rows to
 * attached devices, which keep them in a mirror database with the app's own schema so the same
 * screens can read them.
 */
object Sync {
    /** Bodies larger than this travel deflated (`rows.z`). */
    const val DEFLATE_OVER = 16 * 1024

    object Group {
        /** Always sent while attached. */
        const val CORE = "core"
        const val LIBRARY = "library"
        const val HISTORY = "history"
        const val SAVED = "saved"
        val ALL = listOf(CORE, LIBRARY, HISTORY, SAVED)
    }

    /** The meta keys that describe the host's data; the mirror's other meta keys are the viewer's own view preferences. */
    val META_KEYS = listOf(LibraryDao.META_REFRESHED_AT, LibraryDao.META_AUTO_SORT, LibraryDao.META_ACTIVE_ACCOUNT, LibraryDao.META_SHOW_FOLDERS, LibraryDao.META_SHOW_RULES)

    /** Rows encode with every field, so the mirror gets the host's values, not this build's defaults. */
    val rowJson = Json { encodeDefaults = true; ignoreUnknownKeys = true; explicitNulls = true }

    /** One synced table: how to read it on the host, key its rows, and write it into a mirror. */
    class Spec<T>(
        val id: String,
        val group: String,
        val table: String,
        val serializer: KSerializer<T>,
        val key: (T) -> String,
        val read: (MirrorDao) -> Flow<List<T>>,
        val put: suspend MirrorDao.(List<T>) -> Unit,
        val drop: suspend MirrorDao.(List<T>) -> Unit,
        val clear: suspend MirrorDao.() -> Unit,
    ) {
        fun encode(row: T): JsonObject = rowJson.encodeToJsonElement(serializer, row).jsonObject
        fun decode(o: JsonObject): T = rowJson.decodeFromJsonElement(serializer, o)

        /** The host's table as keyed snapshots, one per change. */
        fun snapshots(dao: MirrorDao): Flow<Snapshot> = read(dao).map { Snapshot.of(this, it) }

        /** Applies one `rows` body to a mirror. */
        suspend fun apply(dao: MirrorDao, full: Boolean, rows: List<JsonObject>, gone: List<JsonObject>) {
            if (full) dao.clear() else if (gone.isNotEmpty()) dao.drop(gone.map(::decode))
            if (rows.isNotEmpty()) dao.put(rows.map(::decode))
        }
    }

    val streams: List<Spec<*>> = listOf(
        Spec("queue", Group.CORE, "queue_item", QueueItemEntity.serializer(), { "${it.torrentId}/${it.fileId}" }, { it.queue() },
            { putQueue(it) }, { dropQueue(it) }, { clearQueue() }),
        Spec("meta", Group.CORE, "meta", MetaEntity.serializer(), { it.key }, { it.meta(META_KEYS) },
            { putMeta(it) }, { dropMeta(it) }, { clearMeta(META_KEYS) }),
        Spec("torrent", Group.LIBRARY, "torrent", TorrentEntity.serializer(), { it.id.toString() }, { it.torrents() },
            { putTorrents(it) }, { dropTorrents(it) }, { clearTorrents() }),
        Spec("file", Group.LIBRARY, "file", FileEntity.serializer(), { "${it.torrentId}/${it.fileId}" }, { it.files() },
            { putFiles(it) }, { dropFiles(it) }, { clearFiles() }),
        Spec("record", Group.LIBRARY, "torrent_record", TorrentRecordEntity.serializer(), { it.torrentKey }, { it.records() },
            { putRecords(it) }, { dropRecords(it) }, { clearRecords() }),
        Spec("category", Group.LIBRARY, "torrent_category", TorrentCategoryEntity.serializer(), { it.torrentKey }, { it.categories() },
            { putCategories(it) }, { dropCategories(it) }, { clearCategories() }),
        Spec("rule", Group.LIBRARY, "destination_rule", DestinationRuleEntity.serializer(), { "${it.torrentId}/${it.relPath}" }, { it.rules() },
            { putRules(it) }, { dropRules(it) }, { clearRules() }),
        Spec("name", Group.LIBRARY, "file_name", FileNameEntity.serializer(), { "${it.torrentKey}/${it.path}" }, { it.fileNames() },
            { putFileNames(it) }, { dropFileNames(it) }, { clearFileNames() }),
        Spec("journal", Group.HISTORY, "download_journal", JournalEntity.serializer(), { it.id.toString() }, { it.journal() },
            { putJournal(it) }, { dropJournal(it) }, { clearJournal() }),
        Spec("session", Group.HISTORY, "download_session", SessionEntity.serializer(), { it.id.toString() }, { it.sessions() },
            { putSessions(it) }, { dropSessions(it) }, { clearSessions() }),
        Spec("endpoint", Group.SAVED, "endpoint", EndpointEntity.serializer(), { it.id }, { it.endpoints() },
            { putEndpoints(it) }, { dropEndpoints(it) }, { clearEndpoints() }),
        Spec("saved", Group.SAVED, "saved_file", SavedFileEntity.serializer(), { "${it.endpointId}/${it.relPath}" }, { it.saved() },
            { putSaved(it) }, { dropSaved(it) }, { clearSaved() }),
        Spec("watched", Group.SAVED, "watched", WatchedEntity.serializer(), { "${it.torrentKey}/${it.path}" }, { it.watched() },
            { putWatched(it) }, { dropWatched(it) }, { clearWatched() }),
    )

    fun spec(id: String): Spec<*>? = streams.firstOrNull { it.id == id }

    /** Keyed snapshot of a stream: key to the row's canonical JSON text. */
    class Snapshot(val rows: Map<String, JsonObject>) {
        private val text: Map<String, String> by lazy { rows.mapValues { it.value.toString() } }
        val version: String by lazy { version(text) }

        /** What changed from [old] to this: rows to upsert and rows to remove. */
        fun since(old: Snapshot): Pair<List<JsonObject>, List<JsonObject>> {
            val changed = rows.filter { (k, _) -> old.text[k] != text[k] }.values.toList()
            val gone = old.rows.filterKeys { it !in rows }.values.toList()
            return changed to gone
        }

        companion object {
            val EMPTY = Snapshot(emptyMap())
            fun <T> of(spec: Spec<T>, list: List<T>) = Snapshot(list.associate { spec.key(it) to spec.encode(it) })
        }
    }

    /** First 16 hex digits of SHA-256 over the rows in key order: equal content, equal version. */
    fun version(text: Map<String, String>): String {
        val md = MessageDigest.getInstance("SHA-256")
        text.toSortedMap().forEach { (k, v) -> md.update(k.toByteArray()); md.update(0); md.update(v.toByteArray()); md.update(1) }
        return md.digest().take(8).joinToString("") { "%02x".format(it) }
    }

    private val bodySerializer = RowsBody.serializer()

    /** Builds a `rows` frame, deflating a large body. */
    fun frame(stream: String, version: String, full: Boolean, rows: List<JsonObject>, gone: List<JsonObject>): Rows {
        val body = RowsBody(rows, gone)
        val text = rowJson.encodeToString(bodySerializer, body)
        return if (text.length > DEFLATE_OVER) Rows(stream, version, full, z = Base64.getEncoder().encodeToString(deflate(text.toByteArray())))
        else Rows(stream, version, full, rows = rows, gone = gone.ifEmpty { null })
    }

    /** The rows and removals of a frame, inflating `z` if present. */
    fun body(f: Rows): RowsBody =
        f.z?.let { rowJson.decodeFromString(bodySerializer, String(inflate(Base64.getDecoder().decode(it)))) }
            ?: RowsBody(f.rows.orEmpty(), f.gone.orEmpty())

    fun deflate(b: ByteArray): ByteArray {
        val d = Deflater(Deflater.BEST_SPEED)
        d.setInput(b); d.finish()
        val out = ByteArrayOutputStream(b.size / 4 + 64)
        val buf = ByteArray(16 * 1024)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return out.toByteArray()
    }

    fun inflate(b: ByteArray): ByteArray {
        val i = Inflater()
        i.setInput(b)
        val out = ByteArrayOutputStream(b.size * 4)
        val buf = ByteArray(16 * 1024)
        while (!i.finished()) {
            val n = i.inflate(buf)
            if (n == 0 && (i.needsInput() || i.needsDictionary())) break
            out.write(buf, 0, n)
            // The frame limit (8 MiB of text) bounds what a host can make us inflate to 64 MiB.
            if (out.size() > 64 * 1024 * 1024) throw IllegalStateException("Sync body too large")
        }
        i.end()
        return out.toByteArray()
    }

    /**
     * Writes one frame into a mirror database, in one transaction, and records the stream's version.
     * [fix] may change rows on the way in: this device's own private jobs get back their real names (D-122).
     */
    suspend fun applyTo(db: LibraryDb, f: Rows, fix: ((String, JsonObject) -> JsonObject)? = null) {
        val spec = spec(f.stream) ?: return
        val body = body(f)
        val rows = if (fix == null) body.rows else body.rows.map { fix(f.stream, it) }
        db.withTransaction {
            spec.apply(db.mirror(), f.full, rows, body.gone)
            db.mirror().putMeta(listOf(MetaEntity(versionKey(spec.id), f.version)))
        }
    }

    /** Empties every stream of a mirror and forgets their versions, so the host sends them whole (a role change, D-120). */
    suspend fun clearAll(db: LibraryDb) {
        db.withTransaction {
            streams.forEach { s ->
                s.clear(db.mirror())
                db.mirror().putMeta(listOf(MetaEntity(versionKey(s.id), "")))
            }
        }
    }

    /** Where a mirror keeps the version of each stream it holds. */
    fun versionKey(stream: String) = "sync.$stream"
}

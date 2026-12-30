package app.softfog.tbdm.download

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * `.tbdm/queue-<account>.json` ([app.softfog.tbdm.storage.BackupFolder]) in the default destination and, when that isn't on internal storage,
 * also in internal storage's Download/torbox (D-032, D-039, D-071): the whole job list,
 * destination rules, (since version 3, D-063) storage endpoints, saved copies and Watched marks, and
 * (since version 4, D-066) sorting folders, (since version 5, D-137) show folders and smart show folders,
 * (since version 6, D-142) whether each torrent's paths are tidied, (since version 7, D-143) smart rename's names,
 * (since version 8) which tidy rules each torrent follows,
 * so they survive an uninstall or cleared app data. Written atomically after changes.
 */
@Serializable
data class QueueBackup(
    val version: Int = 8,
    val accountId: Long? = null,
    /** UTC, ISO-8601 with Z. */
    val writtenAt: String,
    val jobs: List<Job>,
    /** Destination rules (D-034); added in version 2. */
    val rules: List<Rule> = emptyList(),
    /** Storage endpoints, saved copies and Watched marks (D-063); added in version 3. */
    val endpoints: List<Endpoint> = emptyList(),
    val saved: List<Saved> = emptyList(),
    val watched: List<Watched> = emptyList(),
    /** Torrents' sorting folders (D-066); added in version 4. */
    val categories: List<Category> = emptyList(),
    /** Smart show folders (D-137); added in version 5. */
    val showRules: List<app.softfog.tbdm.data.ShowRule> = emptyList(),
    /** Smart rename's names (D-143), so renamed files are found again after a reinstall; added in version 7. */
    val names: List<app.softfog.tbdm.data.FileNameEntity> = emptyList(),
    /** The default download folder when it was written (D-071); null in older backups. */
    val defaultFolder: String? = null,
) {
    @Serializable
    data class Category(
        val torrentKey: String, val category: String, val source: String, val setAt: String,
        /** The show folder (D-137): absent in a version 4 backup, read as "" (none), so nothing sorted before moves. */
        val show: String? = "",
        val showFlat: Boolean = false,
        val showSource: String? = null,
        val showRule: Long? = null,
        /** Tidy paths (D-142): absent before version 6, read as undecided (tidied only if nothing has started). */
        val tidy: Boolean? = null,
        /** The tidy rules' version; absent before version 8, read as the first rules. */
        val tidyRules: Int? = null,
    )

    @Serializable
    data class Endpoint(val id: String, val name: String, val volumeId: String? = null, val createdAt: String)

    @Serializable
    data class Saved(
        val endpointId: String,
        val relPath: String,
        val torrentKey: String,
        val path: String,
        val torrentId: Long,
        val fileId: Long,
        val size: Long,
        val finishedAt: String,
        val source: String,
        /** Its content's fingerprint; absent before version 8. */
        val fingerprint: String? = null,
    )

    @Serializable
    data class Watched(val torrentKey: String, val path: String, val markedAt: String)

    @Serializable
    data class Job(
        val torrentId: Long,
        val fileId: Long,
        val path: String,
        val size: Long,
        val state: String,
        val reason: String? = null,
    )

    @Serializable
    data class Rule(val torrentId: Long, val relPath: String, val destination: String)

    fun encode(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

        /** One file per account, so two profiles never overwrite each other's backup. */
        fun fileName(accountId: Long?) = "queue-${accountId ?: "unchecked"}.json"

        /** Its name in the download folder itself, before 0.7.42. */
        fun oldFileName(accountId: Long?) = ".tbdm-${fileName(accountId)}"

        fun decode(text: String): QueueBackup? = runCatching { JSON.decodeFromString(serializer(), text) }.getOrNull()
    }
}

package app.softfog.tbdm.download

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * `.tbdm-queue-<account>.json` in the default destination (D-032, D-039): the whole job list,
 * destination rules, and (since version 3, D-063) storage endpoints, saved copies and Watched marks,
 * so they survive an uninstall or cleared app data. Written atomically after changes.
 */
@Serializable
data class QueueBackup(
    val version: Int = 3,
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
) {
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
        fun fileName(accountId: Long?) = ".tbdm-queue-${accountId ?: "unchecked"}.json"

        fun decode(text: String): QueueBackup? = runCatching { JSON.decodeFromString(serializer(), text) }.getOrNull()
    }
}

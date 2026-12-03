package app.softfog.tbdm.download

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * `.tbdm-queue-<account>.json` in the default destination (D-032, D-039): the whole job list,
 * so jobs survive an uninstall or cleared app data. Written atomically after queue changes.
 */
@Serializable
data class QueueBackup(
    val version: Int = 1,
    val accountId: Long? = null,
    /** UTC, ISO-8601 with Z. */
    val writtenAt: String,
    val jobs: List<Job>,
) {
    @Serializable
    data class Job(
        val torrentId: Long,
        val fileId: Long,
        val path: String,
        val size: Long,
        val state: String,
        val reason: String? = null,
    )

    fun encode(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

        /** One file per account, so two profiles never overwrite each other's backup. */
        fun fileName(accountId: Long?) = ".tbdm-queue-${accountId ?: "unchecked"}.json"

        fun decode(text: String): QueueBackup? = runCatching { JSON.decodeFromString(serializer(), text) }.getOrNull()
    }
}

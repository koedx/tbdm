package app.softfog.tbdm.download

import app.softfog.tbdm.storage.Backend
import app.softfog.tbdm.storage.PlainBackend
import app.softfog.tbdm.storage.writeAtomically
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * `<file>.tbdm`: written beside a partial download and deleted when it completes
 * (spec 08-downloads.md, Files on disk). Its presence is what marks a file as interrupted.
 */
@Serializable
data class Sidecar(
    val torrentId: Long,
    val fileId: Long,
    /** TorBox path relative to the destination: torrent folder / sub-folders / file. */
    val path: String,
    val expectedSize: Long,
    val accountId: Long? = null,
    /** UTC, ISO-8601 with Z. */
    val updatedAt: String,
) {
    companion object {
        const val SUFFIX = ".tbdm"
        private val JSON = Json { ignoreUnknownKeys = true; prettyPrint = true }

        fun fileFor(target: File) = File(target.path + SUFFIX)

        /** The temporary file a sidecar is written to before it is renamed into place. */
        fun tmpFor(target: File) = File(target.path + SUFFIX + ".tmp")

        /**
         * Reads a sidecar. Through SAF a replace is delete + rename, so if the sidecar itself is
         * missing its complete `.tmp` is used instead.
         */
        fun read(file: File): Sidecar? =
            decode(file) ?: if (!file.exists()) decode(File(file.path + ".tmp")) else null

        private fun decode(file: File): Sidecar? =
            runCatching { JSON.decodeFromString(serializer(), file.readText()) }.getOrNull()

        /** Written to a temporary name, synced and renamed, so a crash never leaves half a sidecar. */
        fun write(file: File, sidecar: Sidecar, backend: Backend = PlainBackend) {
            backend.writeAtomically(file, JSON.encodeToString(serializer(), sidecar))
        }
    }
}

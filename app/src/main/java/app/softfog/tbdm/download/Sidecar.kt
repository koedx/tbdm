package app.softfog.tbdm.download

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

        fun read(file: File): Sidecar? = runCatching { JSON.decodeFromString(serializer(), file.readText()) }.getOrNull()

        /** Written to a temporary name and renamed, so a crash never leaves half a sidecar. */
        fun write(file: File, sidecar: Sidecar) {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(JSON.encodeToString(serializer(), sidecar))
            if (!tmp.renameTo(file)) {
                file.delete()
                check(tmp.renameTo(file)) { "can't write ${file.name}" }
            }
        }
    }
}

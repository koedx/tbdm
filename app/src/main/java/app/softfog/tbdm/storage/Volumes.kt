package app.softfog.tbdm.storage

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import app.softfog.tbdm.data.SavedPaths
import java.io.File

/** A storage volume mounted now: [volumeId] is "primary" or the card's id (as in /storage/1A2B-3C4D). */
data class MountedVolume(val volumeId: String, val root: File, val description: String, val removable: Boolean)

/** The device's mounted storage volumes, for storage endpoints (D-063, spec 16-saved.md). */
object Volumes {
    fun mounted(context: Context): List<MountedVolume> {
        val sm = context.getSystemService(StorageManager::class.java) ?: return emptyList()
        return sm.storageVolumes
            .filter { it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY }
            .mapNotNull { v ->
                val id = if (v.isPrimary) SavedPaths.PRIMARY else v.uuid ?: return@mapNotNull null
                // API 29 has no StorageVolume.directory; there the external storage provider's layout is used.
                val root = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) v.directory else null)
                    ?: if (v.isPrimary) Environment.getExternalStorageDirectory() else File("/storage/$id")
                MountedVolume(id, root, v.getDescription(context) ?: id, v.isRemovable)
            }
    }

    /** The name a new endpoint starts with: "Internal (Score 7T)", "SD card 1A2B-3C4D". */
    fun suggestedName(volumeId: String, description: String?): String =
        if (volumeId == SavedPaths.PRIMARY) "Internal (${Build.MODEL})"
        else "${description?.takeIf { it.isNotBlank() } ?: "Storage"} $volumeId"
}

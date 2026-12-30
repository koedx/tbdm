package app.softfog.tbdm.download

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import app.softfog.tbdm.data.volumeKey
import java.io.File

/**
 * Broad storage access (spec 09-storage.md): legacy storage plus WRITE_EXTERNAL_STORAGE on
 * API 29, All files access on API 30+.
 */
object StorageAccess {

    /** True on API 29 when the runtime permission is the way in; false when All files access is. */
    val usesRuntimePermission: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.R

    fun granted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    @RequiresApi(Build.VERSION_CODES.R)
    /** API 30+: the system screen where the user turns on All files access for this app. */
    fun allFilesAccessIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))

    /**
     * The volume keys of the storage Android has mounted now ("/storage/1A2B-3C4D"), set at app
     * start; null when Android can't say. The folder of a card can outlast the card, so a folder
     * that exists doesn't prove the card is in.
     */
    @Volatile var mountedKeys: () -> Set<String>? = { null }

    /** Pure, unit-tested: whether the card holding [path] is in [mounted]; null when [path] isn't on a card or [mounted] isn't known. */
    internal fun cardMounted(path: String, mounted: Set<String>?): Boolean? {
        val key = volumeKey(path)
        if (mounted == null || !CARD.matches(key)) return null
        return mounted.any { it.equals(key, ignoreCase = true) }
    }

    /** `/storage/<id>`; not `/storage/emulated/0` or `/storage/self`, which are internal storage. */
    private val CARD = Regex("/storage/(?!emulated(/|$)|self$)[^/]+")

    private fun cardMounted(path: String): Boolean? = cardMounted(path, runCatching { mountedKeys() }.getOrNull())

    /**
     * [path], or its nearest parent that exists on the same storage volume; null when the volume
     * itself isn't there (a card that is out). Never climbs above the volume: `/storage` is a small
     * system area whose figures say nothing about the card.
     */
    fun nearestFolder(path: String, exists: (File) -> Boolean = File::exists): File? {
        if (cardMounted(path) == false) return null
        val root = volumeKey(path)
        var dir: File? = File(path)
        while (dir != null && (dir.path == root || dir.path.startsWith(root.trimEnd('/') + "/"))) {
            if (exists(dir)) return dir
            dir = dir.parentFile
        }
        return null
    }

    /** Whether the storage volume holding [path] is attached now. For a card Android answers, so a slow card isn't touched. */
    fun attached(path: String): Boolean = cardMounted(path) ?: (nearestFolder(path) != null)

    /** Free bytes on the volume holding [path], measured at its nearest existing folder; null when it isn't attached or can't be read. */
    fun freeBytes(path: String): Long? = nearestFolder(path)?.let { runCatching { StatFs(it.path).availableBytes }.getOrNull() }

    /** The size of the storage volume holding [path], or null when it isn't attached or can't be read. */
    fun totalBytes(path: String): Long? = nearestFolder(path)?.let { runCatching { StatFs(it.path).totalBytes }.getOrNull() }
}

/** "1.4 GiB", "820 MiB", "12 KiB": binary units, as the spec states sizes in GiB. */
fun formatBytes(bytes: Long): String {
    val units = listOf("B", "KiB", "MiB", "GiB", "TiB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) { value /= 1024; unit++ }
    return if (unit == 0) "$bytes B" else String.format(java.util.Locale.ROOT, "%.1f %s", value, units[unit])
}

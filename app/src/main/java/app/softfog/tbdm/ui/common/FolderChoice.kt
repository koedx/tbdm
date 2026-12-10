package app.softfog.tbdm.ui.common

import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.storage.MountedVolume
import app.softfog.tbdm.storage.SafBackend
import app.softfog.tbdm.storage.Volumes
import app.softfog.tbdm.storage.pathForDocumentId
import app.softfog.tbdm.download.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Each storage's TBxDM root, below its top folder (D-067). */
const val TBXDM_ROOT = "Download/torbox"

/**
 * Picks a folder as a plain path, for the default download folder (D-069) and destination rules
 * (D-034). [pickAny] opens Android's folder picker; [pickVolume] takes a storage's TBxDM root.
 */
class FolderChooser internal constructor(val pickAny: () -> Unit, val pickVolume: (MountedVolume) -> Unit)

/**
 * The picker's result becomes a path and its grant is kept, which is also what lets Android 10
 * write an SD card. On Android 10 a card's quick choice opens the picker at the card's Download
 * folder instead, so the grant is given in the same step (D-067). With [mustCreate] a quick choice
 * creates its folder first and reports when it can't (no storage permission yet, for example).
 */
@Composable
fun rememberFolderChooser(onPath: (String) -> Unit, onError: (String?) -> Unit, mustCreate: Boolean = true): FolderChooser {
    val context = LocalContext.current
    val done by rememberUpdatedState(onPath)
    val fail by rememberUpdatedState(onError)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree == null) return@rememberLauncherForActivityResult
        if (tree.authority != SafBackend.EXTERNAL_STORAGE_AUTHORITY) {
            fail("That folder isn't on the device's storage (${tree.authority}). Pick a folder on internal storage or the SD card.")
            return@rememberLauncherForActivityResult
        }
        val picked: File? = pathForDocumentId(DocumentsContract.getTreeDocumentId(tree), SafBackend.primaryRoot)
        if (picked == null) {
            fail("Couldn't turn that folder into a path.")
            return@rememberLauncherForActivityResult
        }
        // Keep the grant: needed to write the SD card on Android 10, harmless elsewhere.
        runCatching { SafBackend.keep(context, tree) }
        fail(null)
        done(picked.path)
    }
    return remember(pick, mustCreate) {
        FolderChooser(
            pickAny = { pick.launch(null) },
            pickVolume = { v ->
                val target = File(v.root, TBXDM_ROOT)
                if (v.removable && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    fail("Choose or create Download › torbox on ${v.description}, then tap Use this folder.")
                    pick.launch(DocumentsContract.buildDocumentUri(SafBackend.EXTERNAL_STORAGE_AUTHORITY, "${v.volumeId}:Download"))
                } else if (target.isDirectory || target.mkdirs() || !mustCreate) {
                    fail(null)
                    done(target.path)
                } else {
                    fail("Couldn't create ${target.path}. Check Storage volumes for permission.")
                }
            },
        )
    }
}

/** The mounted storage volumes, internal first. */
@Composable
fun rememberVolumes(): List<MountedVolume> {
    val context = LocalContext.current
    return remember { Volumes.mounted(context).sortedBy { it.removable } }
}

/** Free space at [path], measured off the main thread; null while unknown. */
@Composable
fun freeSpace(path: String): Long? =
    produceState<Long?>(null, path) { value = withContext(Dispatchers.IO) { StorageAccess.freeBytes(path) } }.value

/** One quick choice per storage: "<storage> › Download/torbox", with its free space when [withFree]. */
@Composable
fun VolumeChoices(volumes: List<MountedVolume>, chooser: FolderChooser, current: String? = null, withFree: Boolean = true) {
    if (volumes.isEmpty()) return
    Text("Quick choice", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
    volumes.forEach { v ->
        val target = File(v.root, TBXDM_ROOT).path
        val free = if (withFree) freeSpace(v.root.path) else null
        val here = current != null && File(current).path == target
        TextButton(onClick = { chooser.pickVolume(v) }) {
            Text(
                "${v.description} › $TBXDM_ROOT" + (free?.let { " · ${formatBytes(it)} free" } ?: "") + (if (here) " (current)" else ""),
                maxLines = 1,
            )
        }
    }
}

/**
 * Chooses the default download folder (D-069): where torrents without a destination rule of their
 * own are saved. [onChoose] gets the new path; asking about started files happens after.
 */
@Composable
fun DefaultLocationDialog(current: String, onChoose: (String) -> Unit, onDismiss: () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    val chooser = rememberFolderChooser(onPath = { p -> onDismiss(); if (File(p).path != File(current).path) onChoose(p) }, onError = { error = it })
    val volumes = rememberVolumes()
    val free = freeSpace(current)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Default download folder") },
        text = {
            Column {
                Text("Now: $current" + (free?.let { " · ${formatBytes(it)} free" } ?: ""))
                VolumeChoices(volumes, chooser, current)
                Text(
                    "Used by every torrent without a folder of its own (set in its info pane, Saves to). " +
                        "With auto-sorting, Shows, Movies… folders go inside it.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = chooser.pickAny) { Text("Choose folder…") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

package app.softfog.tbdm.ui.saved

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.EndpointEntity
import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.storage.SafBackend
import app.softfog.tbdm.storage.pathForDocumentId

/** Every dialog of saved copies and endpoints (D-063); shown by the Library and the Saved view. */
@Composable
fun SavedDialogs(ctl: SavedController, defaultDestination: String, onDownloadAgain: ((SavedFileEntity) -> Unit)? = null) {
    val nameAsk by ctl.nameAsk.collectAsStateWithLifecycle()
    val rebase by ctl.rebaseAsk.collectAsStateWithLifecycle()
    val mark by ctl.markAsk.collectAsStateWithLifecycle()
    val relinking by ctl.relinking.collectAsStateWithLifecycle()
    nameAsk?.let { e ->
        NameDialog(
            title = "Name this storage",
            text = "TBxDM found ${e.name}. A name like \"32 GB SD card\" tells you later where files are, even when the card is out.",
            initial = e.name,
            onSave = { ctl.rename(e, it) },
            onDismiss = { ctl.keepSuggestedName(e) },
            dismissLabel = "Keep this name",
        )
    }
    rebase?.let { r ->
        AlertDialog(
            onDismissRequest = ctl::cancelRebase,
            title = { Text("Relink ${r.records.size} more?") },
            text = { Text("${r.records.size} other file(s) of ${r.torrentName} are missing too. Look for them in ${r.folder.path} by name and size?") },
            confirmButton = { TextButton(onClick = ctl::confirmRebase) { Text("Relink them") } },
            dismissButton = { TextButton(onClick = ctl::cancelRebase) { Text("Not now") } },
        )
    }
    mark?.let { m -> MarkSavedOnDialog(ctl, m, defaultDestination) }
    relinking?.let { r -> RelinkSheet(ctl, r, onDownloadAgain) }
}

/** A name field in a dialog: naming a card, renaming an endpoint, adding another device. */
@Composable
fun NameDialog(title: String, text: String?, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit, dismissLabel: String = "Cancel") {
    var name by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                text?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}

/** "Saved on…": which endpoint holds copies the user made outside TBxDM. */
@Composable
private fun MarkSavedOnDialog(ctl: SavedController, ask: MarkSavedAsk, defaultDestination: String) {
    val endpoints by ctl.endpoints.collectAsStateWithLifecycle()
    val mounted by ctl.mounted.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = ctl::cancelMarkSaved,
        title = { Text("${ask.files.size} file(s) saved on…") },
        text = {
            Column {
                Text(
                    "On storage this device can see, TBxDM looks for each file by name and size and records the ones it finds. " +
                        "On another device or a card that is out, they are recorded as saved there.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (endpoints.isEmpty()) Text("No storage places yet. Add one in the Saved view.", modifier = Modifier.padding(top = 8.dp))
                endpoints.forEach { e ->
                    Text(
                        "${e.name} · ${placeKind(e, mounted.keys)}",
                        modifier = Modifier.fillMaxWidth().clickable { ctl.markSavedOn(e, defaultDestination) }.padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = ctl::cancelMarkSaved) { Text("Cancel") } },
    )
}

/** "here", "not inserted" or "another device", for a place's line. */
fun placeKind(e: EndpointEntity, mounted: Set<String>): String = when {
    e.volumeId == null -> "another device"
    e.volumeId in mounted -> "here"
    else -> "not inserted"
}

/**
 * Relink (D-063): a saved copy is gone from where it was recorded. "Moved to…" looks on a mounted
 * place, "Find it…" in a folder the user picks; either looks by name and size. Forget drops the
 * record (never a file).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RelinkSheet(ctl: SavedController, r: SavedFileEntity, onDownloadAgain: ((SavedFileEntity) -> Unit)?) {
    val endpoints by ctl.endpoints.collectAsStateWithLifecycle()
    val mounted by ctl.mounted.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree == null) return@rememberLauncherForActivityResult
        val path = if (tree.authority == SafBackend.EXTERNAL_STORAGE_AUTHORITY) {
            pathForDocumentId(DocumentsContract.getTreeDocumentId(tree), SafBackend.primaryRoot)
        } else null
        if (path == null) error = "That folder isn't on this device's storage; pick one on internal storage or a card."
        else ctl.relinkIn(r, path)
    }
    val here = endpoints.filter { it.volumeId != null && it.volumeId in mounted }
    val where = endpoints.firstOrNull { it.id == r.endpointId }?.name ?: r.endpointId
    ModalBottomSheet(onDismissRequest = ctl::closeRelink) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Relink ${r.path.substringAfterLast('/')}", style = MaterialTheme.typography.titleMedium)
            Text("Not found on $where at ${r.relPath} (${formatBytes(r.size)}).", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text("Moved to…", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            here.forEach { e ->
                SheetRow(R.drawable.ic_offline_pin, e.name) { ctl.relinkTo(r, e) }
            }
            SheetRow(R.drawable.ic_folder_open, "Find it… (choose a folder)") { pick.launch(null) }
            // Moved somewhere this device can't see (D-064): another device, or a card that is out.
            val away = endpoints.filter { it.volumeId == null || it.volumeId !in mounted }
            Text("Saved somewhere this device can't see", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            away.forEach { e -> SheetRow(R.drawable.ic_cloud_off, "${e.name} (${placeKind(e, mounted.keys)})") { ctl.markElsewhere(r, e) } }
            var naming by remember { mutableStateOf(false) }
            SheetRow(R.drawable.ic_cloud_off, "Another device… (name it)") { naming = true }
            if (naming) NameDialog(
                title = "Saved on another device",
                text = "Name the tablet, phone or computer that has this file. TBxDM remembers it for other files too.",
                initial = "",
                onSave = { naming = false; ctl.addDeviceAndMark(r, it) },
                onDismiss = { naming = false },
            )
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            onDownloadAgain?.let { d -> SheetRow(R.drawable.ic_playlist_add, "Download again (add to the queue)") { ctl.closeRelink(); d(r) } }
            SheetRow(R.drawable.ic_close, "Forget (keeps any file, drops the record)") { ctl.closeRelink(); ctl.forget(listOf(r)) }
        }
    }
}

@Composable
private fun SheetRow(icon: Int, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null)
        Text(label)
    }
}

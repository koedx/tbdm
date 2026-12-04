package app.softfog.tbdm.ui.tree

import android.net.Uri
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.storage.SafBackend
import app.softfog.tbdm.storage.pathForDocumentId
import java.io.File

/**
 * Chooses where [node] and everything below it is saved (spec 09-storage.md, D-034). "Choose folder"
 * opens Android's folder picker; the chosen folder is turned into a path, and the grant is kept, which
 * is also what lets the app write to an SD card on Android 10.
 */
@Composable
fun DestinationDialog(node: Node, current: String, hasOwnRule: Boolean, vm: LibraryViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree == null) return@rememberLauncherForActivityResult
        if (tree.authority != SafBackend.EXTERNAL_STORAGE_AUTHORITY) {
            error = "That folder isn't on the device's storage (${tree.authority}). Pick a folder on internal storage or the SD card."
            return@rememberLauncherForActivityResult
        }
        val path: File? = pathForDocumentId(DocumentsContract.getTreeDocumentId(tree), SafBackend.primaryRoot)
        if (path == null) {
            error = "Couldn't turn that folder into a path."
            return@rememberLauncherForActivityResult
        }
        // Keep the grant: needed to write the SD card on Android 10, harmless elsewhere.
        runCatching { SafBackend.keep(context, tree) }
        vm.chooseDestination(node, path.path)
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Where should this be saved?") },
        text = {
            Column {
                Text(node.path, style = MaterialTheme.typography.bodySmall)
                Text("Now: $current", modifier = Modifier.padding(top = 8.dp))
                Text(
                    if (node is Node.File) "Applies to this file." else "Applies to everything below it; a rule on a folder or file inside it wins.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = { pick.launch(null) }) { Text("Choose folder…") } },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                if (hasOwnRule) TextButton(onClick = { vm.chooseDestination(node, null); onDismiss() }) { Text("Use inherited") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

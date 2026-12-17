package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.ui.common.VolumeChoices
import app.softfog.tbdm.ui.common.rememberFolderChooser

/**
 * Chooses where [node] and everything below it is saved (spec 09-storage.md, D-034). "Choose folder"
 * opens Android's folder picker; the chosen folder is turned into a path, and the grant is kept, which
 * is also what lets the app write to an SD card on Android 10. The quick choices are each storage's
 * TBxDM root, <volume>/Download/torbox (D-067): sorting folders go below it.
 */
@Composable
fun DestinationDialog(node: Node, current: String, hasOwnRule: Boolean, vm: LibraryViewModel, onDismiss: () -> Unit) {
    val mounted by vm.saved.mounted.collectAsStateWithLifecycle()
    val volumes = mounted.values.sortedBy { it.removable }
    var error by remember { mutableStateOf<String?>(null) }
    // Folders and files inside with a destination of their own (D-132): brought along by default.
    val insideRules by androidx.compose.runtime.produceState(0, node) { value = if (node is Node.File) 0 else vm.rulesInside(node) }
    var bring by remember { mutableStateOf(true) }
    val chooser = rememberFolderChooser(onPath = { p -> vm.chooseDestination(node, p, bring); onDismiss() }, onError = { error = it })
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Where should this be saved?") },
        text = {
            Column {
                Text(node.path, style = MaterialTheme.typography.bodySmall)
                Text("Now: $current", modifier = Modifier.padding(top = 8.dp))
                // Follows the default download folder wherever it moves (D-130); picking a folder below pins that folder.
                TextButton(onClick = { vm.chooseDestination(node, app.softfog.tbdm.data.FOLLOW_DEFAULT, bring); onDismiss() }) { Text("Default folder (follows changes)") }
                VolumeChoices(volumes, chooser, withFree = false)
                Text(
                    when {
                        node is Node.File -> "Applies to this file."
                        insideRules > 0 && bring -> "Applies to everything below it."
                        else -> "Applies to everything below it; a folder or file inside with its own destination keeps it."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (insideRules > 0) Row(
                    Modifier.padding(top = 4.dp).clickable { bring = !bring },
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Checkbox(checked = bring, onCheckedChange = { bring = it })
                    Text("Also bring the $insideRules folder${if (insideRules == 1) "" else "s"} or file${if (insideRules == 1) "" else "s"} inside that have their own", style = MaterialTheme.typography.bodyMedium)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = chooser.pickAny) { Text("Choose folder…") } },
        dismissButton = {
            Row {
                if (hasOwnRule) TextButton(onClick = { vm.chooseDestination(node, null); onDismiss() }) { Text("Use inherited") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

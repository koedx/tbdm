package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Smart rename's review (D-143), after queueing a torrent whose file names don't say which
 * episode of which show they are: old → new for each file, ticked when safe (a missing number or two files meeting
 * start unticked and say why). Rename stores the ticked names, Keep names stores the choice, and
 * neither is asked again for that torrent; Not now asks next time. Nothing is on disk yet.
 */
@Composable
fun RenameDialog(vm: LibraryViewModel) {
    val ask by vm.renameAsk.collectAsStateWithLifecycle()
    val a = ask ?: return
    var ticked by remember(a) { mutableStateOf(a.suggestions.filter { it.ok }.mapTo(HashSet()) { it.path }.toSet()) }
    AlertDialog(
        onDismissRequest = vm::dismissRename,
        title = { Text("Smart rename: ${a.suggestions.count { it.new != null }} file(s)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${a.torrentName}: these names don't say which episode of the show they are. New names start with it and keep the rest of the old name; tidy-names.txt lists the originals.",
                    style = MaterialTheme.typography.bodySmall,
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(a.suggestions, key = { it.path }) { s ->
                        Row(
                            Modifier.fillMaxWidth().then(if (s.new != null) Modifier.clickable { ticked = if (s.path in ticked) ticked - s.path else ticked + s.path } else Modifier),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Checkbox(checked = s.path in ticked, enabled = s.new != null, onCheckedChange = { on -> ticked = if (on) ticked + s.path else ticked - s.path })
                            Column(Modifier.weight(1f).padding(top = 12.dp)) {
                                Text(s.old, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("→ " + (s.new ?: "stays"), style = MaterialTheme.typography.bodyMedium)
                                s.why?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = ticked.isNotEmpty(), onClick = { vm.applyRenames(ticked) }) { Text("Rename ${ticked.size}") } },
        dismissButton = {
            Row {
                TextButton(onClick = vm::dismissRename) { Text("Not now") }
                TextButton(onClick = vm::keepNames) { Text("Keep names") }
            }
        },
    )
}

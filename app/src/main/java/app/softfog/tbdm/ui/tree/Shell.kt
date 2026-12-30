package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.download.formatBytes

/** The four main views (D-055), switched by the bottom navigation bar. */
enum class Dest(val label: String, val icon: Int) {
    Library("Library", R.drawable.ic_library),
    Transfers("Transfers", R.drawable.ic_transfers),
    History("History", R.drawable.ic_history),
    Saved("Saved", R.drawable.ic_offline_pin),
}

/**
 * The four destinations, the current one highlighted: Material's navigation bar with icon and
 * label, or the pill (Settings → Display → Bar style). [onAdd] is the pill's + (Add torrent).
 */
@Composable
fun AppNavBar(current: Dest, transfers: Int, onSelect: (Dest) -> Unit, onAdd: () -> Unit) {
    if (app.softfog.tbdm.ui.common.LocalBars.current.pill) return PillNavBar(current, transfers, onSelect, onAdd)
    NavigationBar {
        Dest.entries.forEach { d ->
            NavigationBarItem(
                selected = d == current,
                onClick = { onSelect(d) },
                icon = { Icon(painterResource(d.icon), contentDescription = null) },
                label = { Text(if (d == Dest.Transfers && transfers > 0) "${d.label} ($transfers)" else d.label) },
            )
        }
    }
}

/**
 * Reorder one job (D-055): Move to top, Move to bottom, or a position. Opened from a row's #chip
 * in Library and by tapping a job in Transfers; [onRemove] adds Remove there.
 */
@Composable
fun ReorderDialog(vm: LibraryViewModel, item: QueueItemEntity, onDismiss: () -> Unit, onRemove: (() -> Unit)? = null) {
    // Only jobs still to download are numbered (D-089).
    val pendingCount = vm.queue.collectAsStateWithLifecycle().value.count { it.job.pending }
    var input by remember(item) { mutableStateOf(item.position.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("#${item.position} of ${pendingCount}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.path.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { vm.moveJobTo(item, 1); onDismiss() }) { Text("Move to top") }
                TextButton(onClick = { vm.moveJobTo(item, pendingCount); onDismiss() }) { Text("Move to bottom") }
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, singleLine = true,
                    label = { Text("Position (1–${pendingCount})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                onRemove?.let { TextButton(onClick = { it(); onDismiss() }) { Text("Remove from queue…") } }
            }
        },
        confirmButton = { TextButton(onClick = { val w = vm.moveInQueue(item, input); if (w != null) vm.say(w); onDismiss() }) { Text("Move") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A folder's #chip: its queued jobs move together. */
@Composable
fun GroupReorderDialog(vm: LibraryViewModel, row: TreeRow, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${row.queuedFiles} queued in ${row.node.name}") },
        text = { Text("First of them is #${row.firstPosition}. Move them together, keeping their order.") },
        confirmButton = {
            Column {
                TextButton(onClick = { vm.moveGroup(row.node, top = true); onDismiss() }) { Text("Move to top") }
                TextButton(onClick = { vm.moveGroup(row.node, top = false); onDismiss() }) { Text("Move to bottom") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Confirms an add when some of the item's files are queued or saved (D-055, D-123). The default
 * adds only the new files; files saved elsewhere or missing download again here only when chosen,
 * and files saved here are never added.
 */
@Composable
fun QueueAddDialog(vm: LibraryViewModel) {
    val ask by vm.queueAsk.collectAsStateWithLifecycle()
    val a = ask ?: return
    var alsoAgain by remember(a) { mutableStateOf(false) }
    val onlyAgain = a.fresh.isEmpty()
    val count = if (onlyAgain || alsoAgain) a.fresh.size + a.again.size else a.fresh.size
    AlertDialog(
        onDismissRequest = vm::cancelQueueAdd,
        title = { Text(if (onlyAgain) "Download ${a.label} again here?" else "Add ${a.label}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(a.summary)
                when {
                    onlyAgain -> Text("The ${files(a.again.size)} saved elsewhere or not found download again here, ${formatBytes(a.againSize)}. Their records elsewhere are kept; the new copies are recorded here.")
                    a.again.isEmpty() -> Text("Adds the ${files(a.fresh.size)} new, ${formatBytes(a.freshSize)}. Queued files keep their places.")
                    else -> {
                        ChoiceRow(!alsoAgain, "Only the ${files(a.fresh.size)} new", formatBytes(a.freshSize)) { alsoAgain = false }
                        ChoiceRow(alsoAgain, "Also download the ${a.again.size} saved elsewhere or not found again here", "+" + formatBytes(a.againSize)) { alsoAgain = true }
                    }
                }
                if (a.savedHere > 0) Text("Files saved here stay as they are.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { vm.confirmQueueAdd(alsoAgain) }) { Text(if (onlyAgain) "Download again" else "Add $count") } },
        dismissButton = { TextButton(onClick = vm::cancelQueueAdd) { Text("Cancel") } },
    )
}

private fun files(n: Int) = if (n == 1) "1 file" else "$n files"

@Composable
private fun ChoiceRow(selected: Boolean, label: String, size: String, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        androidx.compose.ui.Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.material3.RadioButton(selected = selected, onClick = onClick)
        Text(label, modifier = androidx.compose.ui.Modifier.weight(1f))
        Text(size, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

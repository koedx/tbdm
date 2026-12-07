package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/** Material navigation bar: four destinations, icon + label, the current one highlighted. */
@Composable
fun AppNavBar(current: Dest, transfers: Int, onSelect: (Dest) -> Unit) {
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

/** History and Saved until their builds arrive: the view exists so the navigation is final. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComingSoonScreen(dest: Dest, text: String, bottom: @Composable () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(dest.label) }) }, bottomBar = bottom) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/**
 * Reorder one job (D-055): Move to top, Move to bottom, or a position. Opened from a row's #chip
 * in Library and by tapping a job in Transfers; [onRemove] adds Remove there.
 */
@Composable
fun ReorderDialog(vm: LibraryViewModel, item: QueueItemEntity, onDismiss: () -> Unit, onRemove: (() -> Unit)? = null) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    var input by remember(item) { mutableStateOf(item.position.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("#${item.position} of ${queue.size}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.path.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { vm.moveJobTo(item, 1); onDismiss() }) { Text("Move to top") }
                TextButton(onClick = { vm.moveJobTo(item, queue.size); onDismiss() }) { Text("Move to bottom") }
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, singleLine = true,
                    label = { Text("Position (1–${queue.size})") },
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

/** Confirms adding a folder's or torrent's files (D-055): one tap never queues many files. */
@Composable
fun QueueAddDialog(vm: LibraryViewModel) {
    val ask by vm.queueAsk.collectAsStateWithLifecycle()
    val a = ask ?: return
    AlertDialog(
        onDismissRequest = vm::cancelQueueAdd,
        title = { Text("Add ${a.add.size} file(s) to the queue?") },
        text = {
            Text(
                "${a.label}: ${a.add.size} file(s), ${formatBytes(a.size)}." +
                    if (a.alreadyQueued > 0) " ${a.alreadyQueued} other(s) are already queued and keep their places." else "",
            )
        },
        confirmButton = { TextButton(onClick = vm::confirmQueueAdd) { Text("Add") } },
        dismissButton = { TextButton(onClick = vm::cancelQueueAdd) { Text("Cancel") } },
    )
}

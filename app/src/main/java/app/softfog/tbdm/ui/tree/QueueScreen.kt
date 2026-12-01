package app.softfog.tbdm.ui.tree

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.download.formatBytes
import kotlinx.coroutines.launch

/**
 * The queue (spec 07-queue.md): numbered in download order. Tap an item to move it to a
 * position or remove it. Downloading starts here once the engine exists (v0.3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen(vm: LibraryViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val queue by vm.queue.collectAsStateWithLifecycle()
    val present by vm.libraryFileKeys.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<QueueItemEntity?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Queue: ${queue.size} files · ${formatBytes(queue.sumOf { it.size })}") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Library") } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("Start downloading") }
                    Text(
                        "Downloading arrives with the download engine (v0.3). ${AppInfo.HUD}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (queue.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Nothing queued. Mark files or folders in the library.", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                itemsIndexed(queue, key = { _, q -> "${q.torrentId}:${q.fileId}" }) { _, item ->
                    val gone = (item.torrentId to item.fileId) !in present
                    Row(
                        Modifier.fillMaxWidth().clickable { selected = item }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text("${item.position}.", style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(48.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.path.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                item.path + " · " + formatBytes(item.size) + if (gone) " · no longer on TorBox" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (gone) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    selected?.let { item ->
        var input by remember(item) { mutableStateOf(item.position.toString()) }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Move or remove") },
            text = {
                Column {
                    Text(item.path, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text("Position (1–${queue.size})") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val warning = vm.moveInQueue(item, input)
                    selected = null
                    if (warning != null) scope.launch { snackbar.showSnackbar(warning) }
                }) { Text("Move") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.removeFromQueue(item); selected = null }) { Text("Remove from queue") }
                    TextButton(onClick = { selected = null }) { Text("Cancel") }
                }
            },
        )
    }
}

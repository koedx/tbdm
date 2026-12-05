package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.ui.common.BackAction
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.download.DownloadService
import app.softfog.tbdm.download.FileResult
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.download.progressLine
import kotlinx.coroutines.launch

/**
 * The queue (spec 07-queue.md): numbered in download order. Tap an item to move it to a
 * position or remove it. Start downloads the queue in order, one file at a time.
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
    val context = LocalContext.current
    val run by vm.run.collectAsStateWithLifecycle()
    val destination by vm.destination.collectAsStateWithLifecycle()
    val startDownloads = rememberDownloadStarter(vm, snackbar)
    val pending = queue.filter { it.job.pending }
    val completed = queue.filter { !it.job.pending }
    var showCompleted by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Queue: ${pending.size} to download · ${completed.size} done") },
                navigationIcon = { BackAction(onBack) },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val cur = run.current
                    if (run.running && cur != null) {
                        Text("File ${run.index}/${run.count}: ${cur.path.substringAfterLast('/')}", style = MaterialTheme.typography.titleSmall)
                        LinearProgressIndicator(progress = { run.fraction }, modifier = Modifier.fillMaxWidth())
                        Text(progressLine(run), style = MaterialTheme.typography.bodySmall)
                    }
                    run.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (run.running) {
                        OutlinedButton(onClick = { DownloadService.pause(context) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Pause (the current file resumes where it stopped)")
                        }
                    } else {
                        Button(onClick = startDownloads, enabled = pending.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                            Text(if (run.paused) "Resume downloading" else "Start downloading")
                        }
                    }
                    Text("Saving to $destination · ${AppInfo.HUD}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (queue.isEmpty() && run.problems.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Nothing queued. Mark files or folders in the library.", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                if (run.problems.isNotEmpty() && !run.running) {
                    item(key = "problems") {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Need attention (${run.problems.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                            run.problems.forEach { o ->
                                Text("${o.path.substringAfterLast('/')}: ${o.result.message}", style = MaterialTheme.typography.bodySmall)
                                if (o.result is FileResult.NoResume) {
                                    TextButton(onClick = {
                                        vm.restartFromZero(o)
                                        scope.launch { snackbar.showSnackbar("${o.path.substringAfterLast('/')} restarts from zero on the next start") }
                                    }) { Text("Restart this file from zero") }
                                }
                            }
                            TextButton(onClick = vm::clearProblems) { Text("Clear this list") }
                        }
                        HorizontalDivider()
                    }
                }
                itemsIndexed(pending, key = { _, q -> "${q.torrentId}:${q.fileId}" }) { _, item ->
                    QueueLine(item, gone = (item.torrentId to item.fileId) !in present, run = run, onClick = { selected = item })
                }
                // Finished jobs stay until removed (D-033), collapsed at the end (D-036).
                if (completed.isNotEmpty()) {
                    item(key = "completed") {
                        Row(
                            Modifier.fillMaxWidth().clickable { showCompleted = !showCompleted }.padding(start = 16.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${if (showCompleted) "▾" else "▸"} Completed (${completed.size}) · ${formatBytes(completed.sumOf { it.size })}",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = vm::removeCompleted) { Text("Remove completed…") }
                        }
                        HorizontalDivider()
                    }
                    if (showCompleted) {
                        itemsIndexed(completed, key = { _, q -> "${q.torrentId}:${q.fileId}" }) { _, item ->
                            QueueLine(item, gone = (item.torrentId to item.fileId) !in present, run = run, onClick = { selected = item })
                        }
                    }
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
                    TextButton(onClick = { vm.removeFromQueue(item); selected = null }) { Text("Remove…") }
                    TextButton(onClick = { selected = null }) { Text("Cancel") }
                }
            },
        )
    }
    RemoveJobsDialog(vm)
}

/** One job: position, name, path, size and its state (with the reason when it needs attention). */
@Composable
private fun QueueLine(item: QueueItemEntity, gone: Boolean, run: app.softfog.tbdm.download.RunState, onClick: () -> Unit) {
    val live = run.running && run.current?.let { it.torrentId == item.torrentId && it.fileId == item.fileId } == true
    val bytes = if (live) run.done else item.bytesOnDisk
    val state = if (live) JobState.Downloading else item.job
    val pct = if (item.size > 0) (bytes * 100 / item.size).toInt() else 0
    val status = when (state) {
        JobState.Completed -> "completed"
        JobState.Queued -> if (bytes > 0) "queued · $pct% on disk" else "queued"
        JobState.NeedsAttention -> "needs attention: ${item.reason ?: "see the run's list"}"
        else -> "${state.label} · $pct%"
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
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
            Text(
                status,
                style = MaterialTheme.typography.labelMedium,
                color = if (state == JobState.NeedsAttention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
    }
    HorizontalDivider()
}

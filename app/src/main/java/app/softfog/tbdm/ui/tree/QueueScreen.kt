package app.softfog.tbdm.ui.tree

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.download.DownloadService
import app.softfog.tbdm.download.FileResult
import app.softfog.tbdm.download.StorageAccess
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
    var startRequested by remember { mutableStateOf(false) }
    var preflight by remember { mutableStateOf<Preflight?>(null) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Start: storage access, then the free-space preflight; 1 GiB or more is confirmed first.
    LaunchedEffect(startRequested) {
        if (!startRequested) return@LaunchedEffect
        startRequested = false
        if (!StorageAccess.granted(context)) {
            snackbar.showSnackbar("Storage access is off. Turn it on in Android settings for TBxDM, then start again.")
            return@LaunchedEffect
        }
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        val p = vm.preflight()
        if (!p.fits || p.large) preflight = p else DownloadService.start(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Queue: ${queue.size} files · ${formatBytes(queue.sumOf { it.size })}") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Library") } },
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
                        Button(onClick = { startRequested = true }, enabled = queue.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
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

    preflight?.let { p ->
        AlertDialog(
            onDismissRequest = { preflight = null },
            title = { Text(if (p.fits) "This run needs ${formatBytes(p.need)}" else "Not enough space") },
            text = {
                Text(
                    if (p.fits) "The queue needs ${formatBytes(p.need)} more on the tablet; ${p.free?.let(::formatBytes) ?: "unknown"} is free at $destination."
                    else "The queue needs ${formatBytes(p.need)}, but only ${p.free?.let(::formatBytes) ?: "unknown"} is free at $destination (keeping 64 MiB spare). Remove items or free space first.",
                )
            },
            confirmButton = {
                if (p.fits) TextButton(onClick = { preflight = null; DownloadService.start(context) }) { Text("Start") }
                else TextButton(onClick = { preflight = null }) { Text("OK") }
            },
            dismissButton = { if (p.fits) TextButton(onClick = { preflight = null }) { Text("Cancel") } },
        )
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

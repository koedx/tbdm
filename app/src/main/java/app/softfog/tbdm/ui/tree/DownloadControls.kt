package app.softfog.tbdm.ui.tree

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.download.DownloadService
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.download.progressLine

/**
 * Start (or Resume): storage access, the notification permission on Android 13+, then the
 * free-space preflight (spec 08-downloads.md). A need of 1 GiB or more is confirmed first, and
 * a queue that doesn't fit is refused with the numbers. Returns the function to call from a
 * button; the dialog it may need is shown by this composable.
 */
@Composable
fun rememberDownloadStarter(vm: LibraryViewModel, snackbar: SnackbarHostState): () -> Unit {
    val context = LocalContext.current
    var requested by remember { mutableStateOf(false) }
    var preflight by remember { mutableStateOf<Preflight?>(null) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(requested) {
        if (!requested) return@LaunchedEffect
        requested = false
        if (vm.moveState.value != null) {
            snackbar.showSnackbar("Files are being moved. Start downloading when the move has finished.")
            return@LaunchedEffect
        }
        if (!StorageAccess.granted(context)) {
            snackbar.showSnackbar("Storage access is off. Turn it on in Android settings for TBxDM, then start again.")
            return@LaunchedEffect
        }
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        val p = vm.preflight()
        if (!p.fits || p.large) preflight = p else DownloadService.start(context)
    }

    preflight?.let { p ->
        AlertDialog(
            onDismissRequest = { preflight = null },
            title = { Text(if (p.fits) "This run needs ${formatBytes(p.total)}" else "Not enough space") },
            text = {
                Text(
                    if (p.fits) "The queue needs ${formatBytes(p.total)} more in total; the most on one storage volume is ${formatBytes(p.need)}, with ${p.free?.let(::formatBytes) ?: "unknown"} free at ${p.where}."
                    else "The queue needs ${formatBytes(p.need)} at ${p.where}, but only ${p.free?.let(::formatBytes) ?: "unknown"} is free there (keeping 64 MiB spare). Remove items, change their destination or free space first.",
                )
            },
            confirmButton = {
                if (p.fits) TextButton(onClick = { preflight = null; DownloadService.start(context) }) { Text("Start") }
                else TextButton(onClick = { preflight = null }) { Text("OK") }
            },
            dismissButton = { if (p.fits) TextButton(onClick = { preflight = null }) { Text("Cancel") } },
        )
    }
    return { requested = true }
}

/**
 * The compact download strip for the library screen: one line of state, a progress bar while a
 * file downloads, and one button (Start, Pause or Resume). Tapping the text opens the queue.
 * Hidden when there is nothing queued and no run to show.
 */
@Composable
fun DownloadStrip(vm: LibraryViewModel, onStart: () -> Unit, onOpenQueue: () -> Unit) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    val run by vm.run.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pending = queue.filter { it.job.pending }
    if (pending.isEmpty() && !run.running && run.problems.isEmpty()) return
    val cur = run.current
    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column {
            if (run.running && cur != null) LinearProgressIndicator(progress = { run.fraction }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable(onClick = onOpenQueue)) {
                    if (run.running && cur != null) {
                        Text("File ${run.index}/${run.count} · ${cur.path.substringAfterLast('/')}", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        Text(progressLine(run), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    } else {
                        val status = when {
                            run.paused -> "Paused · ${pending.size} left"
                            run.problems.isNotEmpty() -> "${run.problems.size} need attention · ${pending.size} to download"
                            else -> "${pending.size} to download · ${formatBytes(pending.sumOf { it.size - it.bytesOnDisk.coerceAtMost(it.size) })}"
                        }
                        Text(status, style = MaterialTheme.typography.labelLarge)
                        run.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                    }
                }
                if (run.running) {
                    OutlinedButton(onClick = { DownloadService.pause(context) }) { Text("Pause") }
                } else {
                    Button(onClick = onStart, enabled = pending.isNotEmpty()) { Text(if (run.paused) "Resume" else "Start") }
                }
            }
        }
    }
}

/**
 * Confirms removing jobs from the queue (D-033). Says how many are partly or fully
 * downloaded and that their files stay on disk.
 */
@Composable
fun RemoveJobsDialog(vm: LibraryViewModel) {
    val ask by vm.removeAsk.collectAsStateWithLifecycle()
    val a = ask ?: return
    AlertDialog(
        onDismissRequest = vm::cancelRemove,
        title = { Text(a.title) },
        text = {
            val notes = buildList {
                if (a.partial > 0) add("${a.partial} partly downloaded")
                if (a.completed > 0) add("${a.completed} completed")
            }
            Text(
                if (notes.isEmpty()) "Nothing of them is on disk yet."
                else "${notes.joinToString(" and ")}; their files stay on disk. Deleting files is a separate action.",
            )
        },
        confirmButton = { TextButton(onClick = vm::confirmRemove) { Text("Remove") } },
        dismissButton = { TextButton(onClick = vm::cancelRemove) { Text("Cancel") } },
    )
}

/** Asks what to do with files already started or finished when a destination changes (D-034). */
@Composable
fun DestinationAskDialog(vm: LibraryViewModel) {
    val ask by vm.destAsk.collectAsStateWithLifecycle()
    val a = ask ?: return
    val bytes = a.moves.sumOf { it.from.length() }
    AlertDialog(
        onDismissRequest = vm::cancelDestination,
        title = { Text("Move ${a.moves.size} started or finished file(s)?") },
        text = {
            Text(
                "${a.label} now goes to ${a.newDestination ?: "its inherited folder"}. ${a.moves.size} file(s) (${formatBytes(bytes)}) " +
                    "are already started or finished at the old place.\n\n" +
                    "Move them: they are copied to the new place, checked, and then removed from the old one. A running download is paused first.\n\n" +
                    "Leave them: they stay where they are and download again, from zero, at the new place.",
            )
        },
        confirmButton = { TextButton(onClick = { vm.confirmDestination(move = true) }) { Text("Move them") } },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.confirmDestination(move = false) }) { Text("Leave them") }
                TextButton(onClick = vm::cancelDestination) { Text("Cancel") }
            }
        },
    )
}

/** A strip with the progress of a move: file i/N, bytes, and a Cancel button. */
@Composable
fun MoveStrip(vm: LibraryViewModel) {
    val move by vm.moveState.collectAsStateWithLifecycle()
    val m = move ?: return
    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column {
            LinearProgressIndicator(progress = { if (m.total > 0) (m.done.toFloat() / m.total).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (m.index == 0) "Preparing to move files…" else "Moving file ${m.index}/${m.count} · ${m.name}", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Text("${formatBytes(m.done)} of ${formatBytes(m.total)}", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = vm::cancelMove) { Text("Cancel") }
            }
        }
    }
}

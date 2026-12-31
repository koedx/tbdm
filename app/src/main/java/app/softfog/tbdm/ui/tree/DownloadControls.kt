package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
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
import app.softfog.tbdm.dev.Trace
import app.softfog.tbdm.log.AppLog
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
    val scope = rememberCoroutineScope()
    var preflight by remember { mutableStateOf<Preflight?>(null) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Launched from the tap, not from an effect keyed on a flag: resetting the flag restarted the effect and cancelled the preflight (0.4.7-0.4.9).
    fun begin() = scope.launch {
        Trace.tap("startDownloads")
        // An attached session: the host runs its own checks and preflight (D-110).
        if (vm.remote != null) { vm.startOnHost(); return@launch }
        AppLog.i("Start") { "Start/Resume requested: move=${vm.moveState.value != null}, running=${vm.run.value.running}, paused=${vm.run.value.paused}" }
        if (vm.moveState.value != null) {
            AppLog.i("Start") { "Refused: a move is running" }
            snackbar.showSnackbar("Files are being moved. Start downloading when the move has finished.")
            return@launch
        }
        if (!StorageAccess.granted(context)) {
            AppLog.i("Start") { "Refused: storage access is off" }
            snackbar.showSnackbar("Storage access is off. Turn it on in Android settings for TBxDM, then start again.")
            return@launch
        }
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        val p = try { vm.checking.value = true; vm.preflight() } catch (e: kotlinx.coroutines.CancellationException) { AppLog.e("Start", e) { "Preflight cancelled" }; throw e } catch (e: Exception) { AppLog.e("Start", e) { "Preflight failed" }; snackbar.showSnackbar("Couldn't check free space: ${e.message}. Long-press Start for 'Start anyway'."); return@launch } finally { vm.checking.value = false }
        AppLog.i("Start") { "Preflight: need ${p.need} B on ${p.where}, free ${p.free}, total ${p.total}, fits=${p.fits}, large=${p.large}" }
        if (!p.fits || p.large) preflight = p else { AppLog.i("Start") { "Starting the service" }; DownloadService.start(context) }
    }

    val hostAsk by vm.hostAsk.collectAsStateWithLifecycle()
    hostAsk?.let { q ->
        AlertDialog(
            onDismissRequest = vm::dismissHostAsk,
            title = { Text("Start downloads?") },
            text = { Text(q) },
            confirmButton = { TextButton(onClick = { vm.startOnHost(confirm = true) }) { Text("Start") } },
            dismissButton = { TextButton(onClick = vm::dismissHostAsk) { Text("Cancel") } },
        )
    }

    preflight?.let { p ->
        AlertDialog(
            onDismissRequest = { preflight = null },
            title = { Text(if (p.fits) "This run needs ${formatBytes(p.total)}" else if (!p.attached) "Storage not attached" else "Not enough space") },
            text = {
                Text(
                    p.problem
                        ?: "The queue needs ${formatBytes(p.total)} more in total; the most on one storage volume is ${formatBytes(p.need)}, with ${p.free?.let(::formatBytes) ?: "unknown"} free at ${p.where}.",
                )
            },
            confirmButton = {
                if (p.fits) TextButton(onClick = { preflight = null; AppLog.i("Start") { "Confirmed in the preflight dialog; starting the service" }; DownloadService.start(context) }) { Text("Start") }
                else TextButton(onClick = { preflight = null }) { Text("OK") }
            },
            dismissButton = { if (p.fits) TextButton(onClick = { preflight = null }) { Text("Cancel") } },
        )
    }
    return { begin() }
}

/**
 * The compact download strip for the library screen: one line of state, a progress bar while a
 * file downloads, and one button (Start, Pause or Resume). Tapping the text opens the queue.
 * Hidden when there is nothing queued and no run to show.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadStrip(vm: LibraryViewModel, onStart: () -> Unit, onOpenQueue: () -> Unit, onOpenLog: () -> Unit) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    val run by vm.run.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pending = queue.filter { it.job.pending }
    if (pending.isEmpty() && !run.running && run.problems.isEmpty()) return
    val cur = run.current
    val checking by vm.checking.collectAsStateWithLifecycle()
    val cap = rememberSpeedLimit()
    var menu by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // A long press on the button or the status text opens the tools menu (D-049).
    val press = remember { MutableInteractionSource() }
    var longFired by remember { mutableStateOf(false) }
    LaunchedEffect(press) {
        press.interactions.collectLatest {
            if (it is PressInteraction.Press) {
                longFired = false
                delay(LONG_PRESS_MS)
                longFired = true
                menu = true
            }
        }
    }
    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).combinedClickable(onClick = onOpenQueue, onLongClick = { menu = true })) {
                    val w = run.waiting
                    if (run.running && w != null) {
                        // Never silent (D-104): what the run waits for, and until when, in local time.
                        val until = w.untilEpochMillis?.takeIf { w.kind != app.softfog.tbdm.download.Waiting.Kind.Retry }
                            ?.let { " (at " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it)) + ")" } ?: ""
                        Text(cur?.let { "File ${run.index}/${run.count} · ${it.path.substringAfterLast('/')}" } ?: "Waiting", style = MaterialTheme.typography.labelLarge)
                        Text(w.text + until, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    } else if (run.running && cur != null) {
                        Text("File ${run.index}/${run.count} · ${cur.path.substringAfterLast('/')}", style = MaterialTheme.typography.labelLarge)
                        Text(progressLine(run) + if (cap > 0) " · limit ${speedLabel(cap)}" else "", style = MaterialTheme.typography.bodySmall, maxLines = 1)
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
                    if (run.waiting != null && run.waiting?.kind != app.softfog.tbdm.download.Waiting.Kind.Offline) {
                        TextButton(onClick = { vm.retryNow() }) { Text("Retry now") }
                    }
                    OutlinedButton(onClick = { if (vm.remote != null) vm.pauseOnHost() else { Trace.tap("pauseDownloads"); DownloadService.pause(context) } }) { Text("Pause") }
                } else {
                    // Never disabled: a tap that can't act says why (spec 13-diagnostics.md).
                    Button(
                        onClick = {
                            if (longFired) { longFired = false; return@Button }
                            AppLog.i("Start") { "Button tapped: pending=${pending.size}, running=${run.running}, paused=${run.paused}" }
                            if (pending.isEmpty()) vm.say("Nothing to download: every job is completed or skipped.") else onStart()
                        },
                        interactionSource = press,
                    ) { Text(if (checking) "Checking…" else if (run.paused) "Resume" else "Start") }
                }
                Box {
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Start anyway (skip checks)") }, onClick = {
                            menu = false
                            AppLog.i("Start") { "Start anyway chosen: preflight and move check skipped" }
                            if (vm.remote != null) vm.startOnHost(confirm = true) else { Trace.tap("startAnyway"); DownloadService.start(context) }
                        })
                        DropdownMenuItem(text = { Text("Rescan the queue") }, onClick = { menu = false; vm.rescanQueue() })
                        // This device's own checks: not meaningful for an attached session (D-110).
                        if (vm.remote == null) DropdownMenuItem(text = { Text("What does the app see?") }, onClick = {
                            menu = false
                            scope.launch { report = vm.diagnosticReport(context) }
                        })
                        DropdownMenuItem(text = { Text("Show log") }, onClick = { menu = false; onOpenLog() })
                    }
                }
            }
            // The file's progress under its text, on the 16 dp keyline like the storage gauge (D-140).
            if (run.running && cur != null) app.softfog.tbdm.ui.common.Meter(run.fraction, Modifier.padding(bottom = 6.dp))
        }
    }
    report?.let { text ->
        AlertDialog(
            onDismissRequest = { report = null },
            title = { Text("What the app sees") },
            text = { Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { report = null }) { Text("Close") } },
            dismissButton = { TextButton(onClick = { report = null; onOpenLog() }) { Text("Show log") } },
        )
    }
}

private const val LONG_PRESS_MS = 600L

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

/** Asks what to do with files already started or finished when a destination (D-034), sorting folder (D-066) or show folder (D-137) changes. */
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
                "${a.label} now goes to ${if (a.category != null || a.shows != null) a.target else a.newDestination ?: "its inherited folder"}. ${a.moves.size} file(s) (${formatBytes(bytes)}) " +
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
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (m.index == 0) "Preparing to move files…" else "Moving file ${m.index}/${m.count} · ${m.name}", style = MaterialTheme.typography.labelLarge)
                    Text("${formatBytes(m.done)} of ${formatBytes(m.total)}", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = vm::cancelMove) { Text("Cancel") }
            }
            // Under the text, on the 16 dp keyline like every gauge (D-140).
            app.softfog.tbdm.ui.common.Meter(if (m.total > 0) (m.done.toFloat() / m.total).coerceIn(0f, 1f) else 0f, Modifier.padding(bottom = 6.dp))
        }
    }
}

/**
 * Asks before jobs go to another folder (D-070). For a new default folder: ticks for active jobs
 * (all of them, also those with a folder of their own) and completed files; unticked ones stay where
 * they are. For Move to…: what moves. Space and write access are checked on Move; a problem is shown here.
 */
@Composable
fun RelocateDialog(vm: LibraryViewModel) {
    val ask by vm.relocate.collectAsStateWithLifecycle()
    val a = ask ?: return
    // Shown only when there is something to decide, or a problem to show.
    if (a.jobs.none { it.onDisk > 0 || (!it.completed && it.ownRule) } && a.newDefault != null && a.problem == null) return
    if (a.jobs.isEmpty() && a.problem == null) return
    val default by vm.destination.collectAsStateWithLifecycle()
    val where = when {
        a.newDefault != null -> a.newDefault
        a.target == app.softfog.tbdm.data.FOLLOW_DEFAULT -> "the default folder ($default)"
        else -> a.target
    }
    val plan = remember(a, default) { vm.previewRelocation(a) }
    val movingBytes = plan.moves.sumOf { it.job.onDisk }
    fun summary(list: List<app.softfog.tbdm.data.Relocation.Job>): String {
        val started = list.filter { it.onDisk > 0 }
        return "${list.size} · ${started.size} with ${formatBytes(started.sumOf { it.onDisk })} on disk"
    }
    AlertDialog(
        onDismissRequest = vm::cancelRelocate,
        title = { Text(if (a.newDefault != null) "New default folder" else "Move ${a.jobs.size} job(s)?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(if (a.newDefault != null) where else "To $where", style = MaterialTheme.typography.bodyMedium)
                if (a.newDefault != null) {
                    Text("Move these there too:", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
                    val own = a.active.count { it.ownRule }
                    TickRow(a.moveActive, "Active jobs (${summary(a.active)})" + if (own > 0) ", including $own with a folder of their own" else "", enabled = a.active.isNotEmpty()) {
                        vm.setRelocateTicks(it, a.moveCompleted)
                    }
                    TickRow(a.moveCompleted, "Completed files (${summary(a.completed)})", enabled = a.completed.isNotEmpty()) {
                        vm.setRelocateTicks(a.moveActive, it)
                    }
                    Text(
                        "Unticked jobs stay where they are: partial files keep resuming there and finished ones are still found. " +
                            "Don't move files keeps every file where it is: only jobs not started yet, and new jobs, use the new default.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else {
                    Text("Active ${summary(a.active)}; completed ${summary(a.completed)}.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    Text(
                        "Jobs still to download go there from now on.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                // Every move of data is stated with its size before it starts (D-071).
                Text(
                    if (plan.moves.isEmpty()) "No files on disk move." else "${plan.moves.size} file(s), ${formatBytes(movingBytes)}, are copied to the new place, checked, then removed from the old one. A running download is paused first if its file moves.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (movingBytes >= Preflight.GIB) {
                    Text(
                        "That's ${formatBytes(movingBytes)} to copy: it can take a long time, and the app shouldn't be closed meanwhile. You can cancel; files already moved stay moved.",
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Text(if (app.softfog.tbdm.data.Relocation.needsWriteTest(a.target, a.newDefault != null, plan)) "Space and write access are checked before anything changes." else "Free space is checked before anything changes.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                a.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.confirmRelocate() }, enabled = !a.checking) {
                Text(
                    when {
                        a.checking -> "Checking…"
                        plan.moves.isNotEmpty() -> "Move ${plan.moves.size} file(s) · ${formatBytes(movingBytes)}"
                        a.newDefault != null -> "Change"
                        else -> "Move"
                    },
                )
            }
        },
        dismissButton = {
            Row {
                if (a.newDefault != null) TextButton(onClick = { vm.confirmRelocate(keepFiles = true) }, enabled = !a.checking) { Text("Don't move files") }
                TextButton(onClick = vm::cancelRelocate) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun TickRow(checked: Boolean, label: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Checkbox(checked = checked && enabled, onCheckedChange = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
    }
}

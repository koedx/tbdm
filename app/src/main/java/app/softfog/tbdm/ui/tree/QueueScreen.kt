package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.painterResource
import app.softfog.tbdm.R
import app.softfog.tbdm.ui.common.IconAction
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
 * The dashboard's Queue view (spec 07-queue.md, D-053): numbered in download order. Checkboxes
 * (or a long press) select jobs for the command bar; tapping a job moves it to a position or
 * removes it. Start downloads the queue in order, one file at a time.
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
    val selectedKeys by vm.selected.collectAsStateWithLifecycle()
    LaunchedEffect(vm) {
        vm.undoable.collect { u ->
            if (snackbar.showSnackbar(u.text, actionLabel = "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) u.undo()
        }
    }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("TBxDM")
                            Text("${pending.size} to download · ${completed.size} done", style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    actions = {
                        if (pending.isNotEmpty()) IconAction(R.drawable.ic_select_all, "Select all to download", onClick = { vm.toggleAllJobs(pending) })
                    },
                )
                ViewSwitcher(MainView.Queue, queue.size) { if (it == MainView.Library) onBack() }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth()) {
                QueueSelectionBar(vm, queue.count { "f${it.torrentId}:${it.fileId}" in selectedKeys })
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
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (queue.isEmpty() && run.problems.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Nothing queued. Select files in the Library, then Add to queue.", style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            // Drag to reorder (D-054): the list follows the finger locally; the queue is written once, on release.
            val listState = rememberLazyListState()
            var order by remember { mutableStateOf(pending) }
            var dragging by remember { mutableStateOf(false) }
            LaunchedEffect(pending) { if (!dragging) order = pending }
            val reorder = rememberReorderableLazyListState(listState) { from, to ->
                val a = order.indexOfFirst { jobKey(it) == from.key }
                val b = order.indexOfFirst { jobKey(it) == to.key }
                if (a >= 0 && b >= 0) order = order.toMutableList().apply { add(b, removeAt(a)) }
            }
            fun dropped(item: QueueItemEntity) {
                dragging = false
                val i = order.indexOfFirst { jobKey(it) == jobKey(item) }
                if (i < 0) return
                // Its new place in the whole queue: just after the job now above it, or just before the one below.
                val prev = order.getOrNull(i - 1)
                val next = order.getOrNull(i + 1)
                val target = when {
                    prev != null -> if (item.position < prev.position) prev.position else prev.position + 1
                    next != null -> next.position
                    else -> item.position
                }
                vm.moveJobTo(item, target)
            }
            LazyColumn(Modifier.fillMaxSize().padding(padding), state = listState) {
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
                itemsIndexed(order, key = { _, q -> jobKey(q) }) { _, item ->
                    ReorderableItem(reorder, key = jobKey(item)) { isDragging ->
                        SwipeJob(item, vm, enabled = !isDragging) {
                            QueueLine(
                                item, gone = (item.torrentId to item.fileId) !in present, run = run,
                                checked = "f${item.torrentId}:${item.fileId}" in selectedKeys, onCheck = { vm.toggleJob(item) }, onClick = { selected = item },
                                lifted = isDragging,
                                handle = {
                                    Icon(
                                        painterResource(R.drawable.ic_drag_handle),
                                        contentDescription = "Drag to reorder",
                                        modifier = Modifier.draggableHandle(onDragStarted = { dragging = true }, onDragStopped = { dropped(item) }).padding(12.dp),
                                    )
                                },
                            )
                        }
                    }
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
                            SwipeJob(item, vm) {
                                QueueLine(item, gone = (item.torrentId to item.fileId) !in present, run = run, checked = "f${item.torrentId}:${item.fileId}" in selectedKeys, onCheck = { vm.toggleJob(item) }, onClick = { selected = item })
                            }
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
@OptIn(ExperimentalFoundationApi::class)
private fun QueueLine(
    item: QueueItemEntity, gone: Boolean, run: app.softfog.tbdm.download.RunState, checked: Boolean, onCheck: () -> Unit, onClick: () -> Unit,
    lifted: Boolean = false, handle: (@Composable () -> Unit)? = null,
) {
    val live = run.running && run.current?.let { it.torrentId == item.torrentId && it.fileId == item.fileId } == true
    val bytes = if (live) run.done else item.bytesOnDisk
    val state = if (live) JobState.Downloading else item.job
    val pct = if (item.size > 0) (bytes * 100 / item.size).toInt() else 0
    val fraction = if (item.size > 0) (bytes.toDouble() / item.size).toFloat().coerceIn(0f, 1f) else 0f
    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
    val status = when (state) {
        JobState.Completed -> "completed"
        JobState.Queued -> if (bytes > 0) "queued · $pct% on disk" else "queued"
        JobState.NeedsAttention -> "needs attention: ${item.reason ?: "see the run's list"}"
        JobState.Skipped -> "skipped${item.reason?.let { " ($it)" } ?: ""}"
        else -> "${state.label} · $pct%"
    }
    Row(
        Modifier.fillMaxWidth()
            .background(
                when {
                    lifted -> MaterialTheme.colorScheme.surfaceContainerHighest
                    checked -> MaterialTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.surface
                },
            )
            // Same progress fill as the library rows (D-035): bytes on disk behind the text, from the left.
            .then(if (fraction > 0f) Modifier.drawBehind { drawRect(fillColor, size = size.copy(width = size.width * fraction)) } else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onCheck)
            .padding(end = 16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onCheck() })
        Text("${item.position}.", style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(44.dp).padding(top = 12.dp))
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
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
        handle?.invoke()
    }
    HorizontalDivider()
}

/** The Queue view's command bar (D-053): shown while jobs are selected. */
@Composable
private fun QueueSelectionBar(vm: LibraryViewModel, count: Int) {
    if (count == 0) return
    var more by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(R.drawable.ic_close, "Clear selection", onClick = vm::clearSelection)
                Text("$count job(s) selected", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
                Box {
                    IconAction(R.drawable.ic_more_vert, "More job actions", onClick = { more = true })
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text("Skip (don't download)") }, onClick = { more = false; vm.skipSelectedJobs() })
                        DropdownMenuItem(text = { Text("Download again (unskip)") }, onClick = { more = false; vm.unskipSelection() })
                        DropdownMenuItem(text = { Text("Clear selection") }, onClick = { more = false; vm.clearSelection() })
                    }
                }
            }
            Row(Modifier.padding(bottom = 4.dp)) {
                TextButton(onClick = vm::moveSelectedToTop) { Text("Move to top") }
                TextButton(onClick = vm::dequeueSelectedJobs) {
                    Icon(painterResource(R.drawable.ic_remove_queue), contentDescription = null)
                    Text("  Remove from queue")
                }
            }
        }
    }
}

private fun jobKey(q: QueueItemEntity) = "${q.torrentId}:${q.fileId}"

/**
 * Swipe a job (D-054): right = Skip, or Download again when skipped; left = Remove from the
 * queue at once, with Undo in the message. The coloured background names the action.
 */
@Composable
private fun SwipeJob(item: QueueItemEntity, vm: LibraryViewModel, enabled: Boolean = true, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) {
        when (state.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> { vm.toggleSkip(item); state.snapTo(SwipeToDismissBoxValue.Settled) }
            SwipeToDismissBoxValue.EndToStart -> { vm.removeJobNow(item); state.snapTo(SwipeToDismissBoxValue.Settled) }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
    SwipeToDismissBox(
        state = state,
        gesturesEnabled = enabled,
        backgroundContent = {
            val toRight = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val label = if (toRight) (if (item.job == JobState.Skipped) "Download again" else "Skip") else "Remove"
            Box(
                Modifier.fillMaxSize().background(if (toRight) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                contentAlignment = if (toRight) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (toRight) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) { content() }
}

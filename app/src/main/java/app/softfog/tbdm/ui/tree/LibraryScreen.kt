package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.ui.res.painterResource
import app.softfog.tbdm.R
import app.softfog.tbdm.ui.common.IconAction
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.data.DestinationRuleEntity
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.RuleIndex
import androidx.compose.foundation.clickable
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.update.UpdateRelease
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.download.formatBytes

/**
 * The library tree (spec 05-tree-ui.md): drawn from the cache at once and refreshed in the
 * background (D-010). Marking and the queue arrive in v0.2.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    vm: LibraryViewModel,
    profile: Profile,
    destination: String,
    onOpenQueue: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenLog: () -> Unit,
    update: UpdateRelease?,
) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val torrents by vm.torrents.collectAsStateWithLifecycle()
    val refresh by vm.refresh.collectAsStateWithLifecycle()
    val refreshedAt by vm.refreshedAt.collectAsStateWithLifecycle()
    val keyRejected by vm.keyRejected.collectAsStateWithLifecycle()
    val order by vm.order.collectAsStateWithLifecycle()
    val focused by vm.focused.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val matchCount by vm.matchCount.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val interrupted by vm.interrupted.collectAsStateWithLifecycle()
    val run by vm.run.collectAsStateWithLifecycle()
    val restore by vm.restore.collectAsStateWithLifecycle()
    val rules by vm.rules.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val startDownloads = rememberDownloadStarter(vm, snackbar)
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }
    // Batch actions offer Undo in their message (D-052).
    LaunchedEffect(vm) {
        vm.undoable.collect { u ->
            if (snackbar.showSnackbar(u.text, actionLabel = "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) u.undo()
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("TBxDM")
                            Text(profile.label, style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    // Standard order (spec 14-ui-conventions.md): sort, refresh, then the overflow menu last, at the top right.
                    actions = {
                        var sortMenu by remember { mutableStateOf(false) }
                        Box {
                            IconAction(R.drawable.ic_sort, "Sort", onClick = { sortMenu = true })
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                listOf(RootOrder.Newest to "Newest first", RootOrder.Alpha to "Name (A–Z)").forEach { (o, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        leadingIcon = { if (order == o) Icon(painterResource(R.drawable.ic_check), contentDescription = "Current") },
                                        onClick = { sortMenu = false; vm.setOrder(o) },
                                    )
                                }
                            }
                        }
                        if (refresh is RefreshState.Running) {
                            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                        } else {
                            IconAction(R.drawable.ic_refresh, "Refresh library", onClick = { vm.refresh(bypassCache = true) })
                        }
                        var menu by remember { mutableStateOf(false) }
                        var speedDialog by remember { mutableStateOf(false) }
                        if (speedDialog) SpeedLimitDialog(onDismiss = { speedDialog = false })
                        Box {
                            IconAction(R.drawable.ic_more_vert, "More options", onClick = { menu = true })
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Speed limit") }, onClick = { menu = false; speedDialog = true })
                                DropdownMenuItem(text = { Text("Storage volumes") }, onClick = { menu = false; onOpenStorage() })
                                DropdownMenuItem(text = { Text("Updates") }, onClick = { menu = false; onOpenUpdates() })
                                DropdownMenuItem(text = { Text("Diagnostics") }, onClick = { menu = false; onOpenLog() })
                            }
                        }
                    },
                )
                ViewSwitcher(MainView.Library, queue.size) { if (it == MainView.Queue) onOpenQueue() }
                // The filter: search icon, then clear and the syntax help (ⓘ) at the end (spec 06-filter.md).
                var help by remember { mutableStateOf(false) }
                OutlinedTextField(
                    value = query,
                    onValueChange = vm::setQuery,
                    placeholder = { Text("Filter (fzf syntax)") },
                    singleLine = true,
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                    supportingText = if (matchCount != null) {
                        { Text("${matchCount ?: 0} matching files · selecting affects only these") }
                    } else null,
                    trailingIcon = {
                        Row {
                            if (query.isNotEmpty()) IconAction(R.drawable.ic_close, "Clear filter", onClick = { vm.setQuery("") })
                            IconAction(R.drawable.ic_info, "Filter syntax help", onClick = { help = true })
                        }
                    },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
                if (help) FilterHelpSheet(onTry = { vm.setQuery(it); help = false }, onDismiss = { help = false })
                // Thin bar + text while refreshing; gone when done (D-010).
                (refresh as? RefreshState.Running)?.let { r ->
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        if (r.pages == 0) "Refreshing library…" else "Refreshing library… page ${r.pages}, ${r.torrents} torrents",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                // A newer build exists (spec 12-updates.md): one line, one action.
                update?.let { rel ->
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Update available: ${rel.versionName ?: "new build"} (build ${rel.run})",
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onOpenUpdates) { Text("Update…") }
                        }
                    }
                }
                // Jobs from the queue backup when this profile's queue is empty (D-032).
                restore?.let { b ->
                    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Queue backup from ${LocalTime.dateTimeIso(b.writtenAt)}: ${b.jobs.size} job(s)",
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = vm::dismissRestore) { Text("Not now") }
                            TextButton(onClick = vm::restoreJobs) { Text("Restore") }
                        }
                    }
                }
                // Partial files found on disk (spec 08-downloads.md); never resumed without asking.
                if (interrupted.items.isNotEmpty()) {
                    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${interrupted.items.size} interrupted download(s) · ${formatBytes(interrupted.items.sumOf { it.size })}",
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = vm::queueInterrupted) { Text("Queue them all") }
                        }
                    }
                }
                if (keyRejected) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "TorBox rejected the API key. Replacing it in Settings arrives in a later build.",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth()) {
                    SelectionBar(vm, filtering = matchCount != null)
                    MoveStrip(vm)
                    DownloadStrip(vm, onStart = startDownloads, onOpenQueue = onOpenQueue, onOpenLog = onOpenLog)
                    focused?.let { InfoPane(it, vm, destination, rules) }
                    HorizontalDivider()
                    val list = torrents.orEmpty()
                    Text(
                        "all: ${list.size} torrents · ${list.sumOf { it.fileCount }} files · ${formatBytes(list.sumOf { it.size })}" +
                            "  │  queue: ${queue.size} files · ${formatBytes(queue.sumOf { it.size })}  │  $destination",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    Text(
                        "${refreshedAt?.let { "cache: ${LocalTime.dateTimeIso(it)}" } ?: "no cache yet"}  │  ${AppInfo.HUD}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = { vm.refresh(bypassCache = true) },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val list = rows
            when {
                list == null -> Unit
                list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (refresh is RefreshState.Running) "Loading your library…" else "No cached library yet. Refresh when online.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.node.key }) { row ->
                        TreeLine(
                            row,
                            focused = row.node.key == focused?.key,
                            onTap = { vm.tap(row.node) },
                            onLongPress = { vm.toggleMark(row) },
                            onMark = { vm.toggleMark(row) },
                            fill = row.progress,
                        )
                    }
                }
            }
        }
    }
    RemoveJobsDialog(vm)
    DestinationAskDialog(vm)
}

/**
 * One tree line. The whole line is the touch target (at least 48 dp tall): tap to focus
 * and expand, long-press to select or deselect it (like its checkbox). Long names wrap under the name.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TreeLine(row: TreeRow, focused: Boolean, onTap: () -> Unit, onLongPress: () -> Unit, onMark: () -> Unit, fill: Float? = null) {
    val node = row.node
    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = if (node is Node.File) 0.24f else 0.12f)
    val doneColor = MaterialTheme.colorScheme.tertiary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(if (focused) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            // Progress of the queued files as a fill behind the row (D-035), lighter on folders.
            .then(if (fill != null) Modifier.drawBehind { drawRect(fillColor, size = size.copy(width = size.width * fill)) } else Modifier)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(start = (row.depth * 20).dp, end = 16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Tri-state selection: all files below selected, some, or none. Never queues anything (D-052). The checkbox has its own 48 dp target.
        TriStateCheckbox(
            state = when (row.state) { Mark.All -> ToggleableState.On; Mark.Some -> ToggleableState.Indeterminate; Mark.None -> ToggleableState.Off },
            onClick = onMark,
        )
        Text(
            when { node is Node.File -> " "; row.expanded -> "▾"; else -> "▸" },
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.width(24.dp).padding(top = 12.dp),
        )
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                node.name,
                style = if (node is Node.Torrent) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            )
            Text(secondLine(node) + jobLine(row), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (row.job?.state == JobState.Completed || (row.progress == 1f && node !is Node.File)) {
            Text("✓", color = doneColor, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun InfoPane(node: Node, vm: LibraryViewModel, defaultDestination: String, rules: List<DestinationRuleEntity>) {
    var picking by remember(node.key) { mutableStateOf(false) }
    val index = remember(rules) { RuleIndex(rules) }
    val resolved = index.resolve(node.owningTorrentId, node.path, defaultDestination)
    val own = index.own(node.owningTorrentId, node.ruleKey)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(node.path, style = MaterialTheme.typography.bodySmall)
        Text(infoLine(node), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // The destination field: tap to choose where this item (and everything below it) is saved.
        Text(
            "Saves to: ${resolved.destination} · ${destinationSource(resolved.from, own != null)} ›",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().clickable { picking = true }.padding(vertical = 8.dp),
        )
        if (picking) DestinationDialog(node, resolved.destination, hasOwnRule = own != null, vm = vm, onDismiss = { picking = false })
        if (node !is Node.File) {
            // Each action is one chip, so a label never wraps away from its action.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { vm.expandAllBelow(node) }, label = { Text("Expand all below") })
                AssistChip(onClick = { vm.collapseAllBelow(node) }, label = { Text("Collapse all below") })
            }
        }
    }
}

/** "default", "set here" or "set on Season 1" for the info panel. */
private fun destinationSource(from: String?, here: Boolean): String = when {
    from == null -> "default folder"
    here -> "set here"
    from == "" -> "set on the torrent"
    else -> "set on ${from.substringAfterLast('/')}"
}

private fun infoLine(node: Node): String = when (node) {
    is Node.Torrent -> "${node.fileCount} files · ${formatBytes(node.size)} · added ${node.createdAt?.let(::formatDate) ?: "unknown"}" +
        (node.cachedAt?.let { " · first cached by TorBox ${formatDate(it)}" } ?: "")
    else -> secondLine(node)
}

/** Progress as text, so it never depends on colour alone: "· 45% · paused" or "· 30% of 4.2 GiB queued". */
private fun jobLine(row: TreeRow): String {
    val p = row.progress ?: return ""
    val pct = (p * 100).toInt()
    val job = row.job
    return when {
        job == null -> " · $pct% of ${formatBytes(row.queuedSize)} queued"
        job.state == JobState.Completed -> " · completed"
        job.state == JobState.Queued && job.bytes == 0L -> " · queued"
        else -> " · $pct% · ${job.state.label}"
    }
}

private fun secondLine(node: Node): String = when (node) {
    is Node.Torrent -> "${node.fileCount} files · ${node.createdAt?.let(::formatDate) ?: "date unknown"} · ${formatBytes(node.size)}"
    is Node.Folder -> "${node.fileCount} files · ${formatBytes(node.size)}"
    is Node.File -> formatBytes(node.size)
}


private fun formatDate(epochMillis: Long): String = LocalTime.date(epochMillis)

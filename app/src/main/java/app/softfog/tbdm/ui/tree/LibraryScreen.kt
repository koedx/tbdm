package app.softfog.tbdm.ui.tree

import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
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
    onNavigate: (Dest) -> Unit,
    update: UpdateRelease?,
) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val torrents by vm.torrents.collectAsStateWithLifecycle()
    val refresh by vm.refresh.collectAsStateWithLifecycle()
    val refreshedAt by vm.refreshedAt.collectAsStateWithLifecycle()
    val keyRejected by vm.keyRejected.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val selectedKeys by vm.selected.collectAsStateWithLifecycle()
    val selecting = selectedKeys.isNotEmpty()
    var chipFor by remember { mutableStateOf<TreeRow?>(null) }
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
                                // Google Drive's pattern (D-055): the active field shows its direction; tapping it again reverses.
                                SortField.entries.forEach { f ->
                                    DropdownMenuItem(
                                        text = { Text(f.label) },
                                        trailingIcon = {
                                            if (sort.field == f) Icon(
                                                painterResource(if (sort.descending) R.drawable.ic_arrow_down else R.drawable.ic_arrow_up),
                                                contentDescription = if (sort.descending) "Descending" else "Ascending",
                                            )
                                        },
                                        onClick = { vm.tapSort(f) },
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
                    // One footer line: library totals, cache age and the HUD (version + revision date).
                    Text(
                        "${list.size} torrents · ${formatBytes(list.sumOf { it.size })}  │  " +
                            "${refreshedAt?.let { "cache ${LocalTime.dateTimeIso(it)}" } ?: "no cache yet"}  │  ${AppInfo.HUD}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    AppNavBar(Dest.Library, queue.count { it.job.pending }, onNavigate)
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
                            // Selecting (D-055): long press starts it; while it lasts, a tap toggles a row.
                            onTap = { if (selecting) vm.toggleMark(row) else vm.tap(row.node) },
                            onLongPress = { vm.toggleMark(row) },
                            onQuick = { vm.quickToggle(row) },
                            onChip = { chipFor = row },
                        )
                    }
                }
            }
        }
    }
    RemoveJobsDialog(vm)
    DestinationAskDialog(vm)
    QueueAddDialog(vm)
    if (selecting) androidx.activity.compose.BackHandler { vm.clearSelection() }
    chipFor?.let { r ->
        val n = r.node
        val job = if (n is Node.File) vm.jobFor(n) else null
        when {
            job != null -> ReorderDialog(vm, job, onDismiss = { chipFor = null })
            n !is Node.File -> GroupReorderDialog(vm, r, onDismiss = { chipFor = null })
            else -> chipFor = null
        }
    }
}

/**
 * One tree line (D-055). Left: the queue position chip (#3) when something here is queued; tap it
 * to reorder. Middle: name, the TorBox stats line, and a queued │ saved line when either applies.
 * Right: ⊕/⊖ quick add, or the offline badge when everything here is saved. The whole line is
 * the touch target (at least 48 dp). Selected rows are tinted; partly downloaded rows show a
 * fill behind the text, which goes once the file is complete.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TreeLine(row: TreeRow, focused: Boolean, onTap: () -> Unit, onLongPress: () -> Unit, onQuick: () -> Unit, onChip: () -> Unit) {
    val node = row.node
    val fill = row.fill
    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = if (node is Node.File) 0.20f else 0.10f)
    val bg = when (row.state) {
        Mark.All -> MaterialTheme.colorScheme.secondaryContainer
        Mark.Some -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        Mark.None -> if (focused) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(bg)
            .then(if (fill != null) Modifier.drawBehind { drawRect(fillColor, size = size.copy(width = size.width * fill)) } else Modifier)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(start = (row.depth * 16).dp, end = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Queue position chip, or the expand arrow's room when nothing here is queued.
        Box(Modifier.width(48.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            if (row.firstPosition > 0 && row.queuedFiles > 0) {
                TextButton(onClick = onChip, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text("#${row.firstPosition}", style = MaterialTheme.typography.labelLarge)
                }
            } else if (node !is Node.File) {
                Text(if (row.expanded) "▾" else "▸", style = MaterialTheme.typography.titleMedium)
            }
        }
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(node.name, style = if (node is Node.Torrent) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
            Text(statsLine(node), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            stateLine(row)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
        when {
            row.allSaved -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_offline_pin), contentDescription = "Saved", tint = MaterialTheme.colorScheme.tertiary)
            }
            else -> QuickAdd(queued = row.queuedFiles + row.savedFiles >= row.node.fileCount && row.queuedFiles > 0, partlySaved = row.savedFiles > 0, onClick = onQuick)
        }
    }
}

/** ⊕ turns into ⊖ with a quarter turn and a crossfade (D-055). */
@Composable
private fun QuickAdd(queued: Boolean, partlySaved: Boolean, onClick: () -> Unit) {
    val turn by androidx.compose.animation.core.animateFloatAsState(if (queued) 90f else 0f, label = "quickAddTurn")
    Box(contentAlignment = Alignment.Center) {
        IconButton(onClick = onClick) {
            androidx.compose.animation.Crossfade(queued, label = "quickAdd") { q ->
                Icon(
                    painterResource(if (q) R.drawable.ic_remove_circle else R.drawable.ic_add_circle),
                    contentDescription = if (q) "Remove from queue" else "Add to queue",
                    tint = if (q) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer { rotationZ = turn },
                )
            }
        }
        if (partlySaved) Icon(
            painterResource(R.drawable.ic_offline_pin_outline), contentDescription = "Partly saved",
            tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(12.dp).align(Alignment.BottomEnd),
        )
    }
}

/** TorBox's facts: "12 files · added: Dec 3 · cached: Nov 30 · 4.2 GiB" (year only when not this year). */
private fun statsLine(node: Node): String = when (node) {
    is Node.Torrent -> listOfNotNull(
        "${node.fileCount} files",
        node.createdAt?.let { "added: ${LocalTime.shortDate(it)}" },
        node.cachedAt?.let { "cached: ${LocalTime.shortDate(it)}" },
        formatBytes(node.size),
    ).joinToString(" · ")
    is Node.Folder -> "${node.fileCount} files · ${formatBytes(node.size)}"
    is Node.File -> formatBytes(node.size)
}

/**
 * What TBxDM is doing with it: "↓ 3 · 1.1 GiB · 42%  │  ✓ 5 · 1.9 GiB" for folders; for a file
 * "↓ 42% · paused". ↓ = queued (the Transfers icon), ✓ = saved (the badge). Null when neither.
 */
private fun stateLine(row: TreeRow): String? {
    val node = row.node
    if (node is Node.File) {
        val j = row.job ?: return null
        if (j.state == JobState.Completed) return null
        val pct = if (j.size > 0) (j.bytes * 100 / j.size).toInt() else 0
        return when {
            j.state == JobState.Queued && j.bytes == 0L -> "↓ queued"
            j.state == JobState.Queued -> "↓ $pct%"
            else -> "↓ $pct% · ${j.state.label}"
        }
    }
    val queued = if (row.queuedFiles > 0) {
        val left = row.queuedSize - row.savedBytes
        val pct = if (left > 0) ((row.queuedDone - row.savedBytes).coerceAtLeast(0) * 100 / left).toInt() else 0
        "↓ ${row.queuedFiles} · ${formatBytes(left)} · $pct%"
    } else null
    val saved = if (row.savedFiles > 0) "✓ ${row.savedFiles} · ${formatBytes(row.savedBytes)}" else null
    return listOfNotNull(queued, saved).joinToString("  │  ").ifEmpty { null }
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
    else -> statsLine(node)
}



private fun formatDate(epochMillis: Long): String = LocalTime.date(epochMillis)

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
import androidx.compose.ui.draw.clip
import app.softfog.tbdm.ui.common.IconAction
import app.softfog.tbdm.ui.common.ToggleChip
import app.softfog.tbdm.ui.common.SectionHeaderRow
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
import app.softfog.tbdm.data.Category
import app.softfog.tbdm.data.TorrentCategoryEntity
import androidx.compose.runtime.produceState
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.data.RuleIndex
import androidx.compose.foundation.clickable
import app.softfog.tbdm.ui.LocalTime
import app.softfog.core.update.ui.UpdateBanner
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.softfog.tbdm.data.Profile
import app.softfog.tbdm.download.formatBytes

/**
 * The library tree (spec 05-tree-ui.md): drawn from the cache at once and refreshed in the
 * background (D-010). Marking and the queue arrive in v0.2.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    vm: LibraryViewModel,
    profile: Profile,
    destination: String,
    onOpenQueue: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenLog: () -> Unit,
    onNavigate: (Dest) -> Unit,
    onManageAccounts: () -> Unit = {},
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
    val restoreDir by vm.restoreDir.collectAsStateWithLifecycle()
    val rules by vm.rules.collectAsStateWithLifecycle()
    val hideSaved by vm.hideSaved.collectAsStateWithLifecycle()
    val hideWatched by vm.hideWatched.collectAsStateWithLifecycle()
    val byCategory by vm.libraryCategories.collectAsStateWithLifecycle()
    val categoriesById by vm.torrentCategories.collectAsStateWithLifecycle()
    var closedSections by remember { mutableStateOf(setOf<Category>()) }
    val watchedKeys by vm.saved.watchedKeys.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    // Library tabs (D-100): TorBox (the account's library) and Archive (removed, kept to add back).
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val archivedCount by vm.manage.archivedCount.collectAsStateWithLifecycle()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // A magnet or .torrent from another app (D-097): open the Add sheet with it.
    val incoming by app.softfog.tbdm.ui.addtorrent.Incoming.pending.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(incoming) {
        val inc = app.softfog.tbdm.ui.addtorrent.Incoming.take() ?: return@LaunchedEffect
        tab = 0
        val file = inc.uri?.let { u ->
            app.softfog.tbdm.ui.addtorrent.readTorrentFile(context, u).onFailure { e -> vm.say(e.message ?: "Can't read that file") }.getOrNull()
        }
        vm.manage.openFromIntent(inc.text, file)
    }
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
                    navigationIcon = { app.softfog.tbdm.ui.remote.DrawerButton() },
                    title = { AccountSwitcher(vm, profile, onManageAccounts) },
                    // Standard order (spec 14-ui-conventions.md): battery saver, sort, refresh, then the overflow menu last, at the top right.
                    actions = {
                        // Battery saver (D-096): first, so its state is always in view.
                        app.softfog.tbdm.ui.power.SaverAction(vm::say)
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
                        // Expand all / Collapse all (D-119), on the TorBox tab's tree.
                        if (tab == 0) {
                            val anyOpen by vm.anyExpanded.collectAsStateWithLifecycle()
                            app.softfog.tbdm.ui.common.ExpandAllAction(anyOpen, onExpandAll = vm::expandAll, onCollapseAll = vm::collapseAll)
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
                                // Actions on the view and quick actions only; Settings is in the drawer (D-115).
                                DropdownMenuItem(text = { Text("Speed limit") }, onClick = { menu = false; speedDialog = true })
                            }
                        }
                    },
                )
                app.softfog.tbdm.ui.common.OfflineBanner()
                androidx.compose.material3.PrimaryTabRow(selectedTabIndex = tab) {
                    androidx.compose.material3.Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("TorBox") })
                    androidx.compose.material3.Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(if (archivedCount > 0) "Archive ($archivedCount)" else "Archive") })
                }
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
                // Filter chips (D-063): their state reads in words, which an icon toggle wouldn't.
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleChip("Hide saved", hideSaved, vm::setHideSaved)
                    ToggleChip("Hide watched", hideWatched, vm::setHideWatched)
                    // Sections Shows, Movies, Audiobooks, Other (D-091).
                    ToggleChip("Categories", byCategory, vm::setLibraryCategories)
                }
                if (help) FilterHelpSheet(onTry = { vm.setQuery(it); help = false }, onDismiss = { help = false })
                // A newer build exists: softfog's banner, installed from About (softfog D-005).
                UpdateBanner(onOpen = onOpenAbout, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                // Jobs from the queue backup when this profile's queue is empty (D-032).
                restore?.let { b ->
                    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Backup from ${LocalTime.dateTimeIso(b.writtenAt)}: " + listOfNotNull(
                                    b.jobs.size.takeIf { it > 0 }?.let { "$it job(s)" },
                                    b.saved.size.takeIf { it > 0 }?.let { "$it saved" },
                                    b.watched.size.takeIf { it > 0 }?.let { "$it watched" },
                                ).joinToString(", ") +
                                    // Found outside the default folder (D-069): restoring makes that folder the default again.
                                    (restoreDir?.let { " · its download folder $it becomes the default again" } ?: ""),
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
                        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "TorBox rejected the API key. Downloads and refresh need a working key.",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            app.softfog.tbdm.ui.settings.LocalOpenSettings.current?.let { open -> TextButton(onClick = open) { Text("Open Settings") } }
                        }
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
                    focused?.let { InfoPane(it, vm, destination, rules, watchedKeys) }
                    HorizontalDivider()
                    val list = torrents.orEmpty()
                    // One footer line: library totals, cache age and the HUD (version, build run, revision date). A refresh
                    // shows here, quietly (D-092): a small spinner and its page while it runs, then for a few
                    // seconds what changed; "offline" when TorBox couldn't be reached. The HUD is never cut:
                    // the text before it is shortened instead (D-078).
                    val offline by vm.offline.collectAsStateWithLifecycle()
                    val note by vm.refreshNote.collectAsStateWithLifecycle()
                    val running = refresh as? RefreshState.Running
                    val cache = when {
                        running != null -> if (running.pages == 0) "refreshing…" else "refreshing… page ${running.pages}"
                        note != null -> note!!
                        else -> (if (offline) "offline · " else "") + (refreshedAt?.let { "cache ${LocalTime.dateTimeIso(it)}" } ?: "no cache yet")
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (running != null) CircularProgressIndicator(Modifier.padding(end = 4.dp).size(10.dp), strokeWidth = 1.5.dp)
                        Text(
                            "${list.size} torrents · ${formatBytes(list.sumOf { it.size })}  │  $cache",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            "  │  ${AppInfo.HUD}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    AppNavBar(Dest.Library, queue.count { it.job.pending }, onNavigate)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        // + Add torrent (D-097): extended at the top of the list, a round + once it scrolls.
        floatingActionButton = {
            if (tab == 0 && !selecting) app.softfog.tbdm.ui.addtorrent.AddTorrentFab(
                expanded = listState.firstVisibleItemIndex == 0,
                onClick = { vm.manage.openAdd() },
            )
        },
    ) { padding ->
        if (tab == 1) {
            app.softfog.tbdm.ui.addtorrent.ArchiveTab(vm.manage, query, Modifier.fillMaxSize().padding(padding))
        } else PullToRefreshBox(
            isRefreshing = false,
            onRefresh = { vm.refresh(bypassCache = true) },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val list = rows
            when {
                list == null -> Unit
                list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        when {
                            hideSaved || hideWatched -> "Nothing left to show: the Hide chips above hide every file here."
                            refresh is RefreshState.Running -> "Loading your library…"
                            else -> "No cached library yet. Refresh when online."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    val line: @Composable (TreeRow) -> Unit = { row ->
                        TreeLine(
                            row,
                            focused = row.node.key == focused?.key,
                            // Selecting (D-055): long press starts it; while it lasts, a tap toggles a row.
                            onTap = { if (selecting) vm.toggleMark(row) else vm.tap(row.node) },
                            onLongPress = { vm.toggleMark(row) },
                            onQuick = { vm.quickToggle(row) },
                            onChip = { chipFor = row },
                            onRelink = { row.saved?.record?.let(vm.saved::openRelink) },
                        )
                    }
                    if (!byCategory) {
                        items(list, key = { it.node.key }) { row -> line(row) }
                    } else {
                        // Category sections (D-091): a pinned header with counts; tapping it closes the section.
                        Sections.library(list) { categoriesById[it] }.forEach { (info, sectionRows) ->
                            val closed = info.category in closedSections
                            stickyHeader(key = "h" + info.category.name) {
                                SectionHeaderRow(info, closed) { closedSections = if (closed) closedSections - info.category else closedSections + info.category }
                            }
                            if (!closed) items(sectionRows, key = { it.node.key }) { row -> line(row) }
                        }
                    }
                }
            }
        }
    }
    RemoveJobsDialog(vm)
    app.softfog.tbdm.ui.addtorrent.AddTorrentSheet(vm.manage)
    app.softfog.tbdm.ui.addtorrent.RemoveTorrentDialog(vm.manage)
    app.softfog.tbdm.ui.saved.SavedDialogs(vm.saved, destination, onDownloadAgain = vm::downloadAgain)
    DestinationAskDialog(vm)
    RelocateDialog(vm)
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
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TreeLine(row: TreeRow, focused: Boolean, onTap: () -> Unit, onLongPress: () -> Unit, onQuick: () -> Unit, onChip: () -> Unit, onRelink: () -> Unit) {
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
            // 12 dp at both ends keeps the expand arrow and ⊕/⊖ clear of the screen edges, where the back
            // gesture takes taps (D-060).
            .padding(start = (row.depth * 16 + 12).dp, end = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Expand state of a folder or torrent: › collapsed, ⌄ expanded (Material's chevron_right /
        // expand_more, D-057). Files keep the same space, so names line up within a level.
        Box(Modifier.width(32.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            if (node !is Node.File) Icon(
                painterResource(if (row.expanded) R.drawable.ic_expand_more else R.drawable.ic_chevron_right),
                contentDescription = if (row.expanded) "Collapse" else "Expand",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Queue position chip when something here is queued.
        Box(Modifier.width(44.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            if (row.firstPosition > 0 && row.queuedFiles > 0) {
                TextButton(onClick = onChip, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text("#${row.firstPosition}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        // Watched rows are dimmed, so unwatched ones stand out (D-063).
        val dim = if (row.allWatched) 0.6f else 1f
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    node.name,
                    style = if (node is Node.Torrent) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim),
                    modifier = Modifier.weight(1f, fill = false),
                )
                // The eye after the name: watched (filled), partly watched (outlined).
                if (row.watchedFiles > 0) Icon(
                    painterResource(if (row.allWatched) R.drawable.ic_visibility else R.drawable.ic_visibility_outline),
                    contentDescription = if (row.allWatched) "Watched" else "Partly watched (${row.watchedFiles} of ${node.fileCount})",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim),
                    modifier = Modifier.padding(start = 6.dp).size(16.dp),
                )
            }
            Text(statsLine(node), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim))
            // What TBxDM is doing with it, in words (D-087). Each piece wraps whole, never cut.
            val parts = stateParts(row)
            if (parts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                parts.forEach { p ->
                    Text(
                        p.text, style = MaterialTheme.typography.bodySmall, softWrap = false,
                        color = if (p.problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        when {
            // A saved copy is gone from a place the app can see: ! opens Relink (D-063).
            node is Node.File && row.missingFiles > 0 && row.job?.state.let { it == null || it == JobState.Completed } ->
                IconButton(onClick = onRelink) {
                    Icon(painterResource(R.drawable.ic_error), contentDescription = "Missing: relink or forget", tint = MaterialTheme.colorScheme.error)
                }
            row.allSaved -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_offline_pin), contentDescription = if (row.awayFiles > 0) "Saved, not on this device now" else "Saved", tint = MaterialTheme.colorScheme.tertiary)
                // Saved, away: the card is out or the copy is on another device.
                if (row.awayFiles > 0) Icon(
                    painterResource(R.drawable.ic_cloud_off), contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp).align(Alignment.BottomEnd),
                )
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

/** One piece of a row's state line; [problem] pieces show in the error colour. */
internal data class StatePart(val text: String, val problem: Boolean = false)

/**
 * What TBxDM is doing with it, in words, never glyphs (D-087): for folders and torrents
 * "queued: 3 files · 1.1 GiB left · 42%", "saved: 5 files · 1.9 GiB (2 away)", "missing: 1 file";
 * for a file "queued · 42%", "paused · 42%", "saved", "saved on 32 GB SD card" or
 * "missing on 32 GB SD card". Empty when none applies.
 */
internal fun stateParts(row: TreeRow): List<StatePart> {
    val node = row.node
    if (node is Node.File) {
        val j = row.job
        val s = row.saved
        if (j == null || j.state == JobState.Completed) return listOfNotNull(
            when (s?.state) {
                app.softfog.tbdm.data.SavedState.Away -> StatePart("saved on ${s.endpoint}")
                app.softfog.tbdm.data.SavedState.Missing -> if (row.savedFiles == 0) StatePart("missing on ${s.endpoint}", problem = true) else null
                else -> if (row.savedFiles > 0) StatePart("saved") else null
            },
        )
        val pct = if (j.size > 0) (j.bytes * 100 / j.size).toInt() else 0
        return listOf(
            when {
                j.state == JobState.Queued && j.bytes == 0L -> StatePart("queued")
                j.state == JobState.NeedsAttention -> StatePart("${j.state.label} · $pct%", problem = true)
                else -> StatePart("${j.state.label} · $pct%")
            },
        )
    }
    val queued = if (row.queuedFiles > 0) {
        val left = row.queuedSize - row.queuedSavedBytes
        val pct = if (left > 0) ((row.queuedDone - row.queuedSavedBytes).coerceAtLeast(0) * 100 / left).toInt() else 0
        StatePart("queued: ${files(row.queuedFiles)} · ${formatBytes(left)} left · $pct%")
    } else null
    val saved = if (row.savedFiles > 0) StatePart("saved: ${files(row.savedFiles)} · ${formatBytes(row.savedBytes)}" + (if (row.awayFiles > 0) " (${row.awayFiles} away)" else "")) else null
    val missing = if (row.missingFiles > 0) StatePart("missing: ${files(row.missingFiles)}", problem = true) else null
    return listOfNotNull(queued, saved, missing)
}

private fun files(n: Int) = if (n == 1) "1 file" else "$n files"

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun InfoPane(node: Node, vm: LibraryViewModel, defaultDestination: String, rules: List<DestinationRuleEntity>, watchedKeys: Set<String>) {
    var picking by remember(node.key) { mutableStateOf(false) }
    val index = remember(rules) { RuleIndex(rules) }
    val resolved = index.resolve(node.owningTorrentId, node.path, defaultDestination)
    val own = index.own(node.owningTorrentId, node.ruleKey)
    // The torrent's sorting folder (D-066): stored, or detected while nothing has downloaded yet.
    val autoSort by vm.autoSort.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val info by produceState<Pair<TorrentCategoryEntity?, Category>?>(null, node.owningTorrentId, categories) {
        value = vm.categoryInfo(node.owningTorrentId)
    }
    val stored = info?.first?.let { Category.of(it.category) }
    val category = stored ?: if (autoSort) info?.second ?: Category.None else Category.None
    var pickingCategory by remember(node.key) { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(node.path, style = MaterialTheme.typography.bodySmall)
        val torboxAdded by vm.manage.torboxAddedAt.collectAsStateWithLifecycle()
        Text(infoLine(node, torboxAdded[node.owningTorrentId]), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // The destination field: tap to choose where this item (and everything below it) is saved.
        Text(
            "Saves to: ${resolved.copy(category = category).destination} · ${destinationSource(resolved.from.takeUnless { resolved.followsDefault }, own != null)} ›",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().clickable { picking = true }.padding(vertical = 8.dp),
        )
        if (picking) DestinationDialog(node, resolved.base, hasOwnRule = own != null, vm = vm, onDismiss = { picking = false })
        if (info != null) Text(
            "Sorted into: ${category.folder ?: "no folder"} · ${categorySource(info?.first, autoSort)} ›",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth().clickable { pickingCategory = true }.padding(vertical = 8.dp),
        )
        if (pickingCategory) CategoryDialog(
            torrentName = node.path.substringBefore('/'),
            current = category,
            detected = info?.second,
            onPick = { c -> pickingCategory = false; vm.chooseCategory(node.owningTorrentId, node.path.substringBefore('/'), c) },
            onDismiss = { pickingCategory = false },
        )
        // Each action is one chip, so a label never wraps away from its action.
        val files = remember(node) { TreeBuilder.filesUnder(node) }
        // Watched acts on the selection (D-121): while files under this item are selected, only
        // those are marked or cleared, and the chip says how many.
        val selectedKeys by vm.selected.collectAsStateWithLifecycle()
        val chosen = remember(files, selectedKeys) { files.filter { it.key in selectedKeys } }
        val target = chosen.ifEmpty { files }
        val allWatched = target.isNotEmpty() && target.all { it.key in watchedKeys }
        val which = if (chosen.isEmpty()) "" else " (${chosen.size} selected)"
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Watched (D-063): set or cleared here and from the selection bar; never asked on completion.
            AssistChip(
                onClick = { if (allWatched) vm.saved.clearWatched(target) else vm.saved.markWatched(target) },
                label = { Text((if (allWatched) "Clear watched" else "Mark watched") + which) },
                leadingIcon = { Icon(painterResource(if (allWatched) R.drawable.ic_visibility_outline else R.drawable.ic_visibility), contentDescription = null, modifier = Modifier.size(18.dp)) },
            )
            if (node !is Node.File) {
                AssistChip(onClick = { vm.expandAllBelow(node) }, label = { Text("Expand all below") })
                AssistChip(onClick = { vm.collapseAllBelow(node) }, label = { Text("Collapse all below") })
            }
            // Remove from TorBox (D-097): asks first, with Keep a copy in Archive ticked.
            if (node is Node.Torrent) AssistChip(
                onClick = { vm.askRemoveTorrents(listOf(node.id)) },
                label = { Text("Remove from TorBox…") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null, modifier = Modifier.size(18.dp)) },
            )
        }
    }
}

/** Why a torrent is sorted where it is (D-066), for the info panel. */
private fun categorySource(stored: TorrentCategoryEntity?, autoSort: Boolean): String = when (stored?.source) {
    null -> if (autoSort) "detected, decided when its first file starts" else "auto-sorting is off"
    app.softfog.tbdm.data.LibraryRepository.SOURCE_USER -> "your choice"
    app.softfog.tbdm.data.LibraryRepository.SOURCE_KEPT -> "kept, downloaded before auto-sorting"
    else -> "detected, fixed since its first download"
}

/** Choose a torrent's sorting folder (D-066): one tap picks, the detected one is marked. */
@Composable
private fun CategoryDialog(torrentName: String, current: Category, detected: Category?, onPick: (Category) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sort into") },
        text = {
            Column {
                Text(torrentName, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                Category.entries.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(c) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = c == current, onClick = { onPick(c) })
                        Text(c.label + if (c == detected) " (detected)" else "")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "default", "set here" or "set on Season 1" for the info panel. */
private fun destinationSource(from: String?, here: Boolean): String = when {
    from == null -> "default folder"
    here -> "set here"
    from == "" -> "set on the torrent"
    else -> "set on ${from.substringAfterLast('/')}"
}

/**
 * The torrent's dates in the info panel (D-098): first added by the user, TorBox's date for this
 * copy when it was added again later, and when TorBox first cached it.
 */
private fun infoLine(node: Node, torboxAdded: Long?): String = when (node) {
    is Node.Torrent -> "${node.fileCount} files · ${formatBytes(node.size)} · first added ${node.createdAt?.let(::formatDate) ?: "unknown"}" +
        (torboxAdded?.takeIf { a -> node.createdAt != null && formatDate(a) != formatDate(node.createdAt) }?.let { " · added again ${formatDate(it)}" } ?: "") +
        (node.cachedAt?.let { " · first cached by TorBox ${formatDate(it)}" } ?: "")
    else -> statsLine(node)
}



private fun formatDate(epochMillis: Long): String = LocalTime.date(epochMillis)

/**
 * The account switcher (D-080): the account under the title, right of ☰. A tap opens a menu of
 * the accounts, each with its marker and plan and a check on the one shown, then Manage accounts.
 * Switching changes the Library and the account adding and removing torrents use; Transfers,
 * History and Saved keep showing every account, and a download goes on.
 */
@Composable
private fun AccountSwitcher(vm: LibraryViewModel, profile: Profile, onManage: () -> Unit) {
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val shown by vm.shownAccount.collectAsStateWithLifecycle()
    val current = accounts.firstOrNull { it.id == shown }
    var open by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    if (adding) app.softfog.tbdm.ui.settings.AddAccountDialog(onDismiss = { adding = false }, onAdded = { label ->
        adding = false
        vm.say("Added $label; the Library shows it now")
    })
    Box {
        Column(
            Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Switch account") { open = true }.padding(end = 8.dp),
        ) {
            Text("TBxDM")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (accounts.size > 1 && current != null) app.softfog.tbdm.ui.common.AccountMarker(current, size = 16.dp)
                Text(current?.label ?: profile.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Icon(painterResource(R.drawable.ic_arrow_down), contentDescription = null, modifier = Modifier.size(14.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            accounts.forEach { a ->
                DropdownMenuItem(
                    leadingIcon = { app.softfog.tbdm.ui.common.AccountMarker(a, size = 24.dp) },
                    text = {
                        Column {
                            Text(a.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            a.plan?.let { Text(app.softfog.tbdm.ui.settings.planName(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    },
                    trailingIcon = { if (a.id == shown) Icon(painterResource(R.drawable.ic_check), contentDescription = "Shown now", tint = MaterialTheme.colorScheme.primary) },
                    onClick = { open = false; vm.switchAccount(a.id) },
                )
            }
            if (accounts.isNotEmpty()) androidx.compose.material3.HorizontalDivider()
            if (vm.remote == null) {
                // Gmail's and Drive's account menu: add one here, manage them in Settings (D-119).
                DropdownMenuItem(text = { Text("Add account") }, onClick = { open = false; adding = true })
                DropdownMenuItem(text = { Text("Manage accounts") }, onClick = { open = false; onManage() })
            } else {
                DropdownMenuItem(text = { Text("Accounts are added on the host itself") }, enabled = false, onClick = {})
            }
        }
    }
}

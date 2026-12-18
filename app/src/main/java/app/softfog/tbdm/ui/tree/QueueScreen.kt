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
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.mutableIntStateOf
import app.softfog.tbdm.data.JournalEntity
import app.softfog.tbdm.download.formatDuration
import app.softfog.tbdm.ui.LocalTime
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.painterResource
import app.softfog.tbdm.R
import app.softfog.tbdm.ui.common.IconAction
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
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
import app.softfog.tbdm.ui.common.offerUndo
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
fun QueueScreen(vm: LibraryViewModel, onBack: () -> Unit, onNavigate: (Dest) -> Unit, onOpenLog: () -> Unit) {
    BackHandler(onBack = onBack)
    val fullQueue by vm.queue.collectAsStateWithLifecycle()
    // One queue for every account (D-080): markers and account chips only while it mixes accounts.
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val accountFilter by vm.accountFilter.collectAsStateWithLifecycle()
    val inQueue = remember(fullQueue) { fullQueue.mapNotNull { it.account }.distinct() }
    val mixed = inQueue.size > 1
    val markers = remember(accounts, mixed) { if (mixed) accounts.associateBy { it.id } else emptyMap() }
    LaunchedEffect(mixed, inQueue) { if (accountFilter != null && (!mixed || accountFilter !in inQueue)) vm.setAccountFilter(null) }
    val queue = if (mixed && accountFilter != null) fullQueue.filter { it.account == accountFilter } else fullQueue
    val present by vm.libraryFileKeys.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<QueueItemEntity?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val run by vm.run.collectAsStateWithLifecycle()
    val destination by vm.destination.collectAsStateWithLifecycle()
    val startDownloads = rememberDownloadStarter(vm, snackbar)
    val pending = queue.filter { it.job.pending }
    val skipped = queue.filter { it.job == JobState.Skipped }
    val journal by vm.journal.collectAsStateWithLifecycle()
    // Newest finished first: by the journal's finish time, else the job's last change.
    val completed = queue.filter { it.job == JobState.Completed }
        .sortedByDescending { journal[it.torrentId to it.fileId]?.finishedAt ?: it.changedAt ?: "" }
    // Saved with the view (D-130), so Completed's closed sections and folders survive a view switch.
    val fold = androidx.compose.runtime.saveable.rememberSaveable(saver = CompletedFold.Saver) { CompletedFold() }
    // Active and Completed tabs (D-059). Selection belongs to one tab: switching clears it.
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabJobs = if (tab == 0) pending + skipped else completed
    val selectedKeys by vm.selected.collectAsStateWithLifecycle()
    val selecting = selectedKeys.isNotEmpty()
    // Jobs not going to the default folder get a badge (D-070).
    val away by vm.awayFromDefault.collectAsStateWithLifecycle()
    fun tap(item: QueueItemEntity) { if (selecting) vm.toggleJob(item) else if (tab == 0) selected = item }
    LaunchedEffect(vm) {
        vm.undoable.collect { u ->
            snackbar.offerUndo(u.text, u.undo)
        }
    }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = { app.softfog.tbdm.ui.remote.DrawerButton() },
                    title = {
                        Column {
                            Text("Transfers")
                            Text("${pending.size} to download · ${completed.size} completed", style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    actions = {
                        app.softfog.tbdm.ui.power.SaverAction(vm::say)
                        // Completed's Sort and Expand all are in its reach bar at the bottom (D-126).
                        if (tabJobs.isNotEmpty()) IconAction(R.drawable.ic_select_all, "Select all in this tab", onClick = { vm.toggleAllJobs(tabJobs) })
                    },
                )
                app.softfog.tbdm.ui.common.OfflineBanner()
                PrimaryTabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { if (tab != 0) { vm.clearSelection(); tab = 0 } }, text = { Text("Active (${pending.size + skipped.size})") })
                    Tab(selected = tab == 1, onClick = { if (tab != 1) { vm.clearSelection(); tab = 1 } }, text = { Text("Completed (${completed.size})") })
                }
                if (mixed) AccountChips(inQueue.mapNotNull { markers[it] }, accountFilter, onPick = { vm.clearSelection(); vm.setAccountFilter(it) })
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth()) {
                    QueueSelectionBar(vm, queue.count { "f${it.torrentId}:${it.fileId}" in selectedKeys }, completedTab = tab == 1)
                    if (tab == 1 && completed.isNotEmpty()) CompletedReachBar(vm, completed, fold)
                    // Free space on the storage the downloads use (D-138).
                    StorageLine(vm)
                    // Moves started here (Move to…) show their progress here too (D-070).
                    MoveStrip(vm)
                    // The same mini-player as in Library (D-055): one place for name, %, speed, time left, Pause/Resume.
                    DownloadStrip(vm, onStart = startDownloads, onOpenQueue = {}, onOpenLog = onOpenLog)
                    // Tap to change the default folder (D-069).
                    var changeDefault by remember { mutableStateOf(false) }
                    if (changeDefault) app.softfog.tbdm.ui.common.DefaultLocationDialog(destination, onChoose = vm::chooseDefaultDestination, onDismiss = { changeDefault = false })
                    // The HUD is never cut: the folder is shortened instead (D-078).
                    Row(
                        Modifier.fillMaxWidth().clickable { changeDefault = true }.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Saving to $destination ›", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        // The version opens About (D-130).
                        app.softfog.tbdm.ui.common.VersionLabel(prefix = " · ")
                    }
                    AppNavBar(Dest.Transfers, pending.size, onNavigate)
                }
            }
        },
        snackbarHost = { app.softfog.tbdm.ui.common.TbSnackbarHost(snackbar) },
    ) { padding ->
      androidx.compose.runtime.CompositionLocalProvider(LocalAccountMarkers provides markers) {
        if (tab == 1) {
            CompletedTab(vm, completed, journal, present, selectedKeys, Modifier.fillMaxSize().padding(padding), fold, onTap = { tap(it) })
        } else if (pending.isEmpty() && skipped.isEmpty() && run.problems.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    if (completed.isEmpty()) "Nothing queued. Tap ⊕ on files in the Library to add them." else "Nothing left to download. Finished files are under Completed.",
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp),
                )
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
                        SwipeJob(item, vm, enabled = !isDragging && !selecting) {
                            QueueLine(
                                item, gone = (item.torrentId to item.fileId) !in present, run = run, away = away[item.torrentId to item.fileId],
                                checked = "f${item.torrentId}:${item.fileId}" in selectedKeys, onLongPress = { vm.toggleJob(item) }, onClick = { tap(item) },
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
                // Skipped jobs stay in Active, after the queue; runs pass over them.
                if (skipped.isNotEmpty()) {
                    item(key = "skipped") {
                        Text(
                            "Skipped (${skipped.size}) · swipe right to download again",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                        )
                        HorizontalDivider()
                    }
                    itemsIndexed(skipped, key = { _, q -> "s" + jobKey(q) }) { _, item ->
                        SwipeJob(item, vm, enabled = !selecting) {
                            QueueLine(item, gone = (item.torrentId to item.fileId) !in present, run = run, away = away[item.torrentId to item.fileId], checked = "f${item.torrentId}:${item.fileId}" in selectedKeys, onLongPress = { vm.toggleJob(item) }, onClick = { tap(item) })
                        }
                    }
                }
            }
        }
      }
    }

    selected?.let { item -> ReorderDialog(vm, item, onDismiss = { selected = null }, onRemove = { vm.removeFromQueue(item) }) }
    RelocateDialog(vm)
    RemoveJobsDialog(vm)
    app.softfog.tbdm.ui.saved.SavedDialogs(vm.saved, destination, onDownloadAgain = vm::downloadAgain)
}

/** The Sort icon and menu for Completed (D-090): Finished or Name; tapping the active one reverses it. */
@Composable
private fun CompletedSortAction(vm: LibraryViewModel) {
    val view by vm.completedView.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(R.drawable.ic_sort, "Sort", onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            CompletedSortField.entries.forEach { f ->
                DropdownMenuItem(
                    text = { Text(f.label) },
                    trailingIcon = {
                        if (view.sort.field == f) Icon(
                            painterResource(if (view.sort.descending) R.drawable.ic_arrow_down else R.drawable.ic_arrow_up),
                            contentDescription = if (view.sort.descending) "Descending" else "Ascending",
                        )
                    },
                    onClick = { vm.setCompletedView(view.copy(sort = view.sort.tapped(f))) },
                )
            }
        }
    }
}

/**
 * The Completed tab (D-059, D-090): finished jobs, each with when it finished, how long it took,
 * average and peak speed, and where it went. Folders and Categories chips group them; the Sort
 * menu orders them (newest finished first by default). Clear completed removes them from
 * Transfers only (with Undo); files stay on disk and the journal (History) keeps them.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompletedTab(
    vm: LibraryViewModel, completed: List<QueueItemEntity>, journal: Map<Pair<Long, Long>, JournalEntity>,
    present: Set<Pair<Long, Long>>, selectedKeys: Set<String>, modifier: Modifier, fold: CompletedFold, onTap: (QueueItemEntity) -> Unit,
) {
    if (completed.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("No completed downloads. Finished files show here until you clear them.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp))
        }
        return
    }
    val selecting = selectedKeys.isNotEmpty()
    val marks by vm.saved.marks.collectAsStateWithLifecycle()
    val away by vm.awayFromDefault.collectAsStateWithLifecycle()
    val view by vm.completedView.collectAsStateWithLifecycle()
    // Names of every account's torrents (D-118): a Completed job may be from an account not shown in the Library.
    val torrents by vm.allTorrents.collectAsStateWithLifecycle()
    val categories by vm.torrentCategories.collectAsStateWithLifecycle()
    var closedSections by fold.sections
    var closedFolders by fold.folders
    val names = remember(torrents) { torrents.associate { it.id to it.name } }
    val jobs = remember(completed, journal, names, categories) {
        completed.map { q ->
            CompletedJob(q, journal[q.torrentId to q.fileId]?.finishedAt ?: q.changedAt ?: "", names[q.torrentId], Sections.of(categories[q.torrentId]))
        }
    }
    val lines = remember(jobs, view, closedSections, closedFolders) { CompletedModel.lines(jobs, view, closedSections, closedFolders) }
    // The location line (D-138): short, full or off; left out in the Folders view (the folder lines say
    // it) and on a row whose folder is the same as the row's above.
    val viewPrefs = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.softfog.tbdm.TbdmApp).graph.viewPrefs
    val locationMode by viewPrefs.location.collectAsStateWithLifecycle()
    val folders by vm.completedFolders.collectAsStateWithLifecycle()
    val showLocation = remember(lines, folders, locationMode, view.folders) {
        if (locationMode == app.softfog.tbdm.ui.common.LocationMode.Off || view.folders) emptyMap()
        else lines.map { (it as? CompletedLine.File)?.job?.item?.let { i -> folders[i.torrentId to i.fileId] } }
            .let { f -> LocationLine.shown(f).withIndex().filter { it.value }.associate { (lines[it.index] as CompletedLine.File).key to f[it.index]!! } }
    }
    // Everything that can close, for the top bar's Expand all / Collapse all (D-119).
    androidx.compose.runtime.LaunchedEffect(jobs, view) {
        val all = CompletedModel.lines(jobs, view, emptySet(), emptySet())
        fold.allFolders.value = all.filterIsInstance<CompletedLine.Folder>().mapTo(HashSet()) { it.key }
        fold.allSections.value = all.filterIsInstance<CompletedLine.Header>().mapTo(HashSet()) { it.info.category }
    }
    // The scrub handle (D-125), as in the Library: its bubble names the section under the thumb.
    val listState = rememberLazyListState()
    val scrub = remember(lines) {
        var current: String? = null
        lines.map { l -> if (l is CompletedLine.Header) current = l.info.category.label; current }
    }
    val endpoints by vm.saved.endpoints.collectAsStateWithLifecycle()
    val endpointNames = remember(endpoints) { endpoints.mapNotNull { e -> e.volumeId?.let { it to e.name } }.toMap() }
    androidx.compose.runtime.CompositionLocalProvider(LocalLocationNames provides endpointNames) {
    Box(modifier) {
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        lines.forEach { line ->
            when (line) {
                is CompletedLine.Header -> stickyHeader(key = line.key) {
                    val c = line.info.category
                    app.softfog.tbdm.ui.common.SectionHeaderRow(line.info, line.collapsed) {
                        closedSections = if (line.collapsed) closedSections - c else closedSections + c
                    }
                }
                is CompletedLine.Folder -> item(key = line.key) {
                    CompletedFolderLine(line) { closedFolders = if (line.expanded) closedFolders + line.key else closedFolders - line.key }
                }
                is CompletedLine.File -> item(key = line.key) {
                    val item = line.job.item
                    SwipeJob(item, vm, enabled = !selecting, completed = true) {
                        CompletedJobLine(
                            item, journal[item.torrentId to item.fileId], gone = (item.torrentId to item.fileId) !in present, away = away[item.torrentId to item.fileId],
                            checked = "f${item.torrentId}:${item.fileId}" in selectedKeys, onLongPress = { vm.toggleJob(item) }, onClick = { onTap(item) },
                            saved = marks["f${item.torrentId}:${item.fileId}"]?.state,
                            // Not where it was saved (D-064): ! opens Relink.
                            onRelink = marks["f${item.torrentId}:${item.fileId}"]?.takeIf { it.state == app.softfog.tbdm.data.SavedState.Missing }?.record?.let { r -> { vm.saved.openRelink(r) } },
                            depth = line.depth,
                            location = showLocation[line.key],
                            fullLocation = locationMode == app.softfog.tbdm.ui.common.LocationMode.Full,
                        )
                    }
                }
            }
        }
    }
    app.softfog.tbdm.ui.common.ScrubHandle(listState, labelFor = { scrub.getOrNull(it) }, modifier = Modifier.align(Alignment.TopEnd))
    }
    }
}

/**
 * Completed's reach bar (D-126), above the download strip: totals, Clear completed, Sort, Expand all
 * and the funnel, in thumb reach on a tablet, as the Library's filter bar.
 */
@Composable
private fun CompletedReachBar(vm: LibraryViewModel, completed: List<QueueItemEntity>, fold: CompletedFold) {
    val view by vm.completedView.collectAsStateWithLifecycle()
    val viewPrefs = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.softfog.tbdm.TbdmApp).graph.viewPrefs
    val location by viewPrefs.location.collectAsStateWithLifecycle()
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${completed.size} file(s) · ${formatBytes(completed.sumOf { it.size })}",
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { vm.clearCompleted() }) { Text("Clear completed") }
        // Sort (D-090): the Library's pattern.
        CompletedSortAction(vm)
        // Expand all / Collapse all (D-119) while Completed shows folders or sections.
        if (fold.allFolders.value.isNotEmpty() || fold.allSections.value.isNotEmpty()) {
            val open = (fold.allFolders.value - fold.folders.value).isNotEmpty() || (fold.allSections.value - fold.sections.value).isNotEmpty()
            app.softfog.tbdm.ui.common.ExpandAllAction(
                open,
                onExpandAll = { fold.folders.value = emptySet(); fold.sections.value = emptySet() },
                onCollapseAll = { fold.folders.value = fold.allFolders.value; fold.sections.value = fold.allSections.value },
            )
        }
        // The filter menu (D-123), as in the Library: Folders and Categories group the list.
        app.softfog.tbdm.ui.common.FilterMenuButton(
            listOf(
                app.softfog.tbdm.ui.common.MenuSection("Group", listOf(
                    app.softfog.tbdm.ui.common.MenuToggle("By folder", view.folders, filter = false) { vm.setCompletedView(view.copy(folders = it)) },
                    app.softfog.tbdm.ui.common.MenuToggle("By category", view.categories, filter = false) { vm.setCompletedView(view.copy(categories = it)) },
                )),
                // Location line (D-138): one choice of three, this device's own.
                app.softfog.tbdm.ui.common.MenuSection("Location", app.softfog.tbdm.ui.common.LocationMode.entries.map { m ->
                    app.softfog.tbdm.ui.common.MenuToggle(m.label, location == m, filter = false) { viewPrefs.setLocation(m) }
                }),
            ),
        )
    }
}

/** A torrent or folder in Completed's Folders view: arrow, name, "4 files · 9.1 GiB · finished: Dec 7". */
@Composable
private fun CompletedFolderLine(line: CompletedLine.Folder, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onToggle).padding(start = (line.depth * 16 + 12).dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painterResource(if (line.expanded) R.drawable.ic_expand_more else R.drawable.ic_chevron_right),
            contentDescription = if (line.expanded) "Collapse" else "Expand",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp, top = 2.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(line.name, style = if (line.depth == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
            Text(
                "${line.files} file(s) · ${formatBytes(line.size)}" + (if (line.newest.isNotEmpty()) " · finished: ${LocalTime.shortDateTimeIso(line.newest)}" else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    HorizontalDivider()
}

/**
 * The location line (D-138): short, from the storage's glyph and ⌂ (one line, cut in the middle),
 * or the full folder. A tap shows the full folder with Copy path, as the breadcrumb does; the row's
 * own long press stays selection.
 */
@Composable
private fun LocationText(folder: String, full: Boolean) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var popup by remember(folder) { mutableStateOf(false) }
    val vmEndpoints = LocalLocationNames.current
    Box {
        Row(
            Modifier.clickable(onClickLabel = "Show the full folder") { popup = true }.padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            if (full) {
                Text("→ $folder", style = MaterialTheme.typography.bodySmall, color = ink, maxLines = 2)
            } else {
                val s = remember(folder, vmEndpoints) { LocationLine.short(folder, app.softfog.tbdm.storage.SafBackend.primaryRoot.path) { id -> vmEndpoints[id]?.let(Breadcrumb::shortName) } }
                app.softfog.tbdm.ui.common.StorageGlyph(s.kind.bit, away = false, size = 12.dp)
                s.storage?.let { Text(" $it", style = MaterialTheme.typography.bodySmall, color = ink, maxLines = 1) }
                if (s.home) Icon(painterResource(R.drawable.ic_home), contentDescription = "torbox folder", tint = ink, modifier = Modifier.padding(start = 2.dp).size(13.dp))
                if (s.pieces.isNotEmpty()) Text(
                    " › " + s.below(), style = MaterialTheme.typography.bodySmall, color = ink, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis,
                )
            }
        }
        DropdownMenu(expanded = popup, onDismissRequest = { popup = false }) {
            Text(folder, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).then(Modifier.widthIn(max = 320.dp)))
            DropdownMenuItem(
                text = { Text("Copy path") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_content_paste), contentDescription = null) },
                onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(folder)); popup = false },
            )
        }
    }
}

/** Saved endpoint names by volume id, for the location line's storage names (D-138). */
private val LocalLocationNames = androidx.compose.runtime.staticCompositionLocalOf<Map<String, String>> { emptyMap() }

/** A finished job: name; when, how long, average and peak speed; where it was saved. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun CompletedJobLine(
    item: QueueItemEntity, entry: JournalEntity?, gone: Boolean, away: String?, checked: Boolean, onLongPress: () -> Unit, onClick: () -> Unit,
    onRelink: (() -> Unit)? = null, saved: app.softfog.tbdm.data.SavedState? = null, depth: Int = 0,
    location: String? = null, fullLocation: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
            // Under its folders in the Folders view (D-090), indented like the Library.
            .padding(start = (16 + depth * 16).dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            JobTitle(item)
            Text(
                formatBytes(item.size) + if (gone) " · no longer on TorBox" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (gone) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Saved (D-125): the Library's storage glyph inline, solid when here, hollow when away.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (saved == app.softfog.tbdm.data.SavedState.Here || saved == app.softfog.tbdm.data.SavedState.Away) {
                    app.softfog.tbdm.ui.common.StorageGlyph(0, away = saved == app.softfog.tbdm.data.SavedState.Away, size = 14.dp)
                }
                Text(completedStats(item, entry), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            away?.let { AwayBadge(it) }
            location?.let { LocationText(it, full = fullLocation) }
            // The file isn't where it was saved: never downloaded again on its own (D-064).
            // A finished file not found is the catalog's status, not an error (D-131).
            item.reason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
        }
        // The right edge holds an action only (D-125): relink when not found; saved is on the stats line.
        if (onRelink != null) IconButton(onClick = onRelink) {
            Icon(painterResource(R.drawable.ic_help_outline), contentDescription = "Not found: relink, mark where it is, or download again", tint = MaterialTheme.colorScheme.tertiary)
        }
    }
    HorizontalDivider()
}

/**
 * "finished: Dec 7, 3:12 AM · 4 min · avg 2.1 MiB/s · peak 3.4 MiB/s". A resumed file's speeds cover the
 * last session only and say so; a file found already complete has no journal entry.
 */
internal fun completedStats(item: QueueItemEntity, entry: JournalEntity?): String {
    if (entry == null) return "finished: " + (item.changedAt?.let { LocalTime.shortDateTimeIso(it) + " · " } ?: "") + "found complete on disk"
    return buildString {
        append("finished: ").append(LocalTime.shortDateTimeIso(entry.finishedAt))
        append(" · ").append(formatDuration(entry.seconds))
        append(" · avg ").append(formatBytes(entry.avgBytesPerSecond)).append("/s")
        append(" · peak ").append(formatBytes(entry.peakBytesPerSecond)).append("/s")
        if (entry.resumed) append(" · resumed (last session ").append(formatBytes(entry.bytesFetched)).append(")")
    }
}

/** One job: position, name, path, size and its state (with the reason when it needs attention). */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun QueueLine(
    item: QueueItemEntity, gone: Boolean, run: app.softfog.tbdm.download.RunState, away: String?, checked: Boolean, onLongPress: () -> Unit, onClick: () -> Unit,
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
        // Skipped for now by the run (D-104): the reason says when it tries again.
        JobState.Retrying -> "retrying · $pct%${item.reason?.let { ": $it" } ?: ""}"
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
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Only jobs still to download carry a number (D-089); skipped ones keep the space blank.
        Text(if (item.job.pending) "${item.position}." else "", style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(44.dp).padding(top = 12.dp))
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            JobTitle(item)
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
            away?.let { AwayBadge(it) }
        }
        handle?.invoke()
    }
    HorizontalDivider()
}

/** The Transfers command bar (D-053): shown while jobs are selected; its actions fit the tab (D-059). */
@Composable
private fun QueueSelectionBar(vm: LibraryViewModel, count: Int, completedTab: Boolean) {
    if (count == 0) return
    var more by remember { mutableStateOf(false) }
    var moveTo by remember { mutableStateOf(false) }
    if (moveTo) MoveToDialog(vm, vm.movableSelection(), onDismiss = { moveTo = false }, selected = count)
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(R.drawable.ic_close, "Clear selection", onClick = vm::clearSelection)
                Text("$count job(s) selected", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
                Box {
                    IconAction(R.drawable.ic_more_vert, "More job actions", onClick = { more = true })
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        if (!completedTab) DropdownMenuItem(text = { Text("Skip (don't download)") }, onClick = { more = false; vm.skipSelectedJobs() })
                        if (!completedTab) DropdownMenuItem(text = { Text("Download again (unskip)") }, onClick = { more = false; vm.unskipSelection() })
                        DropdownMenuItem(text = { Text("Move to…") }, onClick = { more = false; moveTo = true })
                        DropdownMenuItem(text = { Text("Clear selection") }, onClick = { more = false; vm.clearSelection() })
                    }
                }
            }
            if (completedTab) Row(Modifier.padding(bottom = 4.dp)) {
                TextButton(onClick = { vm.clearCompleted(vm.selectedJobs()) }) { Text("Clear from Transfers") }
                TextButton(onClick = { moveTo = true }) {
                    Icon(painterResource(R.drawable.ic_drive_file_move), contentDescription = null)
                    Text("  Move to…")
                }
            } else Row(Modifier.padding(bottom = 4.dp)) {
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
 * queue at once, with Undo in the message (a partly downloaded job asks first, D-057). In the
 * Completed tab only left works, and it clears the job (D-059). The background names the action.
 * Settings → Gestures turns each direction off (D-115).
 */
@Composable
private fun SwipeJob(item: QueueItemEntity, vm: LibraryViewModel, enabled: Boolean = true, completed: Boolean = false, content: @Composable () -> Unit) {
    // Each direction can be turned off in Settings → Gestures (D-115); the viewing device's choice.
    val gestures by (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.softfog.tbdm.TbdmApp).graph.gestures.value.collectAsStateWithLifecycle()
    val right = !completed && gestures.swipeRight
    val left = if (completed) gestures.swipeCompleted else gestures.swipeLeft
    if (!right && !left) { content(); return }
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) {
        when (state.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> { vm.toggleSkip(item); state.snapTo(SwipeToDismissBoxValue.Settled) }
            SwipeToDismissBoxValue.EndToStart -> {
                if (completed) vm.clearCompleted(listOf(item)) else vm.removeJobNow(item)
                state.snapTo(SwipeToDismissBoxValue.Settled)
            }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
    SwipeToDismissBox(
        state = state,
        gesturesEnabled = enabled,
        enableDismissFromStartToEnd = right,
        enableDismissFromEndToStart = left,
        backgroundContent = {
            val toRight = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val label = if (toRight) (if (item.job == JobState.Skipped) "Download again" else "Skip") else if (completed) "Clear" else "Remove"
            Box(
                Modifier.fillMaxSize().background(if (toRight) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                contentAlignment = if (toRight) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (toRight) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) { content() }
}

/**
 * The folder a job goes to when it isn't the default (D-070): an SD card glyph and the card's name,
 * or a folder glyph and the folder's name, in the tertiary accent. Jobs going to the default show nothing.
 */
@Composable
private fun AwayBadge(base: String) {
    val mounted = app.softfog.tbdm.ui.common.rememberVolumes()
    val located = app.softfog.tbdm.data.SavedPaths.locate(base, app.softfog.tbdm.storage.SafBackend.primaryRoot.path)
    val card = located != null && located.volumeId != app.softfog.tbdm.data.SavedPaths.PRIMARY
    val cardName = if (card) mounted.firstOrNull { it.volumeId == located?.volumeId }?.description ?: "SD card" else null
    val folder = java.io.File(base).name.ifEmpty { base }
    val label = cardName?.let { "$it › $folder" } ?: folder
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Icon(
            painterResource(if (card) R.drawable.ic_sd_card else R.drawable.ic_drive_file_move),
            contentDescription = if (card) "On an SD card, not the default folder" else "Not the default folder",
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(14.dp),
        )
        Text(" $label", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, maxLines = 1)
    }
}

/**
 * Move to… (D-070): the default folder, each storage's Download/torbox, or any folder. From
 * Transfers for the selected jobs; from the Library (D-131) for the selected files TBxDM can move,
 * [count] of [selected], with a line on why the rest stay.
 */
@Composable
internal fun MoveToDialog(vm: LibraryViewModel, count: Int, onDismiss: () -> Unit, selected: Int = count) {
    val default by vm.destination.collectAsStateWithLifecycle()
    var error by remember { mutableStateOf<String?>(null) }
    val chooser = app.softfog.tbdm.ui.common.rememberFolderChooser(onPath = { p -> onDismiss(); vm.moveSelectedJobsTo(p) }, onError = { error = it })
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (selected == count) "Move $count job(s) to…" else "Move $count of $selected selected to…") },
        text = {
            Column {
                // Only files TBxDM downloaded or is downloading, on attached storage, can move (D-131).
                if (selected > count) Text(
                    "The other ${selected - count} stay: they aren't on attached storage, or TBxDM has no download of them to move.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                TextButton(onClick = { onDismiss(); vm.moveSelectedJobsTo(app.softfog.tbdm.data.FOLLOW_DEFAULT) }) {
                    Text("Default folder ($default)", maxLines = 2)
                }
                Text(
                    "They follow the default from then on, also when it changes.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 12.dp),
                )
                app.softfog.tbdm.ui.common.VolumeChoices(app.softfog.tbdm.ui.common.rememberVolumes(), chooser)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = chooser.pickAny) { Text("Choose folder…") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Account markers by profile id, provided while the shown jobs mix accounts (D-080); empty otherwise. */
val LocalAccountMarkers = androidx.compose.runtime.staticCompositionLocalOf<Map<String, app.softfog.tbdm.data.AccountTag>> { emptyMap() }

/** A job's file name, after its account's marker when the queue mixes accounts (D-080). */
@Composable
private fun JobTitle(item: QueueItemEntity) {
    val marker = item.account?.let { LocalAccountMarkers.current[it] }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        marker?.let { app.softfog.tbdm.ui.common.AccountMarker(it, size = 18.dp) }
        Text(item.path.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Filter chips by account on Transfers (D-080): All, then each account with jobs here. */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun AccountChips(accounts: List<app.softfog.tbdm.data.AccountTag>, selected: String?, onPick: (String?) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.material3.FilterChip(selected = selected == null, onClick = { onPick(null) }, label = { Text("All accounts") })
        accounts.forEach { a ->
            androidx.compose.material3.FilterChip(
                selected = selected == a.id,
                onClick = { onPick(if (selected == a.id) null else a.id) },
                label = { Text(a.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                leadingIcon = { app.softfog.tbdm.ui.common.AccountMarker(a, size = 18.dp) },
            )
        }
    }
}

/** Which Completed sections and folders are closed, and which exist, for Expand all / Collapse all (D-119). */
class CompletedFold {
    val sections = mutableStateOf(setOf<app.softfog.tbdm.data.Category>())
    val folders = mutableStateOf(setOf<String>())
    val allSections = mutableStateOf(setOf<app.softfog.tbdm.data.Category>())
    val allFolders = mutableStateOf(setOf<String>())

    companion object {
        /** Keeps the closed sections and folders (D-130); the "all" sets are worked out again. */
        val Saver = androidx.compose.runtime.saveable.Saver<CompletedFold, ArrayList<String>>(
            save = { f -> ArrayList(f.sections.value.map { "s" + it.name } + f.folders.value.map { "f$it" }) },
            restore = { l ->
                CompletedFold().apply {
                    sections.value = l.filter { it.startsWith("s") }.mapNotNullTo(HashSet()) { n -> app.softfog.tbdm.data.Category.entries.firstOrNull { it.name == n.drop(1) } }
                    folders.value = l.filter { it.startsWith("f") }.mapTo(HashSet()) { it.drop(1) }
                }
            },
        )
    }
}

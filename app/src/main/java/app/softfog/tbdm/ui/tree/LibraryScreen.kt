package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.ui.names.NameDisplay
import app.softfog.tbdm.ui.names.ReleaseName
import app.softfog.tbdm.ui.names.ShownName
import androidx.compose.ui.text.withStyle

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
import app.softfog.tbdm.ui.common.SectionHeaderRow
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import app.softfog.tbdm.ui.common.offerUndo
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import kotlinx.coroutines.launch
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
    // Details sheet on or off (D-129): the user's choice, this device's own, kept until ⓘ changes it.
    val viewPrefs = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.softfog.tbdm.TbdmApp).graph.viewPrefs
    val detailsOn by viewPrefs.details.collectAsStateWithLifecycle()
    // Names (D-133): Clean shows each release name through the templates, its other facts as badges.
    val cleanNames by viewPrefs.cleanNames.collectAsStateWithLifecycle()
    val nameTemplates by viewPrefs.templates.collectAsStateWithLifecycle()
    var detailsExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val sheetScope = androidx.compose.runtime.rememberCoroutineScope()
    val query by vm.query.collectAsStateWithLifecycle()
    val matchCount by vm.matchCount.collectAsStateWithLifecycle()
    val hiddenCount by vm.hiddenCount.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val interrupted by vm.interrupted.collectAsStateWithLifecycle()
    val run by vm.run.collectAsStateWithLifecycle()
    val restore by vm.restore.collectAsStateWithLifecycle()
    val restoreDir by vm.restoreDir.collectAsStateWithLifecycle()
    val rules by vm.rules.collectAsStateWithLifecycle()
    val facets by vm.facets.collectAsStateWithLifecycle()
    val byCategory by vm.libraryCategories.collectAsStateWithLifecycle()
    val categoriesById by vm.torrentCategories.collectAsStateWithLifecycle()
    // Saved with the view (D-130): sections closed before switching views stay closed, so the list keeps its place.
    var whereFor by remember { mutableStateOf<Node?>(null) }
    var whereMove by remember { mutableStateOf(0) }
    var closedSections by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = CategorySetSaver) { mutableStateOf(setOf<Category>()) }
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
        if (inc.text == null && inc.uri == null) vm.manage.openAdd() else vm.manage.openFromIntent(inc.text, file)
    }
    val startDownloads = rememberDownloadStarter(vm, snackbar)
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }
    // Batch actions offer Undo in their message (D-052).
    LaunchedEffect(vm) {
        vm.undoable.collect { u ->
            snackbar.offerUndo(u.text, u.undo)
        }
    }

    Scaffold(
        topBar = {
            Column {
                // While anything is selected, the contextual bar takes the top bar's place (D-125), as in Files and Gmail.
                if (selectedKeys.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                    Column(Modifier.statusBarsPadding()) { SelectionBar(vm, filtering = matchCount != null) }
                } else TopAppBar(
                    navigationIcon = { app.softfog.tbdm.ui.remote.DrawerButton() },
                    title = { AccountSwitcher(vm, profile, onManageAccounts) },
                    // Standard order (spec 14-ui-conventions.md): battery saver, add, refresh, then the overflow menu last, at the top right.
                    // Sort and Expand all live in the reach bar at the bottom (D-126).
                    actions = {
                        // Battery saver (D-096): first, so its state is always in view.
                        app.softfog.tbdm.ui.power.SaverAction(vm::say)
                        // Add torrent (D-126): rare, so in the top bar (and the drawer), not a floating button over the list.
                        if (tab == 0) IconAction(R.drawable.ic_add, "Add torrent", onClick = { vm.manage.openAdd() })
                        if (refresh is RefreshState.Running) {
                            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                        } else {
                            IconAction(R.drawable.ic_refresh, "Refresh library", onClick = { vm.refresh(bypassCache = true) })
                        }
                        var menu by remember { mutableStateOf(false) }
                        var speedDialog by remember { mutableStateOf(false) }
                        if (speedDialog) SpeedLimitDialog(onDismiss = { speedDialog = false })
                        var organizing by remember { mutableStateOf(false) }
                        if (organizing) OrganizeShowsDialog(vm, onDismiss = { organizing = false })
                        Box {
                            IconAction(R.drawable.ic_more_vert, "More options", onClick = { menu = true })
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                // Actions on the view and quick actions only; Settings is in the drawer (D-115).
                                DropdownMenuItem(text = { Text("Speed limit") }, onClick = { menu = false; speedDialog = true })
                                // Tidy existing files (D-139, D-142): downloaded episodes outside show folders or with untidy paths, reviewed before anything moves.
                                DropdownMenuItem(text = { Text("Tidy existing files…") }, onClick = { menu = false; organizing = true })
                            }
                        }
                    },
                )
                app.softfog.tbdm.ui.common.OfflineBanner()
                androidx.compose.material3.PrimaryTabRow(selectedTabIndex = tab) {
                    androidx.compose.material3.Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("TorBox") })
                    androidx.compose.material3.Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(if (archivedCount > 0) "Archive ($archivedCount)" else "Archive") })
                }
                // A newer build exists: softfog's banner, installed from About (softfog D-005).
                UpdateBanner(onOpen = onOpenAbout, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                // One banner slot (D-125): the most urgent first, the rest behind "Next notice".
                app.softfog.tbdm.ui.common.BannerSlot(buildList {
                    if (keyRejected) add(app.softfog.tbdm.ui.common.Banner("key") {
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
                    })
                    // Jobs from the queue backup when this profile's queue is empty (D-032).
                    restore?.let { b -> add(app.softfog.tbdm.ui.common.Banner("restore") {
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
                    }) }
                    // Partial files found on disk (spec 08-downloads.md); never resumed without asking.
                    if (interrupted.items.isNotEmpty()) add(app.softfog.tbdm.ui.common.Banner("interrupted") {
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
                    })
                })
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, modifier = Modifier.imePadding()) {
                Column(Modifier.fillMaxWidth()) {
                    // Details as a standard bottom sheet (D-125) with peek and expanded heights, shown only
                    // while the user has Details on (D-129); the selection bar is at the top.
                    focused?.takeIf { detailsOn }?.let { node ->
                        app.softfog.tbdm.ui.common.DetailsSheet(
                            expanded = detailsExpanded,
                            onExpand = { detailsExpanded = it },
                            onTurnOff = {
                                viewPrefs.setDetails(false)
                                // No Undo (D-130): ⓘ in the reach bar turns them back on.
                                sheetScope.launch { snackbar.showSnackbar("Details hidden. ⓘ shows them again.") }
                            },
                            onBack = vm::closeDetails,
                            // Peek holds controls, not the row again (D-132): where it goes and Watched.
                            peek = { InfoPane(node, vm, destination, rules, watchedKeys, compact = true) },
                        ) { InfoPane(node, vm, destination, rules, watchedKeys) }
                    }
                    // The reach bar (D-126): the filter with Sort, Expand all and the funnel at the bottom,
                    // in thumb reach on a tablet held in both hands; it rides up above the keyboard.
                    val anyOpen by vm.anyExpanded.collectAsStateWithLifecycle()
                    var help by remember { mutableStateOf(false) }
                    // The filter: search icon, then clear and the syntax help (ⓘ) at the end (spec 06-filter.md).
                    // The filter as Material's search bar shape: filled, fully rounded, no outline (D-125).
                    androidx.compose.material3.TextField(
                        value = query,
                        onValueChange = vm::setQuery,
                        placeholder = { Text("Filter (fzf syntax)") },
                        singleLine = true,
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                        // Matches while filtering, and what the filter menu hides (D-123): never hidden silently.
                        supportingText = if (matchCount != null || hiddenCount > 0) {
                            {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        listOfNotNull(
                                            matchCount?.let { "$it matching files · selecting affects only these" },
                                            hiddenCount.takeIf { it > 0 }?.let { "$it hidden by filters" },
                                        ).joinToString(" · "),
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (hiddenCount > 0) Text(
                                        "  Show all", color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable(onClickLabel = "Turn the filters off") { vm.clearFacets() },
                                    )
                                }
                            }
                        } else null,
                        trailingIcon = {
                            Row {
                                if (query.isNotEmpty()) IconAction(R.drawable.ic_close, "Clear filter", onClick = { vm.setQuery("") })
                                // The filter menu (D-123): Hide saved and Hide watched, and grouping by category;
                                // the syntax help last. Sort and Expand all sit beside it, in thumb reach (D-126).
                                // Sort (D-130): the button shows the current order's glyph; six entries, one tap each.
                                app.softfog.tbdm.ui.common.SortMenuButton(
                                    app.softfog.tbdm.ui.common.librarySortOptions(sort.field, sort.descending, vm::setSort),
                                    extra = { close -> app.softfog.tbdm.ui.names.NamesMenuRows(cleanNames, onPick = { viewPrefs.setCleanNames(it); close() }) },
                                )
                                // On a phone, Expand all goes into the funnel menu to make room for ⓘ (D-130).
                                val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600
                                if (tab == 0 && !compact) app.softfog.tbdm.ui.common.ExpandAllAction(anyOpen, onExpandAll = vm::expandAll, onCollapseAll = vm::collapseAll)
                                app.softfog.tbdm.ui.common.FilterMenuButton(
                                    listOfNotNull(
                                        // Each facet Any · Only · Hide (D-131), from one registry.
                                        app.softfog.tbdm.ui.common.MenuSection("Show", LibraryFacet.entries.filter { !it.quality }.map<LibraryFacet, app.softfog.tbdm.ui.common.MenuEntry> { f ->
                                            app.softfog.tbdm.ui.common.MenuFacet(f.label, f.note, facets.mode(f)) { m -> vm.setFacet(f, m) }
                                        }),
                                        // Quality from the release name (D-133).
                                        app.softfog.tbdm.ui.common.MenuSection("Quality", LibraryFacet.entries.filter { it.quality }.map<LibraryFacet, app.softfog.tbdm.ui.common.MenuEntry> { f ->
                                            app.softfog.tbdm.ui.common.MenuFacet(f.label, f.note, facets.mode(f)) { m -> vm.setFacet(f, m) }
                                        } + listOfNotNull(
                                            if (facets.active) app.softfog.tbdm.ui.common.MenuAction("Show all") { vm.clearFacets() } else null,
                                        )),
                                        app.softfog.tbdm.ui.common.MenuSection("Group", listOf(
                                            app.softfog.tbdm.ui.common.MenuToggle("By category", byCategory, filter = false, onChange = vm::setLibraryCategories),
                                        )),
                                        app.softfog.tbdm.ui.common.MenuSection("View", listOfNotNull(
                                            if (tab == 0 && compact) app.softfog.tbdm.ui.common.MenuAction(if (anyOpen) "Collapse all" else "Expand all") { if (anyOpen) vm.collapseAll() else vm.expandAll() } else null,
                                            app.softfog.tbdm.ui.common.MenuAction("Filter syntax help") { help = true },
                                        )),
                                    ),
                                )
                                // Details on or off (D-129), in the reach bar beside the sheet it opens (D-130).
                                app.softfog.tbdm.ui.common.TooltipToggle(
                                    R.drawable.ic_info, if (detailsOn) "Hide details" else "Show details", checked = detailsOn,
                                    onCheckedChange = { on -> viewPrefs.setDetails(on); if (on) detailsExpanded = false },
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                        colors = androidx.compose.material3.TextFieldDefaults.colors(
                            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            disabledIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    if (help) FilterHelpSheet(onTry = { vm.setQuery(it); help = false }, onDismiss = { help = false })
                    // Free space on the storage the downloads use (D-138).
                    StorageLine(vm)
                    MoveStrip(vm)
                    DownloadStrip(vm, onStart = startDownloads, onOpenQueue = onOpenQueue, onOpenLog = onOpenLog)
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
                        // The version opens About (D-130).
                        app.softfog.tbdm.ui.common.VersionLabel(prefix = "  │  ")
                    }
                    AppNavBar(Dest.Library, queue.count { it.job.pending }, onNavigate)
                }
            }
        },
        snackbarHost = { app.softfog.tbdm.ui.common.TbSnackbarHost(snackbar) },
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
                            facets.active -> "Nothing left to show: the filters hide every file here. Show all in the filter menu turns them off."
                            refresh is RefreshState.Running -> "Loading your library…"
                            else -> "No cached library yet. Refresh when online."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                else -> Box(Modifier.fillMaxSize()) {
                // The lazy list's items, sections included, and what the scrub handle's bubble says for each (D-123).
                val sections = remember(list, byCategory, matchCount != null, categoriesById) { if (byCategory) Sections.library(list, ranked = matchCount != null) { categoriesById[it] } else null }
                val scrubLabels = remember(list, sections, closedSections) { scrubLabels(list, sections, closedSections) }
                // The lazy items' keys, in order, so the view comes back to the same row (D-130).
                val lazyKeys = remember(list, sections, closedSections) {
                    sections?.flatMap { (info, rows) -> listOf("h" + info.category.name) + if (info.category in closedSections) emptyList() else rows.map { it.node.key } }
                        ?: list.map { it.node.key }
                }
                app.softfog.tbdm.ui.common.KeepScrollAnchor(listState, lazyKeys)
                // A file's torrent, when its row is on screen above it: the file badges only what differs (D-133).
                val torrentInfo = remember(list, cleanNames) {
                    if (!cleanNames) emptyMap() else list.mapNotNull { r -> (r.node as? Node.Torrent)?.let { t -> ReleaseName.parse(t.name)?.let { t.id to it } } }.toMap()
                }
                LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    val line: @Composable (TreeRow) -> Unit = { row ->
                        val shown = if (!cleanNames) null else remember(row.node.name, nameTemplates, torrentInfo) {
                            val n = row.node
                            NameDisplay.show(n.name, nameTemplates, isFile = n is Node.File, parent = if (n is Node.Torrent) null else torrentInfo[n.owningTorrentId])
                        }
                        TreeLine(
                            row,
                            shown = shown,
                            focused = row.node.key == focused?.key,
                            // Selecting (D-055): long press starts it; while it lasts, a tap toggles a row.
                            onTap = { if (selecting) vm.toggleMark(row) else vm.tap(row.node) },
                            onLongPress = { vm.toggleMark(row) },
                            onQuick = { vm.quickToggle(row) },
                            onChip = { chipFor = row },
                            onRelink = { row.saved?.record?.let(vm.saved::openRelink) },
                            onWhere = { whereFor = row.node },
                        )
                    }
                    if (sections == null) {
                        items(list, key = { it.node.key }) { row -> line(row) }
                    } else {
                        // Category sections (D-091): a pinned header with counts; tapping it closes the section.
                        sections.orEmpty().forEach { (info, sectionRows) ->
                            val closed = info.category in closedSections
                            stickyHeader(key = "h" + info.category.name) {
                                SectionHeaderRow(info, closed) { closedSections = if (closed) closedSections - info.category else closedSections + info.category }
                            }
                            if (!closed) items(sectionRows, key = { it.node.key }) { row -> line(row) }
                        }
                    }
                }
                app.softfog.tbdm.ui.common.ScrubHandle(listState, labelFor = { scrubLabels.getOrNull(it) }, modifier = Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
    RemoveJobsDialog(vm)
    whereFor?.let { n ->
        WhereItIsSheet(
            n, vm,
            onOpenSaved = { q -> vm.openInSaved(q); onNavigate(Dest.Saved) },
            onMove = { vm.selectOnly(n); whereMove = vm.movableSelection(); whereFor = null },
            onDismiss = { whereFor = null },
        )
    }
    // The item's files stay selected afterwards, so the selection bar shows what was moved.
    if (whereMove > 0) MoveToDialog(vm, whereMove, onDismiss = { whereMove = 0 }, selected = vm.selectedJobs().size.coerceAtLeast(whereMove))
    app.softfog.tbdm.ui.addtorrent.AddTorrentSheet(vm.manage)
    app.softfog.tbdm.ui.addtorrent.RemoveTorrentDialog(vm.manage)
    app.softfog.tbdm.ui.saved.SavedDialogs(vm.saved, destination, onDownloadAgain = vm::downloadAgain)
    DestinationAskDialog(vm)
    RelocateDialog(vm)
    QueueAddDialog(vm)
    RenameDialog(vm)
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

/** Closed sections, saved with the view by name (D-130). */
private val CategorySetSaver = androidx.compose.runtime.saveable.Saver<Set<Category>, ArrayList<String>>(
    save = { set -> ArrayList(set.map { it.name }) },
    restore = { l -> l.mapNotNullTo(HashSet()) { n -> Category.entries.firstOrNull { it.name == n } } },
)

/**
 * The scrub bubble's text per lazy-list item (D-123): a section header gives its category; a row
 * gives its section and the first letter of its torrent's name ("Movies · M"), or just the letter.
 */
private fun scrubLabels(rows: List<TreeRow>, sections: List<Pair<SectionInfo, List<TreeRow>>>?, closed: Set<app.softfog.tbdm.data.Category>): List<String> {
    fun letters(list: List<TreeRow>, prefix: String): List<String> {
        var letter = ""
        return list.map { r ->
            if (r.depth == 0) letter = r.node.name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: ""
            prefix + letter
        }
    }
    if (sections == null) return letters(rows, "")
    return sections.flatMap { (info, list) ->
        listOf(info.category.label) + if (info.category in closed) emptyList() else letters(list, "${info.category.label} · ")
    }
}

/**
 * One tree line (D-055). Left: the queue position chip (#3) when something here is queued; tap it
 * to reorder. Middle: name, line 1 (TorBox's facts) and line 2 (the status line, D-123).
 * Right: only the ⊕/⊖ action. The whole line is
 * the touch target (at least 48 dp). Selected rows are tinted; partly downloaded rows show a
 * fill behind the text, which goes once the file is complete.
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TreeLine(row: TreeRow, shown: ShownName?, focused: Boolean, onTap: () -> Unit, onLongPress: () -> Unit, onQuick: () -> Unit, onChip: () -> Unit, onRelink: () -> Unit, onWhere: () -> Unit) {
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
        // Watched rows are quieter, so unwatched ones stand out (D-063): only the title changes, to
        // onSurfaceVariant, so lines 1 and 2 keep their contrast (D-123; 60% alpha fell below WCAG AA).
        val dim = 1f
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    shown?.name ?: node.name,
                    style = if (node is Node.Torrent) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    color = if (row.allWatched) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            // Line 1: the facts a clean name left out (D-133), then TorBox's. It wraps, so nothing is cut.
            val badges = shown?.badges.orEmpty()
            Text(
                if (badges.isEmpty()) androidx.compose.ui.text.AnnotatedString(statsLine(node)) else androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)) { append(badges.joinToString(" · ")) }
                    append(" · ")
                    append(statsLine(node))
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim),
            )
            // Line 2, the status line (D-087, D-123): what TBxDM did with it, in words, one glyph each.
            // Each piece wraps whole, never cut; a missing copy's words open Relink.
            val parts = RowStatus.parts(row)
            if (parts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // A saved label opens "Where it is" (D-131); a not-found one opens Relink.
                parts.forEach { p -> StatusPiece(p, dim, when { p.relink -> onRelink; p.lead is RowStatus.Lead.Storage -> onWhere; else -> null }) }
            }
            // Line 3 (D-142): with clean names, a file's name on disk, so the clean name never hides it. It wraps.
            if (node is Node.File && shown?.cleaned == true) Text(
                (if (row.savedFiles > 0) "saved: " else "saves as: ") + node.name,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The right edge holds only the row's action (D-123): ⊕, filled when partly queued or saved (D-128), or ⊖.
        QuickAdd(RowStatus.action(row), onClick = onQuick)
    }
}

/** One piece of the status line with its leading glyph (spec 14-ui-conventions.md, Glyphs). */
@Composable
private fun StatusPiece(p: RowStatus.Part, dim: Float, onClick: (() -> Unit)?) {
    val color = when {
        p.problem -> MaterialTheme.colorScheme.error
        // Not found is the catalog's status, not an error (D-131).
        p.notFound -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary.copy(alpha = dim)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = if (onClick != null) Modifier.clip(MaterialTheme.shapes.small).heightIn(min = 32.dp).clickable(onClickLabel = if (p.relink) "Relink" else "Where it is", onClick = onClick) else Modifier,
    ) {
        when (val lead = p.lead) {
            is RowStatus.Lead.Storage -> app.softfog.tbdm.ui.common.StorageGlyph(lead.kinds, lead.away, Modifier.padding(end = 4.dp), size = 14.dp)
            RowStatus.Lead.NotFound -> Icon(painterResource(R.drawable.ic_help_outline), contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(end = 4.dp).size(14.dp))
            is RowStatus.Lead.Watched -> Icon(
                painterResource(if (lead.all) R.drawable.ic_visibility else R.drawable.ic_visibility_outline),
                contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim),
                modifier = Modifier.padding(end = 4.dp).size(14.dp),
            )
            RowStatus.Lead.Staged -> Icon(painterResource(R.drawable.ic_cloud_upload), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 4.dp).size(14.dp))
            null -> Unit
        }
        Text(
            p.text + if (onClick != null) " ›" else "",
            style = MaterialTheme.typography.bodySmall, softWrap = false,
            color = if (p.lead is RowStatus.Lead.Watched || p.lead == RowStatus.Lead.Staged) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim) else color,
        )
    }
}

/**
 * ⊕ turns into ⊖ with a quarter turn and a crossfade (D-055). A partly queued or saved item shows
 * ⊕ as a filled disc in the primary colour (D-123, D-128), so line 2's "of N" counts and the action
 * read together, and it stands out from the plain ⊕ by shape, not only by colour.
 */
@Composable
private fun QuickAdd(action: RowStatus.Action, onClick: () -> Unit) {
    val queued = action == RowStatus.Action.Remove
    val turn by androidx.compose.animation.core.animateFloatAsState(if (queued) 90f else 0f, label = "quickAddTurn")
    IconButton(onClick = onClick) {
        androidx.compose.animation.Crossfade(queued, label = "quickAdd") { q ->
            Icon(
                painterResource(
                    when {
                        q -> R.drawable.ic_remove_circle
                        // Partly queued or saved: a filled disc, so shape and colour both differ from the plain ⊕ (D-128).
                        action == RowStatus.Action.AddPartial -> R.drawable.ic_add_circle_filled
                        else -> R.drawable.ic_add_circle
                    },
                ),
                contentDescription = when (action) {
                    RowStatus.Action.Remove -> "Remove from queue"
                    RowStatus.Action.AddPartial -> "Add the rest to the queue"
                    RowStatus.Action.Add -> "Add to queue"
                },
                tint = if (action == RowStatus.Action.Add) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                modifier = Modifier.graphicsLayer { rotationZ = turn },
            )
        }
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

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun InfoPane(node: Node, vm: LibraryViewModel, defaultDestination: String, rules: List<DestinationRuleEntity>, watchedKeys: Set<String>, compact: Boolean = false) {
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
    // The show folder inside Shows/ (D-137): stored, or detected while nothing has downloaded yet.
    val showFolders by vm.showFolders.collectAsStateWithLifecycle()
    val showRules by vm.showRules.collectAsStateWithLifecycle()
    val showInfo by produceState<LibraryViewModel.ShowInfo?>(null, node.owningTorrentId, categories, showFolders, showRules, autoSort) {
        value = vm.showInfo(node.owningTorrentId)
    }
    var pickingShow by remember(node.key) { mutableStateOf(false) }
    var collecting by remember(node.key) { mutableStateOf(false) }
    val inShows = category == Category.Shows
    // Copy sort diagnostics (D-127): from the Sort into dialog and the sorting group's long press.
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val copySortDiagnostics: () -> Unit = {
        scope.launch {
            val text = vm.sortDiagnostics(node.owningTorrentId, node.path.substringBefore('/'))
            app.softfog.tbdm.ui.common.Copy.text(context, "TBxDM sort diagnostics", text, "the sort diagnostics: paste them into the chat about auto-sorting")
        }
    }
    // Watched acts on the selection (D-121): while files under this item are selected, only
    // those are marked or cleared, and the toggle says how many.
    val files = remember(node) { TreeBuilder.filesUnder(node) }
    val selectedKeys by vm.selected.collectAsStateWithLifecycle()
    val chosen = remember(files, selectedKeys) { files.filter { it.key in selectedKeys } }
    val target = chosen.ifEmpty { files }
    val allWatched = target.isNotEmpty() && target.all { it.key in watchedKeys }
    val which = if (chosen.isEmpty()) "" else " (${chosen.size} selected)"
    val toggleWatched = { if (allWatched) vm.saved.clearWatched(target) else vm.saved.markWatched(target) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = if (compact) 0.dp else 8.dp).let { if (compact) it.padding(bottom = 8.dp) else it }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val torboxAdded by vm.manage.torboxAddedAt.collectAsStateWithLifecycle()
        if (!compact) Text(infoLine(node, torboxAdded[node.owningTorrentId]), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Where it goes, as one breadcrumb (D-123): storage and base folder (tap: destination),
        // sorting folder (tap: Sort into), then TorBox's own names. A long press on any group shows
        // the full path with Copy; a tap on TorBox's names does too, as there is nothing to change.
        val endpoints by vm.saved.endpoints.collectAsStateWithLifecycle()
        val mounted by vm.saved.mounted.collectAsStateWithLifecycle()
        val showReason = Breadcrumb.showReason(showInfo?.stored, showFolders, showInfo?.started ?: true)
        val crumbs = Breadcrumb.of(
            base = resolved.base,
            sortFolder = category.folder,
            itemPath = node.path,
            storageName = { id -> endpoints.firstOrNull { it.volumeId == id }?.name },
            destinationCaption = destinationSource(resolved.from.takeUnless { resolved.isDefault(defaultDestination) }, own != null),
            sortCaption = categoryCaption(info?.first, autoSort),
            sortLocked = info?.first?.source == app.softfog.tbdm.data.LibraryRepository.SOURCE_AUTO,
            sortable = info != null,
            primaryRoot = app.softfog.tbdm.storage.SafBackend.primaryRoot.path,
            show = if (inShows && showInfo != null) showInfo?.place?.folder?.split('/').orEmpty() else null,
            showCaption = showReason.first,
            showEmpty = showReason.second,
            showLocked = showInfo?.stored?.showSource == app.softfog.tbdm.data.ShowFolders.SOURCE_AUTO,
            flat = inShows && showInfo?.place?.flat == true,
            tidied = showInfo?.below?.let { b -> if (node is Node.File) b[node.path] else Breadcrumb.commonFolder(files.mapNotNull { b[it.path] }) },
            retold = showInfo?.retold == true,
        )
        val storageAway = app.softfog.tbdm.data.SavedPaths.locate(resolved.base, app.softfog.tbdm.storage.SafBackend.primaryRoot.path)
            ?.volumeId?.let { it != app.softfog.tbdm.data.SavedPaths.PRIMARY && it !in mounted } ?: false
        val open: (Breadcrumb.Kind) -> Unit = { kind ->
            when (kind) {
                Breadcrumb.Kind.Destination -> picking = true
                Breadcrumb.Kind.Sorting -> pickingCategory = true
                Breadcrumb.Kind.Show -> pickingShow = true
                Breadcrumb.Kind.TorBox -> Unit
            }
        }
        if (compact) Row(verticalAlignment = Alignment.CenterVertically) {
            // Peek (D-132): the destination and sorting pills, without captions or TorBox's names, then Watched.
            Box(Modifier.weight(1f)) {
                BreadcrumbLine(crumbs.copy(groups = crumbs.groups.filter { it.kind != Breadcrumb.Kind.TorBox }), storageAway, onCopySortDiagnostics = copySortDiagnostics.takeIf { info != null }, onOpen = open, captions = false)
            }
            app.softfog.tbdm.ui.common.TooltipToggle(
                if (allWatched) R.drawable.ic_visibility else R.drawable.ic_visibility_outline,
                (if (allWatched) "Clear watched" else "Mark watched") + which, checked = allWatched, onCheckedChange = { toggleWatched() },
            )
        } else BreadcrumbLine(crumbs, storageAway, onCopySortDiagnostics = copySortDiagnostics.takeIf { info != null }, onOpen = open)
        if (picking) DestinationDialog(node, resolved.base, hasOwnRule = own != null, vm = vm, onDismiss = { picking = false })
        if (pickingCategory) CategoryDialog(
            torrentName = node.path.substringBefore('/'),
            current = category,
            detected = info?.second,
            onPick = { c -> pickingCategory = false; vm.chooseCategory(node.owningTorrentId, node.path.substringBefore('/'), c) },
            onCopyDiagnostics = copySortDiagnostics,
            onDismiss = { pickingCategory = false },
        )
        if (pickingShow) ShowFolderDialog(
            torrentName = node.path.substringBefore('/'),
            current = showInfo?.place?.folder ?: "",
            userSet = showInfo?.stored?.showSource == app.softfog.tbdm.data.ShowFolders.SOURCE_USER,
            onCollect = { pickingShow = false; collecting = true },
            onChoose = { c -> pickingShow = false; vm.chooseShow(listOf(node.owningTorrentId), c) },
            onDismiss = { pickingShow = false },
        )
        if (collecting) CollectShowDialog(vm, listOf(node.owningTorrentId), onDismiss = { collecting = false })
        // Expanded (D-132): one toolbar of icon actions with tooltips, instead of wrapping chips.
        if (!compact) Row(verticalAlignment = Alignment.CenterVertically) {
            // Watched (D-063): set or cleared here and from the selection bar; never asked on completion.
            app.softfog.tbdm.ui.common.TooltipToggle(
                if (allWatched) R.drawable.ic_visibility else R.drawable.ic_visibility_outline,
                (if (allWatched) "Clear watched" else "Mark watched") + which, checked = allWatched, onCheckedChange = { toggleWatched() },
            )
            if (node !is Node.File) {
                IconAction(R.drawable.ic_unfold_more, "Expand all below", onClick = { vm.expandAllBelow(node) })
                IconAction(R.drawable.ic_unfold_less, "Collapse all below", onClick = { vm.collapseAllBelow(node) })
            }
            // Copy magnet link / Copy hash: to add the torrent elsewhere, such as in another account.
            if (node is Node.Torrent) Box {
                var copying by remember(node.key) { mutableStateOf(false) }
                val torrents by vm.torrents.collectAsStateWithLifecycle()
                val torrent = remember(torrents, node.id) { torrents.orEmpty().filter { it.id == node.id } }
                IconAction(R.drawable.ic_content_copy, "Copy magnet link or hash", onClick = { copying = true })
                DropdownMenu(expanded = copying, onDismissRequest = { copying = false }) {
                    CopyTorrentItems(vm, torrent, onDone = { copying = false })
                }
            }
            // Restore original names: only while something of the torrent is tidied or renamed.
            if (node is Node.Torrent && showInfo?.retold == true) IconAction(R.drawable.ic_undo, "Restore original names…", onClick = { vm.restoreNames(node.id) })
            // Remove from TorBox (D-097): asks first, with Keep a copy in Archive ticked.
            if (node is Node.Torrent) IconAction(R.drawable.ic_delete, "Remove from TorBox…", onClick = { vm.askRemoveTorrents(listOf(node.id)) })
            if (which.isNotEmpty()) Text("Watched acts on$which", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/**
 * The sorting group's caption under the breadcrumb (D-130): "auto" (detected; with a lock once the
 * first download fixed it), "set" (you picked another folder), "kept" (downloaded before
 * auto-sorting) or "off".
 */
private fun categoryCaption(stored: TorrentCategoryEntity?, autoSort: Boolean): String = when (stored?.source) {
    null -> if (autoSort) "auto" else "off"
    app.softfog.tbdm.data.LibraryRepository.SOURCE_USER -> "set"
    app.softfog.tbdm.data.LibraryRepository.SOURCE_KEPT -> "kept"
    else -> "auto"
}

/** One height for every breadcrumb pill: labelLarge's 20 sp line plus 4 dp above and below. */
private val BREADCRUMB_PILL_HEIGHT = 28.dp


/**
 * The breadcrumb (D-123): each group a tonal pill of its pieces joined by ›, a caption under it.
 * Groups wrap as whole units. Tap opens the group's dialog ([onOpen]); a long press, or a tap on
 * TorBox's names, shows the full path with Copy. Nothing is copied without the Copy tap.
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BreadcrumbLine(crumbs: Breadcrumb.Crumbs, storageAway: Boolean, onCopySortDiagnostics: (() -> Unit)?, onOpen: (Breadcrumb.Kind) -> Unit, captions: Boolean = true) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var popup by remember(crumbs.fullPath) { mutableStateOf<Breadcrumb.Kind?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        crumbs.groups.forEachIndexed { i, g ->
            if (i > 0) Text("›", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Box {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.Surface(
                        color = if (g.kind == Breadcrumb.Kind.TorBox) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.clip(MaterialTheme.shapes.small).combinedClickable(
                            onClickLabel = when (g.kind) { Breadcrumb.Kind.Destination -> "Change where it saves"; Breadcrumb.Kind.Sorting -> "Change the sorting folder"; Breadcrumb.Kind.Show -> "Change the show folder"; Breadcrumb.Kind.TorBox -> "Show the full path" },
                            onClick = { if (g.kind == Breadcrumb.Kind.TorBox) popup = g.kind else onOpen(g.kind) },
                            onLongClick = { popup = g.kind },
                        ),
                    ) {
                        // Every pill the same height (D-137 review): an icon-only pill (internal storage at ⌂) was
                        // shorter than a text one; the minimum fits one line of labelLarge.
                        Row(Modifier.heightIn(min = BREADCRUMB_PILL_HEIGHT).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val ink = if (g.kind == Breadcrumb.Kind.TorBox) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSecondaryContainer
                            if (g.kind == Breadcrumb.Kind.Destination) app.softfog.tbdm.ui.common.StorageGlyph(crumbs.storage.bit, storageAway, Modifier.padding(end = 4.dp), size = 14.dp)
                            if (g.home) {
                                // A storage's torbox folder (D-130): its name (cards only), ⌂, then what is below it.
                                val (storageName, below) = if (crumbs.storage == app.softfog.tbdm.data.StorageKind.Internal) null to g.pieces else g.pieces.firstOrNull() to g.pieces.drop(1)
                                storageName?.let { Text("$it ", style = MaterialTheme.typography.labelLarge, color = ink) }
                                Icon(painterResource(R.drawable.ic_home), contentDescription = "torbox folder", tint = ink, modifier = Modifier.size(16.dp))
                                if (below.isNotEmpty()) Text(" › " + below.joinToString(" › "), style = MaterialTheme.typography.labelLarge, color = ink)
                            } else Text(
                                g.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = ink,
                            )
                        }
                    }
                    if (captions) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(g.caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (g.locked) Icon(painterResource(R.drawable.ic_lock), contentDescription = "fixed at the first download", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp).size(11.dp))
                    }
                }
                DropdownMenu(expanded = popup == g.kind, onDismissRequest = { popup = null }) {
                    Text(crumbs.fullPath, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).then(Modifier.widthIn(max = 320.dp)))
                    DropdownMenuItem(
                        text = { Text("Copy path") },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_content_paste), contentDescription = null) },
                        onClick = { app.softfog.tbdm.ui.common.Copy.text(context, "Path", crumbs.fullPath, "the path"); popup = null },
                    )
                    if (g.kind == Breadcrumb.Kind.Sorting && onCopySortDiagnostics != null) DropdownMenuItem(
                        text = { Text("Copy sort diagnostics") },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_content_paste), contentDescription = null) },
                        onClick = { onCopySortDiagnostics(); popup = null },
                    )
                }
            }
        }
    }
}

/** Choose a torrent's sorting folder (D-066): one tap picks, the detected one is marked. */
@Composable
private fun CategoryDialog(torrentName: String, current: Category, detected: Category?, onPick: (Category) -> Unit, onCopyDiagnostics: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sort into") },
        text = {
            Column {
                Text(torrentName, style = MaterialTheme.typography.bodySmall)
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
        // Wrong guess? Copy diagnostics (D-127) puts what the rules measured on the clipboard.
        confirmButton = { androidx.compose.material3.TextButton(onClick = onCopyDiagnostics) { Text("Copy diagnostics") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "default", "set here" or "set on Season 1" for the info panel; at the default's path it is "default" (D-130). */
private fun destinationSource(from: String?, here: Boolean): String = when {
    from == null -> "default"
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

package app.softfog.tbdm.ui.saved

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import app.softfog.tbdm.ui.common.offerUndo
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.EndpointEntity
import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.data.SavedPaths
import app.softfog.tbdm.data.SavedState
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.ui.common.IconAction
import app.softfog.tbdm.ui.tree.AppNavBar
import app.softfog.tbdm.ui.tree.Dest
import app.softfog.tbdm.ui.tree.DownloadStrip
import app.softfog.tbdm.ui.tree.LibraryViewModel
import app.softfog.tbdm.ui.tree.NaturalOrder
import app.softfog.tbdm.ui.tree.rememberDownloadStarter

/**
 * Saved (D-063, spec 16-saved.md): where every offline copy is. Storage places ("endpoints") as
 * sections, the ones this device can see first, each listing torrents with their saved files and
 * states (here, away, missing). Actions: relink a missing file, forget records (never files),
 * rename, add or remove places.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedScreen(vm: LibraryViewModel, destination: String, onNavigate: (Dest) -> Unit, onOpenLog: () -> Unit) {
    val ctl = vm.saved
    val endpoints by ctl.endpoints.collectAsStateWithLifecycle()
    val records by ctl.records.collectAsStateWithLifecycle()
    val states by ctl.states.collectAsStateWithLifecycle()
    val mounted by ctl.mounted.collectAsStateWithLifecycle()
    val checking by ctl.checking.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val startDownloads = rememberDownloadStarter(vm, snackbar)
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(vm) {
        vm.undoable.collect { u ->
            snackbar.offerUndo(u.text, u.undo)
        }
    }
    // Opening the view checks again: a card may have gone in or out since.
    LaunchedEffect(Unit) { ctl.recheck() }

    val selected = remember { mutableStateMapOf<String, SavedFileEntity>() }
    val open = app.softfog.tbdm.ui.common.rememberSavedFolds()
    var addDevice by remember { mutableStateOf(false) }
    var placeMenu by remember { mutableStateOf<EndpointEntity?>(null) }
    var renaming by remember { mutableStateOf<EndpointEntity?>(null) }
    var removing by remember { mutableStateOf<EndpointEntity?>(null) }
    // The details sheet (D-143): a tap on a file row while nothing is selected.
    var details by remember { mutableStateOf<SavedFileEntity?>(null) }
    val shareContext = androidx.compose.ui.platform.LocalContext.current
    // An attached session's copies are on its host (D-143): open them there.
    val remotePeer = vm.remote?.peer?.collectAsStateWithLifecycle()
    val remoteHost = remotePeer?.value?.display
    // Names (D-147): the Library's Clean · Raw choice and templates (D-133) apply here too.
    val viewPrefs = (shareContext.applicationContext as app.softfog.tbdm.TbdmApp).graph.viewPrefs
    val cleanNames by viewPrefs.cleanNames.collectAsStateWithLifecycle()
    val nameTemplates by viewPrefs.templates.collectAsStateWithLifecycle()
    if (selected.isNotEmpty()) BackHandler { selected.clear() }

    // The filter (D-121): the Library's fzf syntax over each file's TorBox path. While it is set,
    // only matching files show, their torrents open, and torrents follow their best match.
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // Opened from the Library's "Where it is" (D-131): start filtered to that item.
    val handed by vm.savedQuery.collectAsStateWithLifecycle()
    LaunchedEffect(handed) { vm.takeSavedQuery()?.let { query = it } }
    var help by remember { mutableStateOf(false) }
    val ranks = remember(records, query) { SavedFilter.ranks(records, query) }
    val shownRecords = remember(records, ranks) { if (ranks == null) records else records.filter { SavedPaths.recordKey(it) in ranks } }
    val byPlace = remember(shownRecords) { shownRecords.groupBy { it.endpointId } }
    // Places attached now first, then cards that are out, then other devices; within each, the
    // best match first while filtering, else A to Z (D-125).
    val places = remember(endpoints, mounted, byPlace, ranks) { SavedFilter.orderPlaces(endpoints, mounted.keys, byPlace, ranks) }

    Scaffold(
        topBar = {
            Column {
            TopAppBar(
                navigationIcon = { app.softfog.tbdm.ui.remote.DrawerButton() },
                title = {
                    Column {
                        Text("Saved")
                        Text(
                            "${records.size} files · ${formatBytes(records.sumOf { it.size })} · ${endpoints.size} place(s)",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                },
                actions = {
                    // Expand all / Collapse all (D-119) is in the reach bar at the bottom (D-126).
                    if (checking) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                    } else {
                        IconAction(R.drawable.ic_refresh, "Check again", onClick = ctl::recheck)
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconAction(R.drawable.ic_more_vert, "More options", onClick = { menu = true })
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Add another device") }, onClick = { menu = false; addDevice = true })
                        }
                    }
                },
            )
            app.softfog.tbdm.ui.common.OfflineBanner()
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, modifier = Modifier.imePadding()) {
                Column(Modifier.fillMaxWidth()) {
                    // The reach bar (D-126): the filter and Expand all, in thumb reach; it rides up above the keyboard.
                    androidx.compose.material3.TextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Filter (fzf syntax)") },
                        singleLine = true,
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                        supportingText = ranks?.let { r -> { Text("${r.size} matching files · selecting affects only these") } },
                        trailingIcon = {
                            Row {
                                if (query.isNotEmpty()) IconAction(R.drawable.ic_close, "Clear filter", onClick = { query = "" })
                                IconAction(R.drawable.ic_help_outline, "Filter syntax help", onClick = { help = true })
                                // Expand all / Collapse all (D-119): every torrent under every place.
                                if (records.isNotEmpty()) app.softfog.tbdm.ui.common.ExpandAllAction(
                                    shownRecords.any { open["t:${it.endpointId}:${it.torrentKey}"] ?: (ranks != null) },
                                    onExpandAll = { records.forEach { open["t:${it.endpointId}:${it.torrentKey}"] = true } },
                                    onCollapseAll = { records.forEach { open["t:${it.endpointId}:${it.torrentKey}"] = false } },
                                )
                            }
                        },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            autoCorrectEnabled = false, imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                        ),
                        // The search bar shape (D-125), in the reach bar (D-126).
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                        colors = androidx.compose.material3.TextFieldDefaults.colors(
                            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            disabledIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    if (help) app.softfog.tbdm.ui.tree.FilterHelpSheet(onTry = { query = it; help = false }, onDismiss = { help = false })
                    if (selected.isNotEmpty()) SavedSelectionBar(
                        count = selected.size,
                        bytes = selected.values.sumOf { it.size },
                        onClear = { selected.clear() },
                        onForget = { ctl.forget(selected.values.toList()); selected.clear() },
                        // Share (D-143): the selected copies that are here, on this device.
                        onShare = if (vm.remote != null) null else ({
                            val here = selected.values.filter { states[SavedPaths.recordKey(it)] == SavedState.Here }.mapNotNull { r ->
                                endpoints.firstOrNull { it.id == r.endpointId }?.volumeId?.let { mounted[it]?.root }?.let { java.io.File(it, r.relPath) }
                            }
                            app.softfog.tbdm.storage.OpenFile.share(shareContext, here)
                        }),
                    )
                    DownloadStrip(vm, onStart = startDownloads, onOpenQueue = { onNavigate(Dest.Transfers) }, onOpenLog = onOpenLog)
                    // The footer line with the version, as on every core view (D-146).
                    app.softfog.tbdm.ui.common.FooterLine("${records.size} files · ${formatBytes(records.sumOf { it.size })}")
                    AppNavBar(Dest.Saved, queue.count { it.job.pending }, onNavigate)
                }
            }
        },
        snackbarHost = { app.softfog.tbdm.ui.common.TbSnackbarHost(snackbar) },
    ) { padding ->
        // The scrub handle (D-125), as in the Library, for long lists of places and torrents.
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        Box(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            item(key = "intro") {
                Text(
                    "Where your offline copies are. Mark where files live so you know what's available without downloading again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (records.isEmpty()) item(key = "empty") {
                Text(
                    "Nothing saved yet. Files you download, and files TBxDM finds already at their destination, show up here. " +
                        "For copies made elsewhere, select files in the Library and choose ⋮ → Saved on….",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
            if (ranks != null && shownRecords.isEmpty() && records.isNotEmpty()) item(key = "nomatch") {
                Text("No saved file matches the filter.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
            }
            places.forEach { e ->
                val recs = byPlace[e.id].orEmpty()
                // While filtering, a place without a match is left out.
                if (ranks != null && recs.isEmpty()) return@forEach
                val missing = recs.count { states[SavedPaths.recordKey(it)] == SavedState.Missing }
                // A place folds away with everything under it (D-144); open at first, and kept like the torrents' folds.
                val pKey = "p:${e.id}"
                val placeOpen = open[pKey] ?: true
                item(key = pKey) {
                    PlaceHeader(e, placeKind(e, mounted.keys), recs.size, recs.sumOf { it.size }, missing, placeOpen,
                        onClick = { open[pKey] = !placeOpen }, onMenu = { placeMenu = e })
                }
                if (!placeOpen) { item(key = "d:${e.id}") { HorizontalDivider() }; return@forEach }
                // Torrents of this place, by name, each collapsible (closed at first).
                val grouped = recs.groupBy { it.torrentKey }.values
                    .map { list -> SavedNames.torrentRaw(list) to list }
                val torrents = if (ranks == null) grouped.sortedWith(compareBy(NaturalOrder) { it.first })
                else grouped.sortedBy { SavedFilter.best(it.second, ranks) }
                torrents.forEach { (name, files) ->
                    val tKey = "t:${e.id}:${files.first().torrentKey}"
                    // The folder line (D-140): the folder most of this torrent's files are in; a file elsewhere shows its own.
                    val folderOf = { r: SavedFileEntity -> r.relPath.substringBeforeLast('/', "") }
                    val groupFolder = files.groupingBy(folderOf).eachCount().maxByOrNull { it.value }?.key.orEmpty()
                    val kind = app.softfog.tbdm.data.StorageKind.of(e)
                    val isOpen = open[tKey] ?: (ranks != null)
                    val tMissing = files.count { states[SavedPaths.recordKey(it)] == SavedState.Missing }
                    val shownTorrent = SavedNames.torrent(name, cleanNames, nameTemplates)
                    item(key = tKey) {
                        TorrentLine(shownTorrent, files.size, files.sumOf { it.size }, tMissing, isOpen, allSelected = files.all { SavedPaths.recordKey(it) in selected },
                            folder = app.softfog.tbdm.ui.tree.LocationLine.relative(kind, null, groupFolder) to "${e.name}: /$groupFolder",
                            onTap = {
                                if (selected.isNotEmpty()) { toggleAll(selected, files) } else { open[tKey] = !isOpen }
                            },
                            onLongPress = { toggleAll(selected, files) },
                        )
                    }
                    val ordered = if (ranks == null) files.sortedWith(compareBy(NaturalOrder) { it.path })
                    else files.sortedBy { ranks[SavedPaths.recordKey(it)] }
                    if (isOpen) items(ordered, key = { "r:${SavedPaths.recordKey(it)}" }) { r ->
                        val k = SavedPaths.recordKey(r)
                        RecordLine(r, SavedNames.file(r, name, cleanNames, nameTemplates), states[k], e.name, k in selected,
                            folder = folderOf(r).takeIf { it != groupFolder }?.let { f -> app.softfog.tbdm.ui.tree.LocationLine.relative(kind, null, f) to "${e.name}: /$f" },
                            onTap = { if (selected.isNotEmpty()) toggle(selected, r) else details = r },
                            onLongPress = { toggle(selected, r) },
                            onRelink = { ctl.openRelink(r) },
                        )
                    }
                }
                item(key = "d:${e.id}") { HorizontalDivider() }
            }
        }
        app.softfog.tbdm.ui.common.ScrubHandle(listState, labelFor = { null }, modifier = Modifier.align(Alignment.TopEnd))
        }
    }

    SavedDialogs(ctl, destination, onDownloadAgain = vm::downloadAgain)
    details?.let { r ->
        val ep = endpoints.firstOrNull { it.id == r.endpointId }
        SavedDetailsSheet(
            r, ep, states[SavedPaths.recordKey(r)], ep?.volumeId?.let { mounted[it]?.root },
            remoteHost = remoteHost,
            onRelink = { ctl.openRelink(r) }, onForget = { ctl.forget(listOf(r)) }, onDismiss = { details = null },
        )
    }
    if (addDevice) NameDialog(
        title = "Add another device",
        text = "A tablet, phone or computer that holds copies TBxDM can't see. Files marked as saved there show as away, which is expected.",
        initial = "",
        onSave = { ctl.addDevice(it); addDevice = false },
        onDismiss = { addDevice = false },
    )
    placeMenu?.let { e ->
        AlertDialog(
            onDismissRequest = { placeMenu = null },
            title = { Text(e.name) },
            text = {
                Text(
                    when {
                        e.volumeId == null -> "Another device. TBxDM never sees its files, so they always show as away."
                        else -> "Storage volume ${e.volumeId} · ${placeKind(e, mounted.keys)}" +
                            (mounted[e.volumeId]?.root?.let { " at ${it.path}" } ?: "")
                    },
                )
            },
            confirmButton = { TextButton(onClick = { renaming = e; placeMenu = null }) { Text("Rename") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { removing = e; placeMenu = null }) { Text("Remove…") }
                    TextButton(onClick = { placeMenu = null }) { Text("Close") }
                }
            },
        )
    }
    renaming?.let { e ->
        NameDialog(title = "Rename", text = null, initial = e.name, onSave = { ctl.rename(e, it); renaming = null }, onDismiss = { renaming = null })
    }
    removing?.let { e ->
        val n = byPlace[e.id].orEmpty().size
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${e.name}?") },
            text = { Text("Its $n saved record(s) go too. No file is deleted. If TBxDM sees this storage again, it comes back under a new name.") },
            confirmButton = { TextButton(onClick = { ctl.removeEndpoint(e); removing = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

private fun toggle(selected: MutableMap<String, SavedFileEntity>, r: SavedFileEntity) {
    val k = SavedPaths.recordKey(r)
    if (selected.remove(k) == null) selected[k] = r
}

private fun toggleAll(selected: MutableMap<String, SavedFileEntity>, files: List<SavedFileEntity>) {
    val all = files.all { SavedPaths.recordKey(it) in selected }
    files.forEach { r -> val k = SavedPaths.recordKey(r); if (all) selected.remove(k) else selected[k] = r }
}

@Composable
private fun PlaceHeader(
    e: EndpointEntity, kind: String, files: Int, bytes: Long, missing: Int, open: Boolean, onClick: () -> Unit, onMenu: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick, onClickLabel = if (open) "Collapse" else "Expand")
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The same chevron as the torrent rows (D-144): a tap anywhere on the header folds it.
        Icon(
            painterResource(if (open) R.drawable.ic_expand_more else R.drawable.ic_chevron_right),
            contentDescription = if (open) "Collapse" else "Expand", tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp),
        )
        // The place's storage glyph (D-123): solid while attached, hollow when not (D-131).
        app.softfog.tbdm.ui.common.StorageGlyph(app.softfog.tbdm.data.StorageKind.of(e).bit, away = kind != PLACE_ATTACHED, size = 24.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(e.name, style = MaterialTheme.typography.titleSmall)
            Text(
                "$kind · $files files · ${formatBytes(bytes)}" + if (missing > 0) " · $missing not found" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (missing > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Rename / Remove… moved here from the header's tap (D-144).
        app.softfog.tbdm.ui.common.IconAction(R.drawable.ic_more_vert, "Place options", onClick = onMenu)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TorrentLine(
    shown: app.softfog.tbdm.ui.names.ShownName, files: Int, bytes: Long, missing: Int, open: Boolean, allSelected: Boolean, onTap: () -> Unit, onLongPress: () -> Unit,
    folder: Pair<app.softfog.tbdm.ui.tree.LocationLine.Short, String>? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .background(if (allSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(start = 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(if (open) R.drawable.ic_expand_more else R.drawable.ic_chevron_right),
                contentDescription = if (open) "Collapse" else "Expand", tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(shown.name, style = MaterialTheme.typography.titleSmall)
            Text(
                withBadges(shown.badges, "$files files · ${formatBytes(bytes)}" + if (missing > 0) " · not found: $missing" else ""),
                style = MaterialTheme.typography.bodySmall,
                color = if (missing > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Where its files are (D-140); the place's header already names the storage.
            folder?.let { (short, full) -> app.softfog.tbdm.ui.tree.PathLineText(short, full, glyph = false) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordLine(
    r: SavedFileEntity, name: SavedNames.File, state: SavedState?, place: String, selected: Boolean, onTap: () -> Unit, onLongPress: () -> Unit, onRelink: () -> Unit,
    folder: Pair<app.softfog.tbdm.ui.tree.LocationLine.Short, String>? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(start = 44.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(name.shown.name, style = MaterialTheme.typography.bodyMedium)
            Text(
                withBadges(name.shown.badges, listOfNotNull(
                    formatBytes(r.size),
                    when (state) {
                        SavedState.Here -> "found"
                        SavedState.Away -> "on $place"
                        SavedState.Missing -> "not found"
                        null -> "checking…"
                    },
                    when (r.source) { "found" -> "found on disk"; "marked" -> "marked by you"; else -> null },
                ).joinToString(" · ")),
                style = MaterialTheme.typography.bodySmall,
                color = if (state == SavedState.Missing) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Its name on disk when the row shows another (a clean name or a smart rename, D-147). It wraps.
            name.onDisk?.let { Text("saved: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // Only when it isn't in its torrent's folder (moved or relinked, D-140).
            folder?.let { (short, full) -> app.softfog.tbdm.ui.tree.PathLineText(short, full, glyph = false) }
        }
        // The right edge holds an action only (D-125): relink when not found, a status, not an
        // error (D-131). Attached or not is on the status line and in the place's header glyph.
        if (state == SavedState.Missing) IconButton(onClick = onRelink) {
            Icon(painterResource(R.drawable.ic_help_outline), contentDescription = "Not found: relink or forget", tint = MaterialTheme.colorScheme.tertiary)
        }
    }
}

/** Line 1 as in the Library (D-133): the facts a clean name left out, in onSurface, then the row's own facts. */
@Composable
private fun withBadges(badges: List<String>, rest: String): androidx.compose.ui.text.AnnotatedString =
    if (badges.isEmpty()) androidx.compose.ui.text.AnnotatedString(rest) else androidx.compose.ui.text.buildAnnotatedString {
        withStyle(androidx.compose.ui.text.SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)) { append(badges.joinToString(" · ")) }
        append(" · ")
        append(rest)
    }

/** While records are selected: × clear, count and size, Forget (records only; Undo). */
@Composable
private fun SavedSelectionBar(count: Int, bytes: Long, onClear: () -> Unit, onForget: () -> Unit, onShare: (() -> Unit)? = null) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconAction(R.drawable.ic_close, "Clear selection", onClick = onClear)
            Text(
                "$count selected · ${formatBytes(bytes)}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            if (onShare != null) TextButton(onClick = onShare) { Text("Share") }
            TextButton(onClick = onForget) { Text("Forget") }
        }
    }
}

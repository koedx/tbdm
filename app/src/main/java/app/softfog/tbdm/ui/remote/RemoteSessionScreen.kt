@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.softfog.tbdm.ui.remote

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.JobState
import app.softfog.tbdm.download.RateLimiter
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.download.formatDuration
import app.softfog.tbdm.filter.Query
import app.softfog.tbdm.log.LogLevel
import app.softfog.tbdm.remote.ConnState
import app.softfog.tbdm.remote.FileRow
import app.softfog.tbdm.remote.Op
import app.softfog.tbdm.remote.Pairing
import app.softfog.tbdm.remote.RemoteClient
import app.softfog.tbdm.remote.RemoteJob
import app.softfog.tbdm.remote.RemoteRun
import app.softfog.tbdm.remote.Reply
import app.softfog.tbdm.remote.TorrentRow
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.ui.common.IconAction
import app.softfog.tbdm.ui.log.display
import kotlinx.coroutines.launch

private enum class RTab(val label: String, val icon: Int) {
    Transfers("Transfers", R.drawable.ic_transfers),
    Library("Library", R.drawable.ic_library),
    Diagnostics("Diagnostics", R.drawable.ic_info),
}

/**
 * An attached session (spec 18-sessions.md, Remote session screen; D-077): the host's Transfers,
 * Library and Diagnostics, under a strip that always names the host and the connection state.
 */
@Composable
fun RemoteSessionScreen(client: RemoteClient, onDisconnect: () -> Unit) {
    val peer by client.peer.collectAsStateWithLifecycle()
    val state by client.state.collectAsStateWithLifecycle()
    val info by client.info.collectAsStateWithLifecycle()
    val receivedAt by client.receivedAt.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(RTab.Transfers) }
    var speed by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    LaunchedEffect(client) { client.notices.collect { snackbar.showSnackbar(it) } }

    /** Runs a request; a failure or message shows in the snackbar; a question from the host asks first. */
    val act: (suspend () -> Reply, (suspend () -> Reply)?) -> Unit = { send, confirmed ->
        scope.launch {
            val r = send()
            when {
                r.ask != null && confirmed != null -> {
                    val go: () -> Unit = { scope.launch { val c = confirmed(); c.message?.let { snackbar.showSnackbar(it) } } }
                    ask = r.ask to go
                }
                r.message != null -> snackbar.showSnackbar(r.message)
                !r.ok -> snackbar.showSnackbar("Didn't work")
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = { DrawerButton() },
                    title = {
                        Column {
                            Text(peer.display, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Owner · ${peer.address}" + (info?.account?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    actions = {
                        // The host's battery saver (D-102): the same icon as on the host itself.
                        val saver = info?.saver == true
                        IconAction(
                            if (saver) R.drawable.ic_battery_saver else R.drawable.ic_battery_outline,
                            if (saver) "Battery saver is on on the host (tap to turn off)" else "Battery saver is off on the host (tap to turn on)",
                            onClick = { act({ client.op(Op.SAVER, text = if (saver) "off" else "on") }, null) },
                        )
                        IconAction(R.drawable.ic_refresh, "Reconnect", onClick = client::reconnect)
                        // Settings last (D-108); here it shows the host's session settings (D-109).
                        val openSettings = app.softfog.tbdm.ui.settings.LocalOpenSettings.current
                        OverflowMenu(listOfNotNull("Speed limit…" to { speed = true }, "Disconnect" to onDisconnect, openSettings?.let { "Settings" to it }))
                    },
                )
                SessionStrip(peer.display, state, info?.attached?.size ?: 0, receivedAt, info?.battery, info?.charging == true)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                RTab.entries.forEach { t ->
                    NavigationBarItem(selected = t == tab, onClick = { tab = t }, icon = { Icon(painterResource(t.icon), null) }, label = { Text(t.label) })
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                RTab.Transfers -> RemoteTransfers(client, act)
                RTab.Library -> RemoteLibrary(client, act)
                RTab.Diagnostics -> RemoteDiagnostics(client, act)
            }
        }
    }
    if (speed) RemoteSpeedDialog(info?.speedCap ?: 0, onPick = { v -> speed = false; act({ client.op(Op.SPEED_CAP, value = v) }, null) }, onDismiss = { speed = false })
    ask?.let { (q, go) ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text("Start downloads?") },
            text = { Text(q) },
            confirmButton = { TextButton(onClick = { ask = null; go() }) { Text("Start") } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("Cancel") } },
        )
    }
}

/** "On Phone · Connected · 2 attached", in the tertiary container colour, so it's always clear whose queue this is. */
@Composable
internal fun SessionStrip(name: String, state: ConnState, attached: Int, receivedAt: Long?, battery: Int? = null, charging: Boolean = false) {
    // The host's battery (D-103), so a run that drains it too fast shows at a glance.
    val power = battery?.let { " · battery $it%" + if (charging) ", charging" else "" } ?: ""
    val seen = receivedAt?.let { " (last seen ${LocalTime.dateTime(it)})" } ?: ""
    val text = when (state) {
        ConnState.Connecting -> "On $name · Connecting…$seen"
        is ConnState.Pairing -> "Pairing: accept on $name if it shows ${Pairing.spaced(state.code)}"
        ConnState.Connected -> "On $name · Connected$power · $attached attached"
        is ConnState.Reconnecting -> "On $name · Reconnecting in ${state.inSeconds} s$seen · ${state.why}"
        is ConnState.Failed -> state.why
    }
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text(text, style = if (state is ConnState.Pairing) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium)
            if (state is ConnState.Pairing) Text("The code must match on both devices. Waiting up to 2 minutes.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private typealias Act = (suspend () -> Reply, (suspend () -> Reply)?) -> Unit

@Composable
private fun RemoteTransfers(client: RemoteClient, act: Act) {
    val queue by client.queue.collectAsStateWithLifecycle()
    val run by client.run.collectAsStateWithLifecycle()
    var sub by rememberSaveable { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<RemoteJob?>(null) }
    var clearAsk by remember { mutableStateOf(false) }
    val jobs = queue.orEmpty()
    val completed = jobs.filter { it.state == JobState.Completed.name }
    val active = jobs.filter { it.state != JobState.Completed.name }
    RunStrip(run, onStart = { act({ client.op(Op.START) }, { client.op(Op.START, confirm = true) }) }, onPause = { act({ client.op(Op.PAUSE) }, null) })
    PrimaryTabRow(selectedTabIndex = sub) {
        Tab(selected = sub == 0, onClick = { sub = 0 }, text = { Text("Active (${active.size})") })
        Tab(selected = sub == 1, onClick = { sub = 1 }, text = { Text("Completed (${completed.size})") })
    }
    if (queue == null) { Text("Waiting for the host's queue…", Modifier.padding(16.dp)); return }
    val shown = if (sub == 0) active else completed
    if (sub == 1 && completed.isNotEmpty()) TextButton(onClick = { clearAsk = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Clear completed…") }
    if (shown.isEmpty()) Text(if (sub == 0) "Nothing to download." else "No completed jobs.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    LazyColumn(Modifier.fillMaxSize()) {
        items(shown, key = { "${it.torrent}:${it.file}" }) { j ->
            val current = run.running && run.current == j.key
            Column(Modifier.fillMaxWidth().clickable { picked = j }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(j.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val state = JobState.of(j.state)
                val bytes = if (current) run.done else j.bytes
                Text(
                    listOfNotNull(
                        "#${j.position}",
                        if (current) "downloading" else state.label,
                        if (state == JobState.Completed || bytes <= 0) formatBytes(j.size) else "${formatBytes(bytes)} of ${formatBytes(j.size)}",
                        j.reason,
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (current) LinearProgressIndicator(progress = { run.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            HorizontalDivider()
        }
    }
    picked?.let { j -> JobDialog(j, jobs.size, current = run.running && run.current == j.key, onDismiss = { picked = null }, client = client, act = act) }
    if (clearAsk) AlertDialog(
        onDismissRequest = { clearAsk = false },
        title = { Text("Clear ${completed.size} completed job(s)?") },
        text = { Text("Their files stay on the host's storage, and its History keeps them.") },
        confirmButton = { TextButton(onClick = { clearAsk = false; act({ client.op(Op.CLEAR_COMPLETED) }, null) }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { clearAsk = false }) { Text("Cancel") } },
    )
}

@Composable
private fun RunStrip(run: RemoteRun, onStart: () -> Unit, onPause: () -> Unit) {
    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (run.running && run.currentPath != null) {
                    Text(run.currentPath.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    val speed = if (run.bytesPerSecond > 0) "${formatBytes(run.bytesPerSecond)}/s" else "measuring speed"
                    val eta = run.etaSeconds?.let { formatDuration(it) + " left" } ?: "time left unknown"
                    Text("File ${run.index}/${run.count} · ${(run.fraction * 100).toInt()}% · $speed · $eta", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { run.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                } else Text(run.message ?: if (run.paused) "Paused" else "Not downloading", style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
            if (run.running) OutlinedButton(onClick = onPause) { Text("Pause") } else Button(onClick = onStart) { Text(if (run.paused) "Resume" else "Start") }
        }
    }
}

@Composable
private fun JobDialog(j: RemoteJob, total: Int, current: Boolean, onDismiss: () -> Unit, client: RemoteClient, act: Act) {
    var pos by remember(j) { mutableStateOf(j.position.toString()) }
    var confirmRemove by remember { mutableStateOf(false) }
    val state = JobState.of(j.state)
    fun move(p: Int) { act({ client.op(Op.MOVE, keys = listOf(j.key), position = p.coerceIn(1, total.coerceAtLeast(1))) }, null); onDismiss() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("#${j.position} of $total") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(j.path, style = MaterialTheme.typography.bodySmall)
                Text("${state.label} · ${formatBytes(j.size)}", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { move(1) }) { Text("Move to top") }
                TextButton(onClick = { move(total) }) { Text("Move to bottom") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(pos, { pos = it.filter(Char::isDigit).take(6) }, singleLine = true, label = { Text("Position (1–$total)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    TextButton(onClick = { pos.toIntOrNull()?.let(::move) }) { Text("Move") }
                }
                if (state == JobState.Skipped) TextButton(onClick = { act({ client.op(Op.UNSKIP, keys = listOf(j.key)) }, null); onDismiss() }) { Text("Download again") }
                else if (state != JobState.Completed) TextButton(onClick = { act({ client.op(Op.SKIP, keys = listOf(j.key)) }, null); onDismiss() }) { Text("Skip") }
                TextButton(onClick = {
                    if (state != JobState.Completed && (j.bytes > 0 || current)) confirmRemove = true
                    else { act({ client.op(Op.REMOVE, keys = listOf(j.key)) }, null); onDismiss() }
                }) { Text("Remove from queue") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text("Remove ${j.name}?") },
        text = { Text(if (current) "It is downloading now. The partial file stays on the host's storage." else "It is partly downloaded (${formatBytes(j.bytes)}). The partial file stays on the host's storage.") },
        confirmButton = { TextButton(onClick = { confirmRemove = false; act({ client.op(Op.REMOVE, keys = listOf(j.key)) }, null); onDismiss() }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
    )
}

@Composable
private fun RemoteLibrary(client: RemoteClient, act: Act) {
    val state by client.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var torrents by remember { mutableStateOf<List<TorrentRow>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    var open by remember { mutableStateOf<TorrentRow?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, state == ConnState.Connected) {
        if (state != ConnState.Connected) return@LaunchedEffect
        loading = true
        val r = client.op(Op.LIBRARY, timeoutMs = 90_000)
        loading = false
        if (r.ok) { torrents = r.torrents.orEmpty(); error = null } else error = r.message
    }
    val shown = remember(torrents, filter) {
        val all = torrents.orEmpty()
        val q = Query.parse(filter)
        if (q.isEmpty) all else all.mapIndexedNotNull { i, t -> q.rank(t.name, i)?.let { t to it } }.sortedBy { it.second }.map { it.first }
    }
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(filter, { filter = it }, singleLine = true, label = { Text("Filter torrents") }, modifier = Modifier.weight(1f))
        IconAction(R.drawable.ic_refresh, "Refresh the host's library", enabled = !loading, onClick = {
            scope.launch {
                loading = true
                val r = client.op(Op.REFRESH, timeoutMs = 180_000)
                loading = false
                act({ r }, null)
                reload++
            }
        })
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
    if (torrents != null) Text("${shown.size} of ${torrents!!.size} torrents", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium)
    LazyColumn(Modifier.fillMaxSize()) {
        items(shown, key = { it.id }) { t ->
            Column(Modifier.fillMaxWidth().clickable { open = t }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(t.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(formatBytes(t.size), "${t.fileCount} file(s)", t.createdAt?.let { "added " + LocalTime.shortDate(it) }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
        }
    }
    open?.let { t -> FilesDialog(t, client, act, onDismiss = { open = null }) }
}

/** A torrent's files with checkboxes; Add N to queue appends the ones not queued yet, in tree order. */
@Composable
private fun FilesDialog(t: TorrentRow, client: RemoteClient, act: Act, onDismiss: () -> Unit) {
    var files by remember { mutableStateOf<List<FileRow>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val picked = remember { mutableStateMapOf<Long, Boolean>() }
    LaunchedEffect(t.id) {
        val r = client.op(Op.FILES, torrent = t.id, timeoutMs = 60_000)
        if (r.ok) files = r.files.orEmpty() else error = r.message
    }
    val free = files.orEmpty().filter { !it.queued }
    val chosen = free.filter { picked[it.file] == true }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (files == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (free.isNotEmpty()) TextButton(onClick = { val all = chosen.size < free.size; free.forEach { picked[it.file] = all } }) { Text(if (chosen.size < free.size) "Select all" else "Select none") }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(files.orEmpty(), key = { it.file }) { f ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = f.queued || picked[f.file] == true, enabled = !f.queued, onCheckedChange = { picked[f.file] = it })
                            Column {
                                Text(f.path.substringAfter('/'), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(formatBytes(f.size) + if (f.queued) " · queued" else "", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = {
                act({ client.op(Op.ADD, torrent = t.id, files = chosen.map { it.file }) }, null)
                onDismiss()
            }) { Text("Add ${chosen.size} to queue (${formatBytes(chosen.sumOf { it.size })})") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun RemoteDiagnostics(client: RemoteClient, act: Act) {
    val context = LocalContext.current
    val info by client.info.collectAsStateWithLifecycle()
    val state by client.state.collectAsStateWithLifecycle()
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var filter by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, state == ConnState.Connected) {
        if (state != ConnState.Connected) return@LaunchedEffect
        loading = true
        val r = client.op(Op.LOG, timeoutMs = 90_000)
        loading = false
        if (r.ok) lines = r.log.orEmpty().lines() else act({ r }, null)
    }
    val shown = remember(lines, filter) {
        val f = filter.trim()
        buildList {
            var keep = false
            for (l in lines) {
                if (!l.startsWith(" ")) keep = f.isEmpty() || l.contains(f, ignoreCase = true)
                if (keep) add(l)
            }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(shown.size) { if (shown.isNotEmpty()) listState.scrollToItem(shown.size - 1) }
    var power by remember { mutableStateOf<List<String>?>(null) }
    power?.let { recs ->
        AlertDialog(
            onDismissRequest = { power = null },
            title = { Text("${info?.name ?: "Host"}: power records") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (recs.isEmpty()) item { Text("No runs recorded yet. The host's next download run adds one.") }
                    items(recs) { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("TBxDM power (${info?.name})", recs.joinToString("\n")))
                }, enabled = recs.isNotEmpty()) { Text("Copy all") }
            },
            dismissButton = { TextButton(onClick = { power = null }) { Text("Close") } },
        )
    }
    // The host's self-check (D-105): its results here; only fixes that need no screen apply from this device.
    var checks by remember { mutableStateOf<List<app.softfog.tbdm.diag.CheckResult>?>(null) }
    var checking by remember { mutableStateOf(false) }
    val runCheck: (String?) -> Unit = { fix ->
        checking = true
        act({
            val r = client.op(Op.SELF_CHECK, text = fix, timeoutMs = 120_000)
            checking = false
            if (r.ok) checks = r.checks.orEmpty()
            if (r.ok && fix == null) r.copy(message = null) else r
        }, null)
    }
    checks?.let { list ->
        AlertDialog(
            onDismissRequest = { checks = null },
            title = { Text("${info?.name ?: "Host"}: self-check") },
            text = {
                Column {
                    Text(app.softfog.tbdm.ui.diag.summary(list, checking), style = MaterialTheme.typography.bodyMedium)
                    if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                    app.softfog.tbdm.ui.diag.SelfCheckList(list, canFix = { it.headless }, onFix = { runCheck(it.name) }, modifier = Modifier.weight(1f, fill = false))
                }
            },
            confirmButton = {
                TextButton(onClick = { app.softfog.tbdm.ui.diag.copyReport(context, info?.name ?: "host", list) }, enabled = list.isNotEmpty()) { Text("Copy report") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { runCheck(null) }, enabled = !checking) { Text("Run again") }
                    TextButton(onClick = { checks = null }) { Text("Close") }
                }
            },
        )
    }
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // The chips set how much the host records from now on; they don't filter lines already logged.
        Text("${info?.name ?: "Host"}'s log detail: what it records from now on (use Filter to search)", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LogLevel.entries.forEach { l ->
                FilterChip(selected = info?.logLevel == l.name, onClick = { act({ client.op(Op.LOG_LEVEL, text = l.name) }, null) }, label = { Text(l.label) })
            }
        }
        OutlinedTextField(filter, { filter = it }, singleLine = true, label = { Text("Filter") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { reload++ }, enabled = !loading) { Text("Refresh") }
            // Power records (D-102): newest first, one line each, the same as Copy all on the host.
            OutlinedButton(onClick = {
                act({
                    val r = client.op(Op.POWER)
                    if (r.ok) power = r.log.orEmpty().lines().filter { it.isNotBlank() }
                    if (r.ok) r.copy(message = null) else r
                }, null)
            }) { Text("Power") }
            OutlinedButton(onClick = { runCheck(null) }, enabled = !checking) { Text("Self-check") }
            OutlinedButton(onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("TBxDM log (${info?.name})", shown.joinToString("\n")))
            }) { Text("Copy") }
        }
        if (loading || checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("${shown.size} of ${lines.size} lines (newest 100,000 characters)", style = MaterialTheme.typography.bodySmall)
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        items(shown) { line -> Text(display(line), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp) }
    }
}

@Composable
internal fun RemoteSpeedDialog(current: Long, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Host's download speed limit") },
        text = {
            Column {
                RateLimiter.CHOICES.forEach { v ->
                    Row(Modifier.fillMaxWidth().selectable(selected = v == current, role = Role.RadioButton, onClick = { onPick(v) }), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = v == current, onClick = null)
                        Text(if (v <= 0) "No limit" else "${formatBytes(v)}/s")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

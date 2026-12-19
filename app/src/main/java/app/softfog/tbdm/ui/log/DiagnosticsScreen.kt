package app.softfog.tbdm.ui.log

import app.softfog.tbdm.ui.remote.hostName
import app.softfog.tbdm.ui.common.BackAction
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.log.LogLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/**
 * Diagnostics (spec 13-diagnostics.md, D-049): the app's own log with a verbosity setting, a
 * filter, Copy, Share and Clear. The file stores UTC; this screen shows each line's time in the
 * device's time zone.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DiagnosticsScreen(graph: app.softfog.tbdm.AppGraph, onBackupNow: () -> Unit, onBack: () -> Unit) {
    // Diagnostics → Self-check (D-105): finds and fixes common problems.
    var showSelfCheck by remember { mutableStateOf(false) }
    if (showSelfCheck) {
        // On an attached session, the host's self-check (D-110).
        val host = app.softfog.tbdm.ui.remote.LocalRemote.current
        if (host != null) app.softfog.tbdm.ui.diag.HostSelfCheckScreen(host, onBack = { showSelfCheck = false })
        else app.softfog.tbdm.ui.diag.SelfCheckScreen(graph, onBackupNow, onBack = { showSelfCheck = false })
        return
    }
    // Diagnostics → Power (D-095): battery saver, test switches and per-run power records.
    var showPower by remember { mutableStateOf(false) }
    if (showPower) {
        app.softfog.tbdm.ui.power.PowerScreen(onBack = { showPower = false })
        return
    }
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    // An attached session shows the host's log and sets the host's detail (D-110).
    val remote = app.softfog.tbdm.ui.remote.LocalRemote.current
    val hostInfo = remote?.info?.collectAsStateWithLifecycle()?.value
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var localLevel by remember { mutableStateOf(AppLog.level) }
    val level = if (remote != null) LogLevel.of(hostInfo?.logLevel) else localLevel
    var filter by remember { mutableStateOf("") }
    var all by remember { mutableStateOf<List<String>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(reload, remote) {
        if (remote == null) { all = withContext(Dispatchers.IO) { AppLog.lines() }; return@LaunchedEffect }
        val r = remote.op(app.softfog.tbdm.remote.Op.LOG, timeoutMs = 90_000)
        if (r.ok) { all = r.log.orEmpty().lines(); problem = null } else problem = r.message ?: "Couldn't read the log"
    }
    val setLevel: (LogLevel) -> Unit = { l ->
        if (remote != null) scope.launch { remote.op(app.softfog.tbdm.remote.Op.LOG_LEVEL, text = l.name); reload++ }
        else { localLevel = l; AppLog.level = l; reload++ }
    }
    val shown = remember(all, filter) {
        val f = filter.trim()
        // A line is one entry; stack trace lines (indented) stay with the line above when it matches.
        buildList {
            var keep = false
            for (l in all) {
                if (!l.startsWith(" ")) keep = f.isEmpty() || l.contains(f, ignoreCase = true)
                if (keep) add(l)
            }
        }
    }
    val listState = rememberLazyListState()
    // The newest line: the list also holds a header per day.
    LaunchedEffect(shown.size) {
        if (shown.isEmpty()) return@LaunchedEffect
        val n = androidx.compose.runtime.snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        listState.scrollToItem(n - 1)
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(remote?.let { "Diagnostics on ${it.hostName()}" } ?: "Diagnostics") },
            navigationIcon = { BackAction(onBack) },
            actions = {
                TextButton(onClick = { showSelfCheck = true }) { Text("Self-check") }
                TextButton(onClick = { showPower = true }) { Text("Power") }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Log detail (applies at once, kept across restarts)", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LogLevel.entries.forEach { l ->
                    FilterChip(selected = level == l, onClick = { setLevel(l) }, label = { Text(l.label) })
                }
            }
            OutlinedTextField(value = filter, onValueChange = { filter = it }, label = { Text("Filter") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { reload++ }) { Text("Refresh") }
                OutlinedButton(onClick = { copy(context, shown) }) { Text("Copy") }
                OutlinedButton(onClick = { share(context, shown) }) { Text("Share") }
                // Clearing the host's log stays on the host (D-113).
                if (remote == null) OutlinedButton(onClick = { AppLog.clear(); reload++ }) { Text("Clear") }
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Text(
                if (remote != null) "${shown.size} of ${all.size} lines (newest 100,000 characters)"
                else "${shown.size} of ${all.size} lines · ${formatBytes(AppLog.sizeBytes())} on disk (kept to about 1 MiB)",
                style = MaterialTheme.typography.bodySmall,
            )
            // A pinned local date per day, then the local time of day per line (D-140); the file keeps UTC.
            val is24 = android.text.format.DateFormat.is24HourFormat(context)
            val zone = java.time.ZoneId.systemDefault()
            val rows = remember(shown, is24, zone) { LogView.rows(shown, zone, is24) }
            val today = remember(rows) { java.time.LocalDate.now(zone) }
            LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                rows.forEachIndexed { i, row ->
                    when (row) {
                        is LogView.Row.Day -> stickyHeader(key = "d$i") {
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text(LogView.dayLabel(row.date, today), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                                Text(zoneLabel(zone, row.date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        is LogView.Row.Entry -> item(key = "l$i") { LogLine(row) }
                    }
                }
            }
        }
    }
}

/** "local time · UTC−6", the offset of [date] in [zone]. */
private fun zoneLabel(zone: java.time.ZoneId, date: java.time.LocalDate): String {
    val secs = zone.rules.getOffset(date.atStartOfDay(zone).toInstant()).totalSeconds
    val h = secs / 3600
    val m = Math.abs(secs % 3600) / 60
    return "local time · UTC" + (if (secs < 0) "−" else "+") + Math.abs(h) + (if (m != 0) ":%02d".format(m) else "")
}

/**
 * One log line (D-140): local time, the level letter in its colour, then tag and message. A long
 * press shows the stored line (UTC, milliseconds) with Copy line.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LogLine(row: LogView.Row.Entry) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val l = row.line
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val levelColor = when (l.level) {
        'E' -> MaterialTheme.colorScheme.error
        'W' -> MaterialTheme.colorScheme.tertiary
        else -> ink
    }
    androidx.compose.foundation.layout.Box {
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                if (!l.continuation) {
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = ink)); append(row.time); pop()
                    append(' ')
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = levelColor, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)); append(l.level?.toString() ?: " "); pop()
                    append(' ')
                }
                append(l.rest)
            },
            fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp,
            modifier = Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClickLabel = "Show the stored line", onLongClick = { menu = true }),
        )
        androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            Text(l.raw, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 320.dp))
            androidx.compose.material3.DropdownMenuItem(
                text = { Text("Copy line") },
                onClick = { app.softfog.tbdm.ui.common.Copy.text(context, "TBxDM log line", l.raw, "the line"); menu = false },
            )
        }
    }
}


private fun copy(context: Context, lines: List<String>) {
    app.softfog.tbdm.ui.common.Copy.text(context, "TBxDM log", lines.joinToString("\n"), "${lines.size} log lines")
}

/** Shares the newest part of what is shown as text (Android limits what an intent can carry). */
private fun share(context: Context, lines: List<String>) {
    var text = lines.joinToString("\n")
    if (text.length > SHARE_LIMIT) text = "…(older lines left out)\n" + text.takeLast(SHARE_LIMIT)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "TBxDM log").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private const val SHARE_LIMIT = 100_000

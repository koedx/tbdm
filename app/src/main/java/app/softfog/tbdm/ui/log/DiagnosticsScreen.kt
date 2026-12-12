package app.softfog.tbdm.ui.log

import app.softfog.tbdm.ui.common.BackAction
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import app.softfog.tbdm.ui.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

/**
 * Diagnostics (spec 13-diagnostics.md, D-049): the app's own log with a verbosity setting, a
 * filter, Copy, Share and Clear. The file stores UTC; this screen shows each line's time in the
 * device's time zone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(graph: app.softfog.tbdm.AppGraph, onBackupNow: () -> Unit, onBack: () -> Unit) {
    // Diagnostics → Self-check (D-105): finds and fixes common problems.
    var showSelfCheck by remember { mutableStateOf(false) }
    if (showSelfCheck) {
        app.softfog.tbdm.ui.diag.SelfCheckScreen(graph, onBackupNow, onBack = { showSelfCheck = false })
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
    var level by remember { mutableStateOf(AppLog.level) }
    var filter by remember { mutableStateOf("") }
    var all by remember { mutableStateOf<List<String>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { all = withContext(Dispatchers.IO) { AppLog.lines() } }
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
    LaunchedEffect(shown.size) { if (shown.isNotEmpty()) listState.scrollToItem(shown.size - 1) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Diagnostics") },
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
                    FilterChip(selected = level == l, onClick = { level = l; AppLog.level = l; reload++ }, label = { Text(l.label) })
                }
            }
            OutlinedTextField(value = filter, onValueChange = { filter = it }, label = { Text("Filter") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { reload++ }) { Text("Refresh") }
                OutlinedButton(onClick = { copy(context, shown) }) { Text("Copy") }
                OutlinedButton(onClick = { share(context, shown) }) { Text("Share") }
                OutlinedButton(onClick = { AppLog.clear(); reload++ }) { Text("Clear") }
            }
            Text("${shown.size} of ${all.size} lines · ${formatBytes(AppLog.sizeBytes())} on disk (kept to about 1 MiB)", style = MaterialTheme.typography.bodySmall)
            LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                items(shown) { line ->
                    Text(display(line), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
                }
            }
        }
    }
}

/** Replaces the stored UTC time with the device's local time for display (D-045). */
internal fun display(line: String): String {
    val end = line.indexOf(' ')
    if (end <= 0 || line.startsWith(" ")) return line
    val ms = runCatching { Instant.parse(line.substring(0, end)).toEpochMilli() }.getOrNull() ?: return line
    return LocalTime.dateTime(ms) + line.substring(end)
}

private fun copy(context: Context, lines: List<String>) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("TBxDM log", lines.joinToString("\n")))
}

/** Shares the newest part of what is shown as text (Android limits what an intent can carry). */
private fun share(context: Context, lines: List<String>) {
    var text = lines.joinToString("\n")
    if (text.length > SHARE_LIMIT) text = "…(older lines left out)\n" + text.takeLast(SHARE_LIMIT)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "TBxDM log").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private const val SHARE_LIMIT = 100_000

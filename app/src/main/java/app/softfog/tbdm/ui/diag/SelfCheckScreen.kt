package app.softfog.tbdm.ui.diag

import app.softfog.tbdm.ui.remote.hostName
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.R
import app.softfog.tbdm.diag.CheckResult
import app.softfog.tbdm.diag.CheckStatus
import app.softfog.tbdm.diag.FixKind
import app.softfog.tbdm.diag.SelfCheckReport
import app.softfog.tbdm.diag.SelfChecks
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.ui.common.BackAction
import app.softfog.tbdm.ui.common.rememberFolderChooser
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Self-check (spec 21-self-check.md, D-105), from Diagnostics: runs every check on open and again
 * when the user comes back from a settings page a Fix opened.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelfCheckScreen(graph: AppGraph, onBackupNow: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val checks = remember { SelfChecks(context.applicationContext, graph) }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var results by remember { mutableStateOf<List<CheckResult>>(emptyList()) }
    var running by remember { mutableStateOf(false) }
    var runs by remember { mutableIntStateOf(0) }
    var rerunOnResume by remember { mutableStateOf(false) }
    LaunchedEffect(runs) {
        running = true
        results = checks.run()
        running = false
    }
    LifecycleResumeEffect(Unit) {
        if (rerunOnResume) { rerunOnResume = false; runs++ }
        onPauseOrDispose { }
    }
    val say: (String) -> Unit = { scope.launch { snack.showSnackbar(it) } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { runs++ }
    val folder = rememberFolderChooser(onPath = { say("Granted $it"); runs++ }, onError = { it?.let(say) }, mustCreate = false)
    val onFix: (FixKind) -> Unit = { kind ->
        when (kind) {
            FixKind.StoragePermission -> permission.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
            FixKind.PickFolder -> folder.pickAny()
            FixKind.WriteBackup -> {
                onBackupNow()
                say("Writing the queue backup…")
                // The backup is written a few seconds after a change (debounced); check again after that.
                scope.launch { delay(4_500); runs++ }
            }
            else -> if (kind.headless) scope.launch { say(checks.fix(kind)); runs++ }
            else open(context, kind)?.let { intent ->
                runCatching { context.startActivity(intent) }.onSuccess { rerunOnResume = true }
                    .onFailure { say("Couldn't open that settings page on this device") }
            }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Self-check") },
                navigationIcon = { BackAction(onBack) },
                actions = {
                    TextButton(onClick = { copyReport(context, graph.peers.deviceName.value, results); say("Report copied") }, enabled = results.isNotEmpty()) { Text("Copy report") }
                },
            )
        },
        snackbarHost = { app.softfog.tbdm.ui.common.TbSnackbarHost(snack) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { runs++ }, enabled = !running) { Text("Run again") }
                Text(summary(results, running), style = MaterialTheme.typography.bodyMedium)
            }
            if (running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            SelfCheckList(results, canFix = { true }, onFix = onFix, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * The host's self-check on an attached session (D-105, D-110): the same list, run on the host;
 * only fixes that need no screen apply from here, the rest say to use the host.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostSelfCheckScreen(remote: app.softfog.tbdm.remote.RemoteClient, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val name = remote.hostName()
    var results by remember { mutableStateOf<List<CheckResult>>(emptyList()) }
    var running by remember { mutableStateOf(false) }
    val say: (String) -> Unit = { scope.launch { snack.showSnackbar(it) } }
    val run: (String?) -> Unit = { fix ->
        scope.launch {
            running = true
            val r = remote.op(app.softfog.tbdm.remote.Op.SELF_CHECK, text = fix, timeoutMs = 120_000)
            running = false
            if (r.ok) results = r.checks.orEmpty()
            if (!r.ok || fix != null) r.message?.let(say)
        }
    }
    LaunchedEffect(remote) { run(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Self-check on $name") },
                navigationIcon = { BackAction(onBack) },
                actions = {
                    TextButton(onClick = { copyReport(context, name, results); say("Report copied") }, enabled = results.isNotEmpty()) { Text("Copy report") }
                },
            )
        },
        snackbarHost = { app.softfog.tbdm.ui.common.TbSnackbarHost(snack) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { run(null) }, enabled = !running) { Text("Run again") }
                Text(summary(results, running), style = MaterialTheme.typography.bodyMedium)
            }
            if (running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            SelfCheckList(
                results,
                canFix = { it.headless },
                onFix = { kind -> if (kind.headless) run(kind.name) else say("Fix this on $name") },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** "11 OK, 1 Check, 1 Info" or "Checking…". */
fun summary(results: List<CheckResult>, running: Boolean): String =
    if (running && results.isEmpty()) "Checking…"
    else CheckStatus.entries.mapNotNull { s -> results.count { it.status == s }.takeIf { it > 0 }?.let { "$it ${s.word}" } }.joinToString(", ")

/** The results by section, each with its status icon, its details and its Fix. */
@Composable
fun SelfCheckList(results: List<CheckResult>, canFix: (FixKind) -> Boolean, onFix: (FixKind) -> Unit, modifier: Modifier = Modifier) {
    val sections = results.groupBy { it.section }
    LazyColumn(modifier, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        sections.forEach { (section, list) ->
            item(key = "s-$section") {
                Text(section, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            }
            items(list, key = { it.id }) { r -> CheckRow(r, canFix, onFix) }
        }
    }
}

@Composable
private fun CheckRow(r: CheckResult, canFix: (FixKind) -> Boolean, onFix: (FixKind) -> Unit) {
    val color = statusColor(r.status)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // One icon per status (spec 14-ui-conventions.md, Glyphs, D-106); Skipped is said in words.
            statusIcon(r.status)?.let { Icon(painterResource(it), contentDescription = r.status.word, tint = color, modifier = Modifier.size(20.dp)) }
                ?: Text(r.status.word, style = MaterialTheme.typography.labelMedium, color = color)
            Text(r.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        }
        Text(r.detail, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 28.dp))
        r.fix?.takeIf(canFix)?.let { fix ->
            TextButton(onClick = { onFix(fix) }, modifier = Modifier.padding(start = 8.dp)) { Text(fix.label) }
        }
        HorizontalDivider(Modifier.padding(top = 4.dp))
    }
}

private fun statusIcon(s: CheckStatus): Int? = when (s) {
    CheckStatus.Pass -> R.drawable.ic_check_circle
    CheckStatus.Warn -> R.drawable.ic_warning
    CheckStatus.Fail -> R.drawable.ic_error
    CheckStatus.Info -> R.drawable.ic_info
    CheckStatus.Skipped -> null
}

@Composable
private fun statusColor(s: CheckStatus): Color = when (s) {
    CheckStatus.Pass -> MaterialTheme.colorScheme.primary
    CheckStatus.Warn -> MaterialTheme.colorScheme.tertiary
    CheckStatus.Fail -> MaterialTheme.colorScheme.error
    CheckStatus.Info, CheckStatus.Skipped -> MaterialTheme.colorScheme.onSurfaceVariant
}

fun copyReport(context: Context, device: String, results: List<CheckResult>) {
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("TBxDM self-check", SelfCheckReport.text(device, results)))
}

/** The Android settings page a Fix opens, for this app. */
private fun open(context: Context, kind: FixKind): Intent? {
    val pkg = Uri.parse("package:${context.packageName}")
    return when (kind) {
        FixKind.AllFilesAccess -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) StorageAccess.allFilesAccessIntent(context) else null
        FixKind.Notifications -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        // Standard for an app whose job is long downloads; the manifest declares the permission.
        FixKind.BatteryOptimization -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
        FixKind.AppDetails -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        FixKind.UnknownSources -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg)
        else -> null
    }
}

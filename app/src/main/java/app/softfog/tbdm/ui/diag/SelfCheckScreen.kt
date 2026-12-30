package app.softfog.tbdm.ui.diag

import app.softfog.tbdm.ui.remote.hostName
import android.Manifest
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.snapshotFlow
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
import app.softfog.tbdm.diag.SelfCheckCatalog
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
    val run = remember { SelfCheckRun() }
    var runs by remember { mutableIntStateOf(0) }
    var rerunOnResume by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // One run at a time: a run asked for meanwhile starts when this one ends.
        snapshotFlow { runs }.collect {
            run.start()
            try { checks.run(onStart = run::checking, onStep = run::step, onResult = run::found) } finally { run.stop() }
        }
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
                    TextButton(onClick = { copyReport(context, graph.peers.deviceName.value, run.report) }, enabled = run.complete) { Text("Copy report") }
                },
            )
        },
        snackbarHost = { app.softfog.tbdm.ui.common.TbSnackbarHost(snack) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { runs++ }, enabled = !run.running) { Text("Run again") }
                Text(run.summary, style = MaterialTheme.typography.bodyMedium)
            }
            if (run.running) LinearProgressIndicator(progress = { run.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            SelfCheckList(run, canFix = { true }, onFix = onFix, modifier = Modifier.weight(1f))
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
    val state = remember { SelfCheckRun() }
    val say: (String) -> Unit = { scope.launch { snack.showSnackbar(it) } }
    val run: (String?) -> Unit = { fix ->
        scope.launch {
            if (state.running) return@launch
            state.start()
            try {
                // One request per check, so each result shows as it is found. The fix goes with the first.
                for ((i, id) in SelfCheckCatalog.ids.withIndex()) {
                    state.checking(id)
                    val r = remote.op(app.softfog.tbdm.remote.Op.SELF_CHECK, text = fix.takeIf { i == 0 }, setting = id, timeoutMs = 120_000)
                    if (!r.ok || (i == 0 && fix != null)) r.message?.let(say)
                    if (!r.ok) break
                    val got = r.checks.orEmpty()
                    if (got.isEmpty()) state.found(SelfCheckCatalog.def(id).let { CheckResult(id, it.section, it.title, CheckStatus.Skipped, "TBxDM on $name doesn't have this check", covers = it.covers) })
                    got.forEach(state::found)
                    if (got.size > 1) break   // A host before 0.7.40 runs them all at once.
                }
            } finally { state.stop() }
        }
    }
    LaunchedEffect(remote) { run(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Self-check on $name") },
                navigationIcon = { BackAction(onBack) },
                actions = {
                    TextButton(onClick = { copyReport(context, name, state.report) }, enabled = state.complete) { Text("Copy report") }
                },
            )
        },
        snackbarHost = { app.softfog.tbdm.ui.common.TbSnackbarHost(snack) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { run(null) }, enabled = !state.running) { Text("Run again") }
                Text(state.summary, style = MaterialTheme.typography.bodyMedium)
            }
            if (state.running) LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            SelfCheckList(
                state,
                canFix = { it.headless },
                onFix = { kind -> if (kind.headless) run(kind.name) else say("Fix this on $name") },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** The results by section, in the catalog's order. Every check has its row from the start: waiting, being checked, or its result. */
@Composable
fun SelfCheckList(run: SelfCheckRun, canFix: (FixKind) -> Boolean, onFix: (FixKind) -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(modifier, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SelfCheckCatalog.all.groupBy { it.section }.forEach { (section, list) ->
            item(key = "s-$section") {
                Text(section, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            }
            items(list, key = { it.id }) { def ->
                val r = run.results[def.id]
                when {
                    run.running && run.current == def.id -> WaitingRow(def.title, run.step ?: "Checking…", busy = true)
                    r != null -> CheckRow(r, canFix, onFix)
                    else -> WaitingRow(def.title, if (run.running) "Waiting" else "Not checked", busy = false)
                }
            }
        }
    }
}

/** A check without a result yet: a spinner while it runs. */
@Composable
private fun WaitingRow(title: String, detail: String, busy: Boolean) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Spacer(Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = if (busy) Color.Unspecified else grey, modifier = Modifier.weight(1f))
        }
        Text(detail, style = MaterialTheme.typography.bodySmall, color = grey, modifier = Modifier.padding(start = 28.dp))
        HorizontalDivider(Modifier.padding(top = 4.dp))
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

fun copyReport(context: Context, device: String, results: List<CheckResult>): Boolean =
    app.softfog.tbdm.ui.common.Copy.text(context, "TBxDM self-check", SelfCheckReport.text(device, results), "the self-check report")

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

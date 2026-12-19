package app.softfog.tbdm.ui.power

import app.softfog.tbdm.ui.remote.hostName
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.TbdmApp
import kotlinx.coroutines.launch
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.download.formatDuration
import app.softfog.tbdm.power.BatteryReading
import app.softfog.tbdm.power.PowerMonitor
import app.softfog.tbdm.power.PowerRecord
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.ui.common.BackAction
import app.softfog.tbdm.ui.common.IconAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val EXPLAIN_ON =
    "Battery saver on: with the screen off the notification updates once a minute and the app's progress every 30 s; an idle host lets the CPU sleep. Downloads run as usual."
private const val EXPLAIN_OFF = "Battery saver off: live progress again."

/**
 * The header's battery icon (D-096): battery saver on or off. Each change says what it does
 * ([say] shows the message), so the mode is never silent.
 */
@Composable
fun SaverAction(say: (String) -> Unit) {
    val remote = app.softfog.tbdm.ui.remote.LocalRemote.current
    if (remote != null) { HostSaverAction(remote, say); return }
    val power = (LocalContext.current.applicationContext as TbdmApp).graph.power
    val on by power.saver.collectAsStateWithLifecycle()
    IconAction(
        if (on) R.drawable.ic_battery_saver else R.drawable.ic_battery_outline,
        if (on) "Battery saver is on (tap to turn off)" else "Battery saver is off (tap to turn on)",
        onClick = {
            power.setSaver(!on)
            say(if (!on) EXPLAIN_ON else EXPLAIN_OFF)
        },
    )
}

/** The battery icon on an attached session: the host's battery saver (D-102, D-110). */
@Composable
private fun HostSaverAction(remote: app.softfog.tbdm.remote.RemoteClient, say: (String) -> Unit) {
    val info by remote.info.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val on = info?.saver == true
    val name = remote.hostName()
    IconAction(
        if (on) R.drawable.ic_battery_saver else R.drawable.ic_battery_outline,
        if (on) "Battery saver is on on $name (tap to turn off)" else "Battery saver is off on $name (tap to turn on)",
        onClick = {
            scope.launch {
                val r = remote.op(app.softfog.tbdm.remote.Op.SAVER, text = if (on) "off" else "on")
                say(r.message ?: if (r.ok) "Done" else "$name didn't change it")
            }
        },
    )
}

/**
 * The host's power records on an attached session (D-102, D-110): its battery saver, and one
 * summary line per run, newest first. The test switches stay on the host for now (D-113).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostPowerScreen(remote: app.softfog.tbdm.remote.RemoteClient, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val info by remote.info.collectAsStateWithLifecycle()
    val state by remote.state.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val name = remote.hostName()
    var reload by remember { mutableIntStateOf(0) }
    var lines by remember { mutableStateOf<List<String>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(reload, state == app.softfog.tbdm.remote.ConnState.Connected) {
        val r = remote.op(app.softfog.tbdm.remote.Op.POWER)
        if (r.ok) { lines = r.log.orEmpty().lines().filter { it.isNotBlank() }; problem = null } else problem = r.message
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Power on $name") }, navigationIcon = { BackAction(onBack) }, actions = { IconAction(R.drawable.ic_refresh, "Read again", onClick = { reload++ }) })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                SwitchRow("Battery saver on $name", EXPLAIN_ON, info?.saver == true) { on ->
                    scope.launch { remote.op(app.softfog.tbdm.remote.Op.SAVER, text = if (on) "on" else "off") }
                }
            }
            item { Text("Now: " + (info?.battery?.let { "$it%" + if (info?.charging == true) ", charging" else "" } ?: "unknown"), style = MaterialTheme.typography.bodyMedium) }
            item { HorizontalDivider() }
            item { Text("Runs on $name, newest first", style = MaterialTheme.typography.titleSmall) }
            item {
                OutlinedButton(onClick = {
                    app.softfog.tbdm.ui.common.Copy.text(context, "TBxDM power ($name)", lines.orEmpty().joinToString("\n"), "${lines.orEmpty().size} power records")
                }, enabled = !lines.isNullOrEmpty()) { Text("Copy all") }
            }
            problem?.let { p -> item { Text(p, color = MaterialTheme.colorScheme.error) } }
            val l = lines
            if (l == null) item { Text("Loading…") }
            else if (l.isEmpty()) item { Text("No runs recorded yet. $name's next download run adds one.") }
            else items(l) { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/**
 * Diagnostics → Power (spec 20-power.md, D-095): battery saver, the test switches, the battery now
 * and each run's power record, so runs in different modes can be compared.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerScreen(onBack: () -> Unit) {
    app.softfog.tbdm.ui.remote.LocalRemote.current?.let { HostPowerScreen(it, onBack); return }
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val graph = (context.applicationContext as TbdmApp).graph
    val power = graph.power
    val saver by power.saver.collectAsStateWithLifecycle()
    val batch by power.batchWrites.collectAsStateWithLifecycle()
    val calm by power.calmScreenOff.collectAsStateWithLifecycle()
    val running by graph.downloads.state.collectAsStateWithLifecycle()
    var reload by remember { mutableIntStateOf(0) }
    var records by remember { mutableStateOf<List<PowerRecord>>(emptyList()) }
    var now by remember { mutableStateOf<BatteryReading?>(null) }
    var estimate by remember { mutableStateOf<app.softfog.tbdm.power.BatteryEstimate?>(null) }
    LaunchedEffect(reload, running.running) {
        records = withContext(Dispatchers.IO) { graph.powerMonitor.records() }
        estimate = graph.powerMonitor.estimate()
        now = estimate?.reading
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Power") }, navigationIcon = { BackAction(onBack) })
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                SwitchRow("Battery saver", if (saver) EXPLAIN_ON else "Live progress (screen on: 4 updates a second; screen off: notification every 15 s). Also the battery icon at the top.", saver) {
                    power.setSaver(it)
                }
            }
            item { Text("Test switches, for comparing runs (all on is the normal setting; each applies from the next run or file)", style = MaterialTheme.typography.titleSmall) }
            item {
                SwitchRow("Write 1 MiB at a time", "Off: each network read (about 8 KiB) is written as it arrives, as before 0.6.10. Applies from the next file.", batch, power::setBatchWrites)
            }
            item {
                SwitchRow("Calm notification with the screen off", "Off: the notification is redrawn every second, as before 0.6.10.", calm, power::setCalmScreenOff)
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Now: " + (now?.let(PowerMonitor::describe) ?: "…"), style = MaterialTheme.typography.bodyMedium)
                        // Time to full (Android's estimate) or to empty (this run's drain), when known (D-140).
                        estimate?.let { e ->
                            val t = e.toFullMs?.let { "Full in " + app.softfog.tbdm.download.formatDuration(it / 1000) }
                                ?: e.toEmptyMs?.let { "≈ " + app.softfog.tbdm.download.formatDuration(it / 1000) + " to empty at this run's drain" }
                            t?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    IconAction(R.drawable.ic_refresh, "Read again", onClick = { reload++ })
                }
            }
            item { HorizontalDivider() }
            item {
                Column {
                Text("Runs, newest first", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Each download run records what it cost. For a fair comparison: runs of a similar size, screen off, not charging. " +
                        "Battery figures under 0.25 GiB are mostly rounding.",
                    style = MaterialTheme.typography.bodySmall,
                )
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val text = records.joinToString("\n") { PowerMonitor.summary(it) }
                        app.softfog.tbdm.ui.common.Copy.text(context, "TBxDM power", text, "${records.size} power records")
                    }, enabled = records.isNotEmpty()) { Text("Copy all") }
                    OutlinedButton(onClick = { graph.powerMonitor.clear(); reload++ }, enabled = records.isNotEmpty()) { Text("Clear") }
                }
            }
            if (records.isEmpty()) item { Text("No runs recorded yet. The next download run adds one.", style = MaterialTheme.typography.bodyMedium) }
            items(records) { RecordCard(it) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RecordCard(r: PowerRecord) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${LocalTime.dateTimeIso(r.startedAt)} · ${formatDuration(r.seconds)}", style = MaterialTheme.typography.titleSmall)
            Text(r.modeLine, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text("${r.files} file(s) · ${formatBytes(r.bytes)}" + if (r.seconds > 0) " · ${formatBytes(r.bytesPerSecond)}/s on average" else "")
            val battery = buildString {
                append("Battery: ${r.batteryStart ?: "?"}% → ${r.batteryEnd ?: "?"}%")
                r.mahUsed?.let { append(" · ${"%.0f".format(it)} mAh") }
                r.mahPerGib?.let { append(" · ${"%.0f".format(it)} mAh per GiB") } ?: r.percentPerGib?.let { append(" · ${"%.1f".format(it)}% per GiB") }
            }
            Text(battery)
            Text("CPU: ${r.cpuMs / 1000} s" + (r.cpuSecondsPerGib?.let { " · ${"%.0f".format(it)} s per GiB" } ?: "") + " · screen on ${r.screenOnShare}% of the time")
            Text(
                "${r.writes} disk writes · ${r.notifications} notification updates · ${r.uiUpdates} progress updates",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (r.modeChanged) Text("Battery saver or a test switch changed during this run; the mode shown is the one it started with.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (r.charging) Text("Charging during this run: the battery figures can't be compared.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

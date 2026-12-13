@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.softfog.tbdm.ui.remote

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.remote.DeviceIdentity
import app.softfog.tbdm.remote.HostingService
import app.softfog.tbdm.remote.Pairing
import app.softfog.tbdm.remote.Peer
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.ui.common.BackAction

/**
 * Remote access (spec 18-sessions.md, Hosting): host this session, this device's name and port,
 * who is attached (Disconnect) and paired devices (nickname, note, Remove).
 */
@Composable
fun RemoteAccessScreen(graph: AppGraph, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val store = graph.peers
    val hosting by store.hosting.collectAsStateWithLifecycle()
    val port by store.port.collectAsStateWithLifecycle()
    val name by store.deviceName.collectAsStateWithLifecycle()
    val peers by store.peers.collectAsStateWithLifecycle()
    val attached by graph.host.attached.collectAsStateWithLifecycle()
    val listening by graph.host.listening.collectAsStateWithLifecycle()
    val problem by graph.host.problem.collectAsStateWithLifecycle()
    var nameText by remember(name) { mutableStateOf(name) }
    var portText by remember(port) { mutableStateOf(port.toString()) }
    var editing by remember { mutableStateOf<Peer?>(null) }
    var askBattery by remember { mutableStateOf(false) }
    var batteryTick by remember { mutableIntStateOf(0) }
    val exempt = remember(batteryTick) { batteryExempt(context) }

    fun setHosting(on: Boolean) {
        store.setHosting(on)
        AppLog.i("Remote") { if (on) "Hosting turned on" else "Hosting turned off" }
        if (on) {
            HostingService.start(context)
            if (!batteryExempt(context) && !store.askedBattery) askBattery = true
        } else HostingService.stop(context)
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Remote access") }, navigationIcon = { BackAction(onBack) }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Host this session", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            !hosting -> "Off. Other TBxDMs can't attach."
                            problem != null -> problem!!
                            listening -> "On port $port · ${attached.size} attached. Keeps the phone awake enough to answer; uses some battery."
                            else -> "Starting…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = hosting, onCheckedChange = ::setHosting)
            }
            if (hosting && !exempt) OutlinedButton(onClick = { requestBattery(context); store.askedBattery = true; batteryTick++ }) { Text("Let TBxDM answer in the background (battery optimisation)") }
            OutlinedTextField(
                value = nameText, onValueChange = { nameText = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("This device's name") }, supportingText = { Text("What other devices see. They can give it their own nickname.") },
            )
            OutlinedTextField(
                value = portText, onValueChange = { portText = it.filter(Char::isDigit).take(5) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("Port") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            val newPort = portText.toIntOrNull()?.takeIf { it in 1024..65535 }
            if (nameText.trim() != name || (newPort != null && newPort != port)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    store.setDeviceName(nameText)
                    if (newPort != null && newPort != port) {
                        store.setPort(newPort)
                        if (hosting) { HostingService.stop(context); HostingService.start(context) }
                    }
                }) { Text("Save") }
                if (portText.isNotEmpty() && newPort == null) Text("Port must be 1024–65535", color = MaterialTheme.colorScheme.error)
            }
            Text("This device's id: ${Pairing.pretty(DeviceIdentity.fingerprint, 8)}", style = MaterialTheme.typography.bodySmall)

            HorizontalDivider()
            Text("Attached now", style = MaterialTheme.typography.titleSmall)
            if (attached.isEmpty()) Text("No one.", style = MaterialTheme.typography.bodySmall)
            attached.forEach { a ->
                val p = peers.firstOrNull { it.kind == Peer.Kind.Client && it.fp == a.fp }
                ListItem(
                    headlineContent = { Text(p?.display ?: a.name) },
                    supportingContent = { Text(listOfNotNull(p?.role?.label, a.ip, "since ${LocalTime.timeIso(a.since)}").joinToString(" · ")) },
                    trailingContent = { TextButton(onClick = { graph.host.disconnect(a.fp) }) { Text("Disconnect") } },
                )
            }
            HorizontalDivider()
            Text("Paired devices", style = MaterialTheme.typography.titleSmall)
            val clients = peers.filter { it.kind == Peer.Kind.Client }
            if (clients.isEmpty()) Text("None yet. A device pairs the first time it attaches: you compare a code here and accept.", style = MaterialTheme.typography.bodySmall)
            clients.forEach { p ->
                ListItem(
                    headlineContent = { Text(p.display) },
                    supportingContent = {
                        Text(listOfNotNull(p.secondary, p.role.label, p.lastIp, p.lastSeen?.let { "seen " + LocalTime.shortDateTimeIso(it) }, p.note).joinToString(" · "))
                    },
                    trailingContent = { TextButton(onClick = { editing = p }) { Text("Edit") } },
                )
            }
            HorizontalDivider()
            PrivateFilesSection(graph)
        }
    }
    editing?.let { p ->
        EditPeerDialog(p, isHost = false, onDismiss = { editing = null }, onSave = { np ->
            store.upsert(np.copy(role = p.role))
            graph.host.setRole(p, np.role)
            editing = null
        }, onForget = { graph.host.unpair(p); editing = null })
    }
    if (askBattery) AlertDialog(
        onDismissRequest = { askBattery = false },
        title = { Text("Answer with the screen off?") },
        text = { Text("Android may stop TBxDM from answering other devices while this device sleeps. Allowing TBxDM to ignore battery optimisation keeps hosting reachable. You can change it later in Android's settings.") },
        confirmButton = { TextButton(onClick = { askBattery = false; store.askedBattery = true; requestBattery(context); batteryTick++ }) { Text("Allow") } },
        dismissButton = { TextButton(onClick = { askBattery = false; store.askedBattery = true }) { Text("Not now") } },
    )
}

private fun batteryExempt(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

@SuppressLint("BatteryLife")  // Sideloaded app that hosts a session for other devices (spec 18-sessions.md); Play policy doesn't apply.
private fun requestBattery(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { e -> AppLog.e("Remote", e) { "Couldn't open the battery optimisation request: ${e.message}" } }
}

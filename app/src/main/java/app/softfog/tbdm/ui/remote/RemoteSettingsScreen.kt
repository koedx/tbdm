package app.softfog.tbdm.ui.remote

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.log.LogLevel
import app.softfog.tbdm.remote.ConnState
import app.softfog.tbdm.remote.RemoteClient
import app.softfog.tbdm.remote.StorageChoice
import app.softfog.tbdm.ui.LocalTime
import app.softfog.tbdm.ui.common.BackAction
import app.softfog.tbdm.ui.settings.SettingDef
import app.softfog.tbdm.ui.settings.SettingScope
import app.softfog.tbdm.ui.settings.SettingSection
import app.softfog.tbdm.ui.settings.SettingValues
import app.softfog.tbdm.ui.settings.SettingsRegistry
import app.softfog.tbdm.ui.settings.retrySummary
import app.softfog.tbdm.ui.tree.RetriesDialog
import app.softfog.tbdm.ui.tree.speedLabel
import kotlinx.coroutines.launch

/**
 * Settings opened from an attached session (spec 22-settings.md, D-109): the same rows, with the
 * session strip on top. Session settings show the host's values and change on the host; those
 * that need the host's own screen say so. This device's settings follow under "This device".
 * Detached, the host's last values show greyed with when they were received, and can't change.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteSettingsScreen(
    client: RemoteClient,
    /** The host's show rules, from the mirror. */
    showRules: Int,
    onOpenShowRules: () -> Unit,
    onBack: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenRemoteAccess: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val peer by client.peer.collectAsStateWithLifecycle()
    val state by client.state.collectAsStateWithLifecycle()
    val info by client.info.collectAsStateWithLifecycle()
    val receivedAt by client.receivedAt.collectAsStateWithLifecycle()
    val role by client.role.collectAsStateWithLifecycle()
    val host = peer.display
    val connected = state == ConnState.Connected
    val values = info?.settings
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Settings sent and not yet confirmed by the host: their rows say "Saving…".
    val saving = remember { mutableStateListOf<String>() }
    var dialog by remember { mutableStateOf<String?>(null) }
    val graph = (context.applicationContext as app.softfog.tbdm.TbdmApp).graph
    val gestures by graph.gestures.value.collectAsStateWithLifecycle()
    var swipeDialog by remember { mutableStateOf(false) }
    if (swipeDialog) app.softfog.tbdm.ui.settings.SwipeActionsDialog(gestures, onChange = graph.gestures::set, onDismiss = { swipeDialog = false })
    // Name display is the viewing device's own (D-133); the preview uses the sample names.
    var namesDialog by remember { mutableStateOf(false) }
    val cleanNames by graph.viewPrefs.cleanNames.collectAsStateWithLifecycle()
    val nameTemplates by graph.viewPrefs.templates.collectAsStateWithLifecycle()
    if (namesDialog) app.softfog.tbdm.ui.names.NameDisplayDialog(nameTemplates, emptyList(), onSave = graph.viewPrefs::setTemplates, onDismiss = { namesDialog = false })
    var barsDialog by remember { mutableStateOf(false) }
    val bars by graph.viewPrefs.bars.collectAsStateWithLifecycle()
    if (barsDialog) app.softfog.tbdm.ui.common.BarStyleDialog(bars, onChange = graph.viewPrefs::setBars, onDismiss = { barsDialog = false })

    val send: (String, String) -> Unit = { id, value ->
        saving += id
        scope.launch {
            val r = client.setSetting(id, value)
            saving -= id
            (r.message ?: if (!r.ok) "Didn't work" else null)?.let { snackbar.showSnackbar(it) }
        }
    }

    when (dialog) {
        "speedLimit" -> RemoteSpeedDialog(
            SettingValues.parseSpeed(values?.get("speedLimit")) ?: 0,
            onPick = { v -> dialog = null; send("speedLimit", SettingValues.speed(v)) },
            onDismiss = { dialog = null },
        )
        "retries" -> SettingValues.parseRetries(values?.get("retries"))?.let { p ->
            RetriesDialog(p, set = { send("retries", SettingValues.retries(it)) }, onDismiss = { dialog = null }, title = "Retries on $host")
        }
        "downloadLocation" -> PickDialog(
            "Download location on $host",
            "Only when nothing in $host's Transfers would move; otherwise change it on $host.",
            info?.storages.orEmpty().map { it.path to choiceLabel(it) },
            values?.get("downloadLocation"),
            onPick = { dialog = null; send("downloadLocation", it) },
            onDismiss = { dialog = null },
        )
        "diagnostics" -> PickDialog(
            "Log detail on $host",
            "What $host records in its log from now on.",
            LogLevel.entries.map { it.name to it.label },
            values?.get("diagnostics"),
            onPick = { dialog = null; send("diagnostics", it) },
            onDismiss = { dialog = null },
        )
    }

    Scaffold(
        topBar = {
            // The session strip is above every screen of an attached session (D-110).
            TopAppBar(title = { Text("Settings") }, navigationIcon = { BackAction(onBack) })
        },
        snackbarHost = { app.softfog.tbdm.ui.common.TbSnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            SettingSection.entries.forEach { section ->
                val defs = SettingsRegistry.all.filter { it.section == section && it.scope == SettingScope.Session }
                if (defs.isEmpty()) return@forEach
                item(key = "h-${section.name}") { Header("${section.title} · on $host") }
                defs.forEach { def ->
                    item(key = def.id) {
                        val value = values?.get(def.id)
                        val stale = if (!connected) receivedAt?.let { " · as of ${LocalTime.dateTime(it)}" } ?: "" else ""
                        val rules = def.id == "showRules"
                        val (summary, enabled) = when {
                            // Read from the mirror, changed through setShows; only an Owner changes how the host sorts.
                            rules && role == app.softfog.tbdm.remote.Role.Owner -> app.softfog.tbdm.ui.settings.showRulesSummary(showRules) + stale to connected
                            !def.remote -> "Change this on $host" to false
                            info == null -> "Not received from $host yet" to false
                            // Roles (D-120): a Guest isn't sent the host's settings; a Viewer sees them read only.
                            role == app.softfog.tbdm.remote.Role.Guest -> "Only Owners see $host's settings" to false
                            role == app.softfog.tbdm.remote.Role.Viewer && value != null -> describe(def, value, info?.storages.orEmpty()) + " · view only" to false
                            value == null -> "Update TBxDM on $host to change this here" to false
                            def.id in saving -> "Saving…" to false
                            def.id == "silentInstall" -> describe(def, value, emptyList()) + (info?.update?.silent?.let { " · $it" } ?: "") + stale to connected
                            else -> describe(def, value, info?.storages.orEmpty()) + stale to connected
                        }
                        val switch = def.id == "autoSort" || def.id == "showFolders" || def.id == "batterySaver" || def.id == "silentInstall"
                        ListItem(
                            headlineContent = { Text(def.title) },
                            supportingContent = { Text(summary, color = if (enabled || def.id in saving) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline) },
                            trailingContent = if (switch && value != null) {
                                { Switch(checked = SettingValues.parseOnOff(value) == true, onCheckedChange = null, enabled = enabled) }
                            } else null,
                            modifier = Modifier.clickable(enabled = enabled) {
                                if (rules) onOpenShowRules() else if (switch) send(def.id, SettingValues.onOff(SettingValues.parseOnOff(value) != true)) else dialog = def.id
                            },
                        )
                    }
                }
            }
            item(key = "h-device") { Header("This device") }
            SettingsRegistry.all.filter { it.scope == SettingScope.Device && !it.devOnly }.forEach { def ->
                item(key = def.id) {
                    val (summary, open) = when (def.id) {
                        "accounts" -> "This device's own TorBox keys" to onOpenAccounts
                        "notifications" -> "Android's settings for TBxDM's notifications here" to {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                        "remoteAccess" -> "Hosting and paired devices on this device" to onOpenRemoteAccess
                        // Gestures are the viewing device's own (D-115).
                        "drawerSwipe" -> (if (gestures.drawerSwipe) "On: swipe from the left edge opens ☰" else "Off: open it with ☰") to
                            { graph.gestures.set(gestures.copy(drawerSwipe = !gestures.drawerSwipe)) }
                        "swipeActions" -> gestures.summary to { swipeDialog = true }
                        "nameDisplay" -> app.softfog.tbdm.ui.names.nameDisplaySummary(cleanNames, nameTemplates) to { namesDialog = true }
                        "barStyle" -> bars.summary to { barsDialog = true }
                        "about" -> "${AppInfo.HUD} · this device, not $host" to onOpenAbout
                        else -> "Open it from Settings outside the session" to {}
                    }
                    ListItem(headlineContent = { Text(def.title) }, supportingContent = { Text(summary) }, modifier = Modifier.clickable(onClick = open))
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    HorizontalDivider()
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

private fun choiceLabel(c: StorageChoice) = "${c.name} · ${c.path}" + (c.free?.let { " · ${formatBytes(it)} free" } ?: "")

/** The host's value in words, as the local Settings screen says it. */
private fun describe(def: SettingDef, value: String, storages: List<StorageChoice>): String = when (def.id) {
    "speedLimit" -> SettingValues.parseSpeed(value)?.let(::speedLabel) ?: value
    "retries" -> SettingValues.parseRetries(value)?.let { retrySummary(it.retries, it.maxWaitSeconds, it.lazyRounds) } ?: value
    "autoSort", "showFolders", "batterySaver", "silentInstall" -> if (SettingValues.parseOnOff(value) == true) "On" else "Off"
    "downloadLocation" -> value + (storages.firstOrNull { it.path == value }?.free?.let { " · ${formatBytes(it)} free" } ?: "")
    "diagnostics" -> "Log detail: " + (SettingValues.parseLogLevel(value)?.label ?: value)
    else -> value
}

/** One choice from a short list, applied on tap (Material's simple dialog with radio buttons). */
@Composable
private fun PickDialog(title: String, note: String, choices: List<Pair<String, String>>, current: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(note, style = MaterialTheme.typography.bodySmall)
                if (choices.isEmpty()) Text("$title: no choices received yet.")
                choices.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = value == current, role = Role.RadioButton, onClick = { onPick(value) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == current, onClick = null)
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

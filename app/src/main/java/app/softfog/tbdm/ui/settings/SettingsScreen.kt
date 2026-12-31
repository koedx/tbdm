package app.softfog.tbdm.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.TbdmApp
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.ui.common.BackAction
import app.softfog.tbdm.ui.common.DefaultLocationDialog
import app.softfog.tbdm.ui.common.freeSpace
import app.softfog.tbdm.ui.tree.LibraryViewModel
import app.softfog.tbdm.ui.tree.RetriesDialog
import app.softfog.tbdm.ui.tree.SpeedLimitDialog
import app.softfog.tbdm.ui.tree.speedLabel

/**
 * Settings (spec 22-settings.md, D-108): one scrolling page of Material 3 list rows under section
 * headers, drawn from [SettingsRegistry] in its order. Small choices open the same dialogs as
 * before; tools of their own (accounts, storage volumes, remote access, Diagnostics, About) open
 * their screens. An attached session has its own Settings screen (`RemoteSettingsScreen`, D-109).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: LibraryViewModel,
    destination: String,
    onBack: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenShowRules: () -> Unit,
    onOpenRemoteAccess: () -> Unit,
    onOpenLog: () -> Unit,
    onOpenAbout: () -> Unit,
    /** Opened from the drawer's Storage item: starts scrolled to that section (D-115). */
    startAt: SettingSection? = null,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val graph = (context.applicationContext as TbdmApp).graph
    val profile by graph.profiles.activeProfile.collectAsState(initial = null)
    val profiles by graph.profiles.profiles.collectAsState(initial = emptyList())
    val cap by graph.speedCap.limit.collectAsStateWithLifecycle()
    val retry by graph.retrySettings.policy.collectAsStateWithLifecycle()
    val autoSort by vm.autoSort.collectAsStateWithLifecycle()
    val showFolders by vm.showFolders.collectAsStateWithLifecycle()
    val smartRename by vm.smartRename.collectAsStateWithLifecycle()
    val showRules by vm.showRules.collectAsStateWithLifecycle()
    val saver by graph.power.saver.collectAsStateWithLifecycle()
    val hosting by graph.peers.hosting.collectAsStateWithLifecycle()
    val attached by graph.host.attached.collectAsStateWithLifecycle()
    val gestures by graph.gestures.value.collectAsStateWithLifecycle()
    val cleanNames by graph.viewPrefs.cleanNames.collectAsStateWithLifecycle()
    val nameTemplates by graph.viewPrefs.templates.collectAsStateWithLifecycle()
    val bars by graph.viewPrefs.bars.collectAsStateWithLifecycle()
    val tapTraces by app.softfog.tbdm.dev.Trace.wanted.collectAsStateWithLifecycle()
    val libraryTorrents by vm.allTorrents.collectAsStateWithLifecycle()

    // Storage access is re-read whenever the user comes back from Android's settings screen.
    var granted by remember { mutableStateOf(StorageAccess.granted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = StorageAccess.granted(context) }
    val askAllFiles = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { granted = StorageAccess.granted(context) }
    val askLegacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    // The same switch as on About's update card (D-146); Shizuku's state is read again on return.
    val updater = app.softfog.core.SoftFog.updater
    val silentInstall by updater.store.data.collectAsStateWithLifecycle()
    var shizuku by remember { mutableStateOf(updater.shizukuStatus()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { shizuku = updater.shizukuStatus() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    var dialog by remember { mutableStateOf<String?>(null) }
    when (dialog) {
        "speedLimit" -> SpeedLimitDialog(onDismiss = { dialog = null })
        "retries" -> RetriesDialog(onDismiss = { dialog = null })
        "smartRename" -> SmartRenameDialog(smartRename, onPick = { vm.setSmartRename(it); dialog = null }, onDismiss = { dialog = null })
        "downloadLocation" -> DefaultLocationDialog(destination, onChoose = vm::chooseDefaultDestination, onDismiss = { dialog = null })
        "swipeActions" -> SwipeActionsDialog(gestures, onChange = graph.gestures::set, onDismiss = { dialog = null })
        "nameDisplay" -> app.softfog.tbdm.ui.names.NameDisplayDialog(nameTemplates, libraryTorrents.map { it.name }, onSave = graph.viewPrefs::setTemplates, onDismiss = { dialog = null })
        "barStyle" -> app.softfog.tbdm.ui.common.BarStyleDialog(bars, onChange = graph.viewPrefs::setBars, onDismiss = { dialog = null })
    }
    // A default change asks whether to move jobs along (D-069), here as everywhere else.
    app.softfog.tbdm.ui.tree.RelocateDialog(vm)

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { BackAction(onBack) }) }) { padding ->
        val list = rememberLazyListState()
        val dev = silentInstall.channel == app.softfog.core.update.UpdateChannel.Dev
        val rows = remember(dev) { SettingsRegistry.all.filter { dev || !it.devOnly } }
        LaunchedEffect(startAt) {
            if (startAt == null) return@LaunchedEffect
            // Each shown section is a header item followed by its rows.
            var index = 0
            for (section in SettingSection.entries) {
                val n = rows.count { it.section == section }
                if (n == 0) continue
                if (section == startAt) { list.scrollToItem(index); break }
                index += 1 + n
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = list) {
            SettingSection.entries.forEach { section ->
                val defs = rows.filter { it.section == section }
                if (defs.isEmpty()) return@forEach
                item(key = "h-${section.name}") {
                    if (section != SettingSection.entries.first()) HorizontalDivider()
                    Text(
                        section.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                defs.forEach { def ->
                    item(key = def.id) {
                        // Every registry id needs a row here; SettingsSyncTest checks the branches.
                        when (def.id) {
                            "accounts" -> SettingRow(
                                def,
                                profile?.let { p -> "${p.label} · key …${p.last4}" + if (profiles.size > 1) " · ${profiles.size} accounts" else "" } ?: "No account",
                                onClick = onOpenAccounts,
                            )
                            "speedLimit" -> SettingRow(def, speedLabel(cap), onClick = { dialog = def.id })
                            "retries" -> SettingRow(def, retrySummary(retry.retries, retry.maxWaitSeconds, retry.lazyRounds), onClick = { dialog = def.id })
                            "autoSort" -> SwitchRow(def, "New torrents go into a Shows, Movies, Audiobooks or Other folder", autoSort) { vm.setAutoSort(it) }
                            "showFolders" -> SwitchRow(
                                def,
                                "Episodes go into Shows › <show> › Season NN, season packs into Shows › <show>",
                                showFolders,
                            ) { vm.setShowFolders(it) }
                            "showRules" -> SettingRow(def, showRulesSummary(showRules.size), onClick = onOpenShowRules)
                            "smartRename" -> SettingRow(def, smartRenameLabel(smartRename), onClick = { dialog = def.id })
                            "batterySaver" -> SwitchRow(
                                def,
                                if (saver) "On: progress updates every few seconds, the notification once a minute with the screen off" else "Off: live progress. Also the battery icon at the top of Library and Transfers",
                                saver,
                            ) { graph.power.setSaver(it) }
                            "downloadLocation" -> {
                                val free = freeSpace(destination)
                                SettingRow(def, destination + (free?.let { " · ${formatBytes(it)} free" } ?: ""), onClick = { dialog = def.id })
                            }
                            "storageAccess" -> SettingRow(
                                def,
                                when {
                                    granted && StorageAccess.usesRuntimePermission -> "Allowed"
                                    granted -> "All files access is on"
                                    StorageAccess.usesRuntimePermission -> "Not allowed: downloads can't be saved. Tap to allow"
                                    else -> "All files access is off: downloads can't be saved. Tap to turn it on"
                                },
                                error = !granted,
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) askAllFiles.launch(StorageAccess.allFilesAccessIntent(context))
                                    else if (!granted) askLegacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                },
                            )
                            "storageVolumes" -> SettingRow(def, "Check SD card writes and folder grants", onClick = onOpenStorage)
                            "nameDisplay" -> SettingRow(def, app.softfog.tbdm.ui.names.nameDisplaySummary(cleanNames, nameTemplates), onClick = { dialog = def.id })
                            "barStyle" -> SettingRow(def, bars.summary, onClick = { dialog = def.id })
                            "drawerSwipe" -> SwitchRow(
                                def,
                                if (gestures.drawerSwipe) "Swipe right from the left edge to open ☰; swipes elsewhere stay with the rows" else "Off: open it with ☰",
                                gestures.drawerSwipe,
                            ) { graph.gestures.set(gestures.copy(drawerSwipe = it)) }
                            "swipeActions" -> SettingRow(def, gestures.summary, onClick = { dialog = def.id })
                            "notifications" -> SettingRow(def, "Android's settings for TBxDM's notifications", onClick = {
                                // Android's own per-app screen (each channel, sound, on/off), the standard since Android 8.
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            })
                            "remoteAccess" -> SettingRow(def, if (hosting) "Hosting · ${attached.size} attached" else "Not hosting", onClick = onOpenRemoteAccess)
                            "diagnostics" -> SettingRow(def, "Log, log detail and power records", onClick = onOpenLog)
                            "tapTraces" -> SwitchRow(
                                def,
                                "Developer mode: each action shows its name at the top of the screen and in the log (filter “Tap”). Only on the Dev update channel",
                                tapTraces,
                            ) { app.softfog.tbdm.dev.Trace.setWanted(it) }
                            "silentInstall" -> SwitchRow(
                                def,
                                when {
                                    !silentInstall.shizuku -> "Off: Android asks before each update"
                                    shizuku == app.softfog.core.update.ShizukuStatus.Ready -> shizuku.text
                                    else -> shizuku.text + ". Until then Android asks as usual"
                                },
                                silentInstall.shizuku,
                            ) { on ->
                                updater.setShizuku(on)
                                if (on && shizuku == app.softfog.core.update.ShizukuStatus.NoPermission) scope.launch { updater.requestShizuku(); shizuku = updater.shizukuStatus() }
                            }
                            "about" -> SettingRow(def, AppInfo.HUD, onClick = onOpenAbout)
                            else -> error("No Settings row for ${def.id}")
                        }
                    }
                }
            }
        }
    }
}

/** Settings → Swipe actions on jobs (D-115): each direction on or off. */
@Composable
fun SwipeActionsDialog(g: Gestures, onChange: (Gestures) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Swipe actions on jobs") },
        text = {
            Column {
                CheckRow("Swipe right: Skip (Download again when skipped)", g.swipeRight) { onChange(g.copy(swipeRight = it)) }
                CheckRow("Swipe left: Remove, with Undo", g.swipeLeft) { onChange(g.copy(swipeLeft = it)) }
                CheckRow("Swipe left on Completed: Clear, with Undo", g.swipeCompleted) { onChange(g.copy(swipeCompleted = it)) }
                Text(
                    "A partly downloaded job, or the one downloading now, always asks before it is removed. Selection and the command bar do the same things.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = checked, onCheckedChange = null)
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
    }
}

fun retrySummary(retries: Int, maxWaitSeconds: Int, lazyRounds: Int): String {
    val r = if (retries == 0) "No retries" else "$retries retries"
    val w = if (maxWaitSeconds < 60) "$maxWaitSeconds s" else "${maxWaitSeconds / 60} min"
    val l = if (lazyRounds == 0) "no later rounds" else "$lazyRounds later rounds"
    return "$r · waits up to $w · $l"
}

@Composable
private fun SettingRow(def: SettingDef, summary: String, error: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(def.title) },
        supportingContent = { Text(summary, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun SwitchRow(def: SettingDef, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(def.title) },
        supportingContent = { Text(summary) },
        // The whole row toggles; the switch only shows the state (Material's list-with-switch pattern).
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

/** Show rules' summary line, here and on an attached session. */
fun showRulesSummary(n: Int) = when (n) {
    0 -> "None. For names TBxDM reads wrongly: make, test and order your own patterns"
    1 -> "1 rule. Make, test and order your own patterns"
    else -> "$n rules. Make, test and order your own patterns"
}

private fun smartRenameLabel(mode: String) = when (mode) {
    app.softfog.tbdm.data.SmartRename.ALWAYS -> "Always: episodes without show, season or episode in their names get them"
    app.softfog.tbdm.data.SmartRename.NEVER -> "Never: files keep TorBox's names"
    else -> "Ask when queueing files whose names lack the show, season or episode"
}

/** Smart rename (D-143): Ask · Always · Never. */
@Composable
private fun SmartRenameDialog(mode: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val sr = app.softfog.tbdm.data.SmartRename
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Smart rename") },
        text = {
            Column {
                listOf(sr.ASK to "Ask", sr.ALWAYS to "Always", sr.NEVER to "Never").forEach { (m, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(m) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = mode == m, onClick = { onPick(m) })
                        Column {
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                            Text(smartRenameLabel(m), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

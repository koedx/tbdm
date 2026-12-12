package app.softfog.tbdm.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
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
 * their screens. This is this device's own session; an attached session's Settings comes in 0.6.17.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: LibraryViewModel,
    destination: String,
    onBack: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenRemoteAccess: () -> Unit,
    onOpenLog: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val graph = (context.applicationContext as TbdmApp).graph
    val profile by graph.profiles.activeProfile.collectAsState(initial = null)
    val profiles by graph.profiles.profiles.collectAsState(initial = emptyList())
    val cap by graph.speedCap.limit.collectAsStateWithLifecycle()
    val retry by graph.retrySettings.policy.collectAsStateWithLifecycle()
    val autoSort by vm.autoSort.collectAsStateWithLifecycle()
    val saver by graph.power.saver.collectAsStateWithLifecycle()
    val hosting by graph.peers.hosting.collectAsStateWithLifecycle()
    val attached by graph.host.attached.collectAsStateWithLifecycle()

    // Storage access is re-read whenever the user comes back from Android's settings screen.
    var granted by remember { mutableStateOf(StorageAccess.granted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = StorageAccess.granted(context) }
    val askAllFiles = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { granted = StorageAccess.granted(context) }
    val askLegacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    var dialog by remember { mutableStateOf<String?>(null) }
    when (dialog) {
        "speedLimit" -> SpeedLimitDialog(onDismiss = { dialog = null })
        "retries" -> RetriesDialog(onDismiss = { dialog = null })
        "downloadLocation" -> DefaultLocationDialog(destination, onChoose = vm::chooseDefaultDestination, onDismiss = { dialog = null })
    }
    // A default change asks whether to move jobs along (D-069), here as everywhere else.
    app.softfog.tbdm.ui.tree.RelocateDialog(vm)

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { BackAction(onBack) }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            SettingSection.entries.forEach { section ->
                val defs = SettingsRegistry.all.filter { it.section == section }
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
                            "about" -> SettingRow(def, AppInfo.HUD, onClick = onOpenAbout)
                            else -> error("No Settings row for ${def.id}")
                        }
                    }
                }
            }
        }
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

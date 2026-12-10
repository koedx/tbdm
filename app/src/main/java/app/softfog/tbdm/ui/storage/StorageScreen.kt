package app.softfog.tbdm.ui.storage

import app.softfog.tbdm.ui.common.BackAction
import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.storage.CheckStep
import app.softfog.tbdm.storage.GrantedFolder
import app.softfog.tbdm.storage.PlainBackend
import app.softfog.tbdm.storage.SafBackend
import app.softfog.tbdm.storage.VolumeCheck
import app.softfog.tbdm.storage.isUnder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One storage volume as Settings → Storage volumes shows it (spec 09-storage.md). */
private data class VolumeInfo(
    val name: String,
    val root: File,
    val removable: Boolean,
    val volume: StorageVolume,
    val grants: List<GrantedFolder>,
) {
    /** Where the check writes: the default destination on internal storage, the first granted folder on a card. */
    fun checkFolder(defaultDestination: File): File =
        if (!removable) defaultDestination else grants.firstOrNull()?.root ?: root
}

private fun volumes(context: Context): List<VolumeInfo> {
    val sm = context.getSystemService(StorageManager::class.java)
    val grants = SafBackend.grants(context)
    return sm.storageVolumes.filter { it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY }.map { v ->
        // API 29 has no StorageVolume.directory; there the external storage provider's layout is used.
        val root = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) v.directory else null)
            ?: if (v.isPrimary) Environment.getExternalStorageDirectory() else File("/storage/${v.uuid}")
        VolumeInfo(v.getDescription(context), root, v.isRemovable, v, grants.filter { it.root.isUnder(root) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageScreen(defaultDestination: String, onBack: () -> Unit, onChangeDefault: (String) -> Unit = {}) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var list by remember { mutableStateOf(emptyList<VolumeInfo>()) }
    val results = remember { mutableStateMapOf<String, List<CheckStep>>() }
    var running by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) { list = withContext(Dispatchers.IO) { volumes(context) } }
    val direct = SafBackend.directEverywhere()

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val tree: Uri? = r.data?.data
        error = when {
            tree == null -> null
            tree.authority != SafBackend.EXTERNAL_STORAGE_AUTHORITY ->
                "That folder isn't on a storage volume (${tree.authority}); pick a folder on the SD card"
            else -> runCatching { SafBackend.keep(context, tree); null }.getOrElse { "Couldn't keep access to that folder: ${it.message}" }
        }
        reload++
    }

    /**
     * Checks direct writes always, and writes through the granted folder too when there is one,
     * so each device shows which way works (D-040).
     */
    val askLegacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { reload++ }
    val askAllFiles = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { reload++ }

    fun check(v: VolumeInfo) {
        val folder = v.checkFolder(File(defaultDestination))
        val backends = buildList {
            add(PlainBackend)
            if (v.removable) v.grants.firstOrNull()?.let { add(SafBackend(context.contentResolver, it)) }
        }
        running = v.root.path
        scope.launch {
            val steps = withContext(Dispatchers.IO) {
                backends.flatMap { backend ->
                    if (!folder.isDirectory) runCatching { backend.mkdirs(folder) }
                    listOf(CheckStep("Back end", true, "${folder.path}, ${backend.label}")) + VolumeCheck.run(folder, backend)
                }
            }
            results[v.root.path] = listOf(
                CheckStep("Device", true, "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), All files access: ${if (SafBackend.directEverywhere()) "on" else "off"}"),
            ) + steps
            running = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Storage volumes") },
                navigationIcon = { BackAction(onBack) },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The default download folder (D-069), changed here or from Library ⋮ → Download location.
            item {
                var changing by remember { mutableStateOf(false) }
                if (changing) app.softfog.tbdm.ui.common.DefaultLocationDialog(defaultDestination, onChoose = onChangeDefault, onDismiss = { changing = false })
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Default download folder", style = MaterialTheme.typography.titleMedium)
                        val free = app.softfog.tbdm.ui.common.freeSpace(defaultDestination)
                        Text(defaultDestination + (free?.let { " · ${formatBytes(it)} free" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                        Text("For torrents without a folder of their own.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { changing = true }) { Text("Change…") }
                    }
                }
            }
            item {
                Text(
                    "Internal storage is written directly. On Android 11 and later, All files access lets the app write an SD card directly too; " +
                        "on Android 10 the card is written through a folder you grant with Android's folder picker. " +
                        "Check writes, appends, reads back and deletes a small test file, to prove downloads will work there.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (!StorageAccess.granted(context)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("The app doesn't have storage access yet, so direct writes will fail.", color = MaterialTheme.colorScheme.error)
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) askAllFiles.launch(StorageAccess.allFilesAccessIntent(context))
                            else askLegacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        }) { Text(if (StorageAccess.usesRuntimePermission) "Allow storage access" else "Allow All files access") }
                    }
                }
            }
            error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
            items(list, key = { it.root.path }) { v ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(v.name, style = MaterialTheme.typography.titleMedium)
                        val readable = v.root.list() != null
                        Text(
                            "${v.root.path} · ${formatBytes(v.root.usableSpace)} free of ${formatBytes(v.root.totalSpace)}" +
                                if (readable) "" else " · not readable through its path",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            when {
                                !v.removable -> "Writes: direct"
                                direct -> "Writes: direct (All files access, Android 11+)"
                                v.grants.isEmpty() -> "Writes: needs a granted folder (Android 10)"
                                else -> "Writes: through granted folder"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        v.grants.forEach { g ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(g.root.path, Modifier.weight(1f).padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { SafBackend.revoke(context, g); reload++ }) { Text("Revoke") }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // A grant is needed only without All files access (Android 10); it can still be checked.
                            if (v.removable && (!direct || v.grants.isNotEmpty())) {
                                OutlinedButton(onClick = { pick.launch(v.volume.createOpenDocumentTreeIntent()) }) {
                                    Text(if (v.grants.isEmpty()) "Grant folder…" else "Grant another…")
                                }
                            }
                            Button(onClick = { check(v) }, enabled = running == null) { Text("Check") }
                        }
                        if (running == v.root.path) LinearProgressIndicator(Modifier.fillMaxWidth())
                        results[v.root.path]?.forEach { s ->
                            Text(
                                "${if (s.passed) "pass" else "fail"} · ${s.name}: ${s.detail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (s.passed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

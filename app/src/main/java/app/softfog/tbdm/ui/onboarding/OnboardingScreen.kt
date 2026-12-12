package app.softfog.tbdm.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.data.ProfileStore
import app.softfog.tbdm.download.StorageAccess
import app.softfog.tbdm.download.formatBytes

/** First run: welcome, API key, storage access and destination (spec 03-accounts-onboarding.md). */
@Composable
fun OnboardingScreen(vm: OnboardingViewModel, onDone: () -> Unit) {
    val step by vm.step.collectAsStateWithLifecycle()
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Step ${step.ordinal + 1} of ${Step.entries.size}", style = MaterialTheme.typography.labelLarge)
                when (step) {
                    Step.Welcome -> Welcome(onNext = { vm.go(Step.ApiKey) })
                    Step.ApiKey -> ApiKeyStep(vm, onNext = { vm.go(Step.Storage) })
                    Step.Storage -> StorageStep(vm, onDone = { vm.finish(); onDone() })
                }
                Spacer(Modifier.height(8.dp))
                Text(AppInfo.HUD, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Welcome(onNext: () -> Unit) {
    Text("Welcome to TBxDM", style = MaterialTheme.typography.headlineMedium)
    Text(
        "Browse your TorBox library as a tree, mark files or folders, and download them one at a time with resume.",
        style = MaterialTheme.typography.bodyLarge,
    )
    Text(
        "Browsing the cached library and editing the queue work offline. The app goes online only to refresh the library and to download.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Button(onClick = onNext, modifier = Modifier.fillMaxWidth()) { Text("Get started") }
}

@Composable
private fun ApiKeyStep(vm: OnboardingViewModel, onNext: () -> Unit) {
    val state by vm.key.collectAsStateWithLifecycle()
    // Kept only in memory for this screen; never saved in instance state.
    var key by remember { mutableStateOf("") }
    var visible by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    Text("TorBox API key", style = MaterialTheme.typography.headlineMedium)
    Text(
        "Find it in your TorBox account settings on torbox.app. It is encrypted with a key held by Android Keystore and never leaves this device.",
        style = MaterialTheme.typography.bodyMedium,
    )
    OutlinedTextField(
        value = key,
        onValueChange = { key = it },
        label = { Text("API key") },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        isError = state.error != null,
        supportingText = { state.error?.let { Text(it) } },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { clipboard.getText()?.text?.let { key = it.trim() } }) { Text("Paste") }
        TextButton(onClick = { visible = !visible }) { Text(if (visible) "Hide" else "Show") }
    }
    Button(
        onClick = { vm.checkAndSave(key, onNext) },
        enabled = !state.checking,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (state.checking) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(8.dp))
            Text("Checking with TorBox…")
        } else {
            Text("Check & save")
        }
    }
    if (state.offline) {
        OutlinedButton(onClick = { vm.saveUnchecked(key, onNext) }, modifier = Modifier.fillMaxWidth()) {
            Text("Save without checking")
        }
    }
}

@Composable
private fun StorageStep(vm: OnboardingViewModel, onDone: () -> Unit) {
    val context = LocalContext.current
    // Re-read the grant whenever the user comes back from the system settings screen.
    var granted by remember { mutableStateOf(StorageAccess.granted(context)) }
    var recheck by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = StorageAccess.granted(context); recheck++ }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        granted = StorageAccess.granted(context)
    }
    var path by rememberSaveable { mutableStateOf(ProfileStore.DEFAULT_DESTINATION) }
    var free by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(path, recheck) { free = StorageAccess.freeBytes(path) }

    Text("Storage access and download folder", style = MaterialTheme.typography.headlineMedium)
    Text(
        if (StorageAccess.usesRuntimePermission) {
            "TBxDM writes downloads straight into a folder you can open from any app, and scans it for interrupted downloads. Android asks you to allow access to files."
        } else {
            "TBxDM writes downloads straight into a folder you can open from any app, and scans it for interrupted downloads. Android shows a settings screen: turn on \"Allow access to manage all files\" for TBxDM, then come back."
        },
        style = MaterialTheme.typography.bodyMedium,
    )
    if (granted) {
        Text("Storage access granted", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    } else {
        Button(
            onClick = {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    settings.launch(StorageAccess.allFilesAccessIntent(context))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Allow storage access") }
    }
    // The default download folder (D-069): each storage's Download/torbox, or any folder from Android's picker.
    var pickError by remember { mutableStateOf<String?>(null) }
    val chooser = app.softfog.tbdm.ui.common.rememberFolderChooser(onPath = { path = it }, onError = { pickError = it }, mustCreate = false)
    Text("Download folder", style = MaterialTheme.typography.titleSmall)
    Text("$path · ${free?.let { "${formatBytes(it)} free" } ?: "free space unknown"}", style = MaterialTheme.typography.bodyMedium)
    app.softfog.tbdm.ui.common.VolumeChoices(app.softfog.tbdm.ui.common.rememberVolumes(), chooser, current = path)
    OutlinedButton(onClick = chooser.pickAny, modifier = Modifier.fillMaxWidth()) { Text("Choose folder…") }
    pickError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    Text(
        "You can change it later in Settings → Download location.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(
        onClick = { vm.setDestination(path); onDone() },
        enabled = path.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (granted) "Finish" else "Finish without storage access") }
    if (!granted) {
        Text(
            "Without storage access you can still browse and build the queue; downloads ask for access when they start.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

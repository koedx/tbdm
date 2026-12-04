package app.softfog.tbdm.ui.update

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppInfo
import app.softfog.tbdm.BuildConfig
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.update.CheckLimits
import app.softfog.tbdm.update.UpdateData
import app.softfog.tbdm.update.UpdateSchedule
import app.softfog.tbdm.update.UpdateState
import app.softfog.tbdm.update.Updater
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Settings → Updates (spec 12-updates.md): what is installed, what is new, checking and the schedule. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(updater: Updater, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by updater.store.data.collectAsStateWithLifecycle(initialValue = UpdateData())
    val state by updater.state.collectAsStateWithLifecycle()
    val available by updater.available.collectAsStateWithLifecycle(initialValue = null)
    val schedule = UpdateSchedule.of(data.schedule)
    val busy = state is UpdateState.Checking || state is UpdateState.Downloading || state == UpdateState.Installing

    Scaffold(topBar = {
        TopAppBar(title = { Text("Updates") }, navigationIcon = { TextButton(onClick = onBack) { Text("‹ Library") } })
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Installed: ${AppInfo.HUD}" + if (BuildConfig.BUILD_RUN > 0) " · build ${BuildConfig.BUILD_RUN}" else " · local build", style = MaterialTheme.typography.titleSmall)
            val latest = data.latest
            Text(
                when {
                    available != null -> "New: ${available!!.versionName ?: "?"} · build ${available!!.run} · ${formatBytes(available!!.size)}"
                    latest != null -> "Newest on GitHub: ${latest.versionName ?: "?"} · build ${latest.run}. You're up to date."
                    else -> "No check has found a build yet."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            data.lastResult?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

            // Progress and outcome: never silent.
            when (val s = state) {
                is UpdateState.Checking -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Checking GitHub…") }
                is UpdateState.Downloading -> {
                    LinearProgressIndicator(progress = { if (s.total > 0) (s.done.toFloat() / s.total).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
                    Text(s.note, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${formatBytes(s.done)} of ${formatBytes(s.total)} to fetch" +
                            (if (s.bytesPerSecond > 0) " · ${formatBytes(s.bytesPerSecond)}/s" else "") +
                            (s.etaSeconds?.let { " · ${it}s left" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                UpdateState.Installing -> Text("Waiting for Android's confirmation. Allow the update when it asks; the app then restarts.")
                UpdateState.NeedsInstallPermission -> {
                    Text("Android needs your OK once to let tbdm install updates.", color = MaterialTheme.colorScheme.error)
                    Button(onClick = {
                        updater.dismissFailure()
                        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                    }) { Text("Open the Android setting") }
                    Text("Turn on \"Allow from this source\", press back, then tap Update again.", style = MaterialTheme.typography.bodySmall)
                }
                is UpdateState.Failed -> {
                    Text(s.message, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = updater::dismissFailure) { Text("Dismiss") }
                }
                UpdateState.Idle -> Unit
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = updater::checkNow, enabled = !busy) { Text("Check now") }
                available?.let { rel ->
                    Button(onClick = { updater.install(rel) }, enabled = !busy) { Text("Update to build ${rel.run}") }
                }
                if (state is UpdateState.Downloading) OutlinedButton(onClick = updater::cancel) { Text("Cancel") }
            }
            Text(
                "Updating pauses a running download; its partial files resume afterwards. The update is rebuilt from the installed app plus only what changed, and checked against GitHub's SHA-256 before Android installs it.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Automatic checks", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            UpdateSchedule.entries.forEach { opt ->
                Row(
                    Modifier.fillMaxWidth().clickable { scope.launch { updater.setSchedule(opt) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = opt == schedule, onClick = { scope.launch { updater.setSchedule(opt) } })
                    Text(opt.label)
                }
            }
            val l = data.limits
            Text(
                "Automatic checks only look and tell you; they never download or install. They keep at least ${CheckLimits.MIN_GAP_MS / 60_000} minutes " +
                    "apart, run at most ${CheckLimits.MAX_PER_HOUR} an hour, and stop when GitHub reports fewer than ${CheckLimits.RESERVE} requests left " +
                    "(GitHub allows 60 an hour per network address). \"Check now\" always works until GitHub's limit is used up.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "GitHub requests left: ${l.remaining ?: "not known yet"}" +
                    (l.resetAtSec?.let { " · window resets ${Instant.ofEpochSecond(it).truncatedTo(ChronoUnit.MINUTES)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

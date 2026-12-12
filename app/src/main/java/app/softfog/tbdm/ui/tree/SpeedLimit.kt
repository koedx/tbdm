package app.softfog.tbdm.ui.tree

import app.softfog.tbdm.ui.remote.hostName
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.download.RetryPolicy
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.TbdmApp
import kotlinx.coroutines.launch
import app.softfog.tbdm.download.RateLimiter
import app.softfog.tbdm.download.SpeedCap
import app.softfog.tbdm.download.formatBytes

@Composable
fun rememberSpeedCap(): SpeedCap = (LocalContext.current.applicationContext as TbdmApp).graph.speedCap

/** The speed limit in force for the open session: this device's, or the attached host's (D-110). */
@Composable
fun rememberSpeedLimit(): Long {
    val remote = app.softfog.tbdm.ui.remote.LocalRemote.current
    return if (remote != null) {
        val info by remote.info.collectAsStateWithLifecycle()
        info?.speedCap ?: 0
    } else {
        val v by rememberSpeedCap().limit.collectAsStateWithLifecycle()
        v
    }
}

fun speedLabel(bps: Long) = if (bps <= 0) "No limit" else "${formatBytes(bps)}/s"

/** Picks the download speed cap (D-054); applies at once, also to a running file. */
@Composable
fun SpeedLimitDialog(onDismiss: () -> Unit) {
    val cap = rememberSpeedCap()
    val remote = app.softfog.tbdm.ui.remote.LocalRemote.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val current = rememberSpeedLimit()
    // On an attached session the host's limit is set (D-110).
    val set: (Long) -> Unit = { v -> if (remote != null) scope.launch { remote.op(app.softfog.tbdm.remote.Op.SPEED_CAP, value = v) } else cap.set(v) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (remote != null) "Download speed limit on ${remote.hostName()}" else "Download speed limit") },
        text = {
            Column {
                Text("Leaves bandwidth for other apps. Applies at once, also to the file downloading now.", style = MaterialTheme.typography.bodySmall)
                RateLimiter.CHOICES.forEach { v ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = v == current, role = Role.RadioButton, onClick = { set(v); onDismiss() }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = v == current, onClick = null)
                        Text(speedLabel(v))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/**
 * Settings → Retries (D-104, D-108): retries in place per file, the longest wait between them, and the
 * lazy rounds a skipped file gets. Applies at once, also to the run in progress.
 */
@Composable
fun RetriesDialog(onDismiss: () -> Unit) {
    val settings = (LocalContext.current.applicationContext as TbdmApp).graph.retrySettings
    val p by settings.policy.collectAsStateWithLifecycle()
    RetriesDialog(p, settings::set, onDismiss)
}

/** The retries dialog for any session's values: this device's, or a host's (D-109). */
@Composable
fun RetriesDialog(p: RetryPolicy, set: (RetryPolicy) -> Unit, onDismiss: () -> Unit, title: String = "Download retries") {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "When a download loses its connection or the server has trouble, TBxDM waits a few seconds and resumes, " +
                        "waiting longer each time. Nothing is spent while you're offline.",
                    style = MaterialTheme.typography.bodySmall,
                )
                ChoiceRow("Retries per file", RetryPolicy.RETRY_CHOICES, p.retries, { if (it == 0) "None" else "$it" }) { set(p.copy(retries = it)) }
                ChoiceRow("Longest wait between retries", RetryPolicy.WAIT_CHOICES, p.maxWaitSeconds, { if (it < 60) "$it s" else "${it / 60} min" }) { set(p.copy(maxWaitSeconds = it)) }
                ChoiceRow("Later tries for a skipped file (15, 30, 60 min apart)", RetryPolicy.ROUND_CHOICES, p.lazyRounds, { if (it == 0) "None" else "$it" }) { set(p.copy(lazyRounds = it)) }
                TextButton(onClick = { set(RetryPolicy()) }) { Text("Reset to defaults (5 · 1 min · 3)") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ChoiceRow(label: String, choices: List<Int>, current: Int, text: (Int) -> String, onPick: (Int) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { v -> FilterChip(selected = v == current, onClick = { onPick(v) }, label = { Text(text(v)) }) }
    }
}

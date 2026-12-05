package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.layout.Column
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
import app.softfog.tbdm.download.RateLimiter
import app.softfog.tbdm.download.SpeedCap
import app.softfog.tbdm.download.formatBytes

@Composable
fun rememberSpeedCap(): SpeedCap = (LocalContext.current.applicationContext as TbdmApp).graph.speedCap

fun speedLabel(bps: Long) = if (bps <= 0) "No limit" else "${formatBytes(bps)}/s"

/** Picks the download speed cap (D-054); applies at once, also to a running file. */
@Composable
fun SpeedLimitDialog(onDismiss: () -> Unit) {
    val cap = rememberSpeedCap()
    val current by cap.limit.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Download speed limit") },
        text = {
            Column {
                Text("Leaves bandwidth for other apps. Applies at once, also to the file downloading now.", style = MaterialTheme.typography.bodySmall)
                RateLimiter.CHOICES.forEach { v ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = v == current, role = Role.RadioButton, onClick = { cap.set(v); onDismiss() }),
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

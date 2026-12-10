package app.softfog.tbdm.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.remote.Pairing

/** On the host: a device asks to pair; compare the code and accept or deny (D-075). Shown over any screen. */
@Composable
fun PairRequestDialog(graph: AppGraph) {
    val req by graph.host.pairRequest.collectAsStateWithLifecycle()
    val r = req ?: return
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Pair with ${r.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${r.name} (${r.ip}) wants to attach to this session and control its queue.")
                Text(Pairing.spaced(r.code), style = MaterialTheme.typography.displaySmall)
                Text("Accept only if ${r.name} shows the same code.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { graph.host.answerPairing(true) }) { Text("Accept") } },
        dismissButton = { TextButton(onClick = { graph.host.answerPairing(false) }) { Text("Deny") } },
    )
}

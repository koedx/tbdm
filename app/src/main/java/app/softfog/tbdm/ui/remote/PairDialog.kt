package app.softfog.tbdm.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.softfog.tbdm.remote.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.remote.Pairing

/**
 * On the host: a device asks to pair; compare the code, choose its role and accept, or deny
 * (D-075, D-120). Shown over any screen. Guest is preselected: Owner is for your own devices.
 */
@Composable
fun PairRequestDialog(graph: AppGraph) {
    val req by graph.host.pairRequest.collectAsStateWithLifecycle()
    val r = req ?: return
    var role by remember(r) { mutableStateOf(Role.Guest) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Pair with ${r.name}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${r.name} (${r.ip}) wants to attach to this session.")
                Text(Pairing.spaced(r.code), style = MaterialTheme.typography.displaySmall)
                Text("Accept only if ${r.name} shows the same code.", style = MaterialTheme.typography.bodySmall)
                RolePicker(role) { role = it }
            }
        },
        confirmButton = { TextButton(onClick = { graph.host.answerPairing(role) }) { Text("Accept as ${role.label}") } },
        dismissButton = { TextButton(onClick = { graph.host.answerPairing(null) }) { Text("Deny") } },
    )
}

/** The three roles with what each may do (D-120), as radio rows. */
@Composable
fun RolePicker(selected: Role, onPick: (Role) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Role.entries.forEach { role ->
            Row(Modifier.clickable { onPick(role) }, verticalAlignment = Alignment.Top) {
                RadioButton(selected = role == selected, onClick = { onPick(role) })
                Column(Modifier.padding(top = 12.dp)) {
                    Text(role.label, style = MaterialTheme.typography.bodyMedium)
                    Text(role.blurb, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

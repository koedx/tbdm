package app.softfog.tbdm.ui.remote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.remote.GuestSender
import app.softfog.tbdm.remote.Peer
import kotlinx.coroutines.launch

/**
 * Queue on another device (D-122): files of this device's own account go to a paired host's
 * queue, by link only; Private (on by default) keeps their names off the host and encrypts the
 * ends of each file there. Progress and the outcome show in the dialog (never silent).
 */
@Composable
fun QueueOnHostDialog(graph: AppGraph, picks: List<GuestSender.Pick>, onDone: () -> Unit) {
    val context = LocalContext.current
    val peers by graph.peers.peers.collectAsStateWithLifecycle()
    val hosts = peers.filter { it.kind == Peer.Kind.Host && it.paired }
    var host by remember { mutableStateOf(hosts.firstOrNull()) }
    var private by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (busy == null) onDone() },
        title = { Text("Queue on another device") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${picks.size} file(s) · ${formatBytes(picks.sumOf { it.size })} from this device's TorBox account. This device gets the download links; your API key stays here.")
                when {
                    result != null -> Text(result!!, style = MaterialTheme.typography.bodyLarge)
                    busy != null -> Text(busy!!)
                    hosts.isEmpty() -> Text("No paired device yet. Open ☰ → Add session to attach to one first.", color = MaterialTheme.colorScheme.error)
                    else -> {
                        hosts.forEach { p ->
                            Row(Modifier.fillMaxWidth().clickable { host = p }, verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = host?.id == p.id, onClick = { host = p })
                                Text(p.display + if (p.role != app.softfog.tbdm.remote.Role.Owner) " (${p.role.label})" else "")
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Private")
                                Text(
                                    if (private) "${host?.display ?: "The other device"} sees only \"Private\", sizes and progress. Names and the start and end of each file are encrypted; unpack them here later (Remote access → Private files)."
                                    else "${host?.display ?: "The other device"} sees the names, and saves the files in Download/torbox/Guests.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Switch(checked = private, onCheckedChange = { private = it })
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                result != null -> TextButton(onClick = onDone) { Text("Close") }
                busy == null && host != null -> TextButton(onClick = {
                    val p = host ?: return@TextButton
                    busy = "Starting"
                    scope.launch {
                        result = runCatching { GuestSender(context, graph).send(p, picks, private) { busy = it } }.getOrElse { it.message ?: it.javaClass.simpleName }
                        busy = null
                    }
                }) { Text("Queue") }
                else -> Unit
            }
        },
        dismissButton = { if (busy == null && result == null) TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

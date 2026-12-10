@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.softfog.tbdm.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.remote.DEFAULT_PORT
import app.softfog.tbdm.remote.RemoteClient
import app.softfog.tbdm.remote.Subnet
import kotlinx.coroutines.launch

/**
 * Add session (spec 18-sessions.md, Connection): the tethering host (each LAN's gateway), an
 * address typed in, or a scan of this network. Pairing follows on the first connection.
 */
@Composable
fun AddSessionDialog(graph: AppGraph, onDismiss: () -> Unit, onAdded: () -> Unit) {
    val scope = rememberCoroutineScope()
    val lans = remember { graph.sessions.discovery.lans() }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var scanned by remember { mutableStateOf(false) }
    val found = remember { mutableStateListOf<Pair<String, String>>() }
    val port by graph.peers.port.collectAsStateWithLifecycle()

    fun add(address: String, p: Int, name: String? = null) {
        graph.sessions.add(address, p, name)
        onAdded()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add session") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Attach to TBxDM on another device. It must have Remote access → Host this session on.", style = MaterialTheme.typography.bodySmall)
                val gateways = lans.mapNotNull { l -> l.gateway?.let { it to l.name } }.distinctBy { it.first }
                if (gateways.isNotEmpty()) {
                    Text("Tethering host", style = MaterialTheme.typography.labelLarge)
                    gateways.forEach { (gw, net) -> OutlinedButton(onClick = { add(gw, port) }, modifier = Modifier.fillMaxWidth()) { Text("$gw · $net") } }
                }
                Text("Address", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = text, onValueChange = { text = it; error = null }, singleLine = true,
                    label = { Text("Address or address:port") }, placeholder = { Text("192.168.44.1:$DEFAULT_PORT") },
                    isError = error != null, supportingText = error?.let { { Text(it) } }, modifier = Modifier.fillMaxWidth(),
                )
                Text("This network", style = MaterialTheme.typography.labelLarge)
                if (lans.isEmpty()) Text("No local network found (Bluetooth tethering or Wi-Fi).", style = MaterialTheme.typography.bodySmall)
                else Text(lans.joinToString("\n") { "${it.name}: ${it.address}/${it.prefix}" }, style = MaterialTheme.typography.bodySmall)
                val s = scanning
                if (s != null) {
                    Text("Scanning ${s.first} of ${s.second} addresses on port $port…", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { if (s.second > 0) s.first.toFloat() / s.second else 0f }, modifier = Modifier.fillMaxWidth())
                } else OutlinedButton(enabled = lans.isNotEmpty(), onClick = {
                    found.clear(); scanned = false
                    scope.launch {
                        scanning = 0 to 0
                        val open = graph.sessions.discovery.scan(port) { d, t -> scanning = d to t }
                        open.forEach { a -> RemoteClient.probe(graph.peers, graph.sessions.discovery, a, port)?.let { found += a to it } }
                        scanning = null
                        scanned = true
                    }
                }) { Text("Scan this network") }
                Column(Modifier.heightIn(max = 240.dp)) {
                    found.forEach { (a, n) -> TextButton(onClick = { add(a, port, n) }) { Text("$n · $a") } }
                    if (scanned && found.isEmpty()) Text("No TBxDM answered on port $port.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = Subnet.parseAddress(text, port)
                if (a == null) error = "Type an address like 192.168.44.1 or 192.168.44.1:$port" else add(a.first, a.second)
            }) { Text("Connect") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

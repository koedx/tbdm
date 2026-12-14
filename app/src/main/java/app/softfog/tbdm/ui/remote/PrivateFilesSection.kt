package app.softfog.tbdm.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.AppGraph
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.remote.PrivateUnpack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Remote access → Private files (D-083, D-122): find and unpack private files made for this
 * person on any storage here (a card moved over from the host, say), and move this person's key
 * between their devices.
 */
@Composable
fun PrivateFilesSection(graph: AppGraph) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val unpacker = remember { PrivateUnpack(context.applicationContext, graph.storage, graph.privateKeys) }
    var found by remember { mutableStateOf<PrivateUnpack.Found?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Private files", style = MaterialTheme.typography.titleSmall)
        Text(
            "Files you queued as private on another device are saved there in Download/torbox/Private, with their names hidden. Move the card here (or unpack on any device with your key) to get them back.",
            style = MaterialTheme.typography.bodySmall,
        )
        val f = found
        when {
            busy != null -> Text(busy!!)
            f != null -> {
                Text(
                    listOfNotNull(
                        if (f.mine.isEmpty()) "No private files for you" else "${f.mine.size} private file(s) for you (${formatBytes(f.mineBytes)})",
                        f.others.takeIf { it > 0 }?.let { "$it for someone else (${formatBytes(f.othersBytes)}), left alone" },
                        f.unfinished.takeIf { it > 0 }?.let { "$it still downloading or incomplete" },
                    ).joinToString(" · "),
                )
                if (f.mine.isNotEmpty()) OutlinedButton(onClick = {
                    scope.launch {
                        busy = "Unpacking"
                        val sort = runCatching { graph.profiles.activeProfile.first()?.let { graph.library(it).autoSortNow() } ?: true }.getOrDefault(true)
                        val problems = unpacker.unpack(f.mine, sort) { busy = it }
                        result = if (problems.isEmpty()) "Unpacked ${f.mine.size} file(s) into Download/torbox" else "Unpacked ${f.mine.size - problems.size} of ${f.mine.size}:\n" + problems.joinToString("\n")
                        busy = null
                        found = runCatching { unpacker.scan() }.getOrNull()
                    }
                }) { Text("Unpack ${f.mine.size} here") }
            }
        }
        result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = busy == null, onClick = {
                scope.launch {
                    busy = "Looking for private files"
                    result = null
                    found = runCatching { unpacker.scan() }.getOrElse { e -> result = "Couldn't look: ${e.message}"; null }
                    busy = null
                }
            }) { Text("Find private files") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { exporting = true }) { Text("Export key…") }
            TextButton(onClick = { importing = true }) { Text("Import key…") }
        }
    }
    if (exporting) ExportKeyDialog(graph) { exporting = false }
    if (importing) ImportKeyDialog(graph) { importing = false; found = null }
}

@Composable
private fun ExportKeyDialog(graph: AppGraph, onDone: () -> Unit) {
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var text by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!working) onDone() },
        title = { Text("Export your private files key") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val t = text
                if (t == null) {
                    Text("Import it on your other devices so each can unpack your private files. Anyone with this text and the passphrase can open them.")
                    OutlinedTextField(pass, { pass = it }, label = { Text("Passphrase") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(again, { again = it }, label = { Text("Passphrase again") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    if (pass.isNotEmpty() && pass.length < 8) Text("At least 8 characters", color = MaterialTheme.colorScheme.error)
                    if (again.isNotEmpty() && again != pass) Text("The two don't match", color = MaterialTheme.colorScheme.error)
                    if (working) Text("Protecting the key…")
                } else {
                    Text("Copy this text to your other device and import it there with the same passphrase.")
                    Text(t, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            val t = text
            if (t != null) TextButton(onClick = { clipboard.setText(AnnotatedString(t)) }) { Text("Copy") }
            else TextButton(enabled = !working && pass.length >= 8 && pass == again, onClick = {
                working = true
                scope.launch { text = withContext(Dispatchers.Default) { graph.privateKeys.export(pass.toCharArray()) }; working = false }
            }) { Text("Export") }
        },
        dismissButton = { TextButton(enabled = !working, onClick = onDone) { Text(if (text != null) "Done" else "Cancel") } },
    )
}

@Composable
private fun ImportKeyDialog(graph: AppGraph, onDone: () -> Unit) {
    var key by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var said by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!working) onDone() },
        title = { Text("Import a private files key") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (done) Text("Imported. This device now unpacks private files made with that key.")
                else {
                    Text("Paste the text exported on your other device. This replaces this device's own key: private files queued from this device before can then only be unpacked where its old key is.")
                    OutlinedTextField(key, { key = it }, label = { Text("Exported key (tbdm-key1.…)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(pass, { pass = it }, label = { Text("Passphrase") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    if (working) Text("Opening the key…")
                    said?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            if (done) TextButton(onClick = onDone) { Text("Done") }
            else TextButton(enabled = !working && key.isNotBlank() && pass.isNotEmpty(), onClick = {
                working = true
                scope.launch {
                    said = withContext(Dispatchers.Default) { graph.privateKeys.import(key, pass.toCharArray()) }
                    done = said == null
                    working = false
                }
            }) { Text("Import") }
        },
        dismissButton = { if (!done) TextButton(enabled = !working, onClick = onDone) { Text("Cancel") } },
    )
}

package app.softfog.tbdm.ui.addtorrent

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.TorrentInput
import app.softfog.tbdm.download.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** `.torrent` files are small; anything bigger is not one. */
private const val MAX_TORRENT_BYTES = 8L * 1024 * 1024

/**
 * Reads a `.torrent` the user picked or opened (content:// URI). Null with a reason when it
 * can't be read or is too big.
 */
suspend fun readTorrentFile(context: android.content.Context, uri: Uri): Result<PickedFile> = withContext(Dispatchers.IO) {
    runCatching {
        val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file.torrent"
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                check(total <= MAX_TORRENT_BYTES) { "$name is over 8 MiB, so it isn't a .torrent file" }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: error("Can't open $name")
        // A .torrent is a bencoded dictionary: it starts with 'd'.
        check(bytes.isNotEmpty() && bytes[0] == 'd'.code.toByte()) { "$name doesn't look like a .torrent file" }
        PickedFile(name, bytes)
    }
}

/**
 * The Add torrent sheet (D-097): magnets and info hashes pasted or typed (one per line), or a
 * `.torrent` file from the system picker; an optional name; seeding. Adds one by one with i/N and
 * a result per item. Opened by + Add torrent, and by magnet links and `.torrent` files from other apps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTorrentSheet(c: TorrentsController) {
    val sheet by c.sheet.collectAsStateWithLifecycle()
    val s = sheet ?: return
    val run by c.addRun.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    // 1 auto, 2 yes, 3 no: TorBox's values.
    var seed by remember { mutableIntStateOf(1) }
    var fileError by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            readTorrentFile(context, uri).onSuccess { fileError = null; c.pickFile(it) }.onFailure { fileError = it.message }
        }
    }
    val parsed = remember(s.text) { TorrentInput.parse(s.text) }
    val count = parsed.items.size + if (s.file != null) 1 else 0
    val running = run?.running == true

    ModalBottomSheet(onDismissRequest = c::closeAdd, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Add torrent", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = s.text,
                onValueChange = c::editText,
                label = { Text("Magnet links or info hashes") },
                placeholder = { Text("One per line") },
                supportingText = {
                    Text(
                        when {
                            s.text.isBlank() -> "Paste magnets or 40-character info hashes, one per line"
                            // What will be added first, then what will be skipped and why (D-121).
                            parsed.unrecognised.isNotEmpty() -> (if (parsed.items.isNotEmpty()) "Ready: ${parsed.summary} · " else "") +
                                "skipped, not a magnet or hash: ${parsed.unrecognised.take(3).joinToString(", ") { "\"${it.take(24)}\"" }}" +
                                (if (parsed.unrecognised.size > 3) " +${parsed.unrecognised.size - 3}" else "")
                            else -> "Ready: ${parsed.summary}"
                        },
                        color = if (parsed.unrecognised.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = {
                    IconButton(onClick = {
                        val clip = clipboard.getText()?.text.orEmpty()
                        if (clip.isNotBlank()) c.editText(listOf(s.text, clip).filter { it.isNotBlank() }.joinToString("\n"))
                    }) { Icon(painterResource(R.drawable.ic_content_paste), contentDescription = "Paste") }
                },
                minLines = 3,
                maxLines = 8,
                enabled = !running,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Default),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker.launch(arrayOf("application/x-bittorrent", "application/octet-stream")) }, enabled = !running) {
                    Text(if (s.file == null) "Choose .torrent file" else "Choose another")
                }
                s.file?.let { f ->
                    Text("${f.name} · ${formatBytes(f.bytes.size.toLong())}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = { c.pickFile(null) }, enabled = !running) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove file") }
                }
            }
            fileError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (count == 1) OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true, enabled = !running,
                label = { Text("Name (optional)") }, modifier = Modifier.fillMaxWidth(),
            )
            Text("Seeding on TorBox", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(1 to "Auto", 2 to "Yes", 3 to "No").forEachIndexed { i, (v, label) ->
                    SegmentedButton(
                        selected = seed == v, onClick = { seed = v }, enabled = !running,
                        shape = SegmentedButtonDefaults.itemShape(i, 3),
                    ) { Text(label) }
                }
            }
            run?.let { r ->
                if (r.running) {
                    Text("Adding ${minOf(r.done + 1, r.total)} of ${r.total}…", style = MaterialTheme.typography.labelLarge)
                    LinearProgressIndicator(progress = { r.done.toFloat() / r.total }, modifier = Modifier.fillMaxWidth())
                }
                r.results.forEach { o ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(o.label, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        Text(
                            (if (o.ok) "" else "Not added: ") + o.message,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (o.ok) FontWeight.Normal else FontWeight.Medium,
                            color = if (o.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (!r.running && r.results.any { !it.ok }) Text(
                    "What wasn't added is still above: fix it or tap Add again.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = c::closeAdd) { Text(if (run != null && !running) "Done" else "Cancel") }
                Button(
                    onClick = { c.add(name.takeIf { count == 1 }, seed) },
                    enabled = count > 0 && !running,
                    modifier = Modifier.padding(start = 8.dp).heightIn(min = 40.dp),
                ) { Text(if (count > 1) "Add $count" else "Add") }
            }
        }
    }
}

/**
 * Remove from TorBox (D-097): names what goes, keeps a copy in the Archive unless unticked, and
 * says so plainly when the removal is permanent.
 */
@Composable
fun RemoveTorrentDialog(c: TorrentsController) {
    val ask by c.removeAsk.collectAsStateWithLifecycle()
    val a = ask ?: return
    val removing by c.removing.collectAsStateWithLifecycle()
    var keep by remember(a) { mutableStateOf(true) }
    val one = a.torrents.singleOrNull()
    AlertDialog(
        onDismissRequest = c::cancelRemove,
        icon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
        title = { Text(if (one != null) "Remove from TorBox?" else "Remove ${a.torrents.size} torrents from TorBox?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    (one?.name?.let { "$it\n" } ?: "") + "${a.files} file(s) · ${formatBytes(a.size)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Files already saved on this device stay where they are.", style = MaterialTheme.typography.bodySmall)
                if (a.pendingJobs > 0) Text("${a.pendingJobs} queued file(s) leave the queue.", style = MaterialTheme.typography.bodySmall)
                if (a.downloadingNow != null) Text(
                    "${a.downloadingNow} is downloading now. Pause downloads first, then remove it.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = keep, onCheckedChange = { keep = it }, enabled = !removing)
                    Column {
                        Text("Keep a copy in Archive", style = MaterialTheme.typography.bodyMedium)
                        Text("Its name, files and info hash, so you can add it back later", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!keep) Text(
                    "TorBox deletes it from your account and TBxDM keeps nothing. This can't be undone.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                )
                if (removing) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = { c.confirmRemove(keep) }, enabled = a.downloadingNow == null && !removing) {
                Text(if (keep) "Archive and remove" else "Remove permanently", color = if (keep) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = c::cancelRemove, enabled = !removing) { Text("Cancel") } },
    )
}

/** The + Add torrent button (extended FAB): shrinks to + while the list scrolls. */
@Composable
fun AddTorrentFab(expanded: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.ExtendedFloatingActionButton(
        onClick = onClick,
        expanded = expanded,
        icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(24.dp)) },
        text = { Text("Add torrent") },
    )
}

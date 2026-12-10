package app.softfog.tbdm.ui.addtorrent

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.TorrentRecordEntity
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.ui.LocalTime
import java.time.Instant

/** "Mar 3, 2025" from a stored UTC time, in the device's zone (year only when not this year). */
fun shortDateUtc(iso: String?): String? = iso?.let { runCatching { LocalTime.shortDate(Instant.parse(it).toEpochMilli()) }.getOrNull() }

/**
 * Library → Archive (D-100): torrents removed from TorBox with "Keep a copy in Archive", laid out
 * like the TorBox tab's rows. Works offline; Restore needs the network.
 */
@Composable
fun ArchiveTab(c: TorrentsController, query: String, modifier: Modifier = Modifier) {
    val list by c.archive.collectAsStateWithLifecycle()
    val total by c.archivedCount.collectAsStateWithLifecycle()
    val sort by c.sort.collectAsStateWithLifecycle()
    val restoring by c.restoring.collectAsStateWithLifecycle()
    val offer by c.importOffer.collectAsStateWithLifecycle()
    LaunchedEffect(query) { c.setQuery(query) }
    LaunchedEffect(Unit) { c.checkImport() }
    val clipboard = LocalClipboardManager.current
    var expanded by remember { mutableStateOf(setOf<String>()) }

    Column(modifier) {
        // Header: count and the sort menu (the top bar's Sort belongs to the TorBox tab).
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (list != null && list!!.size != total) "${list!!.size} of $total archived" else "$total archived",
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f),
            )
            var menu by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ic_sort), contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" ${sort.first.label}")
                    Icon(painterResource(if (sort.second) R.drawable.ic_arrow_down else R.drawable.ic_arrow_up), contentDescription = if (sort.second) "Descending" else "Ascending", modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    ArchiveSort.entries.forEach { f ->
                        DropdownMenuItem(
                            text = { Text(f.label) },
                            trailingIcon = {
                                if (sort.first == f) Icon(
                                    painterResource(if (sort.second) R.drawable.ic_arrow_down else R.drawable.ic_arrow_up),
                                    contentDescription = if (sort.second) "Descending" else "Ascending",
                                )
                            },
                            onClick = { c.tapSort(f) },
                        )
                    }
                }
            }
        }
        offer?.let { doc ->
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Archive file from ${LocalTime.dateTimeIso(doc.writtenAt)}: ${doc.torrents.size} torrent(s)",
                        color = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = c::dismissImport) { Text("Not now") }
                    TextButton(onClick = c::importArchive) { Text("Import") }
                }
            }
        }
        HorizontalDivider()
        val items = list
        when {
            items == null -> Unit
            items.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (total > 0) "No archived torrent matches the filter."
                    else "Torrents you remove with \"Keep a copy in Archive\" show up here, so you can add them back later.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(items, key = { it.torrentKey }) { r ->
                    val open = r.torrentKey in expanded
                    ArchiveRow(
                        r, open, restoring = restoring == r.torrentKey,
                        onToggle = { expanded = if (open) expanded - r.torrentKey else expanded + r.torrentKey },
                        onRestore = { c.askRestore(r) },
                        onCopyMagnet = { r.restoreMagnet?.let { clipboard.setText(AnnotatedString(it)) } },
                        onForget = { c.askForget(r) },
                    )
                    if (open) r.files.forEach { f ->
                        Row(Modifier.fillMaxWidth().padding(start = 60.dp, end = 16.dp, top = 2.dp, bottom = 2.dp)) {
                            Text(f.path.substringAfter('/'), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Text(formatBytes(f.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    RestoreDialog(c)
    ForgetDialog(c)
}

@Composable
private fun ArchiveRow(
    r: TorrentRecordEntity, open: Boolean, restoring: Boolean,
    onToggle: () -> Unit, onRestore: () -> Unit, onCopyMagnet: () -> Unit, onForget: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onToggle).padding(start = 12.dp, end = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(32.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(if (open) R.drawable.ic_expand_more else R.drawable.ic_chevron_right),
                contentDescription = if (open) "Collapse" else "Expand", tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(r.name, style = MaterialTheme.typography.titleSmall)
            Text("${r.fileCount} files · ${formatBytes(r.size)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                listOfNotNull(
                    shortDateUtc(r.firstAddedAt)?.let { "added: $it" },
                    shortDateUtc(r.archivedAt)?.let { "archived: $it" },
                    if (r.magnet == null && r.torrentFile == null) "hash only" else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            r.restoreError?.let { Text("! Last restore: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
        var menu by remember { mutableStateOf(false) }
        if (restoring) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
        else IconButton(onClick = onRestore) { Icon(painterResource(R.drawable.ic_unarchive), contentDescription = "Restore to TorBox") }
        Box {
            IconButton(onClick = { menu = true }) { Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Restore to TorBox…") }, onClick = { menu = false; onRestore() }, enabled = !restoring)
                DropdownMenuItem(text = { Text("Copy magnet") }, onClick = { menu = false; onCopyMagnet() }, enabled = r.restoreMagnet != null)
                DropdownMenuItem(text = { Text("Delete from Archive…") }, onClick = { menu = false; onForget() })
            }
        }
    }
}

@Composable
private fun RestoreDialog(c: TorrentsController) {
    val ask by c.restoreAsk.collectAsStateWithLifecycle()
    val r = ask ?: return
    AlertDialog(
        onDismissRequest = c::cancelRestore,
        icon = { Icon(painterResource(R.drawable.ic_unarchive), contentDescription = null) },
        title = { Text("Restore to TorBox?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${r.name}\n${r.fileCount} file(s) · ${formatBytes(r.size)}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    when {
                        r.torrentFile != null -> "Added back from its saved .torrent file."
                        r.magnet != null -> "Added back from its saved magnet link."
                        else -> "Only its info hash is saved: this works if TorBox still has it cached."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("It keeps its first-added date, ${shortDateUtc(r.firstAddedAt) ?: "unknown"}, and leaves the Archive once TorBox takes it.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = c::confirmRestore) { Text("Restore") } },
        dismissButton = { TextButton(onClick = c::cancelRestore) { Text("Cancel") } },
    )
}

@Composable
private fun ForgetDialog(c: TorrentsController) {
    val ask by c.forgetAsk.collectAsStateWithLifecycle()
    val r = ask ?: return
    AlertDialog(
        onDismissRequest = c::cancelForget,
        title = { Text("Delete from Archive?") },
        text = { Text("${r.name}\n\nTBxDM forgets its files, info hash and dates. It isn't in TorBox either, so you'd have to find it again yourself.") },
        confirmButton = { TextButton(onClick = c::confirmForget) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = c::cancelForget) { Text("Cancel") } },
    )
}

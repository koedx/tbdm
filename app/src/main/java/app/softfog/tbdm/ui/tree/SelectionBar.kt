package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.ui.common.IconAction

/**
 * The contextual command bar (D-052): shown while anything is selected. Select first, then
 * choose the action; nothing here runs on its own. Close (×) clears the selection.
 */
@Composable
fun SelectionBar(vm: LibraryViewModel, filtering: Boolean) {
    val files by vm.selection.collectAsStateWithLifecycle()
    val selectedKeys by vm.selected.collectAsStateWithLifecycle()
    val torrents by vm.torrents.collectAsStateWithLifecycle()
    if (selectedKeys.isEmpty()) return
    var more by remember { mutableStateOf(false) }
    var onHost by remember { mutableStateOf(false) }
    var moveTo by remember { mutableStateOf(0) }
    if (moveTo > 0) MoveToDialog(vm, moveTo, onDismiss = { moveTo = 0 }, selected = files.size)
    var collect by remember { mutableStateOf<List<Long>?>(null) }
    collect?.let { ids -> CollectShowDialog(vm, ids, onDismiss = { collect = null }, onDone = { collect = null; vm.clearSelection() }) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val graph = (context.applicationContext as app.softfog.tbdm.TbdmApp).graph
    if (onHost) {
        val names = torrents.orEmpty().associate { it.id to it.name }
        app.softfog.tbdm.ui.remote.QueueOnHostDialog(
            graph,
            files.map { app.softfog.tbdm.remote.GuestSender.Pick(it.torrentId, it.fileId, names[it.torrentId] ?: "", it.path, it.size) },
        ) { onHost = false; vm.clearSelection() }
    }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(R.drawable.ic_close, "Clear selection", onClick = vm::clearSelection)
                Text(
                    "${files.size} selected · ${formatBytes(files.sumOf { it.size })}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
                IconAction(R.drawable.ic_select_all, if (filtering) "Select all shown" else "Select all", onClick = vm::selectAllShown)
                Box {
                    IconAction(R.drawable.ic_more_vert, "More selection actions", onClick = { more = true })
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text(if (filtering) "Invert (shown files)" else "Invert") }, onClick = { more = false; vm.invertShown() })
                        DropdownMenuItem(text = { Text("Skip (keep in queue, don't download)") }, onClick = { more = false; vm.skipSelection() })
                        // This device's own files onto another device's queue (D-122); not from an attached session's library.
                        if (vm.remote == null) DropdownMenuItem(text = { Text("Queue on another device…") }, onClick = { more = false; onHost = true })
                        // Watched and "Saved on…" (D-063).
                        DropdownMenuItem(text = { Text("Mark watched") }, onClick = { more = false; vm.saved.markWatched(files); vm.clearSelection() })
                        DropdownMenuItem(text = { Text("Clear watched") }, onClick = { more = false; vm.saved.clearWatched(files); vm.clearSelection() })
                        DropdownMenuItem(text = { Text("Saved on… (copies made elsewhere)") }, onClick = { more = false; vm.saved.askMarkSaved(files); vm.clearSelection() })
                        // Move to… (D-131): the selected files with a download TBxDM can move; filter Attached: Only first to pick just those.
                        val movable = vm.movableSelection()
                        if (movable > 0) DropdownMenuItem(text = { Text("Move to…") }, onClick = { more = false; moveTo = movable })
                        // Show folders (D-137): the torrents of the selected files, collected into one show.
                        val touched = files.map { it.torrentId }.distinct()
                        if (touched.isNotEmpty()) DropdownMenuItem(
                            text = { Text("Collect into show…" + if (touched.size > 1) " (${touched.size} torrents)" else "") },
                            onClick = { more = false; collect = touched },
                        )
                        // The selected files' torrents, one link or hash per line; the selection stays.
                        if (touched.isNotEmpty()) CopyTorrentItems(vm, remember(torrents, touched) { torrents.orEmpty().filter { it.id in touched } }, onDone = { more = false })
                        // Whole torrents only (D-097): every file of each one selected.
                        val whole = files.groupBy { it.torrentId }.filter { (id, f) -> torrents.orEmpty().firstOrNull { it.id == id }?.fileCount == f.size }.keys
                        if (whole.isNotEmpty()) DropdownMenuItem(
                            text = { Text("Remove ${if (whole.size == 1) "torrent" else "${whole.size} torrents"} from TorBox…") },
                            onClick = { more = false; vm.askRemoveTorrents(whole) },
                        )
                        DropdownMenuItem(text = { Text("Clear selection") }, onClick = { more = false; vm.clearSelection() })
                    }
                }
            }
            // The main actions carry text labels: clearer than icons alone for verbs that change the queue.
            Row(Modifier.padding(bottom = 4.dp)) {
                TextButton(onClick = vm::queueSelection) {
                    Icon(painterResource(R.drawable.ic_playlist_add), contentDescription = null)
                    Text("  Add to queue")
                }
                TextButton(onClick = vm::dequeueSelection) {
                    Icon(painterResource(R.drawable.ic_remove_queue), contentDescription = null)
                    Text("  Remove from queue")
                }
            }
        }
    }
}

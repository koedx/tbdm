package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.R
import app.softfog.tbdm.data.EndpointEntity
import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.data.SavedPaths
import app.softfog.tbdm.data.SavedState
import app.softfog.tbdm.data.StorageKind
import app.softfog.tbdm.download.formatBytes

/**
 * "Where it is" (D-131): a tap on a row's saved label. The catalog's answer for the item: each
 * place holding copies of its files, whether that place is attached, and per file (for a file row)
 * found, not attached or not found. Actions: Relink a copy not found, Move to… for what can move,
 * Open in Saved. Nothing here changes a record by itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhereItIsSheet(node: Node, vm: LibraryViewModel, onOpenSaved: (String) -> Unit, onMove: () -> Unit, onDismiss: () -> Unit) {
    val records by vm.saved.records.collectAsStateWithLifecycle()
    val states by vm.saved.states.collectAsStateWithLifecycle()
    val endpoints by vm.saved.endpoints.collectAsStateWithLifecycle()
    val files = remember(node) { TreeBuilder.filesUnder(node) }
    val copies = remember(files, records) { copiesOf(files, records) }
    val byPlace = remember(copies, endpoints) {
        val eps = endpoints.associateBy { it.id }
        copies.groupBy { it.endpointId }.map { (id, recs) -> eps[id] to recs }.sortedBy { (e, _) -> e?.name ?: "" }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Where it is", style = MaterialTheme.typography.titleMedium)
            Text(node.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            if (byPlace.isEmpty()) Text("No saved copy is recorded yet.", style = MaterialTheme.typography.bodyMedium)
            byPlace.forEach { (e, recs) -> PlaceBlock(e, recs, states, node is Node.File) { r -> onDismiss(); vm.saved.openRelink(r) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.movableIn(node) > 0) TextButton(onClick = onMove) { Text("Move to…") }
                TextButton(onClick = { onDismiss(); onOpenSaved(node.name) }) { Text("Open in Saved") }
            }
        }
    }
}

@Composable
private fun PlaceBlock(e: EndpointEntity?, recs: List<SavedFileEntity>, states: Map<String, SavedState>, perFile: Boolean, onRelink: (SavedFileEntity) -> Unit) {
    val attached = recs.any { states[SavedPaths.recordKey(it)] == SavedState.Here || states[SavedPaths.recordKey(it)] == SavedState.Missing }
    val notFound = recs.count { states[SavedPaths.recordKey(it)] == SavedState.Missing }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            app.softfog.tbdm.ui.common.StorageGlyph(StorageKind.of(e).bit, away = !attached, Modifier.padding(end = 8.dp), size = 18.dp)
            Text(e?.name ?: recs.first().endpointId, style = MaterialTheme.typography.titleSmall)
        }
        Text(
            listOfNotNull(
                when { e?.volumeId == null -> "another device"; attached -> "attached"; else -> "not attached" },
                "${recs.size} file${if (recs.size == 1) "" else "s"} · ${formatBytes(recs.sumOf { it.size })}",
                notFound.takeIf { it > 0 }?.let { "not found: $it" },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = if (notFound > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 26.dp),
        )
        if (perFile) recs.forEach { r ->
            val st = states[SavedPaths.recordKey(r)]
            Row(Modifier.padding(start = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.relPath, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2)
                if (st == SavedState.Missing) TextButton(onClick = { onRelink(r) }) {
                    Icon(painterResource(R.drawable.ic_help_outline), contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                    Text(" Relink…")
                }
            }
        }
    }
}

/** The saved records of [files]: same torrent and TorBox path, as Saved matches them (D-063). */
internal fun copiesOf(files: List<Node.File>, records: List<SavedFileEntity>): List<SavedFileEntity> {
    val wanted = files.mapTo(HashSet()) { it.torrentId to it.path }
    val ids = files.mapTo(HashSet()) { it.torrentId to it.fileId }
    return records.filter { (it.torrentId to it.path) in wanted || (it.torrentId to it.fileId) in ids }
}

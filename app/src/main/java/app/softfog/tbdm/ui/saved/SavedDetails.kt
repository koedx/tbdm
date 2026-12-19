package app.softfog.tbdm.ui.saved

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.data.EndpointEntity
import app.softfog.tbdm.data.SavedFileEntity
import app.softfog.tbdm.data.SavedState
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.storage.OpenFile
import app.softfog.tbdm.ui.LocalTime
import java.io.File

/**
 * One saved file's details (D-143), from a tap on its row: name, size, where it is (full path,
 * tap to copy), its state and when it was saved; Open (the default app for its type), Open with…
 * (always the chooser), Share, and Relink or Forget. Open and Share need the copy here: a copy on a
 * card that's out, another device or an attached session's host says where to open it instead.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SavedDetailsSheet(
    r: SavedFileEntity, endpoint: EndpointEntity?, state: SavedState?, root: File?, remoteHost: String?,
    onRelink: () -> Unit, onForget: () -> Unit, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val file = root?.let { File(it, r.relPath) }
    val here = state == SavedState.Here && file != null && remoteHost == null
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(r.relPath.substringAfterLast('/'), style = MaterialTheme.typography.titleMedium)
            Text(
                listOfNotNull(
                    formatBytes(r.size),
                    when (r.source) { "found" -> "found on disk"; "marked" -> "marked by you"; else -> "downloaded" } + " " + LocalTime.shortDateTimeIso(r.finishedAt),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val place = endpoint?.name ?: "?"
            val folder = r.relPath.substringBeforeLast('/', "")
            app.softfog.tbdm.ui.tree.PathLineText(
                app.softfog.tbdm.ui.tree.LocationLine.relative(app.softfog.tbdm.data.StorageKind.of(endpoint), null, folder),
                file?.parent ?: "$place: /$folder", glyph = true,
            )
            Text(
                when {
                    remoteHost != null -> "On $remoteHost: open it there."
                    state == SavedState.Here -> "Here, on $place"
                    state == SavedState.Away -> if (endpoint?.volumeId == null) "On $place, another device: open it there." else "On $place, which isn't attached now."
                    state == SavedState.Missing -> "Not found on $place: it was moved, renamed or deleted. Relink finds it again."
                    else -> "Checking…"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (state == SavedState.Missing) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                FilledTonalButton(enabled = here, onClick = { OpenFile.open(context, file!!, choose = false) }) { Text("Open") }
                OutlinedButton(enabled = here, onClick = { OpenFile.open(context, file!!, choose = true) }) { Text("Open with…") }
                OutlinedButton(enabled = here, onClick = { OpenFile.share(context, listOf(file!!)) }) { Text("Share") }
                if (state == SavedState.Missing) OutlinedButton(onClick = { onDismiss(); onRelink() }) { Text("Relink…") }
                TextButton(onClick = { onDismiss(); onForget() }) { Text("Forget") }
            }
        }
    }
}

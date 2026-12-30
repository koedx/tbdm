package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.softfog.tbdm.data.SavedPaths
import app.softfog.tbdm.data.StorageKind
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.ui.common.StorageGlyph

/**
 * The storage line (D-138, spec 05-tree-ui.md): one line per storage volume the downloads use,
 * above the download strip in Library and Transfers. "32G · 12.4 GiB free of 29.7 GiB · queue
 * needs 3.1 GiB" and a slim bar: used, then what the queue still needs, tertiary when under 1 GiB
 * would be left and the error colour when the queue doesn't fit (Start's own rule). A card that is
 * out reads "not attached", without figures. Tap: the
 * default download folder; long press: each volume's figures in full.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StorageLine(vm: LibraryViewModel) {
    val uses by vm.storageUse.collectAsStateWithLifecycle()
    val endpoints by vm.saved.endpoints.collectAsStateWithLifecycle()
    val destination by vm.destination.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshStorage() }
    if (uses.isEmpty()) return
    var changeDefault by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    if (changeDefault) app.softfog.tbdm.ui.common.DefaultLocationDialog(destination, onChoose = vm::chooseDefaultDestination, onDismiss = { changeDefault = false })
    val primary = app.softfog.tbdm.storage.SafBackend.primaryRoot.path
    fun nameOf(u: StorageUse): Pair<StorageKind, String> {
        val at = SavedPaths.locate(u.sample, primary)
        val kind = when (at?.volumeId) { null -> StorageKind.Device; SavedPaths.PRIMARY -> StorageKind.Internal; else -> StorageKind.Card }
        val name = at?.volumeId?.let { id -> endpoints.firstOrNull { it.volumeId == id }?.name ?: if (id == SavedPaths.PRIMARY) "Internal" else "SD ${id.take(4)}" } ?: u.volume
        return kind to name
    }
    Box {
        Column(
            Modifier.fillMaxWidth().combinedClickable(
                onClickLabel = "Change the default download folder", onClick = { changeDefault = true },
                onLongClickLabel = "Show storage details", onLongClick = { details = true },
            ).padding(vertical = 4.dp),
        ) {
            uses.forEach { u ->
                val (kind, name) = nameOf(u)
                val tint = levelColor(u.level)
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    StorageGlyph(kind.bit, away = false, size = 14.dp)
                    Text(
                        " " + storageText(Breadcrumb.shortName(name), u),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (u.level == StorageUse.Level.Ok) MaterialTheme.colorScheme.onSurfaceVariant else tint,
                    )
                }
                // The shared gauge (D-140): same inset and height as the download strip's.
                if (u.total != null) app.softfog.tbdm.ui.common.Meter(
                    listOf(u.usedShare to MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f), u.needShare to tint),
                    Modifier.padding(top = 2.dp, bottom = 2.dp),
                )
            }
        }
        DropdownMenu(expanded = details, onDismissRequest = { details = false }) {
            uses.forEach { u ->
                val (_, name) = nameOf(u)
                Text(
                    "$name\n${u.sample}\n" + listOfNotNull(
                        u.free?.let { "Free: ${formatBytes(it)}" },
                        u.total?.let { "Size: ${formatBytes(it)}" },
                        "Queue still needs: ${formatBytes(u.need)}",
                        u.free?.let { "Left after the queue: ${formatBytes((it - u.need).coerceAtLeast(0))}" },
                    ).joinToString("\n") + if (!u.attached) "\nNot attached. Put it back, or select its jobs in Transfers and use ⋮ → Move to…" else when (u.level) {
                        StorageUse.Level.Short -> "\nThe queue doesn't fit: Start will stop before it begins."
                        StorageUse.Level.Low -> "\nUnder 1 GiB will be left."
                        StorageUse.Level.Ok -> ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 320.dp),
                )
            }
        }
    }
}

/** "32G · 12.4 GiB free of 29.7 GiB · queue needs 3.1 GiB", leaving out what isn't known or is nothing. */
internal fun storageText(name: String, u: StorageUse): String = listOfNotNull(
    name,
    when {
        !u.attached -> "not attached"
        u.free == null -> "free space unknown"
        u.total != null -> "${formatBytes(u.free)} free of ${formatBytes(u.total)}"
        else -> "${formatBytes(u.free)} free"
    },
    if (u.need > 0) "queue needs ${formatBytes(u.need)}" + if (u.attached && u.level == StorageUse.Level.Short) ": doesn't fit" else "" else null,
).joinToString(" · ")

@Composable
private fun levelColor(level: StorageUse.Level): Color = when (level) {
    StorageUse.Level.Ok -> MaterialTheme.colorScheme.primary
    StorageUse.Level.Low -> MaterialTheme.colorScheme.tertiary
    StorageUse.Level.Short -> MaterialTheme.colorScheme.error
}

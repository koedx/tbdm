package app.softfog.tbdm.ui.tree

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.R

/**
 * The location line under a row (D-138, D-140): where the file's folder is, from the storage's ⌂.
 * It wraps, never cut short, so the whole path is always readable (user rule, D-140). A tap shows
 * [full] with Copy. Used by Active, Completed and Saved.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PathLineText(short: LocationLine.Short, full: String, glyph: Boolean = true) {
    val context = LocalContext.current
    var popup by remember(full) { mutableStateOf(false) }
    Box {
        FlowRow(
            Modifier.clickable(onClickLabel = "Show the full folder") { popup = true }.padding(top = 2.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            if (glyph) app.softfog.tbdm.ui.common.StorageGlyph(short.kind.bit, away = false, size = 12.dp)
            short.storage?.let { Text(" $it", style = MaterialTheme.typography.bodySmall, color = ink) }
            if (short.home) Icon(painterResource(R.drawable.ic_home), contentDescription = "torbox folder", tint = ink, modifier = Modifier.padding(start = 2.dp).size(13.dp))
            // Each folder is its own piece, so the line breaks between folders, not inside one.
            short.pieces.forEach { p -> Text(" › $p", style = MaterialTheme.typography.bodySmall, color = ink) }
        }
        DropdownMenu(expanded = popup, onDismissRequest = { popup = false }) {
            Text(full, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 320.dp))
            DropdownMenuItem(
                text = { Text("Copy path") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_content_paste), contentDescription = null) },
                onClick = { app.softfog.tbdm.ui.common.Copy.text(context, "Path", full, "the path"); popup = false },
            )
        }
    }
}

/** A job's folder (absolute) as its location line: short from ⌂, or the full folder ([full] mode). */
@Composable
internal fun LocationText(folder: String, full: Boolean) {
    val names = LocalLocationNames.current
    if (full) {
        PathLineText(LocationLine.Short(app.softfog.tbdm.data.StorageKind.Device, null, false, listOf(folder)), folder, glyph = false)
        return
    }
    val s = remember(folder, names) { LocationLine.short(folder, app.softfog.tbdm.storage.SafBackend.primaryRoot.path) { id -> names[id]?.let(Breadcrumb::shortName) } }
    PathLineText(s, folder)
}

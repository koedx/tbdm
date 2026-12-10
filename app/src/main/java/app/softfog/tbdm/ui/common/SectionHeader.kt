package app.softfog.tbdm.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.R
import app.softfog.tbdm.download.formatBytes
import app.softfog.tbdm.ui.tree.SectionInfo

/**
 * A category section's header (D-090, D-091): a list subheader pinned while its section scrolls
 * (the caller puts it in a LazyColumn stickyHeader), with the expand arrow and counts,
 * "Movies · 3 torrents · 7 files · 41 GiB". Tapping it closes or opens the section.
 */
@Composable
fun SectionHeaderRow(info: SectionInfo, collapsed: Boolean, onToggle: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onToggle).padding(start = 12.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(if (collapsed) R.drawable.ic_chevron_right else R.drawable.ic_expand_more),
                contentDescription = if (collapsed) "Open section" else "Close section",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp),
            )
            Text(info.category.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(
                " · ${count(info.torrents, "torrent")} · ${count(info.files, "file")} · ${formatBytes(info.size)}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            )
        }
    }
    HorizontalDivider()
}

private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

/** A Material filter chip with a check while on (D-063, D-090): its state reads in words. */
@Composable
fun ToggleChip(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    FilterChip(
        selected = on,
        onClick = { onChange(!on) },
        label = { Text(label) },
        leadingIcon = if (on) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else null,
    )
}

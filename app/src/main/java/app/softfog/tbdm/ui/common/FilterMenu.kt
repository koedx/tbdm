package app.softfog.tbdm.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.R

/** One item of the filter menu. */
sealed interface MenuEntry

/** A checkable item. [filter] items hide things, so while on they light the button's dot. */
data class MenuToggle(val label: String, val on: Boolean, val filter: Boolean, val onChange: (Boolean) -> Unit) : MenuEntry

/**
 * One of a set of choices, such as a sort field (D-123, compact screens): the chosen one shows
 * its direction ([descending]), as the Sort menu does (Google Drive's pattern).
 */
data class MenuPick(val label: String, val chosen: Boolean, val descending: Boolean, val onClick: () -> Unit) : MenuEntry

/**
 * A three-way facet (D-131): Any, Only or Hide, as a segmented button beside the label. While not
 * Any it narrows the list, so it lights the button's dot like a filter toggle.
 */
data class MenuFacet(
    val label: String, val note: String?, val mode: app.softfog.tbdm.ui.tree.FacetMode,
    val onChange: (app.softfog.tbdm.ui.tree.FacetMode) -> Unit,
) : MenuEntry

/** A plain action; the menu closes after it. */
data class MenuAction(val label: String, val onClick: () -> Unit) : MenuEntry

/** A titled group of the filter menu: "Sort by", "Show" (filters), "Group" (layout), "View". */
data class MenuSection(val title: String, val items: List<MenuEntry>)

/**
 * The filter menu (D-123, spec 14-ui-conventions.md): Material's `filter_list` funnel opening
 * checkable items grouped under titles, as Gmail's and Files' filter menus do. It replaces the row
 * of filter chips, saving a row. A dot on the button while any filter hides something, so nothing
 * is hidden silently; the screen also says how many are hidden.
 */
@Composable
fun FilterMenuButton(sections: List<MenuSection>) {
    var open by remember { mutableStateOf(false) }
    val active = sections.any { s -> s.items.any { (it is MenuToggle && it.filter && it.on) || (it is MenuFacet && it.mode != app.softfog.tbdm.ui.tree.FacetMode.Any) } }
    Box {
        IconButton(onClick = { open = true }) {
            BadgedBox(badge = { if (active) Badge() }) {
                Icon(painterResource(R.drawable.ic_filter_list), contentDescription = if (active) "Filters (some on)" else "Filters")
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            sections.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider()
                Text(
                    s.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                )
                s.items.forEach { e ->
                    when (e) {
                        // The menu stays open for toggles and picks, so several can be changed in one go.
                        is MenuToggle -> DropdownMenuItem(
                            text = { Text(e.label) },
                            leadingIcon = { Checkbox(checked = e.on, onCheckedChange = null) },
                            onClick = { e.onChange(!e.on) },
                        )
                        is MenuPick -> DropdownMenuItem(
                            text = { Text(e.label) },
                            trailingIcon = {
                                if (e.chosen) Icon(
                                    painterResource(if (e.descending) R.drawable.ic_arrow_down else R.drawable.ic_arrow_up),
                                    contentDescription = if (e.descending) "Descending" else "Ascending",
                                )
                            },
                            onClick = e.onClick,
                        )
                        is MenuAction -> DropdownMenuItem(text = { Text(e.label) }, onClick = { open = false; e.onClick() })
                        is MenuFacet -> FacetRow(e)
                    }
                }
            }
        }
    }
}

/** One facet's row: its label (and note), then Any · Only · Hide (D-131). The menu stays open. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FacetRow(e: MenuFacet) {
    androidx.compose.foundation.layout.Row(
        Modifier.padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Column(Modifier.widthIn(min = 96.dp).padding(end = 12.dp)) {
            Text(e.label, style = MaterialTheme.typography.bodyLarge)
            e.note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        val modes = app.softfog.tbdm.ui.tree.FacetMode.entries
        androidx.compose.material3.SingleChoiceSegmentedButtonRow {
            modes.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = e.mode == m,
                    onClick = { e.onChange(m) },
                    shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(i, modes.size),
                    icon = {},
                    label = { Text(m.label, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }
    }
}

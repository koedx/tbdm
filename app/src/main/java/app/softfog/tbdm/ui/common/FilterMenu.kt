package app.softfog.tbdm.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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

/** One checkable item of the filter menu. [filter] items hide things, so while on they light the button's dot. */
data class MenuToggle(val label: String, val on: Boolean, val filter: Boolean, val onChange: (Boolean) -> Unit)

/** A titled group of the filter menu: "Show" (filters) or "Group" (layout). */
data class MenuSection(val title: String, val items: List<MenuToggle>)

/**
 * The filter menu (D-123, spec 14-ui-conventions.md): Material's `filter_list` funnel opening
 * checkable items grouped under titles, as Gmail's and Files' filter menus do. It replaces the row
 * of filter chips, saving a row. A dot on the button while any filter hides something, so nothing
 * is hidden silently; the screen also says how many are hidden.
 */
@Composable
fun FilterMenuButton(sections: List<MenuSection>) {
    var open by remember { mutableStateOf(false) }
    val active = sections.any { s -> s.items.any { it.filter && it.on } }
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
                s.items.forEach { t ->
                    // The menu stays open, so several items can be changed in one go.
                    DropdownMenuItem(
                        text = { Text(t.label) },
                        leadingIcon = { Checkbox(checked = t.on, onCheckedChange = null) },
                        onClick = { t.onChange(!t.on) },
                    )
                }
            }
        }
    }
}

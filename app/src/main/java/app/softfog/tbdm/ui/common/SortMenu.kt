package app.softfog.tbdm.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.softfog.tbdm.R
import app.softfog.tbdm.ui.tree.SortField

/**
 * A sort state's glyph (D-130, MiXplorer's pattern): the Sort button shows the current state's
 * glyph, and every menu entry starts with its own, so the order is clear at a glance.
 */
sealed interface SortGlyph {
    /** Letters for name orders: "AZ", "ZA". */
    data class Letters(val text: String) : SortGlyph
    /** A Material icon, mirrored top to bottom when [flip] (size smallest first). */
    data class Picture(val icon: Int, val flip: Boolean = false) : SortGlyph
}

/** One sort state: a field in one direction, as its own menu entry. [group] pairs a field's two directions. */
data class SortOption(val group: String, val label: String, val glyph: SortGlyph, val onPick: () -> Unit, val chosen: Boolean)

/** The glyph and label of each Library sort state (D-130); [SortGlyphTest] checks they are all distinct. */
fun librarySortGlyph(field: SortField, descending: Boolean): Pair<SortGlyph, String> = when (field) {
    SortField.Name -> if (descending) SortGlyph.Letters("ZA") to "Name (Z–A)" else SortGlyph.Letters("AZ") to "Name (A–Z)"
    SortField.Added -> if (descending) SortGlyph.Picture(R.drawable.ic_update) to "Date added (newest)" else SortGlyph.Picture(R.drawable.ic_history) to "Date added (oldest)"
    SortField.Size -> if (descending) SortGlyph.Picture(R.drawable.ic_sort) to "Size (largest)" else SortGlyph.Picture(R.drawable.ic_sort, flip = true) to "Size (smallest)"
}

/** The Library's six entries, a field's natural direction first. */
fun librarySortOptions(field: SortField, descending: Boolean, onPick: (SortField, Boolean) -> Unit): List<SortOption> =
    SortField.entries.flatMap { f ->
        listOf(f.defaultDescending, !f.defaultDescending).map { d ->
            val (g, label) = librarySortGlyph(f, d)
            SortOption(f.name, label, g, { onPick(f, d) }, chosen = f == field && d == descending)
        }
    }

@Composable
fun SortGlyphIcon(glyph: SortGlyph, modifier: Modifier = Modifier) {
    when (glyph) {
        is SortGlyph.Letters -> Box(modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Text(glyph.text, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = (-0.5).sp)
        }
        is SortGlyph.Picture -> Icon(painterResource(glyph.icon), contentDescription = null, modifier = modifier.size(24.dp).let { if (glyph.flip) it.scale(1f, -1f) else it })
    }
}

/**
 * The Sort button and menu (D-130): the button shows the current order's glyph; the menu lists
 * every order, one tap each, grouped by field, the current one checked. [extra] adds rows below a
 * divider (the Library's Names row, later).
 */
@Composable
fun SortMenuButton(options: List<SortOption>, extra: (@Composable (close: () -> Unit) -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.chosen } ?: options.first()
    Box {
        IconButton(onClick = { open = true }) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { SortGlyphIcon(current.glyph) }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                "Sort by", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            )
            options.forEachIndexed { i, o ->
                if (i > 0 && options[i - 1].group != o.group) HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(o.label) },
                    leadingIcon = { SortGlyphIcon(o.glyph) },
                    trailingIcon = { if (o.chosen) Icon(painterResource(R.drawable.ic_check), contentDescription = "Current order") },
                    onClick = { o.onPick(); open = false },
                )
            }
            extra?.let { HorizontalDivider(); it { open = false } }
        }
    }
}

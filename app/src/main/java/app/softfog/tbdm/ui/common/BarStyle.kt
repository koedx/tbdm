package app.softfog.tbdm.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How the bars at the bottom look (Settings → Display → Bar style, spec 14-ui-conventions.md, Bar style). */
enum class BarStyle(val label: String, val note: String) {
    Standard("Standard", "Material's navigation bar, and a filter field that is always open"),
    Pill("Pill", "The views in a pill between ☰ and +, and round buttons, of which Search grows into the filter field");

    companion object {
        fun of(name: String?): BarStyle = entries.firstOrNull { it.name == name } ?: Standard
    }
}

/** The bar style and, for the pill, whether every view shows its name or only the current one. */
data class Bars(val style: BarStyle = BarStyle.Standard, val allNames: Boolean = false) {
    val pill: Boolean get() = style == BarStyle.Pill
    val summary: String get() = if (!pill) style.label else "Pill · " + if (allNames) "names on all views" else "name on the current view"
}

/** The chosen bars, for the screens under it. */
val LocalBars = compositionLocalOf { Bars() }

/** Which views the pill has room to name. */
enum class PillNames {
    None, Current, All;

    companion object {
        /** Widths in dp at normal text size; larger text needs as much more. */
        const val ALL_WIDTH = 580
        const val ONE_WIDTH = 400

        fun fitting(widthDp: Int, fontScale: Float, all: Boolean): PillNames {
            val room = widthDp / fontScale.coerceAtLeast(1f)
            return when {
                all && room >= ALL_WIDTH -> All
                room >= ONE_WIDTH -> Current
                else -> None
            }
        }
    }
}

/** Behind the pill and the round buttons: apart from the bar they stand on, in light and dark. */
@Composable
fun pillColor(): Color = MaterialTheme.colorScheme.let { if (it.surface.luminance() > 0.5f) it.surface else it.surfaceColorAtElevation(24.dp) }

/** In the pill style, a round button around an icon button; in the standard style, just the icon button. */
@Composable
fun BarSlot(size: Dp = 48.dp, content: @Composable () -> Unit) {
    if (!LocalBars.current.pill) return content()
    Box(Modifier.size(size).background(pillColor(), CircleShape), contentAlignment = Alignment.Center) { content() }
}

/** Settings → Display → Bar style. A choice applies at once. */
@Composable
fun BarStyleDialog(bars: Bars, onChange: (Bars) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bar style") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BarStyle.entries.forEach { s ->
                    Row(Modifier.fillMaxWidth().clickable { onChange(bars.copy(style = s)) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = bars.style == s, onClick = { onChange(bars.copy(style = s)) })
                        Column(Modifier.weight(1f)) {
                            Text(s.label, style = MaterialTheme.typography.bodyLarge)
                            Text(s.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (bars.pill) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onChange(bars.copy(allNames = !bars.allNames)) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Switch(checked = bars.allNames, onCheckedChange = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text("Names on all views", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Where the screen is wide enough; else only the current view, or none.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

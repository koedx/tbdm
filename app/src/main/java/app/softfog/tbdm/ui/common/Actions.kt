package app.softfog.tbdm.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import app.softfog.tbdm.R

/**
 * A standard icon button (spec 14-ui-conventions.md): Material icon, 48 dp target with the
 * ripple, a content description for screen readers, and the label as a tooltip on long press.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconAction(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        IconButton(onClick = onClick, enabled = enabled, modifier = modifier) {
            Icon(painterResource(icon), contentDescription = label)
        }
    }
}

/** The standard back arrow for a sub-screen's top bar. */
@Composable
fun BackAction(onBack: () -> Unit) = IconAction(R.drawable.ic_arrow_back, "Back", onClick = onBack)

/**
 * Expand all / Collapse all for a hierarchical view (D-119): one toggle, whose icon shows the
 * action it does next (Material's unfold_more and unfold_less). Collapse all while anything is
 * open, else Expand all.
 */
@Composable
fun ExpandAllAction(anyExpanded: Boolean, onExpandAll: () -> Unit, onCollapseAll: () -> Unit) =
    if (anyExpanded) IconAction(R.drawable.ic_unfold_less, "Collapse all", onClick = onCollapseAll)
    else IconAction(R.drawable.ic_unfold_more, "Expand all", onClick = onExpandAll)

/**
 * An on/off icon in a top bar (D-129): Material's filled tonal icon toggle, so "on" shows as a
 * filled circle behind the icon; the label is the tooltip and the content description.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TooltipToggle(@DrawableRes icon: Int, label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        if (checked) androidx.compose.material3.FilledTonalIconToggleButton(checked = true, onCheckedChange = onCheckedChange) {
            Icon(painterResource(icon), contentDescription = label)
        } else androidx.compose.material3.IconToggleButton(checked = false, onCheckedChange = onCheckedChange) {
            Icon(painterResource(icon), contentDescription = label)
        }
    }
}

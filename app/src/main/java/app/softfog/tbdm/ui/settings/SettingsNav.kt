package app.softfog.tbdm.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.softfog.tbdm.R
import app.softfog.tbdm.ui.common.IconAction

/** Opens Settings from any main view's ⋮ (D-108), without passing a callback through every screen. */
val LocalOpenSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun ProvideSettings(open: () -> Unit, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalOpenSettings provides open, content = content)

/** The last item of a main view's ⋮ menu (Material: Settings sits at the end of the overflow menu). */
@Composable
fun SettingsMenuItem(closeMenu: () -> Unit) {
    val open = LocalOpenSettings.current ?: return
    DropdownMenuItem(text = { Text("Settings") }, onClick = { closeMenu(); open() })
}

/** ⋮ for a main view that has no other overflow items: only Settings. */
@Composable
fun SettingsOverflow() {
    if (LocalOpenSettings.current == null) return
    var menu by remember { mutableStateOf(false) }
    Box {
        IconAction(R.drawable.ic_more_vert, "More options", onClick = { menu = true })
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { SettingsMenuItem { menu = false } }
    }
}

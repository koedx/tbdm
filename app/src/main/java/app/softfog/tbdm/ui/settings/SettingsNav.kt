package app.softfog.tbdm.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Opens Settings from anywhere below the main views without passing a callback through every
 * screen. Settings itself is reached from the drawer (D-115), no longer from the ⋮ menus (D-108).
 */
val LocalOpenSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun ProvideSettings(open: () -> Unit, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalOpenSettings provides open, content = content)

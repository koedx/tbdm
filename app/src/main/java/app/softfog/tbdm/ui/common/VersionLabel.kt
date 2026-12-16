package app.softfog.tbdm.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import app.softfog.tbdm.AppInfo

/** Opens About from any version label (D-130), without a callback through every screen. */
val LocalOpenAbout = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun ProvideAbout(open: () -> Unit, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalOpenAbout provides open, content = content)

/**
 * The app's version (the HUD, D-078) wherever a footer shows it: a tap opens About, as the drawer's
 * version footer does (D-119), so every version label works the same way (D-130).
 */
@Composable
fun VersionLabel(prefix: String = "", modifier: Modifier = Modifier) {
    val open = LocalOpenAbout.current
    Text(
        prefix + AppInfo.HUD,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
        modifier = if (open != null) modifier.clickable(onClickLabel = "About and updates", onClick = open) else modifier,
    )
}

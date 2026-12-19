package app.softfog.tbdm.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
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

/**
 * The footer line every core view ends with, above the nav bar (D-146): the view's totals, if it
 * has any, then the version, which is never cut (the totals are shortened instead, D-078).
 */
@Composable
fun FooterLine(text: String? = null) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = if (text == null) androidx.compose.foundation.layout.Arrangement.End else androidx.compose.foundation.layout.Arrangement.Start,
    ) {
        if (text != null) Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        VersionLabel(prefix = if (text != null) "  │  " else "")
    }
}

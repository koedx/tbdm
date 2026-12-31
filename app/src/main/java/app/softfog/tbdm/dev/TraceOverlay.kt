package app.softfog.tbdm.dev

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

/**
 * The newest tap traces over the top of the app, each for [SHOW_MS]. Not a snackbar: those carry
 * the app's own messages and show one at a time. Takes no touches, so what is under it still works.
 */
@Composable
fun TraceOverlay(modifier: Modifier = Modifier) {
    val lines by Trace.lines.collectAsStateWithLifecycle()
    if (lines.isEmpty()) return
    Column(modifier.fillMaxWidth().statusBarsPadding().clearAndSetSemantics {}) {
        lines.forEach { line ->
            key(line.id) {
                LaunchedEffect(Unit) { delay(SHOW_MS); Trace.expire(line.id) }
                Text(
                    "▸ ${line.text}",
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.88f)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

private const val SHOW_MS = 4_000L

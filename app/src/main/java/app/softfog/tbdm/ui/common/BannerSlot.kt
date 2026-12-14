package app.softfog.tbdm.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One notice for [BannerSlot]: [key] keeps the shown one in place while others come and go. */
class Banner(val key: String, val content: @Composable () -> Unit)

/**
 * One banner slot (D-125, spec 14-ui-conventions.md): notices queue in priority order (first =
 * most urgent) and only one shows, so the list keeps its room. When more are waiting, a
 * "Next notice (N more)" link under it shows the next one; none is hidden silently.
 */
@Composable
fun BannerSlot(banners: List<Banner>) {
    if (banners.isEmpty()) return
    var index by remember { mutableIntStateOf(0) }
    val shown = banners[index.mod(banners.size)]
    Column(Modifier.fillMaxWidth()) {
        shown.content()
        if (banners.size > 1) Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = { index = (index + 1).mod(banners.size) }, modifier = Modifier.padding(start = 8.dp)) {
                Text(nextNoticeLabel(banners.size - 1), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}


/** "Next notice (1 more)". */
internal fun nextNoticeLabel(more: Int): String = "Next notice ($more more)"

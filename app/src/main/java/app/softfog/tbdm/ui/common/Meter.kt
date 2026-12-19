package app.softfog.tbdm.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Every gauge in the app (D-140): one look and one left edge. 4 dp high, rounded ends, on the
 * surfaceVariant track, inset to the 16 dp text keyline so gauges stacked in a strip line up with
 * each other and with their text. [segments] are drawn left to right, each a share of the width.
 */
@Composable
fun Meter(segments: List<Pair<Float, Color>>, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.fillMaxWidth().padding(horizontal = METER_INSET).height(METER_HEIGHT)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        var x = 0f
        for ((share, color) in segments) {
            val w = size.width * share.coerceIn(0f, 1f)
            if (w > 0f) drawRoundRect(color, topLeft = Offset(x, 0f), size = Size(w.coerceAtMost(size.width - x), size.height), cornerRadius = r)
            x += w
        }
    }
}

/** One fraction in the primary colour: a download's or a move's progress. */
@Composable
fun Meter(fraction: Float, modifier: Modifier = Modifier) = Meter(listOf(fraction to MaterialTheme.colorScheme.primary), modifier)

/** The text keyline every gauge starts at. */
val METER_INSET = 16.dp
val METER_HEIGHT = 4.dp

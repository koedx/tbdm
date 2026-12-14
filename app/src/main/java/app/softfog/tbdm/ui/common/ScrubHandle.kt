package app.softfog.tbdm.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lists shorter than this many screens get no handle (D-123). */
const val SCRUB_MIN_SCREENS = 3

/** Which item a thumb at [fraction] (0 to 1 down the track) stands for, given [total] items and [visible] on screen. */
fun scrubIndex(fraction: Float, total: Int, visible: Int): Int =
    (fraction.coerceIn(0f, 1f) * (total - visible).coerceAtLeast(0)).toInt().coerceIn(0, (total - 1).coerceAtLeast(0))

/**
 * The scrub handle (D-123, spec 14-ui-conventions.md): a thumb on the right edge of a long list
 * (taller than [SCRUB_MIN_SCREENS] screens) that shows while the list scrolls and for a moment
 * after. Dragging it jumps through the list, with a bubble naming where the thumb is ([labelFor],
 * by item index: a section and first letter), like Contacts and Files. Hidden, it takes no touches,
 * so the rows' ⊕ under it stay reachable. Put it in a Box over the list, aligned to the end.
 */
@Composable
fun ScrubHandle(state: LazyListState, labelFor: (Int) -> String?, modifier: Modifier = Modifier) {
    val long by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            info.visibleItemsInfo.isNotEmpty() && info.totalItemsCount > info.visibleItemsInfo.size * SCRUB_MIN_SCREENS
        }
    }
    if (!long) return
    var dragging by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(state.isScrollInProgress, dragging) {
        if (state.isScrollInProgress || dragging) shown = true
        else { delay(1_500); shown = false }
    }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // The whole list area, so the bubble has room; only the 40 dp strip takes touches, and only while shown.
    BoxWithConstraints(modifier.fillMaxSize()) {
        val track = constraints.maxHeight.toFloat()
        val thumb = with(density) { 48.dp.toPx() }
        val fraction by remember(state) {
            derivedStateOf {
                val info = state.layoutInfo
                val span = (info.totalItemsCount - info.visibleItemsInfo.size).coerceAtLeast(1)
                (state.firstVisibleItemIndex.toFloat() / span).coerceIn(0f, 1f)
            }
        }
        val y = (fraction * (track - thumb)).toInt()
        AnimatedVisibility(shown, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopEnd)) {
            Box(
                Modifier.fillMaxHeight().width(40.dp).pointerInput(state, track) {
                    detectVerticalDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, _ ->
                        change.consume()
                        val f = (change.position.y - thumb / 2) / (track - thumb)
                        val info = state.layoutInfo
                        scope.launch { state.scrollToItem(scrubIndex(f, info.totalItemsCount, info.visibleItemsInfo.size)) }
                    }
                },
            ) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset { IntOffset(0, y) }.padding(end = 4.dp).size(width = 6.dp, height = 48.dp)
                        .background(if (dragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp)),
                )
            }
        }
        if (dragging) labelFor(state.firstVisibleItemIndex)?.let { label ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.align(Alignment.TopEnd).offset { IntOffset(-with(density) { 48.dp.roundToPx() }, y) },
            ) {
                Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }
}

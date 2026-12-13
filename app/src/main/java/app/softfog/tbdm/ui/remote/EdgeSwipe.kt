package app.softfog.tbdm.ui.remote

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Width of the strip at the left edge where a swipe opens the drawer (DrawerLayout's 20 dp). */
val EDGE_WIDTH = 20.dp

/** Android lets an app take back at most 200 dp of each edge from the Back gesture. */
private val EXCLUSION_HEIGHT = 200.dp

/** Below the top app bar, where the exclusion band starts. */
private val EXCLUSION_TOP = 72.dp

/**
 * Opens the drawer when a drag that starts within [EDGE_WIDTH] of the left edge moves to the right
 * (D-115), the way `DrawerLayout` apps such as MiXplorer do it. It watches in the Initial pass, so
 * it sees the drag before the rows do, but takes it only once the drag is clearly horizontal and
 * rightward from the edge: taps, vertical scrolls and swipes that start anywhere else go to the
 * rows as before. With gesture navigation the system Back owns the edges; the 200 dp band below
 * the top bar is asked back for the strip (`systemGestureExclusion`), and Back works elsewhere.
 */
fun Modifier.edgeSwipeToOpen(enabled: Boolean, density: Density, open: () -> Unit): Modifier {
    if (!enabled) return this
    val edge = with(density) { EDGE_WIDTH.toPx() }
    val top = with(density) { EXCLUSION_TOP.roundToPx() }
    val band = with(density) { EXCLUSION_HEIGHT.roundToPx() }
    return this
        .systemGestureExclusion { coords -> androidx.compose.ui.geometry.Rect(0f, top.toFloat(), edge, (top + band).toFloat().coerceAtMost(coords.size.height.toFloat())) }
        .pointerInput(edge) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.position.x > edge) return@awaitEachGesture
                var dx = 0f
                var dy = 0f
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (!change.pressed) return@awaitEachGesture
                    val d = change.positionChange()
                    dx += d.x; dy += d.y
                    if (abs(dy) > slop && abs(dy) > abs(dx)) return@awaitEachGesture // a scroll: leave it
                    if (dx < -slop) return@awaitEachGesture // leftward: not ours
                    if (dx > slop && dx > abs(dy)) {
                        event.changes.forEach { it.consume() }
                        open()
                        // Swallow the rest of this drag so the row under it doesn't move.
                        while (true) {
                            val rest = awaitPointerEvent(PointerEventPass.Initial)
                            rest.changes.forEach { it.consume() }
                            if (rest.changes.none { it.pressed }) return@awaitEachGesture
                        }
                    }
                }
            }
        }
}


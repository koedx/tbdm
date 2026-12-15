package app.softfog.tbdm.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.softfog.tbdm.R

/**
 * The details pane as a standard (non-modal) bottom sheet with two heights (D-125, D-129): **peek**
 * shows [peek] (one summary line), **expanded** shows [content]. Material's rounded top and drag
 * handle; the list above stays usable. Drag the handle up (or tap the peek line) to expand, down to
 * go back to peek; down from peek, or ×, calls [onTurnOff] (the user's choice, kept until ⓘ turns it
 * on again). Back collapses an expanded sheet, then [onBack] (which hides it until the next tap).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DetailsSheet(
    expanded: Boolean,
    onExpand: (Boolean) -> Unit,
    onTurnOff: () -> Unit,
    onBack: () -> Unit,
    peek: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val threshold = with(LocalDensity.current) { 32.dp.toPx() }
    var dragged by remember { mutableFloatStateOf(0f) }
    androidx.activity.compose.BackHandler { if (expanded) onExpand(false) else onBack() }
    // An expanded sheet never takes more than 60% of the screen; its content scrolls inside.
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.6f).dp
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth()
                    .semantics { contentDescription = if (expanded) "Details: drag down for less" else "Details: drag up for more" }
                    .clickable { onExpand(!expanded) }
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { dragged += it },
                        onDragStarted = { dragged = 0f },
                        onDragStopped = {
                            when {
                                dragged < -threshold && !expanded -> onExpand(true)
                                dragged > threshold && expanded -> onExpand(false)
                                dragged > threshold -> onTurnOff()
                            }
                        },
                    ),
            ) {
                BottomSheetDefaults.DragHandle(modifier = Modifier.align(Alignment.Center))
                Box(Modifier.align(Alignment.CenterEnd)) { IconAction(R.drawable.ic_close, "Turn details off", onClick = onTurnOff) }
            }
            if (expanded) {
                Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())) { content() }
            } else {
                Box(Modifier.fillMaxWidth().clickable { onExpand(true) }) { peek() }
            }
        }
    }
}

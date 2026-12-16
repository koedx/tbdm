package app.softfog.tbdm.ui.common

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier

/**
 * Every snackbar in the app (D-130): swiped away either way, and short. Compose's own host can't be
 * swiped, and a bar that has to be waited out sits right where the user is working.
 * `SnackbarRuleTest` keeps screens from using [SnackbarHost] directly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TbSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { data ->
        val swipe = rememberSwipeToDismissBoxState()
        LaunchedEffect(swipe.currentValue) {
            if (swipe.currentValue != SwipeToDismissBoxValue.Settled) data.dismiss()
        }
        SwipeToDismissBox(state = swipe, backgroundContent = {}) { Snackbar(data) }
    }
}

/**
 * An Undo offer (D-130): only for actions whose item leaves the screen, so nothing in place can
 * reverse them. Actions the same control reverses (⊕ and ⊖, skip, Watched) offer none.
 */
suspend fun SnackbarHostState.offerUndo(text: String, undo: () -> Unit) {
    if (showSnackbar(text, actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) undo()
}

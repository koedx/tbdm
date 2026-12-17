package app.softfog.tbdm.ui.common

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

/**
 * Keeps a list's place by its first visible item's key, not only its index (D-130). A lazy list's
 * saved state is an index, so when a view comes back with different content above (a section
 * opened, a row added, the list still loading) it lands somewhere else. This remembers the key of
 * the row at the top (saved with the view, D-126) and, once [keys] is ready, scrolls back to it.
 * [keys] lists the lazy items' keys in order, as the list emits them; null while loading.
 */
@Composable
fun KeepScrollAnchor(state: LazyListState, keys: List<Any>?) {
    var anchor by rememberSaveable { mutableStateOf<String?>(null) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var restored by remember { mutableStateOf(false) }
    val currentKeys by rememberUpdatedState(keys)
    LaunchedEffect(keys != null) {
        val k = keys ?: return@LaunchedEffect
        if (!restored) {
            anchor?.let { a -> k.indexOf(a).takeIf { it >= 0 }?.let { i -> if (state.firstVisibleItemIndex != i) state.scrollToItem(i, offset) } }
            restored = true
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }.collect { (i, o) ->
            if (!restored) return@collect
            (currentKeys?.getOrNull(i) as? String)?.let { anchor = it; offset = o }
        }
    }
}

/**
 * An open/closed map (torrent or group key to open) saved with the view (D-130), so folds a user
 * opened are still open when the view comes back and the list keeps its place.
 */
@Composable
fun rememberSavedFolds(): androidx.compose.runtime.snapshots.SnapshotStateMap<String, Boolean> =
    rememberSaveable(
        saver = androidx.compose.runtime.saveable.Saver(
            save = { m -> ArrayList(m.entries.map { "${if (it.value) 1 else 0}${it.key}" }) },
            restore = { l: ArrayList<String> -> androidx.compose.runtime.mutableStateMapOf<String, Boolean>().apply { l.forEach { put(it.drop(1), it.first() == '1') } } },
        ),
    ) { androidx.compose.runtime.mutableStateMapOf() }

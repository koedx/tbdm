package app.softfog.tbdm.ui.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Gestures, this device's own (D-115): the edge swipe that opens ☰ and the swipe actions on jobs. */
data class Gestures(
    val drawerSwipe: Boolean = true,
    /** Swipe right on a job: Skip, or Download again when skipped. */
    val swipeRight: Boolean = true,
    /** Swipe left on a job: Remove at once with Undo (a partly downloaded job still asks first, D-057). */
    val swipeLeft: Boolean = true,
    /** Swipe left on a Completed row: Clear with Undo. */
    val swipeCompleted: Boolean = true,
) {
    val summary: String
        get() {
            val on = listOfNotNull("right Skip".takeIf { swipeRight }, "left Remove".takeIf { swipeLeft }, "Completed left Clear".takeIf { swipeCompleted })
            return if (on.isEmpty()) "No swipe actions" else "Swipe " + on.joinToString(", ")
        }
}

class GestureSettings(context: Context) {
    private val prefs = context.getSharedPreferences("gestures", Context.MODE_PRIVATE)
    private val _value = MutableStateFlow(
        Gestures(
            drawerSwipe = prefs.getBoolean(KEY_DRAWER, true),
            swipeRight = prefs.getBoolean(KEY_RIGHT, true),
            swipeLeft = prefs.getBoolean(KEY_LEFT, true),
            swipeCompleted = prefs.getBoolean(KEY_COMPLETED, true),
        ),
    )
    val value: StateFlow<Gestures> = _value.asStateFlow()

    fun set(g: Gestures) {
        prefs.edit {
            putBoolean(KEY_DRAWER, g.drawerSwipe); putBoolean(KEY_RIGHT, g.swipeRight)
            putBoolean(KEY_LEFT, g.swipeLeft); putBoolean(KEY_COMPLETED, g.swipeCompleted)
        }
        _value.value = g
    }

    private companion object {
        const val KEY_DRAWER = "drawerSwipe"
        const val KEY_RIGHT = "swipeRight"
        const val KEY_LEFT = "swipeLeft"
        const val KEY_COMPLETED = "swipeCompleted"
    }
}

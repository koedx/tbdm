package app.softfog.tbdm.ui.common

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * View preferences chosen on the views themselves, this device's own (D-129): whether the
 * Library's details sheet shows. They stay as the user left them until changed there again.
 */
class ViewPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("view", Context.MODE_PRIVATE)
    private val _details = MutableStateFlow(prefs.getBoolean(KEY_DETAILS, true))

    /** The Library's details sheet is on (ⓘ in the top bar): it follows the tapped row. */
    val details: StateFlow<Boolean> = _details.asStateFlow()

    fun setDetails(on: Boolean) {
        prefs.edit { putBoolean(KEY_DETAILS, on) }
        _details.value = on
    }

    private companion object {
        const val KEY_DETAILS = "detailsSheet"
    }
}

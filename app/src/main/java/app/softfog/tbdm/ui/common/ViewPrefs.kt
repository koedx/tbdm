package app.softfog.tbdm.ui.common

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * View preferences, this device's own: whether the Library's details sheet shows (D-129),
 * how names show (D-133: Clean or Raw from the sort menu, the templates from Settings → Name
 * display), how Completed shows each file's location (D-138) and the bar style. They stay as the user left them until changed again.
 */
class ViewPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("view", Context.MODE_PRIVATE)
    private val _details = MutableStateFlow(prefs.getBoolean(KEY_DETAILS, true))

    /** The Library's details sheet is on (ⓘ in the reach bar): it follows the tapped row. */
    val details: StateFlow<Boolean> = _details.asStateFlow()

    fun setDetails(on: Boolean) {
        prefs.edit { putBoolean(KEY_DETAILS, on) }
        _details.value = on
    }

    private val _cleanNames = MutableStateFlow(prefs.getBoolean(KEY_CLEAN, true))
    private val _templates = MutableStateFlow(readTemplates())

    /** Names: Clean (true) or Raw, from the Library's sort menu (D-133). */
    val cleanNames: StateFlow<Boolean> = _cleanNames.asStateFlow()

    /** The torrent and file name templates (Settings → Name display, D-133). */
    val templates: StateFlow<app.softfog.tbdm.ui.names.NameTemplates> = _templates.asStateFlow()

    fun setCleanNames(on: Boolean) {
        prefs.edit { putBoolean(KEY_CLEAN, on) }
        _cleanNames.value = on
    }

    fun setTemplates(t: app.softfog.tbdm.ui.names.NameTemplates) {
        prefs.edit { putString(KEY_TORRENT, t.torrent); putString(KEY_FILE, t.file) }
        _templates.value = t
    }

    private val _location = MutableStateFlow(LocationMode.of(prefs.getString(KEY_LOCATION, null)))

    /** How Transfers → Completed shows where each file is (D-138): Short (default), Full or Off. */
    val location: StateFlow<LocationMode> = _location.asStateFlow()

    fun setLocation(mode: LocationMode) {
        prefs.edit { putString(KEY_LOCATION, mode.name) }
        _location.value = mode
    }

    private val _bars = MutableStateFlow(Bars(BarStyle.of(prefs.getString(KEY_BARS, null)), prefs.getBoolean(KEY_BAR_NAMES, false)))

    /** The look of the bars at the bottom (Settings → Display → Bar style). */
    val bars: StateFlow<Bars> = _bars.asStateFlow()

    fun setBars(b: Bars) {
        prefs.edit { putString(KEY_BARS, b.style.name); putBoolean(KEY_BAR_NAMES, b.allNames) }
        _bars.value = b
    }

    private fun readTemplates() = app.softfog.tbdm.ui.names.NameTemplates(
        prefs.getString(KEY_TORRENT, null) ?: app.softfog.tbdm.ui.names.NameTemplates.DEFAULT_TORRENT,
        prefs.getString(KEY_FILE, null) ?: app.softfog.tbdm.ui.names.NameTemplates.DEFAULT_FILE,
    )

    private companion object {
        const val KEY_DETAILS = "detailsSheet"
        const val KEY_CLEAN = "cleanNames"
        const val KEY_TORRENT = "nameTorrent"
        const val KEY_FILE = "nameFile"
        const val KEY_LOCATION = "location"
        const val KEY_BARS = "barStyle"
        const val KEY_BAR_NAMES = "barNames"
    }
}

/** The location line's form (D-138): from the storage's ⌂ on one line, the full folder, or none. */
enum class LocationMode(val label: String) {
    Short("Short"), Full("Full"), Off("Off");

    companion object {
        fun of(name: String?): LocationMode = entries.firstOrNull { it.name == name } ?: Short
    }
}

package app.softfog.tbdm.download

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The chosen speed cap (bytes per second, 0 = none), kept across restarts (D-054). */
class SpeedCap(context: Context) {
    private val prefs = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val _limit = MutableStateFlow(prefs.getLong("speedCap", 0))
    val limit: StateFlow<Long> = _limit.asStateFlow()

    fun set(bytesPerSecond: Long) {
        prefs.edit().putLong("speedCap", bytesPerSecond).apply()
        _limit.value = bytesPerSecond
    }
}

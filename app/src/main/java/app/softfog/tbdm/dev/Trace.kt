package app.softfog.tbdm.dev

import android.content.Context
import androidx.core.content.edit
import app.softfog.tbdm.log.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Developer mode's tap traces (spec 13-diagnostics.md, Tap traces): each action names itself when
 * it runs, on screen ([TraceOverlay]) and in the log (tag "Tap"), so a tap that reaches the wrong
 * action, or none, shows at once. Off, a call costs one check and builds no text.
 * Details hold ids and counts, never names, paths or keys: they end up in shared logs.
 */
object Trace {
    data class Line(val id: Long, val text: String)

    /** Lines on screen at once; older ones make room. */
    const val SHOWN = 3

    private var prefs: android.content.SharedPreferences? = null
    private val _wanted = MutableStateFlow(true)
    private val _lines = MutableStateFlow<List<Line>>(emptyList())
    private val nextId = java.util.concurrent.atomic.AtomicLong()

    /** The switch in Settings → Troubleshooting. */
    val wanted: StateFlow<Boolean> = _wanted.asStateFlow()
    val lines: StateFlow<List<Line>> = _lines.asStateFlow()

    /** The Dev update channel is chosen: only then do traces run, and only then does the switch show. */
    @Volatile var devChannel: Boolean = false

    val on: Boolean get() = devChannel && _wanted.value

    fun init(context: Context) {
        val p = context.getSharedPreferences("dev", Context.MODE_PRIVATE)
        prefs = p
        _wanted.value = p.getBoolean("tapTraces", true)
    }

    fun setWanted(v: Boolean) {
        prefs?.edit { putBoolean("tapTraces", v) }
        _wanted.value = v
        if (!v) _lines.value = emptyList()
    }

    /** An action runs. [action] is its function's name; `TraceTest` checks that every one says so. */
    inline fun tap(action: String, detail: () -> String = { "" }) {
        if (on) show(action, detail())
    }

    /** An action whose control exists but whose work isn't built yet. */
    inline fun stub(action: String, detail: () -> String = { "" }) {
        if (on) show(action, listOf(detail(), "stub, not wired yet").filter { it.isNotEmpty() }.joinToString(": "))
    }

    fun show(action: String, detail: String) {
        val text = if (detail.isEmpty()) action else "$action · $detail"
        AppLog.i("Tap") { text }
        val line = Line(nextId.incrementAndGet(), text)
        _lines.update { (it + line).takeLast(SHOWN) }
    }

    fun expire(id: Long) = _lines.update { l -> l.filter { it.id != id } }
}

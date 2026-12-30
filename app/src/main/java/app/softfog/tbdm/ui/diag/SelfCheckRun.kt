package app.softfog.tbdm.ui.diag

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.softfog.tbdm.diag.CheckResult
import app.softfog.tbdm.diag.CheckStatus
import app.softfog.tbdm.diag.SelfCheckCatalog

/**
 * A self-check as it runs, here or on the host (spec 21-self-check.md, Screen): results fill in one
 * by one. A new run keeps the old results until each is replaced.
 */
class SelfCheckRun {
    var results by mutableStateOf<Map<String, CheckResult>>(emptyMap())
        private set
    var running by mutableStateOf(false)
        private set
    /** The check running now, by id, and what it is doing when it says so. */
    var current by mutableStateOf<String?>(null)
        private set
    var step by mutableStateOf<String?>(null)
        private set
    private var done by mutableStateOf<Set<String>>(emptySet())
    private val total get() = SelfCheckCatalog.all.size

    fun start() { done = emptySet(); current = null; step = null; running = true }
    fun checking(id: String) { step = null; current = id }
    fun step(text: String) { step = text }
    fun found(r: CheckResult) { results = results + (r.id to r); done = done + r.id }
    fun stop() { running = false; current = null; step = null }

    val fraction: Float get() = done.size.toFloat() / total

    /** Every check has a result of the last run: only then is the report worth copying. */
    val complete: Boolean get() = !running && done.containsAll(SelfCheckCatalog.ids)

    /** The results in the catalog's order. */
    val report: List<CheckResult> get() = SelfCheckCatalog.ids.mapNotNull { results[it] }

    /** "Checking 6 of 14: Queue health", then "11 OK, 1 Check, 1 Info". */
    val summary: String get() {
        val id = current
        if (running) return if (id == null) "Checking…" else "Checking ${(done.size + 1).coerceAtMost(total)} of $total: ${SelfCheckCatalog.def(id).title}"
        val counts = CheckStatus.entries.mapNotNull { s -> report.count { it.status == s }.takeIf { it > 0 }?.let { "$it ${s.word}" } }.joinToString(", ")
        return if (complete || done.isEmpty()) counts else "Stopped after ${done.size} of $total · $counts"
    }
}

package app.softfog.tbdm.update

import kotlinx.serialization.Serializable

/** How often the app looks for updates by itself (spec 12-updates.md, D-043). */
enum class UpdateSchedule(val label: String, val minIntervalMs: Long?) {
    OnOpen("When the app opens", 0),
    Daily("Daily (when the app opens)", 24L * 3_600_000),
    Weekly("Weekly (when the app opens)", 7L * 24 * 3_600_000),
    Never("Never (manual only)", null);

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: OnOpen
    }
}

/** What the limiter remembers between runs. Times are epoch milliseconds, UTC. */
@Serializable
data class LimitState(
    /** When the last check ran (silent or manual) and succeeded. */
    val lastCheckAt: Long = 0,
    /** When the last silent check hit the network, and the ones within the last hour. */
    val lastSilentAt: Long = 0,
    val silentAts: List<Long> = emptyList(),
    /** GitHub's own count from the last answer: requests left and when the window resets (epoch seconds). */
    val remaining: Int? = null,
    val resetAtSec: Long? = null,
)

sealed interface Gate {
    data object Go : Gate
    /** Not now: [untilMs] is when it is allowed again (epoch ms) and [why] says it in words. */
    data class Wait(val untilMs: Long, val why: String) : Gate
}

/**
 * Keeps silent checks well inside GitHub's 60 requests an hour per IP address (D-043):
 * a minimum gap between silent checks, a cap per rolling hour, and a reserve of requests that
 * are never spent silently. A manual check is held back only when GitHub says the limit is gone.
 */
object CheckLimits {
    const val MIN_GAP_MS = 15L * 60_000
    const val MAX_PER_HOUR = 10
    const val RESERVE = 15
    private const val HOUR_MS = 3_600_000L

    fun silent(now: Long, s: LimitState, schedule: UpdateSchedule): Gate {
        val interval = schedule.minIntervalMs ?: return Gate.Wait(Long.MAX_VALUE, "Automatic checks are off")
        // A clock that went backwards must not block checks for hours.
        val last = if (s.lastSilentAt > now + 60_000) 0 else s.lastSilentAt
        if (now < last + MIN_GAP_MS) return Gate.Wait(last + MIN_GAP_MS, "Checked ${(now - last) / 60_000} min ago; the minimum gap is ${MIN_GAP_MS / 60_000} min")
        val lastCheck = if (s.lastCheckAt > now + 60_000) 0 else s.lastCheckAt
        if (interval > 0 && now < lastCheck + interval) return Gate.Wait(lastCheck + interval, "Next scheduled check is later")
        val recent = s.silentAts.filter { it in (now - HOUR_MS)..(now + 60_000) }
        if (recent.size >= MAX_PER_HOUR) return Gate.Wait(recent.min() + HOUR_MS, "$MAX_PER_HOUR automatic checks in the last hour; manual checks still work")
        val reset = s.resetAtSec?.times(1000)
        if (s.remaining != null && s.remaining < RESERVE && reset != null && now < reset) {
            return Gate.Wait(reset, "GitHub allows only ${s.remaining} more requests this hour; keeping them for manual checks")
        }
        return Gate.Go
    }

    fun manual(now: Long, s: LimitState): Gate {
        val reset = s.resetAtSec?.times(1000)
        return if (s.remaining == 0 && reset != null && now < reset) Gate.Wait(reset, "GitHub's limit of requests is used up for now") else Gate.Go
    }

    /** Records that a check hit the network. */
    fun recordRequest(now: Long, s: LimitState, silent: Boolean): LimitState =
        if (!silent) s else s.copy(
            lastSilentAt = now,
            silentAts = (s.silentAts.filter { it > now - HOUR_MS } + now),
        )

    fun recordAnswer(now: Long, s: LimitState, remaining: Int?, resetAtSec: Long?, ok: Boolean): LimitState =
        s.copy(
            remaining = remaining ?: s.remaining,
            resetAtSec = resetAtSec ?: s.resetAtSec,
            lastCheckAt = if (ok) now else s.lastCheckAt,
        )
}

package app.softfog.tbdm.download

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

/**
 * How downloads retry (D-104, spec 08-downloads.md, Retry): capped exponential backoff with
 * jitter in place, then a skip with lazy rounds. Pure, so the numbers are unit-tested.
 */
data class RetryPolicy(
    /** Retries in place before a file is skipped for now; 0 = no retries. */
    val retries: Int = DEFAULT_RETRIES,
    /** The longest wait between two retries in place. */
    val maxWaitSeconds: Int = DEFAULT_MAX_WAIT,
    /** Lazy rounds for a skipped file before it needs attention; 0 = none. */
    val lazyRounds: Int = DEFAULT_LAZY_ROUNDS,
) {
    /**
     * The wait before retry [n] (1-based): half to all of min(5 s × 2^(n−1), max), so retries
     * from many clients don't line up ("equal jitter"). A server's Retry-After wins, up to 5 min.
     */
    fun waitMillis(n: Int, retryAfterSeconds: Long? = null, random: Random = Random.Default): Long {
        retryAfterSeconds?.let { return it.coerceIn(1, MAX_RETRY_AFTER) * 1000 }
        val base = (FIRST_WAIT * (1L shl (n - 1).coerceIn(0, 20))).coerceAtMost(maxWaitSeconds * 1000L)
        return base / 2 + random.nextLong(base / 2 + 1)
    }

    /** The wait before lazy round [round] (1-based) of a skipped file: 15, 30, 60, then 60 min. */
    fun lazyWaitMillis(round: Int): Long = LAZY_FIRST * (1L shl (round - 1).coerceIn(0, 2))

    /** The wait while the network seems down (two files failed in a row): doubles up to 5 min. */
    fun holdWaitMillis(n: Int): Long = (FIRST_WAIT * (1L shl (n - 1).coerceIn(0, 20))).coerceAtMost(HOLD_MAX)

    companion object {
        const val DEFAULT_RETRIES = 5
        const val DEFAULT_MAX_WAIT = 60
        const val DEFAULT_LAZY_ROUNDS = 3
        const val FIRST_WAIT = 5_000L
        const val MAX_RETRY_AFTER = 300L
        const val LAZY_FIRST = 15 * 60_000L
        const val HOLD_MAX = 5 * 60_000L

        /** An attempt that moved this much, or ran [PROGRESS_MILLIS], made progress: its count starts again. */
        const val PROGRESS_BYTES = 8L * 1024 * 1024
        const val PROGRESS_MILLIS = 60_000L

        val RETRY_CHOICES = listOf(0, 1, 2, 3, 5, 8, 10)
        val WAIT_CHOICES = listOf(30, 60, 120, 300)
        val ROUND_CHOICES = listOf(0, 1, 2, 3, 5, 10)
    }
}

/** True when an attempt counts as progress, so the file's retry count starts again. */
fun madeProgress(bytes: Long, millis: Long): Boolean = bytes >= RetryPolicy.PROGRESS_BYTES || millis >= RetryPolicy.PROGRESS_MILLIS

/** The retry settings, kept across restarts beside the speed cap (D-104). */
class RetrySettings(context: Context) {
    private val prefs = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val _policy = MutableStateFlow(
        RetryPolicy(
            prefs.getInt("retries", RetryPolicy.DEFAULT_RETRIES),
            prefs.getInt("retryMaxWait", RetryPolicy.DEFAULT_MAX_WAIT),
            prefs.getInt("lazyRounds", RetryPolicy.DEFAULT_LAZY_ROUNDS),
        ),
    )
    val policy: StateFlow<RetryPolicy> = _policy.asStateFlow()

    fun set(p: RetryPolicy) {
        prefs.edit().putInt("retries", p.retries).putInt("retryMaxWait", p.maxWaitSeconds).putInt("lazyRounds", p.lazyRounds).apply()
        _policy.value = p
    }
}

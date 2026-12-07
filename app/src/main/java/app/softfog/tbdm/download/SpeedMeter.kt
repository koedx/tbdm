package app.softfog.tbdm.download

/**
 * Smoothed transfer speed. Bytes are sampled at most once a second and folded into an
 * exponentially weighted average (time constant about 8 s), so one slow or fast read doesn't
 * jump the display. The average starts at the first full-second rate, and a stall decays it
 * instead of freezing it. [sample] is cheap and may be called on every read.
 */
class SpeedMeter(private val now: () -> Long = System::nanoTime) {
    private var lastT = 0L
    private var lastBytes = 0L
    private var started = false
    private var avg = 0.0

    /** The fastest whole-tick rate seen (raw, not smoothed): the job's peak speed (D-059). */
    var peak = 0L
        private set

    /** Smoothed bytes per second, or 0 until a second of data exists. */
    fun sample(bytes: Long): Long {
        val t = now()
        if (!started) {
            started = true; lastT = t; lastBytes = bytes
            return 0
        }
        val dt = t - lastT
        if (dt < TICK_NS) return avg.toLong()
        val rate = (bytes - lastBytes) * 1e9 / dt
        if (rate > peak) peak = rate.toLong()
        // Weight by elapsed time so a long gap counts more than a short one.
        val alpha = 1 - Math.exp(-dt / TAU_NS)
        avg = if (avg == 0.0) rate else avg + alpha * (rate - avg)
        lastT = t; lastBytes = bytes
        return avg.toLong()
    }

    private companion object {
        const val TICK_NS = 1_000_000_000L
        const val TAU_NS = 8e9
    }
}

/** Time left, rounded so the label changes calmly: seconds below a minute, then 5 s / whole minutes. */
fun roundedEta(seconds: Long): Long = when {
    seconds < 60 -> seconds
    seconds < 600 -> (seconds + 2) / 5 * 5
    else -> (seconds + 30) / 60 * 60
}

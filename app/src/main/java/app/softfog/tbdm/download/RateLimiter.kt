package app.softfog.tbdm.download

/**
 * The download speed cap (spec 08-downloads.md, D-054): after each read, [waitNanos] says how
 * long to pause so the average stays at the limit. The limit is read on every call, so a change
 * applies to the running file at once. Measured over windows of at most [WINDOW_NS], so a pause
 * (a slow server, a changed limit) never turns into a burst afterwards. A limit of 0 is no cap.
 */
class RateLimiter(private val now: () -> Long = System::nanoTime) {
    private var start = 0L
    private var bytes = 0L
    private var limitSeen = -1L

    fun waitNanos(read: Int, limit: Long): Long {
        val t = now()
        if (limit <= 0) { limitSeen = limit; return 0 }
        if (limit != limitSeen || t - start > WINDOW_NS) { start = t; bytes = 0; limitSeen = limit }
        bytes += read
        val due = bytes * 1_000_000_000L / limit
        return (due - (t - start)).coerceAtLeast(0)
    }

    companion object {
        const val WINDOW_NS = 2_000_000_000L
        /** The choices offered in the UI, bytes per second; 0 = no limit. */
        val CHOICES = listOf(0L, 256L shl 10, 512L shl 10, 1L shl 20, 2L shl 20, 5L shl 20)
    }
}

package app.softfog.tbdm.download

/**
 * One run's record of files skipped for now (D-104, spec 08-downloads.md, Retry). Pure and in
 * memory: each Start begins fresh. Times are milliseconds on a monotonic clock ([now]).
 */
class RetryBook(private val policy: () -> RetryPolicy, private val now: () -> Long) {
    class Entry(
        /** Lazy rounds used so far (1 after the first skip). */
        var round: Int,
        /** When the file may be tried again. */
        var nextTry: Long,
        /** Skipped for a network reason: other files working is a sign it may work too. */
        val network: Boolean,
        /** Retry now: every skipped file may go again. */
    fun releaseAll() { val t = now(); entries.values.forEach { it.nextTry = minOf(it.nextTry, t) } }

    /** While the run holds, a skipped file that still fails goes back to its timer without using a round. */
    fun defer(key: Pair<Long, Long>) { entries[key]?.let { it.nextTry = now() + policy().lazyWaitMillis(it.round) } }

    /** The skipped file failed straight away while others worked: only its timer brings it back. */
        var fileProblem: Boolean = false,
        /** The current try came from a sign of recovery rather than the timer. */
        var recoveryTry: Boolean = false,
        val skippedAt: Long,
        var reason: String,
    )

    private val entries = LinkedHashMap<Pair<Long, Long>, Entry>()

    /** When some file last made progress (8 MiB or 60 s): later network skips may hold the run. */
    private var lastProgressAt = Long.MIN_VALUE

    operator fun get(key: Pair<Long, Long>): Entry? = entries[key]
    val keys: Set<Pair<Long, Long>> get() = entries.keys
    val isEmpty: Boolean get() = entries.isEmpty()

    /** May the file be tried now? Files never skipped always may. */
    fun eligible(key: Pair<Long, Long>): Boolean = entries[key]?.let { it.nextTry <= now() } ?: true

    /**
     * Retries in place ran out: skip the file for now. Returns its entry, or null when its lazy
     * rounds are used up and it needs the user's attention.
     */
    fun skip(key: Pair<Long, Long>, network: Boolean, reason: String): Entry? {
        val e = entries[key]
        val round = (e?.round ?: 0) + 1
        if (round > policy().lazyRounds) { entries.remove(key); return null }
        val t = now()
        val next = Entry(round, t + policy().lazyWaitMillis(round), network && e?.fileProblem != true, e?.fileProblem ?: false, false, t, reason)
        entries[key] = next
        return next
    }

    /** The file finished, or failed for good: it leaves the book. */
    fun clear(key: Pair<Long, Long>) { entries.remove(key) }

    /**
     * A sign the network works (another file made progress, or the network changed): files
     * skipped for a network reason may go again now. Returns true if any became eligible.
     */
    fun recover(progress: Boolean): Boolean {
        val t = now()
        if (progress) lastProgressAt = t
        var any = false
        for (e in entries.values) if (e.network && !e.fileProblem && e.nextTry > t) { e.nextTry = t; e.recoveryTry = true; any = true }
        return any
    }

    /**
     * A file failed for a network reason without progress. True when a file was skipped for a
     * network reason since the last progress: two in a row, so the network is the likely cause
     * and the run should hold instead of skipping on down the queue.
     */
    fun networkSuspect(except: Pair<Long, Long>? = null): Boolean =
        entries.any { (k, e) -> k != except && e.network && !e.fileProblem && e.skippedAt >= lastProgressAt }

    /** After a hold: every network skip may go again, earliest in the queue first. */
    fun releaseHold() { val t = now(); entries.values.forEach { if (it.network && !it.fileProblem) it.nextTry = minOf(it.nextTry, t) } }

    /** Retry now: every skipped file may go again. */
    fun releaseAll() { val t = now(); entries.values.forEach { it.nextTry = minOf(it.nextTry, t) } }

    /** While the run holds, a skipped file that still fails goes back to its timer without using a round. */
    fun defer(key: Pair<Long, Long>) { entries[key]?.let { it.nextTry = now() + policy().lazyWaitMillis(it.round) } }

    /** The skipped file failed straight away on a recovery try while others work: its own problem. */
    fun markFileProblem(key: Pair<Long, Long>) { entries[key]?.fileProblem = true }

    /** The soonest a skipped file may go again, or null. */
    fun earliest(): Long? = entries.values.minOfOrNull { it.nextTry }
}

package app.softfog.tbdm.data

/** A job's state (spec 07-queue.md, D-033), stored in the database by [name]. */
enum class JobState(val label: String) {
    Queued("queued"),
    Downloading("downloading"),
    Paused("paused"),
    Completed("completed"),
    Skipped("skipped"),
    /** Skipped for now by a run after retries in place failed; tried again later in the run (D-104). */
    Retrying("retrying"),
    NeedsAttention("needs attention");

    /** Still to be downloaded by a run. */
    val pending: Boolean get() = this != Completed && this != Skipped

    companion object {
        fun of(name: String?): JobState = entries.firstOrNull { it.name == name } ?: Queued
    }
}

/** What the reconcile scan sees on disk for one job, through plain paths. */
data class DiskFacts(val exists: Boolean, val length: Long, val sidecar: Boolean)

/** A job's new state, reason and bytes on disk after a reconcile. */
data class JobUpdate(val state: JobState, val reason: String?, val bytes: Long)

/** How 0.5.8 and earlier worded a missing finished file (it then downloaded again). */
private const val OLD_MISSING = "The finished file is missing from"

/** The reason a completed job carries while its file isn't where it was saved (D-064). */
fun missingReason(path: String) = "Not at $path any more: relink it, mark where it is, or download it again"

/**
 * Reconcile scan (spec 08-downloads.md, Job state and restore): brings one job in line with
 * what is on disk. Runs only while no download runs. Returns null when nothing changes.
 */
fun reconcile(state: JobState, reason: String?, bytes: Long, size: Long, disk: DiskFacts, path: String): JobUpdate? {
    val next = when {
        disk.sidecar && disk.exists -> when (state) {
            // A sidecar means the file is partial: a crash left it "downloading", or it was replaced.
            // Retrying lasts one run only (each Start begins fresh, D-104).
            JobState.Downloading, JobState.Completed, JobState.Retrying -> JobUpdate(JobState.Paused, null, disk.length)
            JobState.Queued -> JobUpdate(if (disk.length > 0) JobState.Paused else JobState.Queued, null, disk.length)
            else -> JobUpdate(state, reason, disk.length)
        }
        disk.exists && disk.length == size -> JobUpdate(JobState.Completed, null, size)
        disk.exists -> when (state) {
            JobState.Completed -> JobUpdate(JobState.NeedsAttention, "The finished file changed size on disk (now ${disk.length} of $size bytes)", disk.length)
            else -> JobUpdate(JobState.NeedsAttention, "A different file is already at $path; left untouched", disk.length)
        }
        else -> when (state) {
            // Most likely moved or deleted on purpose (D-064): it stays completed and is never downloaded again
            // on its own; Saved offers relink, "saved on…" another place, or Download again.
            JobState.Completed -> JobUpdate(JobState.Completed, missingReason(path), bytes)
            JobState.Paused, JobState.Downloading -> JobUpdate(JobState.NeedsAttention, "The partial file is missing from $path; it downloads from zero on the next start", 0)
            // 0.5.8 and earlier queued a missing finished file again; it goes back to Completed (D-064).
            JobState.NeedsAttention -> if (reason?.startsWith(OLD_MISSING) == true) JobUpdate(JobState.Completed, missingReason(path), size) else JobUpdate(state, reason, 0)
            JobState.Skipped -> JobUpdate(state, reason, 0)
            JobState.Queued, JobState.Retrying -> JobUpdate(JobState.Queued, null, 0)
        }
    }
    return next.takeUnless { it.state == state && it.reason == reason && it.bytes == bytes }
}

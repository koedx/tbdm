package app.softfog.tbdm.data

import java.io.File

/**
 * Moving jobs to another folder (D-070): a change of the default download folder, or Transfers →
 * Move to… on selected jobs. Pure, so the choices are unit-tested ([RelocationTest]).
 */
object Relocation {

    /** One job as it is now: its tree path (rule key), where it resolves, and whether a rule of its own decides that. */
    data class Job(val item: QueueItemEntity, val treePath: String, val now: Resolved) {
        val completed: Boolean get() = item.job == JobState.Completed
        /** Bytes already at the current place. */
        val onDisk: Long get() = if (completed) item.size else item.bytesOnDisk
        /** A destination rule (on the file, a folder or the torrent) sends it somewhere other than the default. */
        val ownRule: Boolean get() = !now.followsDefault
    }

    /** A rule to store: [destination] is a folder, or [FOLLOW_DEFAULT]. */
    data class Rule(val torrentId: Long, val relPath: String, val destination: String)

    /** A file to move from [from] to [to] (folders; the job's TorBox path goes below both). */
    data class Move(val job: Job, val from: File, val to: File)

    data class Plan(
        val rules: List<Rule>,
        val moves: List<Move>,
        /** Bytes needed on each storage volume ([volumeKey]) for what moves there and what is left to download there. */
        val need: Map<String, Long>,
        /** A path on each of those volumes, to measure its free space. */
        val sample: Map<String, String>,
        /** Jobs that go to the new place. */
        val moving: Int,
    )

    /**
     * Whether the target is tested with a small file before the change. Not when [target] is the
     * default folder as it already is and no file moves: only rules change, that folder was tested
     * when it was chosen, and each download reports its own write errors.
     */
    fun needsWriteTest(target: String, defaultChanges: Boolean, plan: Plan): Boolean =
        target != FOLLOW_DEFAULT || defaultChanges || plan.moves.isNotEmpty()

    /**
     * Whether a check that got no answer in time stops the change. Not when only rules change: no
     * file is touched, the choice is easy to change back, and Start checks the space again.
     */
    fun lateCheckStops(defaultChanges: Boolean, plan: Plan): Boolean = defaultChanges || plan.moves.isNotEmpty()

    /**
     * Where [jobs] go.
     * - [target]: the folder chosen, or [FOLLOW_DEFAULT] for the default folder.
     * - [newDefault]: the default after the change (the current one for Move to…).
     * - [chosen]: whether a job moves. A job that doesn't stays where it is: when it follows the
     *   default (which is changing), a file rule pins it to its current folder, so a partial file keeps
     *   resuming there and a finished one isn't reported missing.
     */
    fun plan(jobs: List<Job>, target: String, newDefault: String, chosen: (Job) -> Boolean, defaultChanges: Boolean): Plan {
        val rules = ArrayList<Rule>()
        val moves = ArrayList<Move>()
        val need = LinkedHashMap<String, Long>()
        val sample = HashMap<String, String>()
        var moving = 0
        for (j in jobs) {
            if (!chosen(j)) {
                if (defaultChanges && !j.ownRule) rules += Rule(j.item.torrentId, j.treePath, j.now.base)
                continue
            }
            moving++
            val base = if (target == FOLLOW_DEFAULT) newDefault else target
            when {
                target != FOLLOW_DEFAULT -> rules += Rule(j.item.torrentId, j.treePath, target)
                // Back to the default: only a job a rule sends elsewhere needs one, overriding it.
                j.ownRule -> rules += Rule(j.item.torrentId, j.treePath, FOLLOW_DEFAULT)
            }
            val next = j.now.copy(base = base)
            val after = next.destination
            val vol = volumeKey(after)
            sample.putIfAbsent(vol, after)
            // A copy within one volume still needs room for the copy until the original is removed.
            val from = j.now.file(j.item.path)
            val to = next.file(j.item.path)
            val moved = j.onDisk > 0 && from.path != to.path
            if (moved) moves += Move(j, from, to)
            val left = if (j.completed) 0 else (j.item.size - j.onDisk).coerceAtLeast(0)
            val bytes = left + if (moved) j.onDisk else 0
            if (bytes > 0) need[vol] = (need[vol] ?: 0) + bytes
        }
        return Plan(rules, moves, need, sample, moving)
    }
}

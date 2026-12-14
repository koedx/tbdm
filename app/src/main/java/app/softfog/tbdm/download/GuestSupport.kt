package app.softfog.tbdm.download

import app.softfog.tbdm.data.QueueItemEntity
import java.io.File

/**
 * How the run downloads a job another device added from its own account (D-122, spec
 * 19-private-jobs.md): where it goes, its link (resolved by that device, never with a key here),
 * and for a private job the encryption of its ends and the trailer. Implemented by
 * [app.softfog.tbdm.remote.GuestJobs]; jobs with no [QueueItemEntity.owner] never come here.
 */
interface GuestSupport {
    /** The file this job writes, under the default download folder [destination]. */
    fun target(item: QueueItemEntity, destination: File): File

    /** Whether it can go now: a fresh link, or its device is attached to ask for one. */
    fun ready(item: QueueItemEntity): Boolean

    /** "Waiting for <device>", for a job that isn't [ready]. */
    fun waitingText(item: QueueItemEntity): String

    /** A usable link: the stored one if fresh, else one asked from the device; null when it couldn't. */
    suspend fun link(item: QueueItemEntity): String?

    /** Encrypts the file's bytes as they are written (private jobs), or null. */
    fun scrambler(item: QueueItemEntity): ((ByteArray, Int, Int, Long) -> Unit)?

    /** True when the private blob is finished: its trailer is there. */
    fun sealed(item: QueueItemEntity, target: File): Boolean

    /** Appends a private job's trailer once its bytes are complete; null when done, else why not. */
    fun seal(item: QueueItemEntity, target: File): String?
}

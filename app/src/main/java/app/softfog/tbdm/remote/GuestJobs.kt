package app.softfog.tbdm.remote

import app.softfog.tbdm.data.GuestMeta
import app.softfog.tbdm.data.QueueItemEntity
import app.softfog.tbdm.download.GuestSupport
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.secure.KeyCipher
import java.io.File
import java.util.Base64

/**
 * The host's side of jobs other devices add from their own accounts (D-122, spec
 * 19-private-jobs.md): where they go, their links and, for private jobs, encryption.
 * - A job that isn't private goes to `<default>/Guests/<device>/<torrent>/<path>`.
 * - A private job goes to `<default>/Private/<device>/<device>-<UTC date>-<random>.tbx`.
 * Links come from the adding device; the run asks it for a fresh one through [host] when the
 * stored one is older than 2.5 hours.
 */
class GuestJobs(private val storage: app.softfog.tbdm.storage.StorageRouter, private val host: () -> HostServer?) : GuestSupport {
    private val cipher = KeyCipher(KEY_ALIAS)

    override fun target(item: QueueItemEntity, destination: File): File {
        val who = PrivateBlob.safe(item.ownerName ?: "Device")
        if (item.private) {
            val name = GuestMeta.of(item.guest).file ?: "${item.torrentId}-${item.fileId}.${PrivateBlob.EXTENSION}"
            return File(destination, "$PRIVATE/$who/$name")
        }
        return File(destination, "$GUESTS/$who/${item.path}")
    }

    override fun ready(item: QueueItemEntity): Boolean =
        GuestMeta.of(item.guest).fresh() || item.owner?.let { host()?.canAsk(it) } == true

    override fun waitingText(item: QueueItemEntity) = "Waiting for ${item.ownerName ?: "the device that added it"} to attach (its link expired)"

    override suspend fun link(item: QueueItemEntity): String? {
        val meta = GuestMeta.of(item.guest)
        if (meta.fresh()) return meta.link
        val owner = item.owner ?: return null
        return host()?.askLink(owner, item)
    }

    override fun scrambler(item: QueueItemEntity): ((ByteArray, Int, Int, Long) -> Unit)? {
        if (!item.private) return null
        val meta = GuestMeta.of(item.guest)
        val key = meta.secret?.let(::unseal) ?: throw IllegalStateException("The private job's key is missing on this device")
        val id = PrivateBlob.unhex(meta.id ?: throw IllegalStateException("The private job has no file id"))
        val s = PrivateBlob.Scrambler(key, id, item.size)
        return s::apply
    }

    override fun sealed(item: QueueItemEntity, target: File) = PrivateBlob.isSealed(target, item.size)

    override fun seal(item: QueueItemEntity, target: File): String? {
        if (PrivateBlob.isSealed(target, item.size)) return null
        val trailer = GuestMeta.of(item.guest).trailer?.let { Base64.getDecoder().decode(it) } ?: return "The private job's trailer is missing"
        if (target.length() != item.size) return "The private file is ${target.length()} bytes, expected ${item.size}"
        return runCatching {
            val backend = storage.backendFor(target)
            backend.open(target).use { out -> out.seek(item.size); out.write(trailer); out.sync() }
            AppLog.i("Private") { "Sealed a private file for ${item.ownerName}" }
            null
        }.getOrElse { e -> "Couldn't finish the private file: ${e.message ?: e.javaClass.simpleName}" }
    }

    /** Seals a data key for storage on this device (Keystore). */
    fun sealKey(key: ByteArray): String {
        val s = cipher.seal(Base64.getEncoder().encodeToString(key))
        return Base64.getEncoder().encodeToString(s.iv) + ":" + Base64.getEncoder().encodeToString(s.ciphertext)
    }

    private fun unseal(text: String): ByteArray {
        val (iv, ct) = text.split(':').map { Base64.getDecoder().decode(it) }
        return Base64.getDecoder().decode(cipher.open(KeyCipher.Sealed(iv, ct)))
    }

    companion object {
        const val GUESTS = "Guests"
        const val PRIVATE = "Private"
        private const val KEY_ALIAS = "tbdm_private_jobs"
    }
}

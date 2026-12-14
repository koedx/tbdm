package app.softfog.tbdm.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A private job's file on the host (D-122, spec 19-private-jobs.md, The blob): the file's own
 * bytes, with the first [HEAD] and last [TAIL] bytes encrypted (AES-256-CTR, so any offset can be
 * written or read on its own and a download resumes anywhere), followed by a trailer that holds
 * the encrypted manifest (names, torrent, account; AES-256-GCM) and the file id.
 *
 * Light by design (user's choice, 2026-12-13): the middle stays plain. That hides what a file is
 * from someone using the host, costs almost nothing while downloading, and lets unpacking work in
 * place: decrypt both ends, cut the trailer, rename. It is not meant to stop a determined attacker.
 *
 * Keys: the adding person's bundle key (D-083) derives, per file id, a data key (given to the host
 * so it can encrypt as it writes) and a manifest key (never leaves the adding device, which builds
 * the trailer itself). Pure JVM, so it is covered by unit tests.
 */
object PrivateBlob {
    const val HEAD = 4L * 1024 * 1024
    const val TAIL = 1L * 1024 * 1024
    const val EXTENSION = "tbx"
    /** Marks a private job wherever its real name shows, on the device that added it. */
    const val MARK = "🔒"
    private val MAGIC = "TBXPRIV1".toByteArray(Charsets.US_ASCII)
    const val ID_BYTES = 16
    /** id + manifest length (u32) + size (u64) + magic. */
    private const val FIXED = ID_BYTES + 4 + 8 + 8
    private const val GCM_NONCE = 12
    private const val GCM_TAG_BITS = 128

    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** What the adding device needs to unpack and sort a file; inside the trailer, encrypted. */
    @Serializable
    data class Manifest(
        val torrentName: String,
        /** TorBox's path of the file (usually starting with the torrent folder). */
        val path: String,
        val torrentId: Long,
        val fileId: Long,
        val size: Long,
        /** The adding device's profile id. */
        val account: String? = null,
        val addedAt: String? = null,
    )

    fun newId(): ByteArray = ByteArray(ID_BYTES).also(random::nextBytes)

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun derive(bundle: ByteArray, label: String, id: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(bundle, "HmacSHA256"))
        mac.update("tbdm-$label-v1".toByteArray())
        return mac.doFinal(id)
    }

    /** The key the host encrypts the file's ends with. */
    fun dataKey(bundle: ByteArray, id: ByteArray) = derive(bundle, "data", id)

    /** The key of the manifest; stays on the adding device. */
    fun manifestKey(bundle: ByteArray, id: ByteArray) = derive(bundle, "meta", id)

    /** The encrypted byte ranges of a file of [size] bytes: the first [HEAD] and the last [TAIL] (all of it when small). */
    fun ranges(size: Long): List<LongRange> =
        if (size <= HEAD + TAIL) listOf(0 until size) else listOf(0 until HEAD, (size - TAIL) until size)

    /** Encrypts or decrypts (the same thing in CTR) file bytes as they are written or read, at any offset. */
    class Scrambler(private val key: ByteArray, private val id: ByteArray, private val size: Long) {
        private val parts = ranges(size)

        /** Transforms [len] bytes of [buf] from [off] in place; they sit at [at] in the file. */
        fun apply(buf: ByteArray, off: Int, len: Int, at: Long) {
            if (len <= 0) return
            val end = at + len
            for (r in parts) {
                val from = maxOf(at, r.first)
                val to = minOf(end, r.last + 1)
                if (from >= to) continue
                xor(buf, off + (from - at).toInt(), (to - from).toInt(), from)
            }
        }

        private fun xor(buf: ByteArray, off: Int, len: Int, pos: Long) {
            val iv = ByteBuffer.allocate(16).put(id, 0, 8).putLong(pos / 16).array()
            val c = Cipher.getInstance("AES/CTR/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            val skip = (pos % 16).toInt()
            if (skip > 0) c.update(ByteArray(skip))
            c.update(buf, off, len, buf, off)
        }
    }

    /** The trailer the adding device builds and the host appends once the file is complete. */
    fun trailer(bundle: ByteArray, id: ByteArray, manifest: Manifest): ByteArray {
        val nonce = ByteArray(GCM_NONCE).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(manifestKey(bundle, id), "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        c.updateAAD(id)
        val sealed = nonce + c.doFinal(json.encodeToString(Manifest.serializer(), manifest).toByteArray())
        return ByteBuffer.allocate(sealed.size + FIXED).put(sealed).put(id).putInt(sealed.size).putLong(manifest.size).put(MAGIC).array()
    }

    /** A blob's trailer, read from the end of the file. */
    class Tail(val id: ByteArray, val size: Long, val sealed: ByteArray) {
        val length: Long get() = (sealed.size + FIXED).toLong()
    }

    /** Reads the trailer of [file], or null if it isn't a complete blob. */
    fun readTail(file: File): Tail? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            if (len < FIXED) return null
            val fixed = ByteArray(FIXED)
            raf.seek(len - FIXED); raf.readFully(fixed)
            val b = ByteBuffer.wrap(fixed)
            val id = ByteArray(ID_BYTES).also { b.get(it) }
            val sealedLen = b.int
            val size = b.long
            val magic = ByteArray(8).also { b.get(it) }
            if (!magic.contentEquals(MAGIC) || sealedLen <= GCM_NONCE || sealedLen > 64 * 1024 || size < 0) return null
            if (size + sealedLen + FIXED != len) return null
            val sealed = ByteArray(sealedLen)
            raf.seek(size); raf.readFully(sealed)
            Tail(id, size, sealed)
        }
    }.getOrNull()

    /** True when [file] is a finished blob of a file of [size] bytes (trailer appended). */
    fun isSealed(file: File, size: Long): Boolean = file.isFile && file.length() > size && readTail(file)?.size == size

    /** The manifest if [bundle] is the key this blob was made for, else null (someone else's). */
    fun open(tail: Tail, bundle: ByteArray): Manifest? = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(manifestKey(bundle, tail.id), "AES"), GCMParameterSpec(GCM_TAG_BITS, tail.sealed, 0, GCM_NONCE))
        c.updateAAD(tail.id)
        val plain = c.doFinal(tail.sealed, GCM_NONCE, tail.sealed.size - GCM_NONCE)
        json.decodeFromString(Manifest.serializer(), String(plain))
    }.getOrNull()

    /** The blob's file name on the host: `<name>-<UTC date>-<random>.tbx`, safe on FAT. */
    fun fileName(ownerName: String, date: String, random: String) = "${safe(ownerName)}-$date-$random.$EXTENSION"

    /** A name that FAT/exFAT and Android accept as a folder or file name. */
    fun safe(name: String): String = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim().trim('.').take(40).ifBlank { "Device" }
}

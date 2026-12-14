package app.softfog.tbdm.remote

import android.content.Context
import app.softfog.tbdm.log.AppLog
import app.softfog.tbdm.secure.KeyCipher
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The private-bundle key (D-083, D-122): one per person, 32 random bytes, kept sealed by Android
 * Keystore in app-private storage. Every private file's keys derive from it ([PrivateBlob]). It
 * can be exported as text protected by a passphrase and imported on the person's other devices,
 * so any of them can unpack. Without an export, losing it makes the blobs unreadable.
 */
class PrivateKeys(context: Context, private val cipher: KeyCipher = KeyCipher("tbdm_private_bundle")) {
    private val file = File(context.filesDir, "remote/bundle.key")
    @Volatile private var cached: ByteArray? = null

    val exists: Boolean get() = cached != null || file.isFile

    /** The bundle key, made on first use. */
    @Synchronized
    fun bundle(): ByteArray {
        cached?.let { return it }
        val key = if (file.isFile) read() else ByteArray(32).also(SecureRandom()::nextBytes).also { write(it); AppLog.i("Private") { "Made this device's private files key" } }
        cached = key
        return key
    }

    private fun read(): ByteArray {
        val (iv, ct) = file.readText().trim().split(':').map { Base64.getDecoder().decode(it) }
        return Base64.getDecoder().decode(cipher.open(KeyCipher.Sealed(iv, ct)))
    }

    private fun write(key: ByteArray) {
        val s = cipher.seal(Base64.getEncoder().encodeToString(key))
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(Base64.getEncoder().encodeToString(s.iv) + ":" + Base64.getEncoder().encodeToString(s.ciphertext))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    /** The key as text for another device, protected by [passphrase]. */
    fun export(passphrase: CharArray): String = KeyExport.seal(bundle(), passphrase)

    /**
     * Takes the key exported on another device. Blobs made for this device's old key, if it had
     * one, can't be opened afterwards, so the screen asks first. Null when done, else why not.
     */
    @Synchronized
    fun import(text: String, passphrase: CharArray): String? {
        val key = KeyExport.open(text, passphrase) ?: return "That passphrase doesn't open this key, or the text is incomplete"
        write(key)
        cached = key
        AppLog.i("Private") { "Imported a private files key" }
        return null
    }
}

/** The passphrase-protected export of a bundle key: `tbdm-key1.` and base64 of salt, nonce and AES-GCM ciphertext. Pure JVM. */
object KeyExport {
    private const val PREFIX = "tbdm-key1."
    /** PBKDF2 rounds: about a second on the tablet's CPU, once per export or import. */
    const val ROUNDS = 120_000

    private fun derive(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(f.generateSecret(PBEKeySpec(passphrase, salt, ROUNDS, 256)).encoded, "AES")
    }

    fun seal(key: ByteArray, passphrase: CharArray): String {
        val r = SecureRandom()
        val salt = ByteArray(16).also(r::nextBytes)
        val nonce = ByteArray(12).also(r::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, derive(passphrase, salt), GCMParameterSpec(128, nonce))
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(salt + nonce + c.doFinal(key))
    }

    fun open(text: String, passphrase: CharArray): ByteArray? = runCatching {
        val t = text.trim().filterNot(Char::isWhitespace)
        if (!t.startsWith(PREFIX)) return null
        val b = Base64.getUrlDecoder().decode(t.removePrefix(PREFIX))
        if (b.size < 16 + 12 + 16 + 32) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, derive(passphrase, b.copyOfRange(0, 16)), GCMParameterSpec(128, b, 16, 12))
        c.doFinal(b, 28, b.size - 28).takeIf { it.size == 32 }
    }.getOrNull()
}

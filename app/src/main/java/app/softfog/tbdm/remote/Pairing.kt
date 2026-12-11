package app.softfog.tbdm.remote

import java.security.MessageDigest

/**
 * Device ids and the pairing code (spec 18-sessions.md, D-075). Pure, so the JVM tests cover it.
 */
object Pairing {
    /** SHA-256 of a certificate's DER bytes, as upper-case hex: the device's id. */
    fun fingerprint(certDer: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certDer).joinToString("") { "%02X".format(it) }

    /** "AB12 CD34 …": a fingerprint in groups of four, shortened to [groups] groups. */
    fun pretty(fp: String, groups: Int = 4): String = fp.chunked(4).take(groups).joinToString(" ")

    /** A fresh random number for one pairing (32 bytes, hex). */
    fun nonce(): String = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    /** The host's commitment to its nonce, sent before it sees the other side's nonce (D-085). */
    fun commit(nonce: String): String =
        MessageDigest.getInstance("SHA-256").digest("tbdm-commit-v2|$nonce".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** A well-formed nonce: 64 lower-case hex digits. */
    fun validNonce(n: String?) = n != null && n.length == 64 && n.all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * The 6-digit code both devices show while pairing (D-085): SHA-256 of "tbdm-pair-v2", the
     * lower fingerprint, the higher one, the host's nonce and the attaching device's nonce; first
     * four bytes as an unsigned number mod 1,000,000. The host commits to its nonce before it sees
     * the other's, and the other sends its nonce before the host reveals, so nobody in the middle
     * can choose keys or nonces to make the two codes match: one chance in a million per attempt.
     */
    fun code(fpA: String, fpB: String, hostNonce: String, deviceNonce: String): String {
        val (lo, hi) = if (fpA <= fpB) fpA to fpB else fpB to fpA
        val d = MessageDigest.getInstance("SHA-256").digest("tbdm-pair-v2|$lo|$hi|$hostNonce|$deviceNonce".toByteArray(Charsets.UTF_8))
        val n = ((d[0].toLong() and 0xFF) shl 24) or ((d[1].toLong() and 0xFF) shl 16) or
            ((d[2].toLong() and 0xFF) shl 8) or (d[3].toLong() and 0xFF)
        return "%06d".format(n % 1_000_000)
    }

    /** "123 456": easier to compare at a glance. */
    fun spaced(code: String) = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code
}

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

    /**
     * The 6-digit code both devices show while pairing: SHA-256 of "tbdm-pair-v1", the lower
     * fingerprint and the higher one; first four bytes as an unsigned number mod 1,000,000.
     * The order doesn't depend on who connects, so both sides compute the same code.
     */
    fun code(fpA: String, fpB: String): String {
        val (lo, hi) = if (fpA <= fpB) fpA to fpB else fpB to fpA
        val d = MessageDigest.getInstance("SHA-256").digest("tbdm-pair-v1|$lo|$hi".toByteArray(Charsets.UTF_8))
        val n = ((d[0].toLong() and 0xFF) shl 24) or ((d[1].toLong() and 0xFF) shl 16) or
            ((d[2].toLong() and 0xFF) shl 8) or (d[3].toLong() and 0xFF)
        return "%06d".format(n % 1_000_000)
    }

    /** "123 456": easier to compare at a glance. */
    fun spaced(code: String) = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code
}

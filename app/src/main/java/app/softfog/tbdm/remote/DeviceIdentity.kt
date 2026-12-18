package app.softfog.tbdm.remote

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.softfog.tbdm.log.AppLog
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

/**
 * This install's device key (spec 18-sessions.md, D-075): an EC P-256 key in Android Keystore,
 * non-exportable, with a self-signed certificate that Keystore makes for it. The certificate's
 * fingerprint is the device's id. Both the host and the attaching side present it (mutual TLS).
 */
object DeviceIdentity {
    private const val ALIAS = "tbdm_remote_identity"
    private const val PROVIDER = "AndroidKeyStore"
    /** 2049-12-31T23:59:59Z. */
    private const val END_OF_2049 = 2_524_607_999_000L

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    @Synchronized
    private fun ensure(): Pair<PrivateKey, X509Certificate> {
        val ks = keyStore()
        if (!ks.containsAlias(ALIAS)) {
            AppLog.i("Remote") { "Creating this device's key" }
            val now = System.currentTimeMillis()
            val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PROVIDER)
            gen.initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=TBxDM"))
                    .setCertificateSerialNumber(BigInteger.valueOf(now))
                    .setCertificateNotBefore(Date(now - 24L * 3600 * 1000))
                    // Before 2050 (D-135): X.509 writes later years as GeneralizedTime, and a Keystore that writes them as a
                    // two-digit UTCTime year makes 2056 read back as 1956, an "expired" certificate.
                    .setCertificateNotAfter(Date(minOf(now + 30L * 365 * 24 * 3600 * 1000, END_OF_2049)))
                    .build(),
            )
            gen.generateKeyPair()
        }
        val key = ks.getKey(ALIAS, null) as PrivateKey
        val cert = ks.getCertificate(ALIAS) as X509Certificate
        return key to cert
    }

    /** This device's id (certificate fingerprint). */
    val fingerprint: String by lazy { Pairing.fingerprint(ensure().second.encoded) }

    /**
     * A TLS context that presents this device's certificate and passes the peer's certificate to
     * [checkPeer], which throws to refuse it. Pairing accepts an unknown peer there and checks it
     * by the code afterwards; a paired connection compares it with the stored fingerprint.
     * The certificate's dates are not checked (D-135).
     */
    fun tlsContext(checkPeer: (fingerprint: String) -> Unit): SSLContext {
        val (key, cert) = ensure()
        val km = object : X509ExtendedKeyManager() {
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
            override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
            override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
            override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
            override fun getCertificateChain(alias: String?) = arrayOf(cert)
            override fun getPrivateKey(alias: String?) = key
        }
        val tm = object : X509TrustManager {
            private fun check(chain: Array<out X509Certificate>?) {
                val leaf = chain?.firstOrNull() ?: throw CertificateException("No certificate")
                // No date check (D-135): trust is the pinned fingerprint, not the certificate's
                // validity dates, and a device clock that is off (offline tablets drift) would
                // make a good key look expired or not yet valid.
                checkPeer(Pairing.fingerprint(leaf.encoded))
            }
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(km), arrayOf(tm), SecureRandom()) }
    }

    /** The peer's fingerprint after the handshake. */
    fun peerFingerprint(socket: javax.net.ssl.SSLSocket): String =
        Pairing.fingerprint((socket.session.peerCertificates.first() as X509Certificate).encoded)
}

package dev.mediaremote.tv

import android.annotation.SuppressLint
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Calendar
import javax.net.ssl.SSLContext
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

private const val KEYSTORE = "AndroidKeyStore"
private const val DN_QUALIFIER = "2.5.4.46"

class WrongCertificateException : CertificateException("Not the paired TV")

class TvIdentity(private val alias: String = "farhand_tv") {
    private val entry: KeyStore.PrivateKeyEntry by lazy { load() ?: create() }

    val certificate: X509Certificate get() = entry.certificate as X509Certificate
    val publicKey: RSAPublicKey get() = certificate.publicKey as RSAPublicKey

    fun context(expectedId: String?, onTvSeen: () -> Unit = {}): SSLContext = SSLContext.getInstance("TLS").apply {
        init(arrayOf(PhoneKey(alias, entry.privateKey, certificate)), arrayOf(PairedTvOnly(expectedId, onTvSeen)), null)
    }

    private fun load(): KeyStore.PrivateKeyEntry? =
        KeyStore.getInstance(KEYSTORE).apply { load(null) }.getEntry(alias, null) as? KeyStore.PrivateKeyEntry

    private fun create(): KeyStore.PrivateKeyEntry {
        val start = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val end = Calendar.getInstance().apply { add(Calendar.YEAR, 50) }
        val purposes = KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE).apply {
            initialize(
                KeyGenParameterSpec.Builder(alias, purposes)
                    .setKeySize(2048)
                    .setCertificateSubject(X500Principal("CN=atvremote"))
                    .setCertificateSerialNumber(BigInteger.valueOf(System.currentTimeMillis()))
                    .setCertificateNotBefore(start.time)
                    .setCertificateNotAfter(end.time)
                    .setDigests(
                        KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256,
                        KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512,
                    )
                    .setSignaturePaddings(
                        KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS,
                    )
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(false)
                    .build(),
            )
        }.generateKeyPair()
        return checkNotNull(load())
    }

    private class PhoneKey(
        private val alias: String,
        private val key: PrivateKey,
        private val certificate: X509Certificate,
    ) : X509ExtendedKeyManager() {
        override fun chooseClientAlias(types: Array<String>?, issuers: Array<Principal>?, socket: Socket?) = alias
        override fun chooseServerAlias(type: String?, issuers: Array<Principal>?, socket: Socket?) = alias
        override fun getClientAliases(type: String?, issuers: Array<Principal>?) = arrayOf(alias)
        override fun getServerAliases(type: String?, issuers: Array<Principal>?) = arrayOf(alias)
        override fun getCertificateChain(alias: String?) = arrayOf(certificate)
        override fun getPrivateKey(alias: String?) = key
    }

    @SuppressLint("CustomX509TrustManager")
    private class PairedTvOnly(private val expectedId: String?, private val onTvSeen: () -> Unit) : X509TrustManager {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            onTvSeen()
            if (expectedId != null && tvId(chain[0]) != expectedId) throw WrongCertificateException()
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            if (expectedId != null && tvId(chain[0]) != expectedId) throw WrongCertificateException()
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}

fun tvId(certificate: X509Certificate): String =
    MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }

fun tvNameFrom(certificate: X509Certificate): String? =
    tvNameFrom(certificate.subjectX500Principal.getName(X500Principal.RFC1779, mapOf(DN_QUALIFIER to "DNQ")))

fun tvNameFrom(subject: String): String? {
    val fields = subject.split(",").map { it.trim() }
    fun parts(field: String) = fields.firstOrNull { it.startsWith("$field=") }
        ?.substringAfter("=")?.trim('"')?.split("/").orEmpty()
    val model = parts("DNQ").lastOrNull() ?: parts("CN").takeIf { it.size > 2 && it[0] == "atvremote" }?.let { it[it.size - 2] }
    return model?.trim()?.ifEmpty { null }
}

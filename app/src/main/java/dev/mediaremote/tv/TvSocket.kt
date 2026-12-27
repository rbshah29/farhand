package dev.mediaremote.tv

import java.io.Closeable
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket

private const val CONNECT_TIMEOUT_MS = 4_000
private const val HANDSHAKE_TIMEOUT_MS = 8_000

class TvSocket(private val identity: TvIdentity, private val host: String, private val port: Int) :
    MessageStream, Closeable {
    private val plain = Socket()
    private lateinit var secure: SSLSocket

    val tvCertificate: X509Certificate get() = secure.session.peerCertificates[0] as X509Certificate

    fun connect(expectedId: String?, readTimeoutMs: Int) {
        try {
            plain.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        } catch (e: ConnectException) {
            throw TvException(if (e.isRefusal()) TvProblem.NOT_ANDROID_TV else TvProblem.UNREACHABLE, e)
        } catch (e: IOException) {
            throw TvException(TvProblem.UNREACHABLE, e)
        }
        var tvSeen = false
        try {
            plain.soTimeout = HANDSHAKE_TIMEOUT_MS
            plain.tcpNoDelay = true
            secure = identity.context(expectedId) { tvSeen = true }.socketFactory
                .createSocket(plain, host, port, true) as SSLSocket
            secure.startHandshake()
            secure.soTimeout = readTimeoutMs
        } catch (e: SSLException) {
            val wrongTv = generateSequence<Throwable>(e) { it.cause }.any { it is WrongCertificateException }
            val problem = when {
                wrongTv -> TvProblem.WRONG_TV
                expectedId == null -> TvProblem.NOT_ANDROID_TV
                tvSeen -> TvProblem.NOT_PAIRED
                else -> TvProblem.LOST
            }
            throw TvException(problem, e)
        } catch (e: IOException) {
            throw TvException(if (expectedId == null) TvProblem.NOT_ANDROID_TV else TvProblem.LOST, e)
        }
    }

    override fun send(message: ByteArray) = secure.outputStream.writeFrame(message)

    override fun receive(): ByteArray = secure.inputStream.readFrame()

    override fun close() = plain.close()

    private fun ConnectException.isRefusal() =
        generateSequence<Throwable>(this) { it.cause }.any { "ECONNREFUSED" in it.message.orEmpty() }
}

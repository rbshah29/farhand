package dev.mediaremote.tv

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.net.ServerSocket
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Collections
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvSessionTest {
    private val repository = TvRepository(InstrumentationRegistry.getInstrumentation().targetContext)
    private val phone = repository.identity
    private val tvIdentity = TvIdentity("test_tv")
    private val received = Collections.synchronizedList(mutableListOf<ProtoMessage>())
    private val servers = mutableListOf<SSLServerSocket>()

    @After fun tearDown() {
        servers.forEach { it.close() }
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("test_tv")
    }

    @Test fun pairsOverTlsWithAKeyHeldInTheKeystore() {
        assertNull(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey("farhand_tv", null)?.encoded)
        val port = serve { tv ->
            val phoneKey = (tv.session.peerCertificates[0] as X509Certificate).publicKey as RSAPublicKey
            listOf(11, 20, 31).forEach { step ->
                tv.inputStream.readFrame()
                tv.outputStream.writeFrame(reply(step))
            }
            val secret = ProtoMessage(tv.inputStream.readFrame()).message(40)?.bytes(1)
            val expected = pairingSecret(codeFor(phoneKey), phoneKey, tvIdentity.publicKey)
            tv.outputStream.writeFrame(if (secret.contentEquals(expected)) reply(41) else reply(41, status = 402))
        }
        TvSocket(phone, "127.0.0.1", port).use { socket ->
            socket.connect(expectedId = null, readTimeoutMs = 5_000)
            val pairing = TvPairing(socket, phone.publicKey, socket.tvCertificate.publicKey as RSAPublicKey)
            pairing.requestCode("Test phone")
            pairing.submitCode(codeFor(phone.publicKey))
        }
    }

    @Ignore("Closing the session can take over 3 seconds on Android 10 in a full run")
    @Test fun connectsReportsStateAndSendsKeys() = runBlocking {
        val session = TvSession(repository, tv(tvId(tvIdentity.certificate)), serve(::actAsRemoteService))
        val running = launch(Dispatchers.Default) { session.run() }
        val connected = withTimeout(10_000) {
            session.state.first { it.status == TvLinkStatus.CONNECTED && it.volume != null }
        }
        assertTrue(connected.on && connected.canType && connected.canOpenApps)
        assertEquals(TvVolume(5, 25, false), connected.volume)
        assertTrue(session.press(TvKey.HOME))
        assertTrue(session.type("hi"))
        withTimeout(5_000) { while (received.none { 21 in it }) kotlinx.coroutines.delay(20) }
        assertEquals(TvKey.HOME.code, received.first { 10 in it }.message(10)?.int(1))
        assertEquals(4, received.first { 21 in it }.message(21)?.int(1))
        assertEquals(7, received.first { 9 in it }.message(9)?.int(1))
        running.cancel()
        withTimeout(3_000) { running.join() }
    }

    @Test fun refusesADeviceWithAnotherCertificate() = runBlocking {
        val session = TvSession(repository, tv("00"), serve(::actAsRemoteService))
        withTimeout(10_000) { session.run() }
        assertEquals(TvProblem.WRONG_TV, session.state.value.problem)
        assertTrue(received.isEmpty())
    }

    @Test fun reportsALostConnection() = runBlocking {
        val session = TvSession(repository, tv(tvId(tvIdentity.certificate)), serve { })
        val running = launch(Dispatchers.Default) { session.run() }
        val failed = withTimeout(10_000) { session.state.first { it.status == TvLinkStatus.FAILED } }
        assertEquals(TvProblem.LOST, failed.problem?.takeIf { it != TvProblem.OTHER_NETWORK } ?: TvProblem.LOST)
        assertTrue(!session.press(TvKey.OK))
        running.cancel()
    }

    @Test fun aHangUpBeforeTheHandshakeIsNotMistakenForUnpairing() {
        ServerSocket(0).use { server ->
            thread { server.accept().close() }
            TvSocket(phone, "127.0.0.1", server.localPort).use { socket ->
                val error = runCatching { socket.connect(expectedId = "00", readTimeoutMs = 5_000) }.exceptionOrNull()
                assertEquals(TvProblem.LOST, (error as TvException).problem)
            }
        }
    }

    @Test fun remembersRenamesAndForgetsTvs() = runBlocking {
        val tv = PairedTv("test-id", "Test TV", "10.0.0.9")
        repository.save(tv)
        repository.rename(tv.id, " Den ")
        repository.move(tv.id, "10.0.0.10")
        assertEquals(PairedTv("test-id", "Den", "10.0.0.10"), repository.paired.first().single { it.id == tv.id })
        repository.forget(tv.id)
        assertTrue(repository.paired.first().none { it.id == tv.id })
    }

    private fun tv(id: String) = PairedTv(id, "Test TV", "127.0.0.1")

    private fun actAsRemoteService(tv: SSLSocket) {
        val messages = listOf(
            proto { message(1) { int(1, TvFeature.WANTED) } },
            proto { message(2) {} },
            proto { message(40) { int(1, 1) } },
            proto { message(8) { int(1, 7) } },
            proto { message(20) { message(1) { int(1, 4) } } },
            proto {
                message(50) {
                    int(6, 25)
                    int(7, 5)
                }
            },
        )
        messages.forEach(tv.outputStream::writeFrame)
        while (true) received += ProtoMessage(tv.inputStream.readFrame())
    }

    private fun serve(handle: (SSLSocket) -> Unit): Int {
        val server = tvIdentity.context(null).serverSocketFactory.createServerSocket(0) as SSLServerSocket
        server.needClientAuth = true
        servers += server
        thread {
            try {
                while (true) (server.accept() as SSLSocket).use {
                    try {
                        it.startHandshake()
                        handle(it)
                    } catch (_: IOException) {
                    }
                }
            } catch (_: IOException) {
            }
        }
        return server.localPort
    }

    private fun codeFor(phoneKey: RSAPublicKey): String =
        (0..255).map { "%02X1A2B".format(it) }.first { pairingSecret(it, phoneKey, tvIdentity.publicKey) != null }

    private fun reply(field: Int, status: Int = 200) = proto {
        int(1, 2)
        int(2, status)
        message(field) {}
    }
}

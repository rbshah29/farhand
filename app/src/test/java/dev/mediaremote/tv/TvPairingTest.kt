package dev.mediaremote.tv

import java.io.EOFException
import java.io.IOException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TvPairingTest {
    private val phoneKey = key("C0" + "11".repeat(127))
    private val tvKey = key("A5" + "22".repeat(127))

    private class Script(vararg replies: ByteArray) : MessageStream {
        val sent = mutableListOf<ProtoMessage>()
        private val waiting = ArrayDeque(replies.toList())
        override fun send(message: ByteArray) { sent += ProtoMessage(message) }
        override fun receive(): ByteArray = waiting.removeFirstOrNull() ?: throw EOFException()
    }

    private fun reply(field: Int, status: Int = 200) = proto {
        int(1, 2)
        int(2, status)
        message(field) {}
    }

    @Test fun `the secret matches an independently computed one`() {
        assertEquals(SECRET, pairingSecret(CODE, phoneKey, tvKey)?.hex())
        assertEquals(SECRET, pairingSecret(CODE.lowercase(), phoneKey, tvKey)?.hex())
    }

    @Test fun `a mistyped code is caught on the phone`() {
        listOf("A71A2B", "A61A2C", "A61A2", "A61A2BB", "A61A2G", "").forEach {
            assertNull(it, pairingSecret(it, phoneKey, tvKey))
        }
    }

    @Test fun `pairing follows the steps the TV expects`() {
        val stream = Script(reply(11), reply(20), reply(31), reply(41))
        val pairing = TvPairing(stream, phoneKey, tvKey)
        pairing.requestCode("My phone")
        pairing.submitCode(CODE)
        assertEquals("atvremote", stream.sent[0].message(10)?.string(1))
        assertEquals("My phone", stream.sent[0].message(10)?.string(2))
        assertEquals(6, stream.sent[1].message(20)?.message(1)?.int(2))
        assertEquals(1, stream.sent[2].message(30)?.int(2))
        assertEquals(SECRET, stream.sent[3].message(40)?.bytes(1)?.hex())
        stream.sent.forEach { assertEquals(200, it.int(2)) }
    }

    @Test fun `a wrong code is not sent and can be corrected`() {
        val stream = Script(reply(41))
        val pairing = TvPairing(stream, phoneKey, tvKey)
        assertEquals(TvProblem.WRONG_CODE, problemOf { pairing.submitCode("000000") })
        assertEquals(0, stream.sent.size)
        pairing.submitCode(CODE)
    }

    @Test fun `a refusal, a surprise and a hang-up all count as rejected`() {
        listOf(Script(reply(11, status = 400)), Script(reply(31)), Script()).forEach { stream ->
            assertEquals(TvProblem.REJECTED, problemOf { TvPairing(stream, phoneKey, tvKey).requestCode("x") })
        }
        val badSecret = Script(reply(41, status = 402))
        assertEquals(TvProblem.REJECTED, problemOf { TvPairing(badSecret, phoneKey, tvKey).submitCode(CODE) })
    }

    @Test fun `a broken connection while sending counts as rejected`() {
        val broken = object : MessageStream {
            override fun send(message: ByteArray) = throw IOException("closed")
            override fun receive() = ByteArray(0)
        }
        assertEquals(TvProblem.REJECTED, problemOf { TvPairing(broken, phoneKey, tvKey).submitCode(CODE) })
    }

    private fun problemOf(block: () -> Unit) = assertThrows(TvException::class.java) { block() }.problem

    private fun key(modulus: String) = KeyFactory.getInstance("RSA")
        .generatePublic(RSAPublicKeySpec(BigInteger(modulus, 16), BigInteger.valueOf(65537))) as RSAPublicKey

    private companion object {
        const val CODE = "A61A2B"
        const val SECRET = "a64f0e17788a4ec3cb074fbcc3bdf8593c40ca931fe86b72c2929e7a86e507d7"
    }
}

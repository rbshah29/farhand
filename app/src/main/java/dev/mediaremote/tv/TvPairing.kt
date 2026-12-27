package dev.mediaremote.tv

import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey

private const val PROTOCOL_VERSION = 2
private const val STATUS_OK = 200
private const val STATUS = 2
private const val REQUEST = 10
private const val REQUEST_ACK = 11
private const val OPTIONS = 20
private const val CONFIGURATION = 30
private const val CONFIGURATION_ACK = 31
private const val SECRET = 40
private const val SECRET_ACK = 41
private const val HEXADECIMAL = 3
private const val INPUT_ROLE = 1
const val PAIRING_CODE_LENGTH = 6

interface MessageStream {
    fun send(message: ByteArray)
    fun receive(): ByteArray
}

class TvPairing(
    private val stream: MessageStream,
    private val phoneKey: RSAPublicKey,
    private val tvKey: RSAPublicKey,
) {
    fun requestCode(phoneName: String) {
        send(REQUEST) {
            string(1, "atvremote")
            string(2, phoneName)
        }
        expect(REQUEST_ACK)
        send(OPTIONS) {
            message(1) { hexadecimalCode() }
            int(3, INPUT_ROLE)
        }
        expect(OPTIONS)
        send(CONFIGURATION) {
            message(1) { hexadecimalCode() }
            int(2, INPUT_ROLE)
        }
        expect(CONFIGURATION_ACK)
    }

    fun submitCode(code: String) {
        val secret = pairingSecret(code, phoneKey, tvKey) ?: throw TvException(TvProblem.WRONG_CODE)
        send(SECRET) { bytes(1, secret) }
        expect(SECRET_ACK)
    }

    private fun ProtoWriter.hexadecimalCode() {
        int(1, HEXADECIMAL)
        int(2, PAIRING_CODE_LENGTH)
    }

    private fun send(field: Int, build: ProtoWriter.() -> Unit) = orRejected {
        stream.send(
            proto {
                int(1, PROTOCOL_VERSION)
                int(STATUS, STATUS_OK)
                message(field, build)
            },
        )
    }

    private fun expect(field: Int) {
        val reply = orRejected { ProtoMessage(stream.receive()) }
        if (reply.int(STATUS) != STATUS_OK || field !in reply) throw TvException(TvProblem.REJECTED)
    }

    private fun <T> orRejected(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw TvException(TvProblem.REJECTED, e)
    }
}

fun pairingSecret(code: String, phoneKey: RSAPublicKey, tvKey: RSAPublicKey): ByteArray? {
    if (code.length != PAIRING_CODE_LENGTH) return null
    val digits = code.map { it.digitToIntOrNull(16) ?: return null }
    val (check, nonceHigh, nonceLow) = digits.chunked(2) { (high, low) -> (high * 16 + low).toByte() }
    val secret = MessageDigest.getInstance("SHA-256").apply {
        listOf(phoneKey, tvKey).forEach { key ->
            update(key.modulus.unsigned())
            update(key.publicExponent.unsigned())
        }
        update(byteArrayOf(nonceHigh, nonceLow))
    }.digest()
    return secret.takeIf { it[0] == check }
}

private fun BigInteger.unsigned(): ByteArray = toByteArray().let { if (it[0] == 0.toByte()) it.drop(1).toByteArray() else it }

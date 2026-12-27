package dev.mediaremote.tv

import java.io.ByteArrayOutputStream
import java.io.EOFException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtoTest {
    @Test fun `numbers use the standard variable length encoding`() {
        assertEquals("089601", proto { int(1, 150) }.hex())
        assertEquals("08ffffffffffffffffff01", proto { int(1, -1) }.hex())
        assertEquals(-1, ProtoMessage(proto { int(1, -1) }).int(1))
    }

    @Test fun `nested messages and text survive a round trip`() {
        val message = ProtoMessage(
            proto {
                string(1, "héllo")
                message(90) { int(2, 1 shl 20) }
            },
        )
        assertEquals("héllo", message.string(1))
        assertEquals(1 shl 20, message.message(90)?.int(2))
        assertTrue(90 in message)
        assertFalse(3 in message)
    }

    @Test fun `unknown fixed size fields are skipped`() {
        val message = ProtoMessage("0d010203041108070605040302011805".unhex())
        assertEquals(5, message.int(3))
    }

    @Test fun `damaged messages are rejected`() {
        assertThrows(ProtocolException::class.java) { ProtoMessage("0a05aa".unhex()) }
        assertThrows(EOFException::class.java) { ProtoMessage("0896".unhex()) }
        assertThrows(ProtocolException::class.java) { ProtoMessage("0f".unhex()) }
    }

    @Test fun `frames are read one at a time`() {
        val out = ByteArrayOutputStream()
        val long = ByteArray(300) { it.toByte() }
        out.writeFrame(long)
        out.writeFrame(byteArrayOf(7))
        val input = out.toByteArray().inputStream()
        assertArrayEquals(long, input.readFrame())
        assertArrayEquals(byteArrayOf(7), input.readFrame())
        assertThrows(EOFException::class.java) { input.readFrame() }
    }

    @Test fun `an absurd frame size is refused`() {
        assertThrows(ProtocolException::class.java) { "ffffffff7f".unhex().inputStream().readFrame() }
    }
}

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

internal fun String.unhex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

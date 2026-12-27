package dev.mediaremote.tv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvMessagesTest {
    @Test fun `a key press names the key and a short press`() =
        assertEquals("520408171003", TvMessages.key(TvKey.OK).hex())

    @Test fun `a ping is answered with its own number`() {
        val ping = TvMessages.decode(proto { message(8) { int(1, 7) } })
        assertEquals(TvMessage.Ping(7), ping)
        assertEquals("4a020807", TvMessages.pong(7).hex())
    }

    @Test fun `text goes where the TV says the cursor is`() {
        val edit = ProtoMessage(TvMessages.text("hi", TextCounters(ime = 3, field = 9))).message(21)!!
        assertEquals(3, edit.int(1))
        assertEquals(9, edit.int(2))
        val inserted = edit.message(3)!!.message(2)!!
        assertEquals("hi", inserted.string(3))
        assertEquals(2, inserted.int(1))
    }

    @Test fun `app links are sent as given`() =
        assertEquals("https://x.y", ProtoMessage(TvMessages.openLink("https://x.y")).message(90)?.string(1))

    @Test fun `what the TV reports is understood`() {
        assertEquals(TvMessage.Configure(615), TvMessages.decode(proto { message(1) { int(1, 615) } }))
        assertEquals(TvMessage.SetActive, TvMessages.decode(proto { message(2) {} }))
        assertEquals(TvMessage.Started(true), TvMessages.decode(proto { message(40) { int(1, 1) } }))
        assertEquals(TvMessage.Started(false), TvMessages.decode(proto { message(40) {} }))
        assertEquals(
            TvMessage.VolumeChanged(TvVolume(level = 5, max = 25, muted = true)),
            TvMessages.decode(
                proto {
                    message(50) {
                        int(6, 25)
                        int(7, 5)
                        int(8, 1)
                    }
                },
            ),
        )
        assertEquals(TvMessage.Other, TvMessages.decode(proto { message(60) {} }))
    }

    @Test fun `addresses are checked before use`() {
        assertArrayEquals(byteArrayOf(192.toByte(), 168.toByte(), 1, 20), parseIpv4(" 192.168.1.20 "))
        listOf("", "192.168.2", "192.168.2.256", "a.b.c.d", "1.2.3.4.5", "1..2.3").forEach { assertNull(it, parseIpv4(it)) }
    }

    @Test fun `subnets are compared by prefix`() {
        val phone = parseIpv4("192.168.2.10")!!
        assertTrue(sameSubnet(phone, parseIpv4("192.168.2.200")!!, 24))
        assertFalse(sameSubnet(phone, parseIpv4("192.168.3.10")!!, 24))
        assertTrue(sameSubnet(phone, parseIpv4("192.168.3.10")!!, 23))
    }

    @Test fun `the TV name comes from its certificate`() {
        assertEquals("SHIELD", tvNameFrom("CN=atvremote/darcy/darcy/SHIELD/AA:BB"))
        assertEquals("AOSP TV", tvNameFrom("DNQ=product/device/AOSP TV, CN=atvremote/01:00"))
        assertNull(tvNameFrom("CN=atvremote/01:00"))
        assertNull(tvNameFrom("CN=example.com"))
    }
}

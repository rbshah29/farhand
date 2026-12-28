package dev.mediaremote

import dev.mediaremote.camera.nextZoom
import dev.mediaremote.data.Battery
import dev.mediaremote.data.BatteryEvent
import dev.mediaremote.data.BatteryWatch
import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryWatchTest {
    private val watch = BatteryWatch()

    private fun feed(vararg levels: Int, charging: Boolean = false) = levels.map { watch.update(Battery(it, charging)) }

    @Test fun lowIsReportedOnceUntilItRecovers() {
        assertEquals(listOf(null, BatteryEvent.LOW, null, null), feed(16, 15, 14, 16))
        assertEquals(listOf(BatteryEvent.FINE), feed(16, charging = true))
        assertEquals(listOf(null, BatteryEvent.LOW), feed(16, 15))
    }

    @Test fun fullIsReportedOnceUntilUnplugged() {
        assertEquals(listOf(null, BatteryEvent.FULL, null, null), feed(99, 100, 98, 100, charging = true))
        assertEquals(listOf(BatteryEvent.FINE), feed(100))
    }

    @Test fun whatWasAlreadyTrueIsNotReported() {
        assertEquals(listOf(null, null), feed(10, 9))
    }

    @Test fun zoomGoesRound() {
        assertEquals(listOf(2, 4, 1), listOf(1, 2, 4).map { nextZoom(it, 4) })
        assertEquals(1, nextZoom(1, 1))
    }
}

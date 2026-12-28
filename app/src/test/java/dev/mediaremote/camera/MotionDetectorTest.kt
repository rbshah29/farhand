package dev.mediaremote.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionDetectorTest {
    private val detector = MotionDetector()
    private var now = 1_000_000L

    private fun room(light: Int = 100, person: Int? = null) =
        IntArray(192) { if (person != null && it in person..person + 5) 220 else light }

    private fun see(cells: IntArray): Boolean {
        now += 500
        return detector.onFrame(cells, now)
    }

    private fun settle() = repeat(20) { assertFalse(see(room())) }

    @Test fun aStillRoomIsQuiet() = repeat(200) { assertFalse(see(room(light = 100 + it % 3))) }

    @Test fun aPersonIsNoticed() {
        settle()
        assertFalse(see(room(person = 20)))
        assertTrue(see(room(person = 26)))
    }

    @Test fun aSingleOddFrameIsIgnored() {
        settle()
        assertFalse(see(room(person = 20)))
        repeat(10) { assertFalse(see(room())) }
    }

    @Test fun aChangeInLightingIsIgnored() {
        settle()
        repeat(10) { assertFalse(see(room(light = 170))) }
    }

    @Test fun ongoingMovementAlertsOnceAMinute() {
        settle()
        val alerts = (0 until 240).count { see(room(person = it * 7 % 180)) }
        assertEquals(2, alerts)
    }

    @Test fun waitsWhileTheCameraStarts() {
        val alerts = (0 until 8).count { see(room(person = it * 20)) }
        assertEquals(0, alerts)
    }
}

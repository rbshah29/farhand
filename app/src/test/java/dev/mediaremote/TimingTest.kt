package dev.mediaremote

import dev.mediaremote.data.extrapolatePosition
import dev.mediaremote.data.isExpired
import dev.mediaremote.data.isOnline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimingTest {
    @Test fun `playing position moves forward with time and speed`() {
        assertEquals(15_000, extrapolatePosition(10_000, 60_000, true, 1f, 5_000))
        assertEquals(20_000, extrapolatePosition(10_000, 60_000, true, 2f, 5_000))
    }

    @Test fun `paused position stays put`() =
        assertEquals(10_000, extrapolatePosition(10_000, 60_000, false, 1f, 5_000))

    @Test fun `position never passes the end`() =
        assertEquals(60_000, extrapolatePosition(59_000, 60_000, true, 1f, 5_000))

    @Test fun `unknown duration does not clamp to zero`() =
        assertEquals(15_000, extrapolatePosition(10_000, 0, true, 1f, 5_000))

    @Test fun `clock running behind does not rewind`() =
        assertEquals(10_000, extrapolatePosition(10_000, 60_000, true, 1f, -5_000))

    @Test fun `old commands expire and fresh ones do not`() {
        assertTrue(isExpired(createdAtMs = 0, nowMs = 60_001))
        assertFalse(isExpired(createdAtMs = 0, nowMs = 60_000))
        assertFalse(isExpired(createdAtMs = null, nowMs = 60_001))
    }

    @Test fun `online needs both the flag and a recent heartbeat`() {
        assertTrue(isOnline(true, 0, 119_999))
        assertFalse(isOnline(true, 0, 120_000))
        assertFalse(isOnline(false, 0, 1))
        assertFalse(isOnline(true, null, 1))
    }
}

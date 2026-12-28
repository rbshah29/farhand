package dev.mediaremote.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraWatchTest {
    private val watch = CameraWatch()
    private val on = CameraStatus(on = true, seenAtMs = 1_000_000, motionAtMs = 900_000)

    @Test fun oldMovementIsNotReported() = assertEquals(emptyList<CameraEvent>(), watch.update(on, 1_000_000))

    @Test fun newMovementIsReportedOnce() {
        watch.update(on, 1_000_000)
        val moved = on.copy(motionAtMs = 1_010_000, seenAtMs = 1_010_000)
        assertEquals(listOf(CameraEvent.MOTION), watch.update(moved, 1_010_000))
        assertEquals(emptyList<CameraEvent>(), watch.update(moved, 1_020_000))
    }

    @Test fun theFirstMovementEverIsReported() {
        watch.update(on.copy(motionAtMs = null), 1_000_000)
        assertEquals(listOf(CameraEvent.MOTION), watch.update(on, 1_000_000))
    }

    @Test fun losingTheCameraIsReportedOnceAndSoIsItsReturn() {
        watch.update(on, 1_000_000)
        assertEquals(emptyList<CameraEvent>(), watch.update(on, 1_170_000))
        assertEquals(listOf(CameraEvent.LOST), watch.update(on, 1_190_000))
        assertEquals(emptyList<CameraEvent>(), watch.update(on, 1_250_000))
        assertEquals(listOf(CameraEvent.BACK), watch.update(on.copy(seenAtMs = 1_300_000), 1_300_000))
    }

    @Test fun turningItOffFromAnotherDeviceIsNotReported() {
        watch.update(on, 1_000_000)
        assertEquals(emptyList<CameraEvent>(), watch.update(on.copy(on = false, offByRemote = true), 1_010_000))
    }

    @Test fun standbyIsReadyButNotLive() {
        val standby = CameraStatus(ready = true, seenAtMs = 1_000_000)
        assertEquals(true, standby.isReady(1_010_000))
        assertEquals(false, standby.isLive(1_010_000))
        assertEquals(false, standby.isReady(2_000_000))
    }

    @Test fun turningItOffIsNotCalledLost() {
        watch.update(on, 1_000_000)
        assertEquals(listOf(CameraEvent.TURNED_OFF), watch.update(on.copy(on = false), 1_010_000))
    }
}

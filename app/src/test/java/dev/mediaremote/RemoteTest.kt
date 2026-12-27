package dev.mediaremote

import dev.mediaremote.data.Device
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.MediaApp
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.RepeatMode
import dev.mediaremote.data.isLeftover
import dev.mediaremote.remote.VolumeSteps
import dev.mediaremote.remote.summarize
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteTest {
    private val device = Device("id", "Tablet", "tablet", online = true, lastSeenMs = 0, notificationAccess = true)
    private val song = NowPlaying("music", "Song", "Artist", true, 0, 1_000, 1f, 0)

    @Test fun `summary names the track and the device`() {
        val summary = summarize(device, DeviceState(song), nowMs = 1)
        assertEquals("Song", summary.title)
        assertEquals("Artist · Tablet", summary.subtitle)
        assertTrue(summary.isPlaying)
    }

    @Test fun `a device that went silent is not shown as playing`() {
        val summary = summarize(device, DeviceState(song), nowMs = 200_000)
        assertFalse(summary.isPlaying)
        assertEquals("Tablet is offline", summary.subtitle)
    }

    @Test fun `an untitled track falls back to the app name`() {
        val state = DeviceState(song.copy(title = "", artist = ""), apps = listOf(MediaApp("music", "Music", true)))
        val summary = summarize(device, state, nowMs = 1)
        assertEquals("Music", summary.title)
        assertEquals("Tablet", summary.subtitle)
    }

    @Test fun `nothing playing is stated`() =
        assertEquals("Nothing playing", summarize(device, DeviceState(), nowMs = 1).title)

    @Test fun `only old entries of the same device count as leftovers`() {
        val self = device.copy(id = "new", model = "X520", stableId = true)
        val old = self.copy(id = "old", stableId = false)
        fun leftover(other: Device, previousId: String? = null) = isLeftover(other, self, previousId, nowMs = 200_000)
        assertTrue(leftover(old))
        assertTrue(leftover(old.copy(lastSeenMs = 199_000), previousId = "old"))
        assertFalse("itself", leftover(self))
        assertFalse("still online", leftover(old.copy(lastSeenMs = 199_000)))
        assertFalse("another model", leftover(old.copy(model = "Pixel")))
        assertFalse("a second identical device", leftover(old.copy(stableId = true)))
    }

    @Test fun `repeat cycles through every mode`() {
        assertEquals(RepeatMode.ALL, RepeatMode.OFF.next())
        assertEquals(RepeatMode.ONE, RepeatMode.ALL.next())
        assertEquals(RepeatMode.OFF, RepeatMode.ONE.next())
    }

    @Test fun `quick volume steps are sent together`() = runBlocking {
        val sent = mutableListOf<Int>()
        val steps = VolumeSteps(this) { sent += it }
        repeat(3) { steps.add(1) }
        delay(300)
        steps.add(-1)
        delay(300)
        assertEquals(listOf(3, -1), sent)
    }
}

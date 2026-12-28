package dev.mediaremote.camera

import org.junit.Assert.assertEquals
import org.junit.Test

private const val NOW = 10_000_000L

class RecordingWatchTest {
    private val watch = RecordingWatch()
    private val idle = CameraStatus(on = true, seenAtMs = NOW)
    private val recording = idle.copy(recording = true)

    private fun update(status: CameraStatus) = watch.update(status, NOW)

    @Test fun saysNothingAboutWhatWasAlreadyThere() {
        assertEquals(emptyList<RecordingEvent>(), update(recording.copy(savedAtMs = NOW, recordingProblem = "Full")))
    }

    @Test fun startIsReportedOnce() {
        update(idle)
        assertEquals(listOf(RecordingEvent.Started), update(recording))
        assertEquals(emptyList<RecordingEvent>(), update(recording))
    }

    @Test fun stoppingAloneIsNotSaved() {
        update(recording)
        assertEquals(emptyList<RecordingEvent>(), update(idle))
        assertEquals(listOf(RecordingEvent.Saved), update(idle.copy(savedAtMs = NOW)))
    }

    @Test fun savedCanArriveBeforeTheStop() {
        update(recording)
        assertEquals(listOf(RecordingEvent.Saved), update(recording.copy(savedAtMs = NOW)))
        assertEquals(emptyList<RecordingEvent>(), update(idle.copy(savedAtMs = NOW)))
    }

    @Test fun oldSavesAreNotNews() {
        update(recording)
        assertEquals(emptyList<RecordingEvent>(), update(idle.copy(savedAtMs = NOW - 300_000)))
    }

    @Test fun problemsAreReportedOnce() {
        update(recording)
        val failing = recording.copy(recordingProblem = "Full")
        assertEquals(listOf(RecordingEvent.Failed("Full")), update(failing))
        assertEquals(emptyList<RecordingEvent>(), update(failing))
    }
}

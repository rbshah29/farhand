package dev.mediaremote.camera

private const val NEWS_MS = 2 * 60_000L

sealed interface RecordingEvent {
    data object Started : RecordingEvent
    data object Saved : RecordingEvent
    data class Failed(val problem: String) : RecordingEvent
}

class RecordingWatch {
    private var known: CameraStatus? = null

    fun update(status: CameraStatus, nowMs: Long): List<RecordingEvent> {
        val before = known
        known = status
        if (before == null) return emptyList()
        val savedAt = status.savedAtMs
        return buildList {
            if (status.recording && !before.recording && status.isLive(nowMs)) add(RecordingEvent.Started)
            if (savedAt != null && savedAt > (before.savedAtMs ?: 0) && nowMs - savedAt < NEWS_MS) add(RecordingEvent.Saved)
            if (status.recordingProblem != null && status.recordingProblem != before.recordingProblem) {
                add(RecordingEvent.Failed(status.recordingProblem))
            }
        }
    }
}

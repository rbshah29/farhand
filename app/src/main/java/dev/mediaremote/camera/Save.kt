package dev.mediaremote.camera

enum class SaveState { WAITING, SAVING, FAILED, NO_ROOM }

data class Save(
    val deviceId: String,
    val recording: Recording,
    val written: Long = 0,
    val state: SaveState = SaveState.WAITING,
) {
    val percent: Int get() = if (recording.bytes > 0) (written * 100 / recording.bytes).toInt() else 0

    val isActive: Boolean get() = state == SaveState.WAITING || state == SaveState.SAVING

    fun isFor(deviceId: String, recordingId: Long): Boolean = this.deviceId == deviceId && recording.id == recordingId
}

fun List<Save>.adding(save: Save): List<Save> =
    if (any { it.isFor(save.deviceId, save.recording.id) && it.isActive }) this else without(save) + save

fun List<Save>.without(save: Save): List<Save> = filterNot { it.isFor(save.deviceId, save.recording.id) }

fun List<Save>.changing(save: Save, change: (Save) -> Save): List<Save> =
    map { if (it.isFor(save.deviceId, save.recording.id)) change(it) else it }

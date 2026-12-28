package dev.mediaremote.camera

const val CAMERA_BEAT_MS = 60_000L
private const val CAMERA_LOST_MS = 3 * CAMERA_BEAT_MS

data class CameraStatus(
    val on: Boolean = false,
    val ready: Boolean = false,
    val offByRemote: Boolean = false,
    val front: Boolean = false,
    val sound: Boolean = false,
    val canHear: Boolean = false,
    val blackScreen: Boolean = false,
    val blackProblem: String? = null,
    val problem: String? = null,
    val recording: Boolean = false,
    val recordingProblem: String? = null,
    val seenAtMs: Long? = null,
    val motionAtMs: Long? = null,
    val light: Boolean = false,
    val zoom: Int = 1,
    val mostZoom: Int = 0,
    val recordingLink: Int = 0,
    val savedAtMs: Long? = null,
) {
    val sharesRecordings: Boolean get() = recordingLink > 0

    val canDeleteRecordings: Boolean get() = recordingLink >= LINK_WITH_DELETE

    fun isLive(nowMs: Long): Boolean = on && isFresh(nowMs)

    fun isReady(nowMs: Long): Boolean = ready && isFresh(nowMs)

    private fun isFresh(nowMs: Long): Boolean = seenAtMs != null && nowMs - seenAtMs < CAMERA_LOST_MS
}

enum class CameraEvent { MOTION, TURNED_OFF, LOST, BACK }

class CameraWatch {
    private var known: CameraStatus? = null
    private var live = false

    fun update(status: CameraStatus, nowMs: Long): List<CameraEvent> {
        val before = known
        val wasLive = live
        known = status
        live = status.isLive(nowMs)
        if (before == null) return emptyList()
        return buildList {
            if (status.motionAtMs != null && status.motionAtMs > (before.motionAtMs ?: 0)) add(CameraEvent.MOTION)
            when {
                wasLive && status.on && !live -> add(CameraEvent.LOST)
                wasLive && !live && !status.offByRemote -> add(CameraEvent.TURNED_OFF)
                !wasLive && live -> add(CameraEvent.BACK)
            }
        }
    }
}

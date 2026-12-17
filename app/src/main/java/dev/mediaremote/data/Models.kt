package dev.mediaremote.data

enum class CommandType(val wire: String) {
    PLAY("play"),
    PAUSE("pause"),
    NEXT("next"),
    PREVIOUS("prev"),
    SEEK("seek"),
    VOLUME("volume"),
    MUTE("mute"),
    RING("ring"),
    STOP_RING("stop_ring"),
    SLEEP_TIMER("sleep_timer");

    companion object {
        fun fromWire(value: String?): CommandType? = entries.firstOrNull { it.wire == value }
    }
}

data class Command(
    val id: String,
    val type: CommandType?,
    val payload: Map<String, Any?>,
    val createdAtMs: Long?,
)

enum class CommandStatus(val wire: String) {
    PENDING("pending"),
    DONE("done"),
    FAILED("failed");

    companion object {
        fun fromWire(value: String?): CommandStatus = entries.firstOrNull { it.wire == value } ?: PENDING
    }
}

data class CommandOutcome(val status: CommandStatus, val error: String?)

data class Device(
    val id: String,
    val name: String,
    val type: String,
    val online: Boolean,
    val lastSeenMs: Long?,
    val notificationAccess: Boolean,
)

data class NowPlaying(
    val app: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val speed: Float,
    val updatedAtMs: Long?,
)

data class Volume(val level: Int, val max: Int, val muted: Boolean)

data class Battery(val percent: Int, val charging: Boolean)

data class DeviceState(
    val nowPlaying: NowPlaying? = null,
    val artworkKey: String? = null,
    val volume: Volume? = null,
    val battery: Battery? = null,
    val ringing: Boolean = false,
    val sleepAtMs: Long? = null,
)

class Artwork(val key: String, val jpeg: ByteArray)

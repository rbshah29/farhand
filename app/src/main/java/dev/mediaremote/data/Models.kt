package dev.mediaremote.data

enum class CommandType(val wire: String) {
    PLAY("play"),
    PAUSE("pause"),
    TOGGLE("toggle"),
    NEXT("next"),
    PREVIOUS("prev"),
    SEEK("seek"),
    SELECT_APP("select_app"),
    SPEED("speed"),
    SHUFFLE("shuffle"),
    REPEAT("repeat"),
    LIKE("like"),
    CUSTOM("custom"),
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
    val model: String? = null,
    val customName: String? = null,
    val stableId: Boolean = false,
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
    val options: PlaybackOptions = PlaybackOptions(),
)

enum class RepeatMode(val wire: String) {
    OFF("off"),
    ALL("all"),
    ONE("one");

    fun next(): RepeatMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromWire(value: String?): RepeatMode? = entries.firstOrNull { it.wire == value }
    }
}

data class PlaybackOptions(
    val canSeek: Boolean = true,
    val canSetSpeed: Boolean = false,
    val shuffle: Boolean? = null,
    val repeat: RepeatMode? = null,
    val liked: Boolean? = null,
    val custom: List<CustomAction> = emptyList(),
)

data class CustomAction(val id: String, val name: String)

data class MediaApp(val packageName: String, val label: String, val isPlaying: Boolean)

data class Volume(val level: Int, val max: Int, val muted: Boolean)

data class Battery(val percent: Int, val charging: Boolean)

data class DeviceState(
    val nowPlaying: NowPlaying? = null,
    val apps: List<MediaApp> = emptyList(),
    val artworkKey: String? = null,
    val volume: Volume? = null,
    val battery: Battery? = null,
    val ringing: Boolean = false,
    val sleepAtMs: Long? = null,
)

class Artwork(val key: String, val jpeg: ByteArray)

fun DeviceState.appLabel(packageName: String): String =
    apps.firstOrNull { it.packageName == packageName }?.label ?: packageName

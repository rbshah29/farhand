package dev.mediaremote.remote

import dev.mediaremote.App
import dev.mediaremote.data.CommandStatus
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.Device
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.appLabel
import dev.mediaremote.data.isOnline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

private const val REPLY_TIMEOUT_MS = 8_000L
private const val PRESENCE_CHECK_MS = 30_000L

suspend fun App.control(
    uid: String,
    deviceId: String,
    type: CommandType,
    payload: Map<String, Any> = emptyMap(),
    timeoutMs: Long = REPLY_TIMEOUT_MS,
    onSent: () -> Unit = {},
): String? = try {
    val id = commands.send(uid, deviceId, settings.deviceId(), type, payload)
    onSent()
    val outcome = commands.awaitOutcome(uid, deviceId, id, timeoutMs)
    when {
        outcome == null -> "No answer from the device. It may be asleep or offline."
        outcome.status == CommandStatus.FAILED -> outcome.error ?: "The command failed"
        else -> null
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    "Could not send. Check this device's connection."
}

data class RemoteSummary(
    val deviceName: String,
    val title: String,
    val subtitle: String,
    val isPlaying: Boolean,
    val online: Boolean,
)

fun summarize(device: Device?, state: DeviceState, nowMs: Long): RemoteSummary {
    val name = device?.name ?: "Device"
    val online = device != null && isOnline(device.online, device.lastSeenMs, nowMs)
    val playing = state.nowPlaying
    return RemoteSummary(
        deviceName = name,
        title = playing?.let { it.title.ifEmpty { state.appLabel(it.app) } } ?: "Nothing playing",
        subtitle = when {
            !online -> "$name is offline"
            playing == null || playing.artist.isEmpty() -> name
            else -> "${playing.artist} · $name"
        },
        isPlaying = online && playing?.isPlaying == true,
        online = online,
    )
}

data class RemoteSnapshot(val summary: RemoteSummary, val state: DeviceState)

fun App.observeRemote(uid: String, deviceId: String): Flow<RemoteSnapshot> {
    val ticks = flow {
        while (true) {
            emit(Unit)
            delay(PRESENCE_CHECK_MS)
        }
    }
    val device = devices.observe(uid).map { list -> list.firstOrNull { it.id == deviceId } }
    return combine(device, states.observe(uid, deviceId), ticks) { found, state, _ ->
        RemoteSnapshot(summarize(found, state, System.currentTimeMillis()), state)
    }.distinctUntilChanged()
}

package dev.mediaremote.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.camera.CameraStatus
import dev.mediaremote.camera.RecordingEvent
import dev.mediaremote.camera.RecordingWatch
import dev.mediaremote.data.Battery
import dev.mediaremote.data.Device
import dev.mediaremote.data.DeviceState
import dev.mediaremote.data.ToastKind
import dev.mediaremote.data.isOnline
import dev.mediaremote.remote.isPlaying
import dev.mediaremote.remote.observeCameraBatteries
import dev.mediaremote.remote.observeCameras
import dev.mediaremote.remote.observeStates
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

internal data class Overview(
    val thisDevice: Device?,
    val others: List<Device>?,
    val controllers: List<Device>,
    val states: Map<String, DeviceState>,
    val cameras: Map<String, CameraStatus>,
    val cameraBatteries: Map<String, Battery?>,
    val error: String?,
    val now: Long,
) {
    val online: List<Device> get() = others.orEmpty().filter(::isOnline)

    val playing: List<Device> get() = online.filter { states[it.id]?.isPlaying == true }

    fun isOnline(device: Device): Boolean = isOnline(device.online, device.lastSeenMs, now)

    fun isReachable(device: Device): Boolean = isOnline(device) || hasCamera(device)

    fun battery(device: Device): Battery? = when {
        isOnline(device) -> states[device.id]?.battery
        hasCamera(device) -> cameraBatteries[device.id]
        else -> null
    }

    private fun hasCamera(device: Device): Boolean = cameras[device.id]?.let { it.isLive(now) || it.isReady(now) } == true
}

@Composable
internal fun rememberOverview(app: App, uid: String, watching: Boolean): Overview {
    val thisId by produceState<String?>(null) { value = app.settings.deviceId() }
    var error by remember(uid) { mutableStateOf<String?>(null) }
    val devices by remember(uid) {
        app.devices.observe(uid).catch { error = "Could not load devices: ${it.message}" }
    }.collectAsStateWithLifecycle(initialValue = null)
    val now = rememberNow(15_000)
    val (others, controllers) = devices?.takeIf { thisId != null }?.filter { it.id != thisId }?.partition { it.role.controlled }
        ?: (null to emptyList())
    val watched = if (watching) others.orEmpty() else emptyList()
    val ids = watched.map { it.id }.sorted()
    val onlineIds = watched.filter { isOnline(it.online, it.lastSeenMs, now) }.map { it.id }.sorted()
    val states by remember(uid, onlineIds) { app.observeStates(uid, onlineIds) }
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    val cameras by remember(uid, ids) { app.observeCameras(uid, ids) }
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    val batteries by remember(uid, ids) { app.observeCameraBatteries(uid, ids) }
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    return Overview(devices?.firstOrNull { it.id == thisId }, others, controllers, states, cameras, batteries, error, now)
}

@Composable
internal fun RecordingToasts(app: App, uid: String) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val devices by remember(uid) { app.devices.observe(uid).catch { } }.collectAsStateWithLifecycle(initialValue = emptyList())
    val names = devices.associate { it.id to it.name }
    val watches = remember(uid) { mutableMapOf<String, RecordingWatch>() }
    LaunchedEffect(uid, names, lifecycle) {
        val thisId = app.settings.deviceId()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            coroutineScope {
                names.forEach { (id, name) ->
                    val place = if (id == thisId) "this device" else name
                    val watch = watches.getOrPut(id) { RecordingWatch() }
                    launch {
                        app.cameras.observe(uid, id).catch { }.collect { status ->
                            watch.update(status, System.currentTimeMillis()).forEach { app.announce(it, id, place) }
                        }
                    }
                }
            }
        }
    }
}

private fun App.announce(event: RecordingEvent, deviceId: String, place: String) {
    val key = "recording:$deviceId"
    when (event) {
        RecordingEvent.Started -> toasts.show("Recording on $place", ToastKind.RECORDING, key, R.drawable.ic_record)
        RecordingEvent.Saved -> toasts.done("Recording saved on $place", key, R.drawable.ic_recordings)
        is RecordingEvent.Failed -> toasts.problem(event.problem, key)
    }
}

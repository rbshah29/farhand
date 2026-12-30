package dev.mediaremote.ui

import android.text.format.DateUtils
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.firestore.FirebaseFirestoreException
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.Device
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.isOnline
import dev.mediaremote.remote.control
import dev.mediaremote.remote.isPlaying
import dev.mediaremote.remote.playingLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

private const val STATE_WAIT_MS = 3_000L

@Composable
internal fun DeviceListScreen(
    app: App,
    uid: String,
    overview: Overview,
    onOpen: (String) -> Unit,
    onOpenTv: (String) -> Unit,
    onAddTv: () -> Unit,
) {
    val tvs by app.tvs.paired.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf<Device?>(null) }

    Screen(title = "Devices", onBack = null) {
        overview.error?.let { Problem(it) }
        if (overview.others?.isEmpty() == true) {
            Panel { Text("Sign in to Farhand on another device and let it be controlled. It shows up here.") }
        }
        overview.others.orEmpty().forEach { device ->
            DeviceCard(app, uid, device, overview, onRemove = { removing = device }, onOpen = { onOpen(device.id) })
        }
        if (overview.controllers.isNotEmpty()) {
            SectionLabel("Only control others")
            overview.controllers.forEach { device ->
                PanelRow(R.drawable.ic_phone, device.name, "Can't be controlled. Tap to remove.") { removing = device }
            }
        }
        SectionLabel("TVs")
        tvs.forEach { tv -> PanelRow(R.drawable.ic_tv, tv.name, "Same Wi-Fi only") { onOpenTv(tv.id) } }
        PanelRow(R.drawable.ic_add, "Add a TV", null, onClick = onAddTv)
    }

    removing?.let { device ->
        Confirm(
            title = "Remove ${device.name}?",
            body = "It comes back if you open Farhand on it again.",
            action = "Remove",
            onDismiss = { removing = null },
        ) {
            scope.launch {
                try {
                    app.devices.remove(uid, device.id)
                    app.toasts.done("${device.name} removed", icon = R.drawable.ic_delete)
                } catch (e: FirebaseFirestoreException) {
                    app.toasts.problem("Could not remove it: ${e.message}")
                }
            }
        }
    }
}

@Composable
private fun DeviceCard(
    app: App,
    uid: String,
    device: Device,
    overview: Overview,
    onRemove: () -> Unit,
    onOpen: () -> Unit,
) {
    val online = overview.isOnline(device)
    val state = overview.states[device.id]?.takeIf { online }
    val charge = state?.battery?.let { " · ${it.percent}%" }.orEmpty()
    PanelRow(
        icon = if (device.type == "tablet") R.drawable.ic_tablet else R.drawable.ic_phone,
        title = device.name,
        body = state?.playingLabel() ?: (presenceLabel(device, overview.now) + charge),
        dot = presenceColor(device, overview.now),
        trailing = {
            val playing = state?.nowPlaying
            when {
                !online -> PlainButton(R.drawable.ic_delete, "Remove ${device.name}", onClick = onRemove)
                playing != null -> PlayPauseButton(app, uid, device, playing)
            }
        },
        onClick = onOpen,
    )
}

@Composable
internal fun PlayPauseButton(app: App, uid: String, device: Device, playing: NowPlaying) {
    val scope = rememberCoroutineScope()
    var expected by remember(device.id, playing.isPlaying) { mutableStateOf<Boolean?>(null) }
    val isPlaying = expected ?: playing.isPlaying
    RoundButton(
        if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
        if (isPlaying) "Pause ${device.name}" else "Play on ${device.name}",
    ) {
        expected = !isPlaying
        scope.launch {
            val type = if (isPlaying) CommandType.PAUSE else CommandType.PLAY
            val error = app.control(uid, device.id, type, mapOf("app" to playing.app))
            if (error == null) delay(STATE_WAIT_MS) else app.toasts.problem(error)
            expected = null
        }
    }
}

@Composable
internal fun Confirm(
    title: String,
    body: String,
    action: String,
    dismiss: String = "Cancel",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(body) },
    confirmButton = {
        TextButton(
            onClick = {
                onDismiss()
                onConfirm()
            },
        ) { Text(action) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss) } },
)

@Composable
internal fun presenceColor(device: Device, nowMs: Long): Color = when {
    !isOnline(device.online, device.lastSeenMs, nowMs) -> MaterialTheme.colorScheme.outline
    device.notificationAccess -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.tertiary
}

internal fun presenceLabel(device: Device, nowMs: Long): String = when {
    isOnline(device.online, device.lastSeenMs, nowMs) ->
        if (device.notificationAccess) "Online" else "Online, but needs notification access"
    device.lastSeenMs == null -> "Not set up for control"
    else -> "Last seen " + DateUtils.getRelativeTimeSpanString(device.lastSeenMs, nowMs, DateUtils.MINUTE_IN_MILLIS)
}

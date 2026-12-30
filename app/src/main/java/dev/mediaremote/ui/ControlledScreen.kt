package dev.mediaremote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.data.Device
import dev.mediaremote.util.Permissions

@Composable
internal fun ControlledScreen(
    app: App,
    thisDevice: Device?,
    controllers: List<Device>,
    onSetup: () -> Unit,
    onCamera: () -> Unit,
) {
    val context = LocalContext.current
    val controllable by app.settings.controllable.collectAsStateWithLifecycle(initialValue = false)
    val remoteCamera by app.settings.cameraRemote.collectAsStateWithLifecycle(initialValue = false)
    val filming by app.camera.collectAsStateWithLifecycle()
    var checks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        checks++
        onPauseOrDispose { }
    }
    val remote = controllable && remember(checks) { Permissions.hasNotificationAccess(context) }
    val cameraReady = remoteCamera && remember(checks) { Permissions.canFilm(context) }
    val ready = remote || cameraReady || filming != null

    Screen(
        title = null,
        onBack = null,
        subtitle = { Text("FARHAND / THIS DEVICE", style = Tag, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        actions = { ThemeButton(app) },
    ) {
        TwoTone(if (ready) "Ready" else "Not ready", "to be controlled")
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.one)) {
            GlowCard(
                glow = Glow.EMBER,
                title = "Remote control",
                tag = if (remote) "Allowed" else "Needs setup",
                value = if (remote) "On" else "Off",
                unit = "",
                note = if (remote) "Media, volume and more" else "Tap to set it up",
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = onSetup,
            ) {}
            GlowCard(
                glow = Glow.DEEP,
                title = "Camera",
                tag = when {
                    filming != null -> "Filming"
                    cameraReady -> "Standby"
                    else -> "Not allowed"
                },
                value = when {
                    filming != null -> "On"
                    cameraReady -> "Ready"
                    else -> "Off"
                },
                unit = "",
                note = if (filming == null && !cameraReady) "Tap to set it up" else "Tap for its settings",
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = onCamera,
            ) {}
        }
        SectionLabel("Controlled by")
        Panel {
            if (controllers.isEmpty()) Text("Open Farhand on another device with the same Google account.")
            controllers.forEach { DeviceLine(it) }
        }
        thisDevice?.let { Note("Your other devices see this one as ${it.name}. You can rename it in Settings.") }
    }
}

@Composable
private fun DeviceLine(device: Device) = Row(
    horizontalArrangement = Arrangement.spacedBy(Space.two),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(
        painterResource(if (device.type == "tablet") R.drawable.ic_tablet else R.drawable.ic_phone),
        contentDescription = null,
        modifier = Modifier.size(Space.three),
    )
    Text(device.name, style = MaterialTheme.typography.titleMedium)
}

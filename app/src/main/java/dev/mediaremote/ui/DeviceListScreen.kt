package dev.mediaremote.ui

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.firestore.FirebaseFirestoreException
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.data.Device
import dev.mediaremote.data.isOnline
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

private const val HERO_SHARE = 0.32f

@Composable
fun DeviceListScreen(
    app: App,
    uid: String,
    onOpen: (String) -> Unit,
    onOpenTv: (String) -> Unit,
    onAddTv: () -> Unit,
    onUseAsCamera: () -> Unit,
    onSetup: () -> Unit,
    onSignOut: () -> Unit,
) {
    val thisId by produceState<String?>(null) { value = app.settings.deviceId() }
    var error by remember(uid) { mutableStateOf<String?>(null) }
    val devices by remember(uid) {
        app.devices.observe(uid).catch { error = "Could not load devices: ${it.message}" }
    }.collectAsStateWithLifecycle(initialValue = null)
    val tvs by app.tvs.paired.collectAsStateWithLifecycle(initialValue = emptyList())
    val controllable by app.settings.controllable.collectAsStateWithLifecycle(initialValue = false)
    val camera by app.camera.collectAsStateWithLifecycle()
    val now = rememberNow(15_000)
    val scope = rememberCoroutineScope()
    var signingOut by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Device?>(null) }

    val others = devices?.filter { it.id != thisId }

    Screen(
        title = null,
        onBack = null,
        actions = { GlassButton(R.drawable.ic_sign_out, "Sign out") { signingOut = true } },
        hero = { DevicesHero(others, now) },
    ) {
        error?.let { Problem(it) }
        if (others != null && others.isEmpty() && tvs.isEmpty()) {
            GlassPanel { Text("Sign in to Farhand on another device and it shows up here.") }
        }
        others.orEmpty().forEach { device ->
            GlassRow(
                icon = if (device.type == "tablet") R.drawable.ic_tablet else R.drawable.ic_phone,
                title = device.name,
                body = presenceLabel(device, now),
                dot = presenceColor(device, now),
                trailing = {
                    if (!isOnline(device.online, device.lastSeenMs, now)) {
                        PlainButton(R.drawable.ic_delete, "Remove ${device.name}") { removing = device }
                    }
                },
            ) { onOpen(device.id) }
        }
        tvs.forEach { tv -> GlassRow(R.drawable.ic_tv, tv.name, "Same Wi-Fi only") { onOpenTv(tv.id) } }
        GlassRow(R.drawable.ic_add, "Add a TV", null, onClick = onAddTv)

        SectionLabel("This device")
        Row(horizontalArrangement = Arrangement.spacedBy(Space.two)) {
            GlassTile(
                R.drawable.ic_camera,
                "Camera",
                if (camera == null) "Off" else "On",
                lit = camera != null,
                Modifier.weight(1f),
                onUseAsCamera,
            )
            GlassTile(
                R.drawable.ic_settings,
                "Remote control",
                if (controllable) "Allowed" else "Off",
                lit = controllable,
                Modifier.weight(1f),
                onSetup,
            )
        }
    }

    if (signingOut) {
        Confirm(
            title = "Sign out?",
            body = "This device stops being controllable and forgets its camera settings.",
            action = "Sign out",
            onDismiss = { signingOut = false },
            onConfirm = onSignOut,
        )
    }
    removing?.let { device ->
        Confirm(
            title = "Remove ${device.name}?",
            body = "It comes back if you open Farhand on it again.",
            action = "Remove",
            onDismiss = { removing = null },
        ) {
            scope.launch {
                error = try {
                    app.devices.remove(uid, device.id)
                    null
                } catch (e: FirebaseFirestoreException) {
                    "Could not remove it: ${e.message}"
                }
            }
        }
    }
}

@Composable
private fun DevicesHero(others: List<Device>?, now: Long) = Box(Modifier.fillMaxWidth().height(heroHeight(HERO_SHARE))) {
    Glow(MaterialTheme.colorScheme.primary, Modifier.fillMaxSize().fadeOut(), centerX = 0.85f, centerY = 0.3f)
    Column(
        Modifier.align(Alignment.BottomCenter).widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth()
            .padding(horizontal = Space.three, vertical = Space.one),
    ) {
        Text("Your devices", style = MaterialTheme.typography.displayMedium)
        if (others != null) {
            Text(
                "${others.count { isOnline(it.online, it.lastSeenMs, now) }} online",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GlassTile(
    @DrawableRes icon: Int,
    title: String,
    state: String,
    lit: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) = Column(
    modifier.glass().clickable(role = Role.Button, onClick = onClick).padding(Space.two),
    verticalArrangement = Arrangement.spacedBy(Space.two),
) {
    Disc(icon)
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        StatusLine(state, if (lit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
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

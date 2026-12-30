package dev.mediaremote.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.firestore.FirebaseFirestoreException
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.camera.RelayKey
import dev.mediaremote.camera.RelayPass
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.io.IOException

private const val KEY_PAGE = "https://dash.cloudflare.com/?to=/:account/realtime/turn"

private class RelayState(val pass: RelayPass?, val expired: Boolean, val keyPlace: String?)

@Composable
private fun rememberRelay(app: App, uid: String): RelayState {
    val pass by remember(uid) { app.relay.observe(uid).catch { } }.collectAsStateWithLifecycle(initialValue = null)
    val devices by remember(uid) { app.devices.observe(uid).catch { } }.collectAsStateWithLifecycle(initialValue = emptyList())
    val thisId by produceState<String?>(null) { value = app.settings.deviceId() }
    val now = rememberNow(60_000)
    val holder = pass?.keyDevice
    return RelayState(
        pass = pass,
        expired = pass?.let { it.expiresAtMs <= now } == true,
        keyPlace = if (holder != null && holder == thisId) "this device" else devices.firstOrNull { it.id == holder }?.name,
    )
}

@Composable
private fun RelayState.color(): Color = when {
    pass == null -> MaterialTheme.colorScheme.outline
    expired -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.primary
}

private val RelayState.summary: String
    get() = when {
        pass == null -> "Off. Cameras may not connect across networks."
        expired -> "Paused. Open Farhand on ${keyPlace ?: "the device with the key"}."
        else -> "On for all your devices" + keyPlace?.let { ". The key is on $it." }.orEmpty()
    }

@Composable
internal fun RelaySection(app: App, uid: String, onOpen: () -> Unit) {
    val relay = rememberRelay(app, uid)
    SectionLabel("Away from home")
    PanelRow(R.drawable.ic_devices, "Watch from any network", relay.summary, dot = relay.color(), onClick = onOpen)
}

@Composable
internal fun RelayScreen(app: App, uid: String, onBack: () -> Unit) =
    Screen("Watch from any network", onBack) { RelayDetails(app, uid) }

@Composable
internal fun RelayDetails(app: App, uid: String) {
    val scope = rememberCoroutineScope()
    val relay = rememberRelay(app, uid)
    var entering by remember { mutableStateOf(false) }
    var turningOff by remember { mutableStateOf(false) }

    Panel { StatusLine(relay.summary, relay.color()) }
    SectionLabel("How video reaches you")
    Panel {
        Point("1", "Same Wi-Fi", "Straight between your devices. Cloudflare isn't used.")
        Point("2", "Different networks", "Farhand looks for a direct path first.")
        Point("3", "No direct path", "Video goes through Cloudflare. It stays encrypted, so Cloudflare can't watch it.")
    }
    SectionLabel("One key, on one device")
    Panel {
        Point("1", "You get a key from Cloudflare", "The first 1,000 GB a month is free. After that it costs \$0.05 per GB.")
        Point("2", "You enter it on one device", "It's encrypted there and only ever sent to Cloudflare. It's never saved in your account.")
        Point("3", "Your other devices get passes", "Each pass lasts 24 hours and is renewed for you. They never see the key.")
    }
    Note("Use the device that's on most of the time, usually your camera. If it's off for more than a day, this pauses until it's back.")
    if (relay.pass == null || relay.expired) {
        OutlinedButton(onClick = { entering = true }, modifier = Modifier.fillMaxWidth()) { Text("Enter the key on this device") }
    }
    if (relay.pass != null) TextButton(onClick = { turningOff = true }) { Text("Turn off for all devices") }

    if (entering) RelayDialog(app, uid) { entering = false }
    if (!turningOff) return
    Confirm(
        title = "Turn it off?",
        body = "Cameras may stop connecting when your devices are on different networks. " +
            "You need the key again to turn it back on.",
        action = "Turn off",
        onDismiss = { turningOff = false },
        onConfirm = {
            scope.launch {
                try {
                    app.relay.turnOff(uid)
                } catch (e: FirebaseFirestoreException) {
                    app.toasts.problem("Could not turn it off: ${e.message}")
                }
            }
        },
    )
}

@Composable
private fun Point(number: String, title: String, body: String) = Row(horizontalArrangement = Arrangement.spacedBy(Space.two)) {
    Box(
        Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(number, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer) }
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RelayDialog(app: App, uid: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var id by remember { mutableStateOf("") }
    val secret = remember { TextFieldState() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        title = { Text("Enter your key") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.two)) {
                Text("In Cloudflare, open Realtime, then TURN Server, and create a key. The secret is shown only once.")
                TextButton(onClick = { context.open(Intent(Intent.ACTION_VIEW, KEY_PAGE.toUri())) }) { Text("Open Cloudflare") }
                OutlinedTextField(id, { id = it }, enabled = !busy, singleLine = true, label = { Text("Key ID") })
                OutlinedSecureTextField(secret, enabled = !busy, label = { Text("Key secret") })
                error?.let { Problem(it) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && id.isNotBlank() && secret.text.isNotBlank(),
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        error = try {
                            app.relay.turnOn(uid, RelayKey(id.trim(), secret.text.trim().toString()))
                            app.toasts.done("Cameras now work from any network")
                            null
                        } catch (e: IOException) {
                            e.message ?: "Could not reach Cloudflare"
                        } catch (e: FirebaseFirestoreException) {
                            "Could not save: ${e.message}"
                        }
                        busy = false
                        if (error == null) onDone()
                    }
                },
            ) { Text(if (busy) "Checking…" else "Turn on") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDone) { Text("Cancel") } },
    )
}

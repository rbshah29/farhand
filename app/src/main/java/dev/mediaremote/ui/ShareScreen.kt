package dev.mediaremote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.Device
import dev.mediaremote.remote.control
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val MAX_TITLE_LENGTH = 100

@Composable
internal fun ShareScreen(app: App, link: String?, title: String?, onClose: () -> Unit) {
    val uid = if (app.firebaseReady) app.auth.uid else null
    Surface(shape = MaterialTheme.shapes.extraLarge) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.three),
            verticalArrangement = Arrangement.spacedBy(Space.two),
        ) {
            Text("Send to device", style = MaterialTheme.typography.headlineSmall)
            when {
                uid == null -> Text("Open Farhand and sign in first.")
                link == null -> Text("Only web links can be sent, and there is none in what you shared.")
                else -> {
                    Text(title ?: link, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Targets(app, uid, link, title)
                }
            }
            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text("Close") }
        }
    }
}

@Composable
private fun Targets(app: App, uid: String, link: String, title: String?) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val devices by remember(uid) {
        app.devices.observe(uid)
            .map { list -> app.settings.deviceId().let { id -> list.filter { it.id != id && it.role.controlled } } }
            .catch { status = "Could not load devices: ${it.message}" }
    }.collectAsStateWithLifecycle(initialValue = null)
    val now = rememberNow(15_000)

    fun send(device: Device) {
        busy = true
        status = "Sending…"
        scope.launch {
            val payload = mapOf("link" to link, "title" to title.orEmpty().take(MAX_TITLE_LENGTH))
            status = app.control(uid, device.id, CommandType.OPEN_LINK, payload)
                ?: "Sent. Tap the notification on ${device.name} to open it."
            busy = false
        }
    }

    if (devices?.isEmpty() == true) Text("No other devices yet.")
    devices.orEmpty().forEach { device ->
        PanelRow(
            icon = if (device.type == "tablet") R.drawable.ic_tablet else R.drawable.ic_phone,
            title = device.name,
            body = presenceLabel(device, now),
            enabled = !busy,
            dot = presenceColor(device, now),
        ) { send(device) }
    }
    status?.let { Text(it) }
}

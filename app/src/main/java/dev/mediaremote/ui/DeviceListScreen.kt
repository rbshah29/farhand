package dev.mediaremote.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.firestore.FirebaseFirestoreException
import dev.mediaremote.App
import dev.mediaremote.data.Device
import dev.mediaremote.data.isOnline
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

@Composable
fun DeviceListScreen(
    app: App,
    uid: String,
    onOpen: (String) -> Unit,
    onOpenTv: (String) -> Unit,
    onAddTv: () -> Unit,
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
    val now = rememberNow(15_000)
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf<Device?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Your devices", style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = onSignOut) { Text("Sign out") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        val others = devices?.filter { it.id != thisId }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (others != null && others.isEmpty()) {
                item { Text("No other devices yet. Install the app on one and sign in with this account.") }
            }
            items(tvs, key = { "tv:" + it.id }) { tv ->
                Card(onClick = { onOpenTv(tv.id) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tv.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "TV · Same Wi-Fi only",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(others.orEmpty(), key = { it.id }) { device ->
                Card(onClick = { onOpen(device.id) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(device.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                presenceLabel(device, now),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!isOnline(device.online, device.lastSeenMs, now)) {
                            TextButton(onClick = { removing = device }) { Text("Remove") }
                        }
                    }
                }
            }
        }

        OutlinedButton(onClick = onAddTv, modifier = Modifier.fillMaxWidth()) { Text("Add a TV") }

        removing?.let { device ->
            AlertDialog(
                onDismissRequest = { removing = null },
                title = { Text("Remove ${device.name}?") },
                text = { Text("It comes back if you open Farhand on it again.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            removing = null
                            scope.launch {
                                error = try {
                                    app.devices.remove(uid, device.id)
                                    null
                                } catch (e: FirebaseFirestoreException) {
                                    "Could not remove it: ${e.message}"
                                }
                            }
                        },
                    ) { Text("Remove") }
                },
                dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
            )
        }

        Text(if (controllable) "This device can be controlled" else "This device can't be controlled")
        OutlinedButton(onClick = onSetup, modifier = Modifier.fillMaxWidth()) { Text("Set up this device") }
    }
}

internal fun presenceLabel(device: Device, nowMs: Long): String = when {
    isOnline(device.online, device.lastSeenMs, nowMs) ->
        if (device.notificationAccess) "Online" else "Online, but needs notification access"
    device.lastSeenMs == null -> "Not set up for control"
    else -> "Last seen " + DateUtils.getRelativeTimeSpanString(device.lastSeenMs, nowMs, DateUtils.MINUTE_IN_MILLIS)
}

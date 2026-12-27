package dev.mediaremote.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.service.CommandService
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(app: App, uid: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controllable by app.settings.controllable.collectAsStateWithLifecycle(initialValue = false)
    val stayAwake by app.settings.stayAwake.collectAsStateWithLifecycle(initialValue = true)

    val thisDevice by remember(uid) {
        app.devices.observe(uid)
            .map { list -> app.settings.deviceId().let { id -> list.firstOrNull { it.id == id } } }
            .catch { Log.w("SetupScreen", "Could not load this device's name", it) }
    }.collectAsStateWithLifecycle(initialValue = null)

    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val canNotify = remember(resumes) { Permissions.canPostNotifications(context) }
    val hasAccess = remember(resumes) { Permissions.hasNotificationAccess(context) }
    val batteryExempt = remember(resumes) { Permissions.isBatteryExempt(context) }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        resumes++
        if (!granted) context.open(Permissions.appNotificationSettingsIntent(context))
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader("Set up this device", onBack)
        thisDevice?.let { device ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Name: ${device.name}", Modifier.weight(1f))
                RenameButton(device.name) { app.devices.rename(uid, device.id, it) }
            }
        }
        Text("Only needed on devices you want to control. A device used just as the remote can skip this.")

        Step(
            title = "Notifications",
            body = "Shows an ongoing notification whenever this device can be controlled.",
            done = canNotify,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                context.open(Permissions.appNotificationSettingsIntent(context))
            }
        }
        Step(
            title = "Notification access",
            body = "Android requires this to control media in other apps. This app does not read your notifications.",
            done = hasAccess,
            extra = {
                if (!hasAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Text(
                        "Switch greyed out or \"Restricted setting\"? Try it once, then open App info, " +
                            "tap the ⋮ menu and choose \"Allow restricted settings\".",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { context.open(Permissions.appInfoIntent(context)) }) { Text("Open App info") }
                }
            },
        ) { context.open(Permissions.notificationAccessIntent(context)) }
        Step(
            title = "Battery",
            body = "Lets this device answer while its screen is off. Without it, Android cuts it off after a while.",
            done = batteryExempt,
        ) { context.open(Permissions.batteryExemptionIntent(context)) }

        val canEnable = hasAccess || controllable
        ToggleRow(
            title = "Allow control of this device",
            body = if (canEnable) null else "Grant notification access first",
            checked = controllable,
            enabled = canEnable,
        ) { enabled ->
            scope.launch {
                app.settings.setControllable(enabled)
                if (enabled) CommandService.startIfEnabled(app) else CommandService.stop(context, uid)
            }
        }
        ToggleRow(
            title = "Stay reachable while asleep",
            body = "Uses more battery. When off, commands may be missed once the screen has been off for a while.",
            checked = stayAwake,
            enabled = controllable,
        ) { enabled -> scope.launch { app.settings.setStayAwake(enabled) } }
    }
}

@Composable
internal fun ToggleRow(
    title: String,
    body: String?,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body != null) Text(body, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun Step(
    title: String,
    body: String,
    done: Boolean,
    extra: @Composable () -> Unit = {},
    onGrant: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            extra()
            if (done) {
                Text("Granted", color = MaterialTheme.colorScheme.primary)
            } else {
                Button(onClick = onGrant) { Text("Grant") }
            }
        }
    }
}

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

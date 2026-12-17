package dev.mediaremote.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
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
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(app: App, uid: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controllable by app.settings.controllable.collectAsStateWithLifecycle(initialValue = false)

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
            body = "Lets this device keep listening for commands while the screen is off.",
            done = batteryExempt,
        ) { context.open(Permissions.batteryExemptionIntent(context)) }

        val canEnable = hasAccess || controllable
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = controllable, enabled = canEnable, role = Role.Switch) { enabled ->
                    scope.launch {
                        app.settings.setControllable(enabled)
                        if (enabled) CommandService.startIfEnabled(app) else CommandService.stop(context, uid)
                    }
                }
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Allow control of this device", style = MaterialTheme.typography.titleMedium)
                if (!canEnable) Text("Grant notification access first", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = controllable, onCheckedChange = null, enabled = canEnable)
        }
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

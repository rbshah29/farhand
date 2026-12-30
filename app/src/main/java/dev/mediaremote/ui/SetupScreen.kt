package dev.mediaremote.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.service.CommandService
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(app: App, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controllable by app.settings.controllable.collectAsStateWithLifecycle(initialValue = false)
    val stayAwake by app.settings.stayAwake.collectAsStateWithLifecycle(initialValue = true)

    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val hasAccess = remember(resumes) { Permissions.hasNotificationAccess(context) }

    Screen("Remote control", onBack) {
        val canEnable = hasAccess || controllable
        Panel {
            ToggleRow(
                title = "Allow control of this device",
                body = if (canEnable) null else "Allow media access below first",
                checked = controllable,
                enabled = canEnable,
            ) { enabled ->
                scope.launch {
                    app.settings.setControllable(enabled)
                    if (enabled) CommandService.startIfEnabled(app) else app.auth.uid?.let { CommandService.stop(context, it) }
                }
            }
            ToggleRow(
                title = "Stay reachable while asleep",
                body = "Uses more battery",
                checked = stayAwake,
                enabled = controllable,
            ) { enabled -> scope.launch { app.settings.setStayAwake(enabled) } }
        }
        SectionLabel("Permissions")
        AccessSteps(camera = false)
    }
}

@Composable
internal fun AccessSteps(camera: Boolean) {
    val context = LocalContext.current
    var checks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        checks++
        onPauseOrDispose { }
    }
    val canNotify = remember(checks) { Permissions.canPostNotifications(context) }
    val hasAccess = remember(checks) { Permissions.hasNotificationAccess(context) }
    val fullScreen = remember(checks) { Permissions.canShowFullScreen(context) }
    val batteryExempt = remember(checks) { Permissions.isBatteryExempt(context) }
    val canFilm = remember(checks) { Permissions.canFilm(context) }
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        checks++
        if (!granted) context.open(Permissions.appNotificationSettingsIntent(context))
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        checks++
        if (!Permissions.canFilm(context)) context.open(Permissions.appInfoIntent(context))
    }

    Step(
        title = "Notifications",
        body = "Shows when this device can be controlled.",
        done = canNotify,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.open(Permissions.appNotificationSettingsIntent(context))
        }
    }
    Step(
        title = "Media access",
        body = "Android calls this notification access. Farhand does not read your notifications.",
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
        body = "Keeps this device answering while its screen is off.",
        done = batteryExempt,
    ) { context.open(Permissions.batteryExemptionIntent(context)) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        Step(
            title = "Full-screen message",
            body = "Optional. Shows Find messages over the lock screen.",
            done = fullScreen,
        ) { context.open(Permissions.fullScreenIntent(context)) }
    }
    if (camera && hasCamera) {
        Step(
            title = "Camera and microphone",
            body = "Optional. Lets your other devices turn on this camera.",
            done = canFilm,
        ) { askCamera.launch(Permissions.forCamera(sound = true)) }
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
            .padding(vertical = Space.half),
        horizontalArrangement = Arrangement.spacedBy(Space.two),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (body != null) {
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.two), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (!done) {
                    Text(
                        body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (done) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = "Allowed",
                    tint = MaterialTheme.colorScheme.primary,
                )
            } else {
                Button(onClick = onGrant) { Text("Allow") }
            }
        }
        extra()
    }
}

internal fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

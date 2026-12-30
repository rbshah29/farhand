package dev.mediaremote.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.BuildConfig
import dev.mediaremote.R
import dev.mediaremote.data.Device
import dev.mediaremote.data.DeviceRole
import dev.mediaremote.data.ThemeMode
import dev.mediaremote.service.RemoteService
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.launch

@Composable
internal fun SettingsScreen(
    app: App,
    uid: String,
    role: DeviceRole,
    thisDevice: Device?,
    onRole: () -> Unit,
    onRelay: () -> Unit,
    onSetup: () -> Unit,
    onUseAsCamera: () -> Unit,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val theme by app.settings.theme.collectAsStateWithLifecycle(initialValue = null)
    val controllable by app.settings.controllable.collectAsStateWithLifecycle(initialValue = false)
    val camera by app.camera.collectAsStateWithLifecycle()
    val showRemote by app.settings.remoteNotification.collectAsStateWithLifecycle(initialValue = true)
    val user by app.auth.user.collectAsStateWithLifecycle(initialValue = null)
    var signingOut by remember { mutableStateOf(false) }
    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.outline

    Screen(title = "Settings", onBack = null) {
        SectionLabel("Appearance")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ThemeMode.entries.forEachIndexed { index, mode ->
                val switch = rememberThemeSwitch(app)
                SegmentedButton(
                    selected = mode == theme,
                    onClick = { switch.set(mode) },
                    modifier = switch.place,
                    shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
                    label = { Text(mode.label) },
                )
            }
        }

        SectionLabel("This device")
        thisDevice?.let { device -> RenameButton(device.name) { app.devices.rename(uid, device.id, it) } }
        PanelRow(R.drawable.ic_devices, "What this device does", role.title, onClick = onRole)
        if (role.controlled) {
            PanelRow(
                R.drawable.ic_settings,
                "Remote control",
                if (controllable) "Allowed" else "Off",
                dot = if (controllable) on else off,
                onClick = onSetup,
            )
            PanelRow(
                R.drawable.ic_camera,
                "Use as camera",
                if (camera == null) "Off" else "On",
                dot = if (camera == null) off else on,
                onClick = onUseAsCamera,
            )
        }

        RelaySection(app, uid, onRelay)

        PermissionsSection(role)

        SectionLabel("Notifications")
        if (role.controls) {
            Panel {
                ToggleRow(
                    title = "Show the remote in notifications",
                    body = "Also on the lock screen. Closes after 15 minutes without playback.",
                    checked = showRemote,
                    enabled = true,
                ) { show ->
                    scope.launch {
                        app.settings.setRemoteNotification(show)
                        if (!show) RemoteService.stop(context)
                    }
                }
            }
        }
        PanelRow(R.drawable.ic_sound, "Notification settings", "Opens Android settings") {
            context.startActivity(Permissions.appNotificationSettingsIntent(context))
        }

        SectionLabel("Account")
        PanelRow(R.drawable.ic_sign_out, "Sign out", user?.email) { signingOut = true }
        Note("Farhand ${BuildConfig.VERSION_NAME}")
    }

    if (!signingOut) return
    Confirm(
        title = "Sign out?",
        body = "This device stops being controllable and forgets its camera settings.",
        action = "Sign out",
        onDismiss = { signingOut = false },
        onConfirm = onSignOut,
    )
}

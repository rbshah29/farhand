package dev.mediaremote.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.mediaremote.R
import dev.mediaremote.data.DeviceRole
import dev.mediaremote.util.Permissions

private const val NO_QUESTION_MS = 400L

private enum class Access(val label: String) { ALLOWED("Allowed"), REQUIRED("Required"), NOT_ALLOWED("Not allowed") }

private class Permission(
    val title: String,
    val use: String,
    @param:DrawableRes val icon: Int,
    val required: Boolean,
    val neededBy: (DeviceRole) -> Boolean = DeviceRole::controlled,
    val allowed: Boolean,
    val ask: String? = null,
    val settings: (Context) -> Intent = Permissions::appInfoIntent,
    val request: (Context) -> Intent = settings,
) {
    val access: Access get() = if (allowed) Access.ALLOWED else if (required) Access.REQUIRED else Access.NOT_ALLOWED
}

@Composable
internal fun PermissionsSection(role: DeviceRole) {
    val context = LocalContext.current
    var checks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        checks++
        onPauseOrDispose { }
    }
    val permissions = remember(checks, role) { permissionsOf(context).filter { it.neededBy(role) } }
    var askedAt by remember { mutableLongStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        checks++
        val refusedToAsk = SystemClock.elapsedRealtime() - askedAt < NO_QUESTION_MS
        if (!granted && refusedToAsk) context.open(Permissions.appInfoIntent(context))
    }

    val missing = permissions.count { it.access == Access.REQUIRED }
    SectionLabel("Permissions")
    Note(
        "${permissions.count { it.allowed }} of ${permissions.size} allowed" +
            if (missing > 0) " · $missing required and missing" else "",
    )
    Panel(padding = PaddingValues(vertical = Space.one)) {
        Column {
            permissions.forEach { permission ->
                PermissionRow(permission) {
                    when {
                        permission.allowed -> context.open(permission.settings(context))
                        permission.ask != null -> {
                            askedAt = SystemClock.elapsedRealtime()
                            ask.launch(permission.ask)
                        }
                        else -> context.open(permission.request(context))
                    }
                }
            }
        }
    }
    if (role.controlled && !Permissions.hasNotificationAccess(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Note("If Android won't let you turn on Media access, open Remote control above for the steps.")
    }
}

@Composable
private fun PermissionRow(permission: Permission, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = Space.two, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(Space.two),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(painterResource(permission.icon), contentDescription = null, modifier = Modifier.size(Space.three))
    Column(Modifier.weight(1f)) {
        Text(permission.title, style = MaterialTheme.typography.titleSmall)
        Text(
            permission.use,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    AccessTag(permission.access)
}

@Composable
private fun AccessTag(access: Access) {
    val colors = MaterialTheme.colorScheme
    val (fill, ink) = when (access) {
        Access.ALLOWED -> colors.primaryContainer to colors.onPrimaryContainer
        Access.REQUIRED -> colors.errorContainer to colors.onErrorContainer
        Access.NOT_ALLOWED -> colors.surfaceContainerHighest to colors.onSurfaceVariant
    }
    Row(
        Modifier.background(fill, CircleShape).padding(horizontal = 10.dp, vertical = Space.half),
        horizontalArrangement = Arrangement.spacedBy(Space.half),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (access != Access.NOT_ALLOWED) {
            Icon(
                painterResource(if (access == Access.ALLOWED) R.drawable.ic_check else R.drawable.ic_problem),
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(access.label, style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1)
    }
}

private fun permissionsOf(context: Context): List<Permission> = buildList {
    fun has(feature: String) = context.packageManager.hasSystemFeature(feature)
    add(
        Permission(
            "Notifications",
            "Shows when this device can be controlled, and alerts.",
            R.drawable.ic_find,
            required = true,
            neededBy = { true },
            allowed = Permissions.canPostNotifications(context),
            ask = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null,
            settings = Permissions::appNotificationSettingsIntent,
        ),
    )
    add(
        Permission(
            "Media access",
            "Lets other devices control what plays here.",
            R.drawable.ic_music,
            required = true,
            allowed = Permissions.hasNotificationAccess(context),
            settings = Permissions::notificationAccessIntent,
        ),
    )
    add(
        Permission(
            "Run in the background",
            "Keeps this device answering while its screen is off.",
            R.drawable.ic_battery,
            required = true,
            allowed = Permissions.isBatteryExempt(context),
            request = Permissions::batteryExemptionIntent,
        ),
    )
    if (has(PackageManager.FEATURE_CAMERA_ANY)) {
        add(
            Permission(
                "Camera",
                "Lets this device film for the others.",
                R.drawable.ic_camera,
                required = true,
                allowed = Permissions.canFilm(context),
                ask = Manifest.permission.CAMERA,
            ),
        )
        add(
            Permission(
                "Microphone",
                "Optional. Adds sound to the camera.",
                R.drawable.ic_mic,
                required = false,
                allowed = Permissions.canHear(context),
                ask = Manifest.permission.RECORD_AUDIO,
            ),
        )
        add(
            Permission(
                "Display over other apps",
                "Optional. Black screen and night light.",
                R.drawable.ic_black_screen,
                required = false,
                allowed = Permissions.canCoverScreen(context),
                settings = Permissions::overlayIntent,
            ),
        )
    }
    if (has(PackageManager.FEATURE_TELEPHONY)) {
        add(
            Permission(
                "Phone",
                "Optional. Pauses other devices while you're on a call.",
                R.drawable.ic_phone,
                required = false,
                neededBy = DeviceRole::controls,
                allowed = Permissions.canSeeCalls(context),
                ask = Manifest.permission.READ_PHONE_STATE,
            ),
        )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        add(
            Permission(
                "Full-screen messages",
                "Optional. Shows Find messages over the lock screen.",
                R.drawable.ic_speak,
                required = false,
                allowed = Permissions.canShowFullScreen(context),
                settings = Permissions::fullScreenIntent,
            ),
        )
    }
}

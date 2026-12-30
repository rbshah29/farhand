package dev.mediaremote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.mediaremote.App
import dev.mediaremote.data.DeviceRole
import dev.mediaremote.remote.takeRole
import dev.mediaremote.service.CameraService
import dev.mediaremote.service.CommandService
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.launch

private enum class Page { ROLE, ACCESS, RELAY }

@Composable
internal fun Onboarding(app: App, uid: String, savedRole: DeviceRole?) {
    val context = LocalContext.current
    var role by rememberSaveable { mutableStateOf(savedRole) }
    var page by rememberSaveable { mutableStateOf(if (savedRole == null) Page.ROLE else Page.ACCESS) }
    val pages = Page.entries.filter { it != Page.ACCESS || role?.controlled != false }
    val current = page.takeIf { it in pages } ?: Page.RELAY
    val step = pages.indexOf(current)
    val back: (() -> Unit)? = if (step == 0) null else ({ page = pages[step - 1] })
    BackHandler(enabled = back != null) { back?.invoke() }

    fun next() {
        when (current) {
            Page.ROLE -> role?.let { app.scope.launch { app.takeRole(uid, it) } }
            Page.ACCESS -> app.scope.launch {
                if (Permissions.hasNotificationAccess(context)) app.settings.setControllable(true)
                if (!Permissions.canFilm(context)) app.settings.setCameraAsked()
                CommandService.startIfEnabled(app)
                CameraService.standByIfAllowed(app)
            }
            Page.RELAY -> app.scope.launch { app.settings.setOnboarded(true) }
        }
        pages.getOrNull(step + 1)?.let { page = it }
    }

    key(current) {
        Screen(
            title = null,
            onBack = back,
            subtitle = {
                Text("STEP ${step + 1} OF ${pages.size}", style = Tag, color = MaterialTheme.colorScheme.onSurfaceVariant)
            },
        ) {
            when (current) {
                Page.ROLE -> {
                    Heading("What will this device do?", "You can change this later in Settings.")
                    RoleChoices(role) { role = it }
                }
                Page.ACCESS -> {
                    Heading("Let it be controlled", "Your other devices need these to control this one. You can also do this later.")
                    AccessSteps(camera = true)
                }
                Page.RELAY -> {
                    Heading("Watch from any network", "Optional. Lets you see your cameras when you're away from home.")
                    RelayDetails(app, uid)
                }
            }
            Button(
                onClick = ::next,
                enabled = role != null,
                modifier = Modifier.fillMaxWidth().height(BUTTON_HEIGHT),
            ) { Text(if (current == Page.RELAY) "Done" else "Continue") }
        }
    }
}

@Composable
private fun Heading(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.displaySmall)
    Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

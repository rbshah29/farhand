package dev.mediaremote.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.data.DeviceRole
import dev.mediaremote.remote.showControlEntrances
import dev.mediaremote.remote.stopControlling
import dev.mediaremote.remote.takeRole
import dev.mediaremote.service.CameraService
import dev.mediaremote.service.CommandService
import dev.mediaremote.service.WatchService
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

@Composable
fun MediaRemoteApp(app: App, openRemote: Boolean, openCamera: String?, onOpened: () -> Unit) {
    RevealingTheme(app.settings) {
        if (app.firebaseReady) SignedInGate(app, openRemote, openCamera, onOpened) else NotConfigured()
    }
}

@Composable
private fun NotConfigured() {
    Message(
        title = "Firebase is not configured",
        body = "This build has no google-services.json. Download it from the Firebase console, " +
            "put it in the app folder, and build again. The README lists the steps.",
    )
}

@Composable
private fun SignedInGate(app: App, openRemote: Boolean, openCamera: String?, onOpened: () -> Unit) {
    val user by app.auth.user.collectAsStateWithLifecycle(initialValue = null)
    val uid = user?.uid ?: app.auth.uid
    val setup by remember { combine(app.settings.role, app.settings.onboarded, ::Pair) }
        .collectAsStateWithLifecycle(initialValue = null)
    val (role, onboarded) = setup ?: return
    when {
        uid == null -> LoginScreen(app)
        role == null || !onboarded -> Onboarding(app, uid, role)
        else -> Home(app, uid, role, openRemote, openCamera, onOpened)
    }
}

@Composable
private fun LoginScreen(app: App) {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Message(
        title = "Farhand",
        body = "Control your devices from any of them. Use the same Google account on each.",
    ) {
        Button(
            enabled = !busy && activity != null,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        app.auth.signIn(activity!!)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: GetCredentialCancellationException) {
                    } catch (_: NoCredentialException) {
                        error = "No Google account found. Add one in Android settings, then try again."
                    } catch (e: Exception) {
                        error = "Sign-in failed: ${e.message}"
                    } finally {
                        busy = false
                    }
                }
            },
        ) { Text(if (busy) "Signing in…" else "Sign in with Google") }
        error?.let { Problem(it) }
    }
}

private const val HERO_SHARE = 0.5f
private const val SCREEN_MAIN = "devices"
private const val SCREEN_SETUP = "setup"
private const val SCREEN_ROLE = "role"
private const val SCREEN_RELAY = "relay"
private const val SCREEN_ADD_TV = "add_tv"
private const val SCREEN_CAMERA = "camera"
private const val CAMERA_PREFIX = "camera:"
private const val CAMERA_TAB_PREFIX = "camera_tab:"
private const val RECORDINGS_PREFIX = "recordings:"
private const val TV_PREFIX = "tv:"

@Composable
private fun Home(app: App, uid: String, role: DeviceRole, openRemote: Boolean, openCamera: String?, onOpened: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var screen by rememberSaveable(uid) { mutableStateOf(SCREEN_MAIN) }
    var tab by rememberSaveable(uid) { mutableStateOf(MainTab.DASHBOARD) }
    val tabs = MainTab.of(role)
    val shownTab = tab.takeIf { it in tabs } ?: tabs.first()
    BackHandler(enabled = screen != SCREEN_MAIN || shownTab != tabs.first()) {
        when {
            screen == SCREEN_MAIN -> tab = tabs.first()
            screen.startsWith(RECORDINGS_PREFIX) -> screen = CAMERA_TAB_PREFIX + screen.removePrefix(RECORDINGS_PREFIX)
            else -> screen = SCREEN_MAIN
        }
    }

    LaunchedEffect(uid) { app.relay.keepFresh(uid) }

    LaunchedEffect(openRemote) {
        if (!openRemote) return@LaunchedEffect
        if (role.controls) app.settings.remoteDevice.first()?.let { screen = it }
        onOpened()
    }

    LaunchedEffect(openCamera) {
        val camera = openCamera ?: return@LaunchedEffect
        if (role.controls) screen = CAMERA_PREFIX + camera
        onOpened()
    }

    LifecycleResumeEffect(uid) {
        val job = scope.launch {
            app.devices.register(uid)
            CommandService.startIfEnabled(app)
            WatchService.startIfNeeded(app)
            CameraService.standByIfAllowed(app)
            app.devices.removeLeftovers(uid)
        }
        onPauseOrDispose { job.cancel() }
    }

    if (role.controlled) AskForCameraAccess(app)
    if (role.controls) RecordingToasts(app, uid)

    fun signOut() {
        scope.launch {
            app.stopControlling()
            app.showControlEntrances(true)
            CameraService.stop(context)
            app.settings.resetCameraAccess()
            app.relay.forgetKey()
            CommandService.stop(context, uid)
            app.settings.setControllable(false)
            app.auth.signOut()
            app.settings.setOnboarded(false)
            app.settings.setRole(null)
        }
    }

    val current = screen
    WithTabs(tabs, shownTab.takeIf { current == SCREEN_MAIN }, onSelect = { tab = it }) {
        when {
            current == SCREEN_MAIN -> {
                val overview = rememberOverview(app, uid, watching = role.controls)
                when (shownTab) {
                    MainTab.THIS_DEVICE -> ControlledScreen(
                        app = app,
                        thisDevice = overview.thisDevice,
                        controllers = (overview.others.orEmpty() + overview.controllers).filter { it.role.controls },
                        onSetup = { screen = SCREEN_SETUP },
                        onCamera = { screen = SCREEN_CAMERA },
                    )
                    MainTab.DASHBOARD -> DashboardScreen(app, uid, overview, onDevices = { tab = MainTab.DEVICES }) { id, start ->
                        screen = if (start == RemoteStart.CAMERA) CAMERA_TAB_PREFIX + id else id
                    }
                    MainTab.DEVICES -> DeviceListScreen(
                        app = app,
                        uid = uid,
                        overview = overview,
                        onOpen = { screen = it },
                        onOpenTv = { screen = TV_PREFIX + it },
                        onAddTv = { screen = SCREEN_ADD_TV },
                    )
                    MainTab.SETTINGS -> SettingsScreen(
                        app = app,
                        uid = uid,
                        role = role,
                        thisDevice = overview.thisDevice,
                        onRole = { screen = SCREEN_ROLE },
                        onRelay = { screen = SCREEN_RELAY },
                        onSetup = { screen = SCREEN_SETUP },
                        onUseAsCamera = { screen = SCREEN_CAMERA },
                        onSignOut = ::signOut,
                    )
                }
            }
            current == SCREEN_ROLE -> RoleScreen(role, onBack = { screen = SCREEN_MAIN }) { chosen ->
                app.scope.launch { app.takeRole(uid, chosen) }
                screen = if (chosen.controlled && !Permissions.hasNotificationAccess(context)) SCREEN_SETUP else SCREEN_MAIN
            }
            current == SCREEN_RELAY -> RelayScreen(app, uid, onBack = { screen = SCREEN_MAIN })
            current == SCREEN_SETUP -> SetupScreen(app, onBack = { screen = SCREEN_MAIN })
            current == SCREEN_ADD_TV -> AddTvScreen(
                tvs = app.tvs,
                onPaired = {
                    app.toasts.done("TV paired", icon = R.drawable.ic_tv)
                    screen = TV_PREFIX + it
                },
                onBack = { screen = SCREEN_MAIN },
            )
            current == SCREEN_CAMERA -> CameraScreen(app, onBack = { screen = SCREEN_MAIN })
            current.startsWith(TV_PREFIX) -> TvRemoteScreen(
                tvs = app.tvs,
                tvId = current.removePrefix(TV_PREFIX),
                onBack = { screen = SCREEN_MAIN },
            )
            current.startsWith(RECORDINGS_PREFIX) -> {
                val deviceId = current.removePrefix(RECORDINGS_PREFIX)
                RecordingsScreen(app, uid, deviceId, onBack = { screen = CAMERA_TAB_PREFIX + deviceId })
            }
            else -> {
                val deviceId = current.removePrefix(CAMERA_PREFIX).removePrefix(CAMERA_TAB_PREFIX)
                RemoteScreen(
                    app = app,
                    uid = uid,
                    deviceId = deviceId,
                    start = when {
                        current.startsWith(CAMERA_PREFIX) -> RemoteStart.WATCH
                        current.startsWith(CAMERA_TAB_PREFIX) -> RemoteStart.CAMERA
                        else -> RemoteStart.MEDIA
                    },
                    onRecordings = { screen = RECORDINGS_PREFIX + deviceId },
                    onBack = { screen = SCREEN_MAIN },
                )
            }
        }
        ToastStack(app.toasts, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Message(title: String, body: String, actions: @Composable () -> Unit = {}) = Screen(
    title = null,
    onBack = null,
    hero = { IconHero(R.drawable.ic_find, heroHeight(HERO_SHARE)) },
) {
    Text(title, style = MaterialTheme.typography.displayMedium)
    Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    actions()
}

@Composable
internal fun rememberNow(periodMs: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) {
        while (true) {
            now = System.currentTimeMillis()
            delay(periodMs)
        }
    }
    return now
}

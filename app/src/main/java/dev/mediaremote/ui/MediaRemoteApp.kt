package dev.mediaremote.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.activity.compose.LocalActivity
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.service.CommandService
import dev.mediaremote.service.RemoteService
import dev.mediaremote.service.RemoteWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun MediaRemoteApp(app: App, openRemote: Boolean, onRemoteOpened: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                if (app.firebaseReady) SignedInGate(app, openRemote, onRemoteOpened) else NotConfigured()
            }
        }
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
private fun SignedInGate(app: App, openRemote: Boolean, onRemoteOpened: () -> Unit) {
    val user by app.auth.user.collectAsStateWithLifecycle(initialValue = null)
    val uid = user?.uid ?: app.auth.uid
    if (uid == null) LoginScreen(app) else Home(app, uid, openRemote, onRemoteOpened)
}

@Composable
private fun LoginScreen(app: App) {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Message(
        title = "Farhand",
        body = "Sign in with the same Google account on each device you want to connect.",
    ) {
        Button(
            enabled = !busy && activity != null,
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
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

private const val SCREEN_DEVICES = "devices"
private const val SCREEN_SETUP = "setup"
private const val SCREEN_ADD_TV = "add_tv"
private const val TV_PREFIX = "tv:"

@Composable
private fun Home(app: App, uid: String, openRemote: Boolean, onRemoteOpened: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var screen by rememberSaveable(uid) { mutableStateOf(SCREEN_DEVICES) }
    BackHandler(enabled = screen != SCREEN_DEVICES) { screen = SCREEN_DEVICES }

    LaunchedEffect(openRemote) {
        if (!openRemote) return@LaunchedEffect
        app.settings.remoteDevice.first()?.let { screen = it }
        onRemoteOpened()
    }

    LifecycleResumeEffect(uid) {
        val job = scope.launch {
            app.devices.register(uid)
            CommandService.startIfEnabled(app)
            app.devices.removeLeftovers(uid)
        }
        onPauseOrDispose { job.cancel() }
    }

    val current = screen
    when {
        current == SCREEN_DEVICES -> DeviceListScreen(
            app = app,
            uid = uid,
            onOpen = { screen = it },
            onOpenTv = { screen = TV_PREFIX + it },
            onAddTv = { screen = SCREEN_ADD_TV },
            onSetup = { screen = SCREEN_SETUP },
            onSignOut = {
                scope.launch {
                    RemoteService.stop(context)
                    app.settings.setRemoteDevice(null)
                    RemoteWidget.show(context, null)
                    CommandService.stop(context, uid)
                    app.settings.setControllable(false)
                    app.auth.signOut()
                }
            },
        )
        current == SCREEN_SETUP -> SetupScreen(app, uid, onBack = { screen = SCREEN_DEVICES })
        current == SCREEN_ADD_TV -> AddTvScreen(
            tvs = app.tvs,
            onPaired = { screen = TV_PREFIX + it },
            onBack = { screen = SCREEN_DEVICES },
        )
        current.startsWith(TV_PREFIX) -> TvRemoteScreen(
            tvs = app.tvs,
            tvId = current.removePrefix(TV_PREFIX),
            onBack = { screen = SCREEN_DEVICES },
        )
        else -> RemoteScreen(app, uid, deviceId = current, onBack = { screen = SCREEN_DEVICES })
    }
}

@Composable
internal fun Message(title: String, body: String, actions: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(body, style = MaterialTheme.typography.bodyLarge)
        actions()
    }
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

package dev.mediaremote.ui

import android.Manifest
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.mediaremote.App
import dev.mediaremote.R
import dev.mediaremote.camera.CameraStatus
import dev.mediaremote.camera.CameraSwitch
import dev.mediaremote.camera.CameraViewer
import dev.mediaremote.service.WatchService
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

private const val TURN_ON_TIMEOUT_MS = 20_000L

@Composable
internal fun CameraSection(app: App, uid: String, deviceId: String, watching: Boolean, onWatch: (Boolean) -> Unit) {
    var message by remember(deviceId) { mutableStateOf<String?>(null) }
    var turningOn by remember(deviceId) { mutableStateOf(false) }
    val camera by remember(uid, deviceId) {
        app.cameras.observe(uid, deviceId).catch { message = "Could not load the camera: ${it.message}" }
    }.collectAsStateWithLifecycle(initialValue = null)
    val now = rememberNow(15_000)
    val status = camera ?: CameraStatus()
    val live = status.isLive(now)

    LaunchedEffect(live) { if (live) turningOn = false }
    LaunchedEffect(turningOn) {
        if (!turningOn) return@LaunchedEffect
        delay(TURN_ON_TIMEOUT_MS)
        message = "The camera did not turn on. That device may be asleep or offline."
        turningOn = false
    }

    fun turn(on: Boolean) {
        message = null
        turningOn = on
        onWatch(on)
        app.cameras.request(uid, deviceId, CameraSwitch.POWER, on)
    }

    GlassPanel {
        Box(
            Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(MaterialTheme.shapes.medium).background(Ink.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                live && watching -> Live(app, uid, deviceId, status)
                live -> Idle { Button(onClick = { onWatch(true) }) { Text("Watch live") } }
                status.isReady(now) -> Idle {
                    Button(onClick = { turn(true) }, enabled = !turningOn) {
                        Text(if (turningOn) "Turning on…" else "Turn on camera")
                    }
                }
                status.on || status.ready -> Idle { Hint("Can't reach the camera. That device may be asleep or offline.") }
                else -> Idle { Hint("On that device, open Farhand, tap Camera and turn on remote start.") }
            }
            if (live && status.recording) {
                Badge("REC", Recording, Modifier.align(Alignment.TopEnd).padding(Space.one))
            }
            if (live && watching) {
                GlassButton(
                    R.drawable.ic_stop_watching,
                    "Stop watching",
                    Modifier.align(Alignment.BottomEnd).padding(Space.one),
                ) { onWatch(false) }
            }
        }
        if (live) {
            CameraControls(
                front = status.front,
                sound = status.sound,
                canHear = status.canHear,
                black = status.blackScreen,
                recording = status.recording,
                onChange = { what, on -> app.cameras.request(uid, deviceId, what, on) },
                onOff = { turn(false) },
            )
            status.blackProblem?.let { Note(it) }
            RecordingNote(status.recording, status.recordingProblem)
        }
        message?.let { Problem(it) }
        AlertToggle(app, deviceId)
    }
}

@Composable
private fun Idle(content: @Composable () -> Unit) {
    Glow(MaterialTheme.colorScheme.primary, Modifier.fillMaxSize())
    content()
}

@Composable
private fun Hint(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    textAlign = TextAlign.Center,
    modifier = Modifier.padding(horizontal = Space.six),
)

@Composable
internal fun Note(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
internal fun Problem(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)

@Composable
internal fun Badge(text: String, dot: Color, modifier: Modifier = Modifier) = Row(
    modifier.background(Ink.copy(alpha = 0.7f), CircleShape).padding(horizontal = Space.two, vertical = Space.one),
    horizontalArrangement = Arrangement.spacedBy(Space.one),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(Space.one).background(dot, CircleShape))
    Text(text, style = MaterialTheme.typography.labelMedium)
}

@Composable
internal fun CameraControls(
    front: Boolean,
    sound: Boolean,
    canHear: Boolean,
    black: Boolean,
    recording: Boolean,
    onChange: (CameraSwitch, Boolean) -> Unit,
    onOff: () -> Unit,
) = Row(Modifier.fillMaxWidth()) {
    val cell = Modifier.weight(1f)
    Action(R.drawable.ic_record, if (recording) "Stop" else "Record", cell, on = recording, accent = Recording) {
        onChange(CameraSwitch.RECORD, !recording)
    }
    Action(R.drawable.ic_flip, if (front) "Front" else "Rear", cell) { onChange(CameraSwitch.FRONT, !front) }
    Action(if (sound) R.drawable.ic_mic else R.drawable.ic_mic_off, "Sound", cell, enabled = canHear, on = sound) {
        onChange(CameraSwitch.SOUND, !sound)
    }
    Action(R.drawable.ic_black_screen, "Black", cell, on = black) { onChange(CameraSwitch.BLACK_SCREEN, !black) }
    Action(R.drawable.ic_power, "Off", cell, onClick = onOff)
}

@Composable
internal fun RecordingNote(recording: Boolean, problem: String?) {
    if (problem != null) Problem(problem) else if (recording) Note("Saved on the camera device. Oldest go first after 10 GB.")
}

@Composable
private fun BoxScope.Live(app: App, uid: String, deviceId: String, camera: CameraStatus) {
    val viewer = remember(uid, deviceId) { CameraViewer(app.rtc, app.cameras, uid, deviceId) }
    val status by viewer.status.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewer, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewer.run() } }

    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    Video(app.rtc, viewer.picture, Modifier.fillMaxSize())
    val trouble = camera.problem ?: status
    Badge(
        trouble ?: "LIVE",
        if (trouble == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
        Modifier.align(Alignment.TopStart).padding(Space.one),
    )
}

@Composable
private fun AlertToggle(app: App, deviceId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val watched by app.settings.watchedCameras.collectAsStateWithLifecycle(initialValue = emptySet())
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val canNotify = remember(resumes) { Permissions.canPostNotifications(context) }
    val exempt = remember(resumes) { Permissions.isBatteryExempt(context) }
    val on = deviceId in watched

    fun set(value: Boolean) {
        scope.launch {
            app.settings.setCameraWatched(deviceId, value)
            WatchService.startIfNeeded(app)
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        resumes++
        if (granted) set(true) else context.startActivity(Permissions.appNotificationSettingsIntent(context))
    }

    ToggleRow(
        title = "Movement alerts",
        body = "At most one a minute. Uses some battery.",
        checked = on && canNotify,
        enabled = true,
    ) { value ->
        when {
            !value || canNotify -> set(value)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> context.startActivity(Permissions.appNotificationSettingsIntent(context))
        }
    }
    if (on && !exempt) {
        Note("Android may delay alerts while this phone is asleep.")
        TextButton(onClick = { context.startActivity(Permissions.batteryExemptionIntent(context)) }) {
            Text("Allow running in the background")
        }
    }
}

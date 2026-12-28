package dev.mediaremote.ui

import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mediaremote.App
import dev.mediaremote.BlackActivity
import dev.mediaremote.R
import dev.mediaremote.ScreenCover
import dev.mediaremote.camera.CameraHost
import dev.mediaremote.camera.CameraSwitch
import dev.mediaremote.camera.Rtc
import dev.mediaremote.camera.SwitchSink
import dev.mediaremote.service.CameraService
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.launch
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

private const val HERO_SHARE = 0.4f
private const val RUNNING_SHARE = 0.5f

@Composable
internal fun CameraScreen(app: App, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val host by app.camera.collectAsStateWithLifecycle()
    val sound by app.settings.cameraSound.collectAsStateWithLifecycle(initialValue = true)
    val remote by app.settings.cameraRemote.collectAsStateWithLifecycle(initialValue = false)
    var startWhenAllowed by rememberSaveable { mutableStateOf(false) }
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val allowed = remember(resumes) { Permissions.canFilm(context) }
    val canBlackOut = remember(resumes) { Settings.canDrawOverlays(context) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        resumes++
        refused = !Permissions.canFilm(context)
        when {
            refused -> Unit
            startWhenAllowed -> CameraService.turnOn(context)
            else -> scope.launch {
                app.settings.setCameraRemote(true)
                CameraService.standByIfAllowed(app)
            }
        }
    }

    fun request(startNow: Boolean) {
        startWhenAllowed = startNow
        ask.launch(Permissions.forCamera(sound))
    }

    val current = host
    Screen(
        title = "Camera",
        onBack = onBack,
        hero = {
            if (current == null) {
                IconHero(R.drawable.ic_camera, heroHeight(HERO_SHARE))
            } else {
                Preview(app.rtc, current)
                TopShade()
            }
        },
    ) {
        if (current == null) {
            Text("Watch this room from your other devices", style = MaterialTheme.typography.headlineSmall)
            Button(
                onClick = { request(startNow = true) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Turn on now") }
        } else {
            Running(app, current)
        }
        if (refused) Problem("Farhand needs the Camera permission. Allow it in Android's app settings.")
        GlassPanel {
            ToggleRow(
                title = "Remote start",
                body = "Your other devices can turn it on. After a restart, open Farhand here once.",
                checked = remote && allowed,
                enabled = true,
            ) { allow ->
                if (allow) request(startNow = false) else scope.launch { app.settings.setCameraRemote(false) }
            }
            ToggleRow(
                title = "Sound",
                body = "Tell people when they are being filmed or recorded.",
                checked = sound,
                enabled = true,
            ) { on ->
                current?.hear(on)
                scope.launch { app.settings.setCameraSound(on) }
            }
            ToggleRow(
                title = "Allow screen control",
                body = "Your other devices can turn this screen black or use it as a night light.",
                checked = canBlackOut,
                enabled = true,
            ) { context.startActivity(Permissions.overlayIntent(context)) }
        }
        Note("Android shows a green dot while the camera is in use.")
    }
}

@Composable
private fun Preview(rtc: Rtc, host: CameraHost) {
    val front by host.front.collectAsStateWithLifecycle()
    Video(rtc, host.preview, Modifier.fillMaxWidth().height(heroHeight(RUNNING_SHARE)), mirror = front, fill = true)
}

@Composable
private fun Running(app: App, host: CameraHost) {
    val context = LocalContext.current
    val front by host.front.collectAsStateWithLifecycle()
    val sound by host.sound.collectAsStateWithLifecycle()
    val cover by app.cover.collectAsStateWithLifecycle()
    val light by host.light.collectAsStateWithLifecycle()
    val zoom by host.zoom.collectAsStateWithLifecycle()
    val mostZoom by host.mostZoom.collectAsStateWithLifecycle()
    val problem by host.problem.collectAsStateWithLifecycle()
    val recording by host.recording.collectAsStateWithLifecycle()
    val recordingProblem by host.recorder.problem.collectAsStateWithLifecycle()
    GlassPanel {
        CameraControls(
            front = front,
            sound = sound,
            canHear = host.canHear,
            black = cover == ScreenCover.BLACK,
            recording = recording,
            light = light || cover == ScreenCover.LIGHT,
            zoom = zoom,
            mostZoom = mostZoom,
            onZoom = host::zoomTo,
            onChange = { what, on ->
                when (what) {
                    CameraSwitch.RECORD -> host.record(on)
                    CameraSwitch.FRONT -> host.show(on)
                    CameraSwitch.SOUND -> host.hear(on)
                    CameraSwitch.BLACK_SCREEN -> context.startActivity(BlackActivity.intent(context, ScreenCover.BLACK))
                    CameraSwitch.LIGHT ->
                        if (host.hasFlash) host.shine(on) else context.startActivity(BlackActivity.intent(context, ScreenCover.LIGHT))
                    CameraSwitch.ZOOM -> Unit
                    CameraSwitch.POWER -> CameraService.turnOff(context)
                }
            },
            onOff = { CameraService.turnOff(context) },
        )
        problem?.let { Problem(it) }
        RecordingNote(recording, recordingProblem)
        Note("Keeps filming with the screen off. Keep this device plugged in.")
    }
}

@Composable
internal fun Video(rtc: Rtc, picture: SwitchSink, modifier: Modifier, mirror: Boolean = false, fill: Boolean = false) {
    AndroidView(
        factory = { context ->
            SurfaceViewRenderer(context).apply {
                init(rtc.egl.eglBaseContext, null)
                setScalingType(
                    if (fill) RendererCommon.ScalingType.SCALE_ASPECT_FILL else RendererCommon.ScalingType.SCALE_ASPECT_FIT,
                )
                picture.target = this
            }
        },
        update = { it.setMirror(mirror) },
        onRelease = {
            if (picture.target === it) picture.target = null
            it.release()
        },
        modifier = modifier.clipToBounds(),
    )
}

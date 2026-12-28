package dev.mediaremote.ui

import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.mediaremote.App
import dev.mediaremote.service.CameraService
import dev.mediaremote.util.Permissions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun AskForCameraAccess(app: App) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var waiting by rememberSaveable { mutableStateOf(false) }
    var askBlackScreen by rememberSaveable { mutableStateOf(false) }

    fun done() {
        askBlackScreen = false
        scope.launch { app.settings.setCameraAsked() }
    }

    fun next() {
        if (Permissions.canFilm(context) && !Settings.canDrawOverlays(context)) askBlackScreen = true else done()
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        waiting = false
        scope.launch { CameraService.standByIfAllowed(app) }
        next()
    }

    LaunchedEffect(Unit) {
        val hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        if (!hasCamera || waiting || askBlackScreen || app.settings.cameraAsked.first()) return@LaunchedEffect
        if (Permissions.canFilm(context)) {
            next()
        } else {
            waiting = true
            ask.launch(Permissions.forCamera(sound = true))
        }
    }

    if (!askBlackScreen) return
    Confirm(
        title = "Allow black screen?",
        body = "Your other devices can turn on this device's camera. To let them turn its screen black too, " +
            "allow Farhand to display over other apps.",
        action = "Allow",
        dismiss = "Not now",
        onDismiss = ::done,
    ) { context.startActivity(Permissions.overlayIntent(context)) }
}

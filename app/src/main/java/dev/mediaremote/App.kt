package dev.mediaremote

import android.app.Application
import com.google.firebase.FirebaseApp
import dev.mediaremote.camera.CameraHost
import dev.mediaremote.camera.CameraRepository
import dev.mediaremote.camera.RelayRepository
import dev.mediaremote.camera.Rtc
import dev.mediaremote.camera.Save
import dev.mediaremote.data.AuthRepository
import dev.mediaremote.data.CommandRepository
import dev.mediaremote.data.DeviceRepository
import dev.mediaremote.data.Settings
import dev.mediaremote.data.StateRepository
import dev.mediaremote.data.Toasts
import dev.mediaremote.tv.TvRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val ringing = MutableStateFlow<String?>(null)

    val camera = MutableStateFlow<CameraHost?>(null)
    val cover = MutableStateFlow<ScreenCover?>(null)

    val toasts = Toasts()

    val saves = MutableStateFlow<List<Save>>(emptyList())

    val firebaseReady: Boolean by lazy { FirebaseApp.getApps(this).isNotEmpty() }

    val settings by lazy { Settings(this) }
    val auth by lazy { AuthRepository(this) }
    val devices by lazy { DeviceRepository(this, settings, cameras) }
    val commands by lazy { CommandRepository() }
    val states by lazy { StateRepository() }
    val rtc by lazy { Rtc(this) }
    val cameras by lazy { CameraRepository() }
    val relay by lazy { RelayRepository(settings) }
    val tvs by lazy { TvRepository(this) }
}

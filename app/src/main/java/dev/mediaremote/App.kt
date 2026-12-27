package dev.mediaremote

import android.app.Application
import com.google.firebase.FirebaseApp
import dev.mediaremote.data.AuthRepository
import dev.mediaremote.data.CommandRepository
import dev.mediaremote.data.DeviceRepository
import dev.mediaremote.data.Settings
import dev.mediaremote.data.StateRepository
import dev.mediaremote.tv.TvRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val firebaseReady: Boolean by lazy { FirebaseApp.getApps(this).isNotEmpty() }

    val settings by lazy { Settings(this) }
    val auth by lazy { AuthRepository(this) }
    val devices by lazy { DeviceRepository(this, settings) }
    val commands by lazy { CommandRepository() }
    val states by lazy { StateRepository() }
    val tvs by lazy { TvRepository(this) }
}

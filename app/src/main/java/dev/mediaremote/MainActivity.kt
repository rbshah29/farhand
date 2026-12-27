package dev.mediaremote

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mediaremote.ui.MediaRemoteApp

class MainActivity : ComponentActivity() {
    var onVolumeKey: ((steps: Int) -> Unit)? = null

    private var openRemote by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openRemote = intent.opensRemote()
        setContent {
            MediaRemoteApp(application as App, openRemote = openRemote, onRemoteOpened = { openRemote = false })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.opensRemote()) openRemote = true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val handler = onVolumeKey
        if (handler == null || keyCode !in VOLUME_STEPS) return super.onKeyDown(keyCode, event)
        handler(VOLUME_STEPS.getValue(keyCode))
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        (onVolumeKey != null && keyCode in VOLUME_STEPS) || super.onKeyUp(keyCode, event)

    private fun Intent.opensRemote() = action == ACTION_OPEN_REMOTE || action == ACTION_TILE_PREFERENCES

    companion object {
        private val VOLUME_STEPS = mapOf(KeyEvent.KEYCODE_VOLUME_UP to 1, KeyEvent.KEYCODE_VOLUME_DOWN to -1)
        private const val ACTION_OPEN_REMOTE = "dev.mediaremote.OPEN_REMOTE"
        private const val ACTION_TILE_PREFERENCES = "android.service.quicksettings.action.QS_TILE_PREFERENCES"

        fun openRemoteIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_REMOTE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

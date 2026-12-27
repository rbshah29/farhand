package dev.mediaremote.service

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import android.widget.Toast
import com.google.firebase.firestore.FirebaseFirestoreException
import dev.mediaremote.App
import dev.mediaremote.MainActivity
import dev.mediaremote.data.CommandType
import dev.mediaremote.remote.RemoteSummary
import dev.mediaremote.remote.control
import dev.mediaremote.remote.observeRemote
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class RemoteTile : TileService() {
    private val app get() = application as App
    private var watching: Job? = null

    override fun onStartListening() {
        watching?.cancel()
        watching = app.scope.launch {
            val (uid, deviceId) = target() ?: return@launch show(null)
            try {
                app.observeRemote(uid, deviceId).collect { show(it.summary) }
            } catch (e: FirebaseFirestoreException) {
                Log.w("RemoteTile", "Could not load the device", e)
                show(null)
            }
        }
    }

    override fun onStopListening() {
        watching?.cancel()
        watching = null
    }

    override fun onDestroy() {
        watching?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        val app = this.app
        app.scope.launch {
            val (uid, deviceId) = target() ?: return@launch openApp()
            val error = app.control(uid, deviceId, CommandType.TOGGLE) ?: return@launch
            Toast.makeText(app, error, Toast.LENGTH_LONG).show()
        }
    }

    private suspend fun target(): Pair<String, String>? {
        val uid = (if (app.firebaseReady) app.auth.uid else null) ?: return null
        return app.settings.remoteDevice.first()?.let { uid to it }
    }

    private fun show(summary: RemoteSummary?) {
        val tile = qsTile ?: return
        tile.label = if (summary == null || summary.title.isEmpty()) "Farhand" else summary.title
        tile.subtitle = summary?.subtitle ?: "Choose a device"
        tile.state = if (summary?.isPlaying == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(MainActivity.openRemoteIntent(this))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

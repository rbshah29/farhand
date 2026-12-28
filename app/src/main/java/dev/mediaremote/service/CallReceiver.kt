package dev.mediaremote.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log
import com.google.firebase.FirebaseException
import dev.mediaremote.App
import dev.mediaremote.data.CommandType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        val app = context.applicationContext as App
        val result = goAsync()
        app.scope.launch {
            try {
                withTimeoutOrNull(TIME_LIMIT_MS) {
                    lock.withLock { app.onCall(inCall = state != TelephonyManager.EXTRA_STATE_IDLE) }
                }
            } catch (e: FirebaseException) {
                Log.w("CallReceiver", "Could not reach the other device", e)
            } finally {
                result.finish()
            }
        }
    }

    private suspend fun App.onCall(inCall: Boolean) {
        val uid = (if (firebaseReady) auth.uid else null) ?: return
        val held = settings.heldDevice.first()
        if (inCall == (held != null)) return
        val target = held ?: settings.callDevice.first() ?: return
        settings.setHeldDevice(if (inCall) target else null)
        commands.send(uid, target, settings.deviceId(), if (inCall) CommandType.HOLD else CommandType.RELEASE)
    }

    private companion object {
        const val TIME_LIMIT_MS = 8_000L
        val lock = Mutex()
    }
}

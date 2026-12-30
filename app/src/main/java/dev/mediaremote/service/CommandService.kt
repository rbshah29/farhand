package dev.mediaremote.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.FirebaseFirestoreException
import dev.mediaremote.App
import dev.mediaremote.FindActivity
import dev.mediaremote.MainActivity
import dev.mediaremote.R
import dev.mediaremote.data.Command
import dev.mediaremote.data.HEARTBEAT_MS
import dev.mediaremote.data.UNSUPPORTED_COMMAND
import dev.mediaremote.data.isExpired
import dev.mediaremote.executor.CommandException
import dev.mediaremote.executor.CommandExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch

class CommandService : Service() {
    private val app get() = application as App
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val changes = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val executor by lazy { CommandExecutor(this, scope, ::onStateChanged) }
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "farhand:commands")
            .apply { setReferenceCounted(false) }
    }
    private var work: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                },
            )
        } catch (e: IllegalStateException) {
            if (!isStartRefusal(e)) throw e
            Log.w(TAG, "Foreground start refused", e)
            stopSelf()
            return START_NOT_STICKY
        }
        executor.start()
        if (intent?.action == ACTION_STOP_RINGING) executor.stopRinging()
        if (work == null) work = scope.launch { watchUser() }
        return START_STICKY
    }

    override fun onDestroy() {
        executor.stop()
        scope.cancel()
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        wakeLock.release()
        super.onDestroy()
    }

    private fun onStateChanged() {
        changes.tryEmit(Unit)
        val message = if (executor.isRinging) executor.ringMessage else null
        if (message == app.ringing.value) return
        app.ringing.value = message
        val manager = getSystemService(NotificationManager::class.java)
        if (message == null) manager.cancel(FIND_NOTIFICATION_ID) else manager.notify(FIND_NOTIFICATION_ID, findAlert(message))
    }

    private suspend fun watchUser() {
        app.auth.user.collectLatest { user ->
            if (user == null) stopSelf() else serve(user.uid)
        }
    }

    @OptIn(FlowPreview::class)
    private suspend fun serve(uid: String): Unit = coroutineScope {
        val deviceId = app.settings.deviceId()
        app.devices.register(uid)

        launch {
            while (true) {
                app.devices.setPresence(uid, online = true)
                executor.start()
                delay(HEARTBEAT_MS)
            }
        }
        launch {
            app.settings.stayAwake.collectLatest { stayAwake ->
                if (!stayAwake) wakeLock.release()
                while (stayAwake) {
                    wakeLock.acquire(2 * HEARTBEAT_MS)
                    delay(HEARTBEAT_MS)
                }
            }
        }
        launch { app.devices.removeLeftovers(uid) }
        launch { app.relay.keepFresh(uid) }
        launch {
            try {
                app.commands.deleteOld(uid, deviceId)
            } catch (e: FirebaseFirestoreException) {
                Log.w(TAG, "Old commands not deleted; will try again on next start", e)
            }
        }
        launch {
            changes.tryEmit(Unit)
            var sentArtwork: String? = null
            val icons = mutableMapOf<String, ByteArray?>()
            changes.debounce(400).collect {
                val artwork = executor.artwork()
                if (artwork != null && artwork.key != sentArtwork) {
                    app.states.publishArtwork(uid, deviceId, artwork)
                    sentArtwork = artwork.key
                }
                val state = executor.state()
                val newApps = state.apps.map { it.packageName }.filter { it !in icons }
                if (newApps.isNotEmpty()) {
                    newApps.forEach { icons[it] = executor.icon(it) }
                    app.states.publishIcons(
                        uid, deviceId, icons.mapNotNull { (app, icon) -> icon?.let { app to it } }.toMap(),
                    )
                }
                app.states.publish(uid, deviceId, state)
            }
        }
        launch {
            app.commands.incoming(uid, deviceId)
                .retryWhen { cause, _ ->
                    Log.w(TAG, "Command listener failed, retrying", cause)
                    delay(10_000)
                    true
                }
                .collect { batch -> batch.forEach { execute(uid, deviceId, it) } }
        }
    }

    private suspend fun execute(uid: String, deviceId: String, command: Command) {
        val error = try {
            val type = command.type ?: throw CommandException(UNSUPPORTED_COMMAND)
            if (isExpired(command.createdAtMs, System.currentTimeMillis())) {
                throw CommandException("Arrived too late, so it was skipped")
            }
            executor.execute(type, command.payload)
            null
        } catch (e: CommandException) {
            e.message
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Log.w(TAG, "Command ${command.id} failed", e)
            "The device could not run the command"
        }
        app.commands.finish(uid, deviceId, command.id, error)
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Remote control", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle("This device can be controlled")
            .setContentText("Your other signed-in devices can control media here")
            .setContentIntent(open)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun findAlert(message: String): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(FIND_CHANNEL_ID, "Find device", NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) },
        )
        val show = PendingIntent.getActivity(
            this, 0,
            Intent(this, FindActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(this, 0, stopRingingIntent(this), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, FIND_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_volume_up)
            .setContentTitle("Ringing so you can find this device")
            .setContentText(message.ifEmpty { "Tap Stop to silence it" })
            .setContentIntent(show)
            .setFullScreenIntent(show, true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .addAction(R.drawable.ic_volume_off, "Stop", stop)
            .build()
    }

    companion object {
        private const val TAG = "CommandService"
        private const val CHANNEL_ID = "remote_control"
        private const val NOTIFICATION_ID = 1
        private const val FIND_CHANNEL_ID = "find_device"
        private const val FIND_NOTIFICATION_ID = 5
        private const val ACTION_STOP_RINGING = "dev.mediaremote.STOP_RINGING"

        fun stopRingingIntent(context: Context): Intent =
            Intent(context, CommandService::class.java).setAction(ACTION_STOP_RINGING)

        private fun isStartRefusal(e: IllegalStateException): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException

        suspend fun startIfEnabled(app: App) {
            if (!app.firebaseReady || app.auth.uid == null || !app.settings.controllable.first()) return
            if (app.settings.role.first()?.controlled == false) return
            try {
                ContextCompat.startForegroundService(app, Intent(app, CommandService::class.java))
            } catch (e: IllegalStateException) {
                if (!isStartRefusal(e)) throw e
                Log.w(TAG, "Background start refused", e)
            }
        }

        suspend fun stop(context: Context, uid: String?) {
            val app = context.applicationContext as App
            app.stopService(Intent(app, CommandService::class.java))
            if (uid != null) {
                app.devices.setPresence(uid, online = false)
                app.states.clear(uid, app.settings.deviceId())
            }
        }
    }
}

package dev.mediaremote.service

import android.annotation.SuppressLint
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
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.mediaremote.App
import dev.mediaremote.MainActivity
import dev.mediaremote.R
import dev.mediaremote.camera.CameraEvent
import dev.mediaremote.camera.CameraStatus
import dev.mediaremote.camera.CameraWatch
import dev.mediaremote.data.Battery
import dev.mediaremote.data.BatteryEvent
import dev.mediaremote.data.BatteryWatch
import dev.mediaremote.data.HEARTBEAT_MS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch

class WatchService : Service() {
    private val app get() = application as App
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "farhand:watch")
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
            Log.w(TAG, "Foreground start refused", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (work == null) work = scope.launch { run() }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock.release()
        super.onDestroy()
    }

    private suspend fun run(): Unit = coroutineScope {
        launch {
            while (true) {
                wakeLock.acquire(2 * HEARTBEAT_MS)
                delay(HEARTBEAT_MS)
            }
        }
        combine(app.auth.user, app.settings.watchedCameras, app.settings.watchedBatteries) { user, cameras, batteries ->
            Triple(user?.uid, cameras, batteries)
        }.collectLatest { (uid, cameras, batteries) ->
            if (uid == null || (cameras.isEmpty() && batteries.isEmpty())) return@collectLatest stopSelf()
            coroutineScope {
                cameras.forEach { launch { watch(uid, it) } }
                batteries.forEach { id ->
                    launch { watchBattery(uid, id, app.states.observe(uid, id).map { it.battery }) }
                    launch { watchBattery(uid, id, app.cameras.observeBattery(uid, id)) }
                }
            }
        }
    }

    private suspend fun watch(uid: String, deviceId: String) {
        val watch = CameraWatch()
        val ticks = flow {
            while (true) {
                emit(Unit)
                delay(HEARTBEAT_MS)
            }
        }
        val status = app.cameras.observe(uid, deviceId).retrying()
        combine(status, name(uid, deviceId, "Camera"), ticks) { current, label, _ -> current to label }.collect { (current, label) ->
            watch.update(current, System.currentTimeMillis()).forEach { alert(deviceId, label, it, current) }
        }
    }

    private suspend fun watchBattery(uid: String, deviceId: String, battery: Flow<Battery?>) {
        val watch = BatteryWatch()
        combine(battery.retrying().filterNotNull().distinctUntilChanged(), name(uid, deviceId, "Your device"), ::Pair)
            .collect { (current, label) ->
                watch.update(current)?.let { alert(deviceId, label, it, current) }
            }
    }

    private fun name(uid: String, deviceId: String, fallback: String): Flow<String> = app.devices.observe(uid)
        .map { list -> list.firstOrNull { it.id == deviceId }?.name ?: fallback }
        .catch { emit(fallback) }
        .distinctUntilChanged()

    private fun <T> Flow<T>.retrying(): Flow<T> = retryWhen { cause, _ ->
        Log.w(TAG, "Listener failed, retrying", cause)
        delay(RETRY_MS)
        true
    }

    @SuppressLint("MissingPermission")
    private fun alert(deviceId: String, name: String, event: BatteryEvent, battery: Battery) {
        val manager = NotificationManagerCompat.from(this)
        if (event == BatteryEvent.FINE) return manager.cancel(deviceId, BATTERY_ID)
        if (!manager.areNotificationsEnabled()) return
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(BATTERY_CHANNEL_ID, "Battery alerts", NotificationManager.IMPORTANCE_HIGH),
        )
        val low = event == BatteryEvent.LOW
        val title = if (low) "$name is at ${battery.percent}%" else "$name is fully charged"
        val open = app.toasts.onScreen
        if (open) app.toasts.show(title, key = "battery:$deviceId", icon = R.drawable.ic_battery)
        manager.notify(
            deviceId, BATTERY_ID,
            NotificationCompat.Builder(this, BATTERY_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_battery)
                .setContentTitle(title)
                .setSilent(open)
                .setContentText(if (low) "Plug it in soon" else "You can unplug it")
                .setContentIntent(
                    PendingIntent.getActivity(
                        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build(),
        )
    }

    @SuppressLint("MissingPermission")
    private fun alert(deviceId: String, name: String, event: CameraEvent, status: CameraStatus) {
        val manager = NotificationManagerCompat.from(this)
        if (event == CameraEvent.BACK) return manager.cancel(deviceId, STATUS_ID)
        if (!manager.areNotificationsEnabled()) return
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "Camera alerts", NotificationManager.IMPORTANCE_HIGH),
        )
        val motion = event == CameraEvent.MOTION
        val title = when (event) {
            CameraEvent.MOTION -> "Movement on $name"
            CameraEvent.TURNED_OFF -> "$name's camera was turned off"
            else -> "Lost contact with $name's camera"
        }
        if (app.toasts.onScreen) app.toasts.show(title, key = "camera:$deviceId", icon = R.drawable.ic_camera)
        manager.notify(
            deviceId, if (motion) MOTION_ID else STATUS_ID,
            NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_camera)
                .setContentTitle(title)
                .setContentText(if (motion) "Tap to watch" else "You won't get movement alerts until it is back")
                .setWhen(status.motionAtMs?.takeIf { motion } ?: System.currentTimeMillis())
                .setShowWhen(true)
                .setContentIntent(MainActivity.openCameraIntent(this, deviceId))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build(),
        )
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Waiting for alerts", NotificationManager.IMPORTANCE_MIN),
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_camera)
            .setContentTitle("Waiting for alerts")
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "WatchService"
        private const val CHANNEL_ID = "camera_watch"
        private const val ALERT_CHANNEL_ID = "camera_alerts"
        private const val NOTIFICATION_ID = 7
        private const val MOTION_ID = 8
        private const val STATUS_ID = 9
        private const val BATTERY_CHANNEL_ID = "battery_alerts"
        private const val BATTERY_ID = 11
        private const val RETRY_MS = 10_000L

        suspend fun startIfNeeded(app: App) {
            if (!app.firebaseReady || app.auth.uid == null) return
            if (app.settings.watchedCameras.first().isEmpty() && app.settings.watchedBatteries.first().isEmpty()) return
            try {
                ContextCompat.startForegroundService(app, Intent(app, WatchService::class.java))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Background start refused", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WatchService::class.java))
        }
    }
}

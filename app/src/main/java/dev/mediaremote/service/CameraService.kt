package dev.mediaremote.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.FirebaseFirestoreException
import dev.mediaremote.App
import dev.mediaremote.BlackActivity
import dev.mediaremote.MainActivity
import dev.mediaremote.R
import dev.mediaremote.camera.CAMERA_BEAT_MS
import dev.mediaremote.camera.Call
import dev.mediaremote.camera.CameraHost
import dev.mediaremote.camera.CameraSwitch
import dev.mediaremote.camera.Peer
import dev.mediaremote.data.isExpired
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import java.io.IOException

class CameraService : Service() {
    private val app get() = application as App
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val filming = MutableStateFlow(false)
    private val blackProblem = MutableStateFlow<String?>(null)
    private var turnedOffRemotely = false
    private val lastRequests = mutableMapOf<CameraSwitch, Long>()
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "farhand:camera")
            .apply { setReferenceCounted(false) }
    }
    private var work: Job? = null
    private var publishGone: (() -> Unit)? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TURN_OFF -> {
                filming.value = false
                if (work == null) stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISALLOW -> {
                app.scope.launch { app.settings.setCameraRemote(false) }
                if (work == null) stopSelf()
                return START_NOT_STICKY
            }
        }
        val sound = granted(Manifest.permission.RECORD_AUDIO)
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(filming.value), serviceType(sound))
        } catch (e: IllegalStateException) {
            Log.w(TAG, "The camera can only be started from the app", e)
            askToReopen()
            stopSelf()
            return START_NOT_STICKY
        } catch (e: SecurityException) {
            Log.w(TAG, "The camera is not allowed right now", e)
            askToReopen()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_TURN_ON) filming.value = true
        getSystemService(NotificationManager::class.java).cancel(REOPEN_ID)
        if (work == null) work = scope.launch { run() }
        return START_STICKY
    }

    override fun onDestroy() {
        publishGone?.invoke()
        scope.cancel()
        wakeLock.release()
        super.onDestroy()
    }

    private suspend fun run(): Unit = coroutineScope {
        val uid = app.auth.uid ?: return@coroutineScope stopSelf()
        val deviceId = app.settings.deviceId()
        publishGone = {
            app.cameras.publishReady(uid, deviceId, ready = false)
            if (filming.value) app.cameras.publishOff(uid, deviceId, byRemote = false)
        }
        launch {
            while (true) {
                wakeLock.acquire(2 * CAMERA_BEAT_MS)
                delay(CAMERA_BEAT_MS)
                app.cameras.beat(uid, deviceId)
            }
        }
        launch { app.auth.user.collect { if (it == null) stopSelf() } }
        launch {
            app.settings.cameraRemote.collectLatest { allowed ->
                app.cameras.publishReady(uid, deviceId, allowed)
                if (!allowed) return@collectLatest
                obey(uid, deviceId, CameraSwitch.POWER) { on ->
                    turnedOffRemotely = !on
                    filming.value = on
                }
            }
        }
        launch {
            combine(filming, app.settings.cameraRemote) { on, allowed -> on || allowed }.collect { if (!it) stopSelf() }
        }
        filming.collectLatest { on ->
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(on))
            if (on) film(uid, deviceId) else app.cameras.publishOff(uid, deviceId, turnedOffRemotely)
            turnedOffRemotely = false
        }
    }

    private suspend fun obey(uid: String, deviceId: String, what: CameraSwitch, act: (Boolean) -> Unit) {
        app.cameras.requests(uid, deviceId, what).retryWhen { cause, _ -> retry(cause) }.collect { request ->
            if (request == null || request.atMs <= (lastRequests[what] ?: 0)) return@collect
            lastRequests[what] = request.atMs
            if (!isExpired(request.atMs, System.currentTimeMillis())) act(request.on)
        }
    }

    private suspend fun film(uid: String, deviceId: String) {
        val host = CameraHost(
            context = app,
            rtc = app.rtc,
            front = app.settings.cameraFront.first(),
            canHear = granted(Manifest.permission.RECORD_AUDIO),
            sound = app.settings.cameraSound.first(),
        ) { app.cameras.motion(uid, deviceId) }
        blackProblem.value = null
        app.camera.value = host
        try {
            host.start()
            coroutineScope {
                launch {
                    combine(host.front, host.sound, host.problem, ::Triple).collect { (front, sound, problem) ->
                        app.cameras.publishOn(uid, deviceId, front, sound, host.canHear, problem)
                    }
                }
                launch { obey(uid, deviceId, CameraSwitch.RECORD, host::record) }
                launch { obey(uid, deviceId, CameraSwitch.FRONT, host::show) }
                launch { obey(uid, deviceId, CameraSwitch.SOUND, host::hear) }
                launch { obey(uid, deviceId, CameraSwitch.BLACK_SCREEN, ::blackOut) }
                launch {
                    combine(app.blackScreen, blackProblem) { on, problem -> on to problem }
                        .collect { (on, problem) -> app.cameras.publishBlackScreen(uid, deviceId, on, problem) }
                }
                launch { host.sound.drop(1).collect { app.settings.setCameraSound(it) } }
                launch { host.recording.collectLatest { if (it) host.recorder.run() } }
                launch {
                    combine(host.recording, host.recorder.problem) { on, problem -> on to problem }
                        .collect { (on, problem) -> app.cameras.publishRecording(uid, deviceId, on, problem) }
                }
                launch { host.front.collect { app.settings.setCameraFront(it) } }
                launch {
                    host.problem.collectLatest { problem ->
                        while (problem != null) {
                            delay(RESTART_MS)
                            host.start()
                        }
                    }
                }
                val viewers = mutableMapOf<String, Job>()
                app.cameras.calls(uid, deviceId).retryWhen { cause, _ -> retry(cause) }.collect { calls ->
                    val open = calls.map { it.id }.toSet()
                    viewers.keys.filter { it !in open }.forEach { viewers.remove(it)?.cancel() }
                    for (call in calls) {
                        if (call.id in viewers) continue
                        val stale = call.answered || isExpired(call.createdAtMs, System.currentTimeMillis())
                        if (stale || viewers.size >= MAX_VIEWERS) {
                            app.cameras.hangUp(uid, deviceId, call.id)
                        } else {
                            viewers[call.id] = launch { serve(uid, deviceId, host, call) }
                        }
                    }
                }
            }
        } finally {
            app.camera.value = null
            host.close()
        }
    }

    private fun blackOut(on: Boolean) {
        blackProblem.value = when {
            !on -> null
            !getSystemService(PowerManager::class.java).isInteractive -> "The screen on that device is already off."
            !Settings.canDrawOverlays(this) ->
                "Allow this once on that device: Farhand → Camera → Allow black screen."
            else -> null
        }
        if (!on) app.blackScreen.value = false
        if (!on || blackProblem.value != null) return
        startActivity(Intent(this, BlackActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private suspend fun retry(cause: Throwable): Boolean {
        Log.w(TAG, "Listener failed, retrying", cause)
        delay(RESTART_MS)
        return cause is FirebaseFirestoreException
    }

    private suspend fun serve(uid: String, deviceId: String, host: CameraHost, call: Call) {
        var peer: Peer? = null
        try {
            peer = Peer(app.rtc.factory)
            app.cameras.answer(uid, deviceId, call.id, host.answer(peer, call.offer))
            peer.awaitLost()
        } catch (e: IOException) {
            Log.w(TAG, "Could not serve a viewer", e)
        } finally {
            peer?.close()
            app.cameras.hangUp(uid, deviceId, call.id)
        }
    }

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun serviceType(sound: Boolean): Int = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> 0
        sound -> ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
    }

    private fun askToReopen() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(REOPEN_CHANNEL_ID, "Camera stopped", NotificationManager.IMPORTANCE_HIGH),
        )
        manager.notify(
            REOPEN_ID,
            NotificationCompat.Builder(this, REOPEN_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_camera)
                .setContentTitle("Android stopped the camera")
                .setContentText("Tap so your other devices can turn it on again")
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build(),
        )
    }

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun notification(on: Boolean): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Camera", NotificationManager.IMPORTANCE_LOW),
        )
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, CameraService::class.java).setAction(if (on) ACTION_TURN_OFF else ACTION_DISALLOW),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_camera)
            .setContentTitle(if (on) "Camera is on" else "Camera is off, on standby")
            .setContentText(
                if (on) "Your other signed-in devices can watch" else "Your other signed-in devices can turn it on",
            )
            .setContentIntent(openApp())
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_close, if (on) "Turn off" else "Don't allow", stop)
            .build()
    }

    companion object {
        private const val TAG = "CameraService"
        private const val CHANNEL_ID = "camera"
        private const val NOTIFICATION_ID = 6
        private const val REOPEN_CHANNEL_ID = "camera_stopped"
        private const val REOPEN_ID = 10
        private const val ACTION_TURN_ON = "dev.mediaremote.CAMERA_ON"
        private const val ACTION_TURN_OFF = "dev.mediaremote.CAMERA_OFF"
        private const val ACTION_DISALLOW = "dev.mediaremote.CAMERA_DISALLOW"
        private const val RESTART_MS = 10_000L
        private const val MAX_VIEWERS = 3

        fun turnOn(context: Context) = ContextCompat.startForegroundService(context, intent(context, ACTION_TURN_ON))

        fun turnOff(context: Context) {
            context.startService(intent(context, ACTION_TURN_OFF))
        }

        suspend fun standByIfAllowed(app: App) {
            val allowed = app.firebaseReady && app.auth.uid != null && app.settings.cameraRemote.first()
            if (!allowed || app.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
            try {
                ContextCompat.startForegroundService(app, intent(app, null))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Background start refused", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(intent(context, null))
        }

        private fun intent(context: Context, action: String?) =
            Intent(context, CameraService::class.java).setAction(action)
    }
}

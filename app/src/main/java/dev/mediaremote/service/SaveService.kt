package dev.mediaremote.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.text.format.DateUtils
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.mediaremote.App
import dev.mediaremote.MainActivity
import dev.mediaremote.R
import dev.mediaremote.camera.NoRoomException
import dev.mediaremote.camera.Recording
import dev.mediaremote.camera.RecordingsClient
import dev.mediaremote.camera.Save
import dev.mediaremote.camera.SaveState
import dev.mediaremote.camera.SavedRecordings
import dev.mediaremote.camera.adding
import dev.mediaremote.camera.changing
import dev.mediaremote.camera.without
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.io.IOException

class SaveService : Service() {
    private val app get() = application as App
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "farhand:save")
            .apply { setReferenceCounted(false) }
    }
    private var work: Job? = null
    private var latestStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStart = startId
        if (intent?.action == ACTION_CANCEL) app.saves.value = emptyList()
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Foreground start refused", e)
            giveUp()
            return START_NOT_STICKY
        }
        if (work == null) work = scope.launch { run() }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) = giveUp()

    override fun onDestroy() {
        app.saves.update { list -> list.filterNot { it.isActive } }
        scope.cancel()
        wakeLock.release()
        super.onDestroy()
    }

    private fun giveUp() {
        app.saves.update { list -> list.map { if (it.isActive) it.copy(state = SaveState.FAILED) else it } }
        stopSelf()
    }

    private suspend fun run() {
        while (true) {
            val next = app.saves.value.firstOrNull { it.state == SaveState.WAITING } ?: break
            save(next)
        }
        work = null
        stopSelfResult(latestStart)
    }

    private suspend fun save(save: Save): Unit = coroutineScope {
        val uid = app.auth.uid ?: return@coroutineScope giveUp()
        app.saves.update { list -> list.changing(save) { it.copy(state = SaveState.SAVING) } }
        val client = RecordingsClient(app.rtc, app.cameras, app.relay, uid, save.deviceId, PATIENCE_MS)
        launch { client.run() }
        launch {
            while (true) {
                wakeLock.acquire(WAKE_MS)
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
                delay(PROGRESS_MS)
            }
        }
        val saving = launch { copy(client, save) }
        val cancelled = launch { app.saves.first { list -> list.none { it.isFor(save.deviceId, save.recording.id) } } }
        select {
            saving.onJoin {}
            cancelled.onJoin {}
        }
        coroutineContext.cancelChildren()
    }

    private suspend fun copy(client: RecordingsClient, save: Save) {
        val problem = try {
            SavedRecordings(this).save(
                save.recording,
                read = { from, length -> client.read(save.recording.id, from, length) },
                onWritten = { written -> app.saves.update { list -> list.changing(save) { it.copy(written = written) } } },
            )
            null
        } catch (e: NoRoomException) {
            Log.w(TAG, "No room for the recording", e)
            SaveState.NO_ROOM
        } catch (e: IOException) {
            Log.w(TAG, "Could not save the recording", e)
            SaveState.FAILED
        }
        val name = DateUtils.formatDateTime(this, save.recording.startedAtMs, DateUtils.FORMAT_SHOW_TIME)
        when (problem) {
            null -> app.toasts.done("Recording from $name saved to Downloads", icon = R.drawable.ic_save)
            SaveState.NO_ROOM -> app.toasts.problem("Not saved: storage on this device is almost full")
            else -> app.toasts.problem("Could not save the recording from $name")
        }
        app.saves.update { list ->
            if (problem == null) list.without(save) else list.changing(save) { it.copy(state = problem) }
        }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Saving recordings", NotificationManager.IMPORTANCE_LOW),
        )
        val active = app.saves.value.filter { it.isActive }
        val percent = active.firstOrNull { it.state == SaveState.SAVING }?.percent ?: 0
        val cancel = PendingIntent.getService(
            this, 0, Intent(this, SaveService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_save)
            .setContentTitle(if (active.size > 1) "Saving ${active.size} recordings" else "Saving a recording")
            .setProgress(100, percent, percent == 0)
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(R.drawable.ic_close, "Cancel", cancel)
            .build()
    }

    companion object {
        private const val TAG = "SaveService"
        private const val CHANNEL_ID = "saving"
        private const val NOTIFICATION_ID = 12
        private const val ACTION_CANCEL = "dev.mediaremote.SAVE_CANCEL"
        private const val PATIENCE_MS = 10 * 60_000L
        private const val PROGRESS_MS = 1_000L
        private const val WAKE_MS = 60_000L

        fun save(app: App, deviceId: String, recording: Recording) {
            app.saves.update { it.adding(Save(deviceId, recording)) }
            ContextCompat.startForegroundService(app, Intent(app, SaveService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SaveService::class.java))
        }
    }
}

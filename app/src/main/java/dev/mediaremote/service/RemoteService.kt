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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.FirebaseFirestoreException
import dev.mediaremote.App
import dev.mediaremote.MainActivity
import dev.mediaremote.R
import dev.mediaremote.data.Artwork
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.positionAt
import dev.mediaremote.remote.RemoteSnapshot
import dev.mediaremote.remote.RemoteSummary
import dev.mediaremote.remote.control
import dev.mediaremote.remote.observeRemote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch

class RemoteService : Service() {
    private class Cover(val key: String, val bitmap: Bitmap?)

    private val app get() = application as App
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private var summary = RemoteSummary("", "Connecting…", "", isPlaying = false, online = false)
    private var cover: Bitmap? = null
    private var playingApp: String? = null
    private var target: Pair<String, String>? = null
    private var work: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, TAG).apply {
            setExtras(MIRROR_EXTRAS)
            setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() = send(CommandType.PLAY)
                    override fun onPause() = send(CommandType.PAUSE)
                    override fun onSkipToNext() = send(CommandType.NEXT)
                    override fun onSkipToPrevious() = send(CommandType.PREVIOUS)
                    override fun onSeekTo(pos: Long) = send(CommandType.SEEK, mapOf("positionMs" to pos))
                    override fun onCustomAction(action: String, extras: Bundle?) {
                        if (action == ACTION_CLOSE) stopSelf()
                    }
                },
            )
            isActive = true
        }
    }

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
        when (intent?.action) {
            ACTION_CLOSE -> stopSelf()
            ACTION_TOGGLE -> send(if (summary.isPlaying) CommandType.PAUSE else CommandType.PLAY)
            ACTION_NEXT -> send(CommandType.NEXT)
            ACTION_PREVIOUS -> send(CommandType.PREVIOUS)
        }
        if (work == null) work = scope.launch { watch() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        session.release()
        super.onDestroy()
    }

    private suspend fun watch() {
        combine(app.auth.user, app.settings.remoteDevice) { user, device ->
            if (user == null || device == null) null else user.uid to device
        }.distinctUntilChanged().collectLatest {
            target = it
            if (it == null) {
                stopSelf()
                return@collectLatest
            }
            try {
                mirror(it.first, it.second)
            } catch (e: FirebaseFirestoreException) {
                Log.w(TAG, "Lost the controlled device", e)
                stopSelf()
            }
        }
    }

    private suspend fun mirror(uid: String, deviceId: String): Unit = coroutineScope {
        val remote = app.observeRemote(uid, deviceId).shareIn(this, SharingStarted.Lazily, replay = 1)
        val covers = app.states.observeArtwork(uid, deviceId)
            .map { it?.decode() }
            .flowOn(Dispatchers.Default)
            .onStart { emit(null) }
        launch {
            combine(remote, covers) { snapshot, art ->
                snapshot to art?.takeIf { it.key == snapshot.state.artworkKey }?.bitmap
            }.collect { (snapshot, art) -> show(snapshot, art) }
        }
        launch {
            remote.map { it.summary.isPlaying }.distinctUntilChanged().collectLatest { playing ->
                if (playing) return@collectLatest
                delay(IDLE_MS)
                stopSelf()
            }
        }
    }

    private fun show(snapshot: RemoteSnapshot, art: Bitmap?) {
        val playing = snapshot.state.nowPlaying
        val changed = snapshot.summary != summary || art !== cover
        summary = snapshot.summary
        cover = art
        playingApp = playing?.app
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, summary.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, summary.subtitle)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, playing?.durationMs?.takeIf { it > 0 } ?: -1)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .build(),
        )
        session.setPlaybackState(playbackState(playing))
        if (!changed) return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
        RemoteWidget.show(this, summary)
    }

    private fun playbackState(playing: NowPlaying?): PlaybackState {
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (playing != null && playing.options.canSeek && playing.durationMs > 0) {
            actions = actions or PlaybackState.ACTION_SEEK_TO
        }
        return PlaybackState.Builder()
            .setActions(actions)
            .setState(
                if (summary.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                playing?.positionAt(System.currentTimeMillis()) ?: 0,
                if (summary.isPlaying) playing?.speed ?: 1f else 0f,
                SystemClock.elapsedRealtime(),
            )
            .addCustomAction(ACTION_CLOSE, "Stop controlling", R.drawable.ic_close)
            .build()
    }

    private fun send(type: CommandType, payload: Map<String, Any> = emptyMap()) {
        val (uid, deviceId) = target ?: return
        val app = this.app
        val full = playingApp?.let { payload + ("app" to it) } ?: payload
        scope.launch {
            val error = app.control(uid, deviceId, type, full) ?: return@launch
            Toast.makeText(app, error, Toast.LENGTH_LONG).show()
        }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Controls for another device", NotificationManager.IMPORTANCE_LOW),
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(summary.title)
            .setContentText(summary.subtitle)
            .setLargeIcon(cover)
            .setContentIntent(MainActivity.openRemoteIntent(this))
            .setDeleteIntent(serviceIntent(ACTION_CLOSE))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(action(R.drawable.ic_previous, "Previous", ACTION_PREVIOUS))
            .addAction(
                if (summary.isPlaying) {
                    action(R.drawable.ic_pause, "Pause", ACTION_TOGGLE)
                } else {
                    action(R.drawable.ic_play, "Play", ACTION_TOGGLE)
                },
            )
            .addAction(action(R.drawable.ic_next, "Next", ACTION_NEXT))
            .addAction(action(R.drawable.ic_close, "Stop controlling", ACTION_CLOSE))
            .setStyle(
                Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2),
            )
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()
    }

    private fun action(@DrawableRes icon: Int, label: String, action: String): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(this, icon), label, serviceIntent(action)).build()

    private fun serviceIntent(action: String): PendingIntent = PendingIntent.getService(
        this, 0, Intent(this, RemoteService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun Artwork.decode() = Cover(key, BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size))

    companion object {
        private const val MIRROR_KEY = "dev.mediaremote.MIRROR"
        val MIRROR_EXTRAS = Bundle().apply { putBoolean(MIRROR_KEY, true) }

        fun isMirror(controller: MediaController): Boolean = controller.extras?.getBoolean(MIRROR_KEY) == true

        private const val TAG = "RemoteService"
        private const val CHANNEL_ID = "remote_player"
        private const val NOTIFICATION_ID = 2
        private const val IDLE_MS = 15 * 60_000L
        private const val ACTION_CLOSE = "dev.mediaremote.remote.CLOSE"
        private const val ACTION_TOGGLE = "dev.mediaremote.remote.TOGGLE"
        private const val ACTION_NEXT = "dev.mediaremote.remote.NEXT"
        private const val ACTION_PREVIOUS = "dev.mediaremote.remote.PREVIOUS"

        private fun isStartRefusal(e: IllegalStateException): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, RemoteService::class.java))
            } catch (e: IllegalStateException) {
                if (!isStartRefusal(e)) throw e
                Log.w(TAG, "Background start refused", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RemoteService::class.java))
        }
    }
}

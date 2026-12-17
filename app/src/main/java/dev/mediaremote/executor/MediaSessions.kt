package dev.mediaremote.executor

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.mediaremote.data.CommandType
import dev.mediaremote.data.NowPlaying
import dev.mediaremote.data.extrapolatePosition
import dev.mediaremote.service.MediaListener

class MediaSessions(context: Context, private val onChanged: () -> Unit) {
    var artworkStale = true
        private set

    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, MediaListener::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var controllers: List<MediaController> = emptyList()
    private var started = false

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = onChanged()
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            artworkStale = true
            onChanged()
        }
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { track(it.orEmpty()) }

    fun start(): Boolean {
        if (started) return true
        return try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
            started = true
            track(manager.getActiveSessions(listener))
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun stop() {
        if (started) manager.removeOnActiveSessionsChangedListener(sessionsListener)
        started = false
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = emptyList()
    }

    fun nowPlaying(): NowPlaying? {
        val controller = pick(null) ?: return null
        val metadata = controller.metadata
        val state = controller.playbackState
        return NowPlaying(
            app = controller.packageName,
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty(),
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty(),
            isPlaying = isPlaying(controller),
            positionMs = position(controller),
            durationMs = duration(controller),
            speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            updatedAtMs = null,
        )
    }

    fun takeArtwork(): Bitmap? {
        artworkStale = false
        val metadata = pick(null)?.metadata ?: return null
        return metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    }

    fun pauseAll() {
        controllers.filter(::isPlaying).forEach { it.transportControls.pause() }
    }

    fun run(type: CommandType, payload: Map<String, Any?>) {
        if (!start()) throw CommandException("Notification access is not granted on this device")
        val controller = pick(payload["app"] as? String)
            ?: throw CommandException("Nothing is playing on this device")
        val controls = controller.transportControls
        when (type) {
            CommandType.PLAY -> controls.play()
            CommandType.PAUSE -> controls.pause()
            CommandType.NEXT -> controls.skipToNext()
            CommandType.PREVIOUS -> controls.skipToPrevious()
            CommandType.SEEK -> {
                val delta = (payload["seekMs"] as? Number)?.toLong()
                    ?: throw CommandException("Seek needs a seekMs value")
                val duration = duration(controller)
                val target = (position(controller) + delta).coerceAtLeast(0)
                controls.seekTo(if (duration > 0) target.coerceAtMost(duration) else target)
            }
            else -> throw CommandException("Not a media command: ${type.wire}")
        }
    }

    private fun track(updated: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = updated
        controllers.forEach { it.registerCallback(callback, handler) }
        onChanged()
    }

    private fun pick(packageName: String?): MediaController? =
        if (packageName != null) {
            controllers.firstOrNull { it.packageName == packageName }
        } else {
            controllers.firstOrNull(::isPlaying) ?: controllers.firstOrNull()
        }

    private fun isPlaying(controller: MediaController): Boolean = when (controller.playbackState?.state) {
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> true
        else -> false
    }

    private fun duration(controller: MediaController): Long =
        controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0

    private fun position(controller: MediaController): Long {
        val state = controller.playbackState ?: return 0
        return extrapolatePosition(
            positionMs = state.position.coerceAtLeast(0),
            durationMs = duration(controller),
            isPlaying = state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0,
            speed = state.playbackSpeed,
            elapsedMs = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime,
        )
    }
}

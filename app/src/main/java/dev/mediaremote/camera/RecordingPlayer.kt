package dev.mediaremote.camera

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class PlayerState(
    val ready: Boolean = false,
    val playing: Boolean = false,
    val failed: Boolean = false,
    val durationMs: Long = 0,
    val aspect: Float = 9f / 16f,
)

class RecordingPlayer(private val video: RemoteVideo, startAtMs: Long) {
    private val stateFlow = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = stateFlow
    private var seekingTo: Long? = null
    private var surface: Surface? = null
    private var released = false

    private val player = MediaPlayer().apply {
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build(),
        )
        setOnVideoSizeChangedListener { _, width, height ->
            if (width > 0 && height > 0) stateFlow.value = stateFlow.value.copy(aspect = width.toFloat() / height)
        }
        setOnPreparedListener {
            stateFlow.value = stateFlow.value.copy(ready = true, durationMs = it.duration.toLong())
            if (startAtMs > 0) seekTo(startAtMs)
            play(true)
        }
        setOnSeekCompleteListener { seekingTo = null }
        setOnCompletionListener { stateFlow.value = stateFlow.value.copy(playing = false) }
        setOnErrorListener { _, _, _ ->
            stateFlow.value = stateFlow.value.copy(ready = false, playing = false, failed = true)
            true
        }
        setDataSource(video)
        prepareAsync()
    }

    val positionMs: Long
        get() = seekingTo ?: if (stateFlow.value.ready) player.currentPosition.toLong() else 0

    fun show(next: Surface) {
        if (released) return next.release()
        player.setSurface(next)
        surface?.release()
        surface = next
    }

    fun play(on: Boolean) {
        if (!stateFlow.value.ready) return
        if (on) player.start() else player.pause()
        stateFlow.value = stateFlow.value.copy(playing = on)
    }

    fun seekTo(positionMs: Long) {
        if (!stateFlow.value.ready) return
        seekingTo = positionMs
        player.seekTo(positionMs, MediaPlayer.SEEK_CLOSEST_SYNC)
    }

    fun release() {
        released = true
        stateFlow.value = stateFlow.value.copy(ready = false, playing = false)
        video.close()
        player.release()
        surface?.release()
    }
}

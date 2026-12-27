package dev.mediaremote.executor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import dev.mediaremote.data.Volume

class VolumeController(private val context: Context, private val onChanged: () -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onChanged()
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction("android.media.VOLUME_CHANGED_ACTION")
            addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        registered = true
    }

    fun stop() {
        if (registered) context.unregisterReceiver(receiver)
        registered = false
    }

    fun current() = Volume(
        level = audio.getStreamVolume(AudioManager.STREAM_MUSIC),
        max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
        muted = audio.isStreamMute(AudioManager.STREAM_MUSIC),
    )

    fun setLevel(level: Int) {
        requireAdjustable()
        if (level > 0) adjust(AudioManager.ADJUST_UNMUTE)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, level.coerceIn(0, max), 0)
        onChanged()
    }

    fun step(steps: Int) {
        requireAdjustable()
        if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
            if (steps < 0) return
            adjust(AudioManager.ADJUST_UNMUTE)
        }
        setLevel(audio.getStreamVolume(AudioManager.STREAM_MUSIC) + steps)
    }

    fun setMuted(muted: Boolean) {
        requireAdjustable()
        adjust(if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE)
        onChanged()
    }

    private fun adjust(direction: Int) = audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)

    private fun requireAdjustable() {
        if (audio.isVolumeFixed) throw CommandException("This device has a fixed volume")
    }
}

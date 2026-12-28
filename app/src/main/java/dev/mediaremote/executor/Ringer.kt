package dev.mediaremote.executor

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

class Ringer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val torch = Torch(context, scope)
    private var stopSound: (() -> Unit)? = null
    private var previousVolume = 0
    private var timeout: Job? = null

    val isRinging: Boolean get() = stopSound != null
    val canFlash: Boolean get() = torch.available
    var message = ""
        private set

    fun start(flash: Boolean, text: String) {
        message = text.trim().take(MAX_MESSAGE_LENGTH)
        if (flash) torch.start() else torch.stop()
        if (isRinging) {
            onChanged()
            return
        }
        previousVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        setAlarmVolume(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM))
        stopSound = playRingtone() ?: playTone()
        timeout = scope.launch {
            delay(RING_MS)
            stop()
        }
        onChanged()
    }

    fun stop() {
        val silence = stopSound ?: return
        stopSound = null
        timeout?.cancel()
        torch.stop()
        message = ""
        silence()
        setAlarmVolume(previousVolume)
        onChanged()
    }

    private fun setAlarmVolume(level: Int) {
        try {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, level, 0)
        } catch (e: SecurityException) {
            Log.w(TAG, "Alarm volume is locked by Do Not Disturb", e)
        }
    }

    private fun playRingtone(): (() -> Unit)? {
        val types = listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION)
        for (uri in types.mapNotNull { RingtoneManager.getActualDefaultRingtoneUri(context, it) }) {
            val player = MediaPlayer()
            try {
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                player.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
                player.setDataSource(context, uri)
                player.isLooping = true
                player.prepare()
                player.start()
                return player::release
            } catch (e: IOException) {
                Log.w(TAG, "Cannot play $uri", e)
            } catch (e: SecurityException) {
                Log.w(TAG, "Cannot read $uri", e)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Cannot play $uri", e)
            }
            player.release()
        }
        return null
    }

    private fun playTone(): () -> Unit {
        val tone = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
        tone.startTone(ToneGenerator.TONE_SUP_RINGTONE, RING_MS.toInt())
        return tone::release
    }

    private companion object {
        const val TAG = "Ringer"
        const val RING_MS = 60_000L
        const val MAX_MESSAGE_LENGTH = 120
    }
}

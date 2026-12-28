package dev.mediaremote.executor

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

class Speaker(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()
    private var engine: TextToSpeech? = null

    suspend fun say(text: String) {
        if (text.isBlank()) throw CommandException("There is nothing to say")
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
            throw CommandException("The volume on this device is at 0, so nobody would hear it")
        }
        val voice = engine ?: connect().also { engine = it }
        audio.requestAudioFocus(focus)
        val queued = voice.speak(text.take(MAX_LENGTH), TextToSpeech.QUEUE_FLUSH, null, "message")
        if (queued != TextToSpeech.SUCCESS) {
            stop()
            throw CommandException("This device could not speak the message")
        }
    }

    fun stop() {
        engine?.shutdown()
        engine = null
        audio.abandonAudioFocusRequest(focus)
    }

    private suspend fun connect(): TextToSpeech {
        val ready = CompletableDeferred<Int>()
        val voice = TextToSpeech(context) { ready.complete(it) }
        if (withTimeoutOrNull(START_TIMEOUT_MS) { ready.await() } != TextToSpeech.SUCCESS) {
            voice.shutdown()
            throw CommandException("This device has no working text-to-speech voice")
        }
        voice.setAudioAttributes(attributes)
        voice.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) = finished()
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) = finished()
                override fun onError(id: String?, code: Int) = finished()
            },
        )
        return voice
    }

    private fun finished() {
        handler.post { if (engine?.isSpeaking != true) audio.abandonAudioFocusRequest(focus) }
    }

    private companion object {
        const val MAX_LENGTH = 300
        const val START_TIMEOUT_MS = 5_000L
    }
}

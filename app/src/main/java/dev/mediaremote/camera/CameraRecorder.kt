package dev.mediaremote.camera

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.Size
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.io.FileDescriptor
import java.io.IOException

class CameraRecorder(
    private val context: Context,
    private val rtc: Rtc,
    private val frames: CameraFrames,
    private val sound: StateFlow<Boolean>,
    private val pieceMs: Long = PIECE_MS,
    private val onSaved: () -> Unit = {},
) {
    private val recordings = Recordings(context)
    private val problemFlow = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = problemFlow

    suspend fun run(): Nothing {
        val watcher = SizeWatcher()
        frames.add(watcher)
        try {
            while (true) {
                val saved = recordings.makeRoom() && recordPiece(watcher)
                problemFlow.value = when {
                    saved -> null
                    recordings.makeRoom() -> "Recording failed. Trying again."
                    else -> "Not recording: storage on this device is almost full."
                }
                if (!saved) delay(RETRY_MS)
            }
        } finally {
            frames.remove(watcher)
            problemFlow.value = null
        }
    }

    private suspend fun recordPiece(watcher: SizeWatcher): Boolean {
        val size = watcher.size.filterNotNull().first()
        val withSound = sound.value
        val uri = recordings.create() ?: return false
        val failed = CompletableDeferred<Unit>()
        val recorder = newRecorder()
        val renderer = EglRenderer("farhand-recorder")
        var started = false
        var kept = false
        var stopped = true
        try {
            context.contentResolver.openFileDescriptor(uri, "rw").use { file ->
                recorder.prepare(size, withSound, file?.fileDescriptor ?: throw IOException("No file"))
            }
            recorder.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "Recorder error $what $extra")
                failed.complete(Unit)
            }
            renderer.init(rtc.egl.eglBaseContext, EglBase.CONFIG_RECORDABLE, GlRectDrawer())
            renderer.createEglSurface(recorder.surface)
            recorder.start()
            started = true
            problemFlow.value = null
            frames.add(renderer)
            waitForEnd(watcher, size, withSound, failed)
            stopped = false
        } catch (e: IOException) {
            Log.w(TAG, "Could not record", e)
        } catch (e: IllegalStateException) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not record", e)
        } finally {
            frames.remove(renderer)
            renderer.release()
            kept = started && recorder.finish()
            recorder.release()
            if (kept) recordings.finish(uri) else recordings.delete(uri)
            if (kept && stopped) onSaved()
        }
        return kept && !failed.isCompleted
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun waitForEnd(
        watcher: SizeWatcher,
        size: Size,
        withSound: Boolean,
        failed: CompletableDeferred<Unit>,
    ) = coroutineScope {
        val changed = async { combine(watcher.size, sound) { now, hear -> now != size || hear != withSound }.first { it } }
        select {
            changed.onAwait { }
            failed.onAwait { }
            onTimeout(pieceMs) { }
        }
        changed.cancel()
    }

    @Suppress("DEPRECATION")
    private fun newRecorder() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()

    private fun MediaRecorder.prepare(size: Size, withSound: Boolean, file: FileDescriptor) {
        if (withSound) setAudioSource(MediaRecorder.AudioSource.MIC)
        setVideoSource(MediaRecorder.VideoSource.SURFACE)
        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        setOutputFile(file)
        setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        setVideoSize(size.width, size.height)
        setVideoFrameRate(FRAMES_PER_SECOND)
        setVideoEncodingBitRate(VIDEO_BITS_PER_SECOND)
        if (withSound) {
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(44_100)
            setAudioEncodingBitRate(96_000)
        }
        prepare()
    }

    private fun MediaRecorder.finish(): Boolean = try {
        stop()
        true
    } catch (e: RuntimeException) {
        Log.w(TAG, "Nothing usable was recorded", e)
        false
    }

    private class SizeWatcher : VideoSink {
        val size = MutableStateFlow<Size?>(null)

        override fun onFrame(frame: VideoFrame) {
            val width = frame.rotatedWidth / 2 * 2
            val height = frame.rotatedHeight / 2 * 2
            if (size.value?.width != width || size.value?.height != height) size.value = Size(width, height)
        }
    }

    private companion object {
        const val TAG = "CameraRecorder"
        const val PIECE_MS = 10 * 60_000L
        const val RETRY_MS = 5_000L
        const val FRAMES_PER_SECOND = 15
        const val VIDEO_BITS_PER_SECOND = 1_500_000
    }
}

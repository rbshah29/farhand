package dev.mediaremote.camera

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.MediaConstraints
import org.webrtc.MediaStreamTrack
import org.webrtc.SurfaceTextureHelper
import java.io.IOException

class CameraHost(
    private val context: Context,
    private val rtc: Rtc,
    front: Boolean,
    val canHear: Boolean,
    sound: Boolean,
    onMotion: () -> Unit,
) {
    val preview = SwitchSink()

    private val frontFlow = MutableStateFlow(front)
    val front: StateFlow<Boolean> = frontFlow
    private val problemFlow = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = problemFlow

    private val soundFlow = MutableStateFlow(canHear && sound)
    val sound: StateFlow<Boolean> = soundFlow
    private val recordingFlow = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = recordingFlow

    private val cameras = Camera2Enumerator(context)
    private val helper = SurfaceTextureHelper.create("farhand-camera", rtc.egl.eglBaseContext)
    private val source = rtc.factory.createVideoSource(false)
    private val frames = CameraFrames(source.capturerObserver)
    private val video = rtc.factory.createVideoTrack("video", source)
    private val audioSource = if (canHear) rtc.factory.createAudioSource(roomSound()) else null
    private val audio = audioSource?.let { rtc.factory.createAudioTrack("audio", it) }
    private val motion = MotionSink(onMotion)
    val recorder = CameraRecorder(context, rtc, frames, soundFlow)
    private var capturer: CameraVideoCapturer? = null

    init {
        frames.add(preview)
        frames.add(motion)
        audio?.setEnabled(soundFlow.value)
    }

    fun start() {
        stopCapture()
        val name = camera(frontFlow.value) ?: cameras.deviceNames.firstOrNull()
        if (name == null) {
            problemFlow.value = "This device has no camera"
            return
        }
        frontFlow.value = cameras.isFrontFacing(name)
        motion.reset()
        capturer = cameras.createCapturer(name, Events()).apply {
            initialize(helper, context, frames)
            startCapture(WIDTH, HEIGHT, FRAMES_PER_SECOND)
        }
    }

    fun show(front: Boolean) {
        if (front == frontFlow.value || camera(front) == null) return
        frontFlow.value = front
        start()
    }

    fun hear(on: Boolean) {
        if (audio == null) return
        audio.setEnabled(on)
        soundFlow.value = on
    }

    fun record(on: Boolean) {
        recordingFlow.value = on
    }

    suspend fun answer(peer: Peer, offer: String): String = peer.answer(offer, listOfNotNull<MediaStreamTrack>(video, audio))

    fun close() {
        stopCapture()
        preview.target = null
        video.dispose()
        source.dispose()
        audio?.dispose()
        audioSource?.dispose()
        helper.dispose()
    }

    private fun stopCapture() {
        capturer?.run {
            stopCapture()
            dispose()
        }
        capturer = null
    }

    private fun camera(front: Boolean): String? = cameras.deviceNames.firstOrNull { cameras.isFrontFacing(it) == front }

    private fun roomSound() = MediaConstraints().apply {
        mandatory += MediaConstraints.KeyValuePair("googNoiseSuppression", "false")
        mandatory += MediaConstraints.KeyValuePair("googEchoCancellation", "false")
        mandatory += MediaConstraints.KeyValuePair("googAutoGainControl", "true")
    }

    private inner class Events : CameraVideoCapturer.CameraEventsHandler {
        override fun onCameraError(error: String?) = failed(error)
        override fun onCameraDisconnected() = failed("disconnected")
        override fun onCameraFreezed(error: String?) = failed(error)
        override fun onCameraOpening(name: String?) = Unit
        override fun onCameraClosed() = Unit
        override fun onFirstFrameAvailable() {
            problemFlow.value = null
        }

        private fun failed(error: String?) {
            Log.w("CameraHost", "Camera stopped", IOException(error))
            problemFlow.value = "The camera is not available. Another app may be using it."
        }
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val FRAMES_PER_SECOND = 15
    }
}

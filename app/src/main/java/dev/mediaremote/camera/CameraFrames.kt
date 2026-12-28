package dev.mediaremote.camera

import org.webrtc.CapturerObserver
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CopyOnWriteArrayList

class CameraFrames(private val stream: CapturerObserver) : CapturerObserver {
    private val sinks = CopyOnWriteArrayList<VideoSink>()

    fun add(sink: VideoSink) {
        sinks += sink
    }

    fun remove(sink: VideoSink) {
        sinks -= sink
    }

    override fun onCapturerStarted(success: Boolean) = stream.onCapturerStarted(success)

    override fun onCapturerStopped() = stream.onCapturerStopped()

    override fun onFrameCaptured(frame: VideoFrame) {
        sinks.forEach { it.onFrame(frame) }
        stream.onFrameCaptured(frame)
    }
}

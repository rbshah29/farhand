package dev.mediaremote.camera

import android.os.SystemClock
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.nio.ByteBuffer

class MotionSink(private val onMotion: () -> Unit) : VideoSink {
    private val detector = MotionDetector()
    private var lastCheckMs = 0L

    @Volatile private var resetWanted = false

    fun reset() {
        resetWanted = true
    }

    override fun onFrame(frame: VideoFrame) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCheckMs < CHECK_MS) return
        lastCheckMs = now
        if (resetWanted) {
            resetWanted = false
            detector.reset()
        }
        val buffer = frame.buffer
        val small = buffer.cropAndScale(0, 0, buffer.width, buffer.height, COLUMNS * CELL, ROWS * CELL)
        val pixels = small.toI420()
        small.release()
        if (pixels == null) return
        val cells = averages(pixels.dataY, pixels.strideY)
        pixels.release()
        if (detector.onFrame(cells, now)) onMotion()
    }

    private fun averages(luma: ByteBuffer, stride: Int): IntArray = IntArray(COLUMNS * ROWS) { cell ->
        val left = cell % COLUMNS * CELL
        val top = cell / COLUMNS * CELL
        var sum = 0
        for (y in top until top + CELL) for (x in left until left + CELL) sum += luma.get(y * stride + x).toInt() and 0xFF
        sum / (CELL * CELL)
    }

    private companion object {
        const val CHECK_MS = 500L
        const val COLUMNS = 16
        const val ROWS = 12
        const val CELL = 10
    }
}

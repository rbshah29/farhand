package dev.mediaremote.camera

import android.Manifest
import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.mediaremote.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame

@RunWith(AndroidJUnit4::class)
class CameraRecorderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App

    @Test fun recordingIsSplitIntoPlayableFiles(): Unit = runBlocking {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.RECORD_AUDIO)
        withContext(Dispatchers.Main) {
            val recordings = Recordings(app)
            val before = recordings.list().map { it.id }.toSet()
            val source = app.rtc.factory.createVideoSource(false)
            val camera = CameraFrames(source.capturerObserver)
            val frames = launch {
                while (true) {
                    val frame = VideoFrame(JavaI420Buffer.allocate(640, 480), 90, System.nanoTime())
                    camera.onFrameCaptured(frame)
                    frame.release()
                    delay(66)
                }
            }
            val recording = launch { CameraRecorder(app, app.rtc, camera, sound = MutableStateFlow(true), pieceMs = 3_000).run() }
            delay(8_000)
            recording.cancelAndJoin()
            frames.cancelAndJoin()
            source.dispose()

            val made = recordings.list().filter { it.id !in before }
            try {
                assertTrue("made ${made.size}", made.size in 2..3)
                val first = made.last()
                MediaMetadataRetriever().use { file ->
                    file.setDataSource(app, first.uri)
                    fun read(key: Int) = file.extractMetadata(key)
                    assertEquals("480", read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH))
                    assertEquals("640", read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT))
                    assertEquals("yes", read(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                    assertTrue(read(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() in 1_500..4_500)
                }
            } finally {
                made.forEach { recordings.delete(it.uri) }
            }
        }
    }
}

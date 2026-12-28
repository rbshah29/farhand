package dev.mediaremote.camera

import android.Manifest
import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.mediaremote.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame

@RunWith(AndroidJUnit4::class)
class RecordingLinkTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App
    private val recordings = Recordings(app)
    private val resolver = app.contentResolver

    @Test fun recordingsCanBeListedPlayedAndSavedOverTheLink(): Unit = runBlocking {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.RECORD_AUDIO)
        withContext(Dispatchers.Main) {
            val made = record()
            val viewer = Peer(app.rtc.factory)
            val camera = Peer(app.rtc.factory)
            var copy: Uri? = null
            try {
                val wire = viewer.openWire()
                viewer.accept(camera.answer(viewer.offer(media = false), emptyList()))
                val sharing = launch { RecordingShare(app).serve(withTimeout(15_000) { camera.offeredWire.await() }) }
                assertTrue(wire.awaitOpen(15_000))
                val link = RecordingLink(wire)
                val receiving = launch(Dispatchers.Default) { link.receive() }

                val listed = link.list().first { it.id == made.id }
                assertEquals(made, listed)
                assertTrue("length ${listed.durationMs}", listed.durationMs > 1_000)

                try {
                    link.read(Long.MAX_VALUE, 0, 10)
                    fail("A missing recording was read")
                } catch (_: RecordingGoneException) {
                }

                var written = 0L
                val original = withContext(Dispatchers.IO) { resolver.openInputStream(made.uri)!!.use { it.readBytes() } }
                copy = SavedRecordings(app).save(listed, { from, length -> link.read(listed.id, from, length) }) { written = it }
                assertEquals(listed.bytes, written)
                assertArrayEquals(original, withContext(Dispatchers.IO) { resolver.openInputStream(copy)!!.use { it.readBytes() } })
                assertTrue(listed.name to listed.bytes in SavedRecordings(app).list())
                assertTrue(recordings.list().count { it.name == listed.name } == 1)

                play(RemoteVideo(listed.bytes) { from, length -> link.read(listed.id, from, length) })

                link.delete(listed.id)
                assertTrue(link.list().none { it.id == listed.id })
                assertTrue(listed.name to listed.bytes in SavedRecordings(app).list())
                link.delete(listed.id)

                camera.close()
                withTimeout(30_000) { receiving.join() }
                sharing.cancelAndJoin()
            } finally {
                viewer.close()
                recordings.delete(made.uri)
                copy?.let { recordings.delete(it) }
            }
        }
    }

    @Test fun aLongReplyArrivesWhole(): Unit = runBlocking {
        withContext(Dispatchers.Main) {
            val viewer = Peer(app.rtc.factory)
            val camera = Peer(app.rtc.factory)
            try {
                val near = viewer.openWire()
                viewer.accept(camera.answer(viewer.offer(media = false), emptyList()))
                val far = withTimeout(15_000) { camera.offeredWire.await() }
                assertTrue(far.awaitOpen(15_000))
                val sending = launch(Dispatchers.IO) { repeat(PIECES) { far.send(ByteArray(PIECE_BYTES) { _ -> it.toByte() }) } }
                withTimeout(60_000) {
                    repeat(PIECES) {
                        val piece = near.incoming.receive()
                        assertEquals(PIECE_BYTES, piece.size)
                        assertEquals(it.toByte(), piece[PIECE_BYTES - 1])
                    }
                }
                sending.join()
            } finally {
                viewer.close()
                camera.close()
            }
        }
    }

    private suspend fun play(video: RemoteVideo) {
        val texture = SurfaceTexture(false)
        val surface = Surface(texture)
        val player = RecordingPlayer(video, startAtMs = 0)
        try {
            player.show(surface)
            withTimeout(20_000) { player.state.first { it.ready || it.failed } }
            assertTrue(player.state.value.ready)
            assertEquals(480f / 640, player.state.value.aspect, 0.01f)
            withTimeout(15_000) { while (player.positionMs < 500) delay(50) }
            player.seekTo(player.state.value.durationMs - 300)
            withTimeout(15_000) { player.state.first { !it.playing } }
            assertEquals(false, player.state.value.failed)
        } finally {
            player.release()
            surface.release()
            texture.release()
        }
    }

    private suspend fun record(): Recording = withContext(Dispatchers.Main) {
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
        val recording = launch { CameraRecorder(app, app.rtc, camera, sound = MutableStateFlow(true)).run() }
        delay(4_000)
        recording.cancelAndJoin()
        frames.cancelAndJoin()
        source.dispose()
        withTimeout(10_000) {
            var made: Recording? = null
            while (made == null || made.durationMs == 0L) {
                delay(200)
                made = recordings.list().firstOrNull { it.id !in before }
            }
            made
        }
    }

    private companion object {
        const val PIECES = 1_500
        const val PIECE_BYTES = 16 * 1024
    }
}

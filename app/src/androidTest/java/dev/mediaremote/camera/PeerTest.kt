package dev.mediaremote.camera

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.mediaremote.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.JavaI420Buffer
import org.webrtc.PeerConnection.PeerConnectionState
import org.webrtc.VideoFrame
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class PeerTest {
    private val rtc = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).rtc

    @Test fun everyOfferCarriesAnAddress(): Unit = runBlocking {
        withContext(Dispatchers.Main) {
            repeat(5) {
                val peer = Peer(rtc.factory)
                try {
                    peer.openWire()
                    assertTrue("offer $it", "a=candidate:" in peer.offer(media = false))
                } finally {
                    peer.close()
                }
            }
        }
    }

    @Test fun videoReachesTheViewerAndHangingUpIsNoticed(): Unit = runBlocking {
        withContext(Dispatchers.Main) {
            val source = rtc.factory.createVideoSource(false)
            val track = rtc.factory.createVideoTrack("test", source)
            val frames = AtomicInteger()
            val viewer = Peer(rtc.factory, { frames.incrementAndGet() })
            val camera = Peer(rtc.factory)
            try {
                viewer.accept(camera.answer(viewer.offer(), listOf(track)))
                withTimeout(15_000) { viewer.state.first { it == PeerConnectionState.CONNECTED } }
                source.capturerObserver.onCapturerStarted(true)
                withTimeout(20_000) {
                    while (frames.get() < 5) {
                        val frame = VideoFrame(JavaI420Buffer.allocate(320, 240), 0, System.nanoTime())
                        source.capturerObserver.onFrameCaptured(frame)
                        frame.release()
                        delay(66)
                    }
                }
            } finally {
                camera.close()
            }
            withTimeout(25_000) { viewer.awaitLost() }
            assertTrue(frames.get() >= 5)
            viewer.close()
            track.dispose()
            source.dispose()
        }
    }
}

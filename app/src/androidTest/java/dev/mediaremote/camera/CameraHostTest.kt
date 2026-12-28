package dev.mediaremote.camera

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.mediaremote.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.VideoSink
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class CameraHostTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App

    @Test fun lightAndZoomKeepThePictureRunning(): Unit = runBlocking {
        assumeTrue(app.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.CAMERA)
        withContext(Dispatchers.Main) {
            val host = CameraHost(app, app.rtc, front = false, canHear = false, sound = false) {}
            val frames = AtomicInteger()
            suspend fun moreFrames() {
                val before = frames.get()
                withTimeout(15_000) { while (frames.get() < before + 10) delay(50) }
            }
            try {
                host.preview.target = VideoSink { frames.incrementAndGet() }
                host.start()
                moreFrames()
                host.shine(true)
                assertEquals(host.hasFlash, host.light.value)
                host.zoomTo(MAX_ZOOM + 1)
                assertEquals(host.mostZoom.value, host.zoom.value)
                moreFrames()
                host.start()
                moreFrames()
                assertEquals(host.mostZoom.value, host.zoom.value)
                assertEquals(null, host.problem.value)
            } finally {
                host.close()
            }
        }
    }
}

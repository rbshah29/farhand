package dev.mediaremote

import android.content.Intent
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VolumeKeysTest {
    @Test fun volumeKeysGoToTheOpenRemote() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent) as MainActivity
        val steps = mutableListOf<Int>()
        instrumentation.runOnMainSync { activity.onVolumeKey = { steps += it } }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_VOLUME_UP)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_VOLUME_DOWN)
        instrumentation.runOnMainSync { activity.finish() }
        assertEquals(listOf(1, -1), steps)
    }
}

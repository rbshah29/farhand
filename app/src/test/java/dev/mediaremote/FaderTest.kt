package dev.mediaremote

import dev.mediaremote.executor.FADE_MS
import dev.mediaremote.executor.Fader
import dev.mediaremote.executor.fadedLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class FaderTest {
    private var level = 10
    private val fader = Fader({ level }, { level = it })

    @Test fun fallsFromTheStartingLevelToZero() {
        assertEquals(10, fadedLevel(10, FADE_MS))
        assertEquals(5, fadedLevel(10, FADE_MS / 2))
        assertEquals(0, fadedLevel(10, 0))
    }

    @Test fun restoresTheLevelAfterwards() {
        fader.step(FADE_MS / 2)
        assertEquals(5, level)
        fader.step(0)
        assertEquals(0, level)
        fader.restore()
        assertEquals(10, level)
    }

    @Test fun leavesTheVolumeAloneOnceSomeoneChangesIt() {
        fader.step(FADE_MS / 2)
        level = 8
        fader.step(FADE_MS / 4)
        assertEquals(8, level)
        fader.restore()
        assertEquals(8, level)
    }

    @Test fun canFadeAgainAfterRestoring() {
        fader.step(0)
        fader.restore()
        fader.step(FADE_MS / 2)
        assertEquals(5, level)
    }
}

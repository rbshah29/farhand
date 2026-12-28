package dev.mediaremote

import dev.mediaremote.executor.Hold
import org.junit.Assert.assertEquals
import org.junit.Test

class HoldTest {
    private val hold = Hold()

    @Test fun resumesWhatItPaused() {
        hold.start(setOf("video"))
        hold.update(emptySet())
        assertEquals(setOf("video"), hold.release(emptySet()))
    }

    @Test fun resumesNothingWhenNothingWasPlaying() {
        hold.start(emptySet())
        assertEquals(emptySet<String>(), hold.release(emptySet()))
    }

    @Test fun staysQuietWhenSomethingElseWasStartedDuringTheCall() {
        hold.start(setOf("video"))
        hold.update(emptySet())
        assertEquals(emptySet<String>(), hold.release(setOf("music")))
    }

    @Test fun doesNotResumeWhatWasRestartedAndPausedByHand() {
        hold.start(setOf("video"))
        hold.update(emptySet())
        hold.update(setOf("video"))
        hold.update(emptySet())
        assertEquals(emptySet<String>(), hold.release(emptySet()))
    }

    @Test fun resumesWhenTheCallEndsBeforeThePauseLands() {
        hold.start(setOf("video"))
        assertEquals(setOf("video"), hold.release(setOf("video")))
    }

    @Test fun resumesOnlyOnce() {
        hold.start(setOf("video"))
        hold.release(emptySet())
        assertEquals(emptySet<String>(), hold.release(emptySet()))
    }
}

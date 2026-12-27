package dev.mediaremote

import dev.mediaremote.executor.Focus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusTest {
    private val open = listOf("music", "video")
    private val focus = Focus()

    @Test fun `the playing app wins until one is chosen`() {
        focus.update(open, setOf("video"))
        assertEquals("video", focus.current(open))
        focus.choose("music")
        assertEquals("music", focus.current(open))
    }

    @Test fun `a chosen app stays while another keeps playing`() {
        focus.update(open, setOf("video"))
        focus.choose("music")
        focus.update(open, setOf("video"))
        assertEquals("music", focus.current(open))
    }

    @Test fun `another app that starts playing takes over from an idle one`() {
        focus.update(open, emptySet())
        focus.choose("music")
        focus.update(open, setOf("video"))
        assertEquals("video", focus.current(open))
    }

    @Test fun `another app that starts does not take over from a playing one`() {
        focus.update(open, setOf("music"))
        focus.choose("music")
        focus.update(open, setOf("music", "video"))
        assertEquals("music", focus.current(open))
    }

    @Test fun `a chosen app that closes is forgotten`() {
        focus.update(open, emptySet())
        focus.choose("video")
        focus.update(listOf("music"), emptySet())
        focus.update(open, emptySet())
        assertEquals("music", focus.current(open))
        assertNull(focus.current(emptyList()))
    }
}

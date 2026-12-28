package dev.mediaremote

import dev.mediaremote.data.ToastAction
import dev.mediaremote.data.Toasts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToastsTest {
    private val toasts = Toasts()
    private val texts get() = toasts.all.value.map { it.text }

    @Test fun newestIsLast() {
        toasts.done("a")
        toasts.done("b")
        assertEquals(listOf("a", "b"), texts)
    }

    @Test fun sameKeyReplaces() {
        toasts.done("1 deleted", key = "undo")
        toasts.done("other")
        toasts.done("2 deleted", key = "undo")
        assertEquals(listOf("other", "2 deleted"), texts)
    }

    @Test fun keepsOnesWithAnActionInFrontAndDropsTheOldest() {
        toasts.show("deleted", action = ToastAction("Undo") {})
        repeat(6) { toasts.done("$it") }
        assertEquals(listOf("2", "3", "4", "5", "deleted"), texts)
    }

    @Test fun dismissThenRemove() {
        toasts.done("a")
        toasts.dismiss("a")
        val leaving = toasts.all.value.single()
        assertTrue(leaving.leaving)
        toasts.remove(leaving.id)
        assertTrue(toasts.all.value.isEmpty())
    }

    @Test fun showingAgainWhileLeavingKeepsTheNewOne() {
        toasts.done("a")
        toasts.dismiss("a")
        val old = toasts.all.value.single()
        toasts.done("a")
        toasts.remove(old.id)
        assertFalse(toasts.all.value.single().leaving)
    }
}

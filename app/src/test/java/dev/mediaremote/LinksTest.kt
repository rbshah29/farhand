package dev.mediaremote

import dev.mediaremote.executor.findLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinksTest {
    @Test fun findsTheLinkInSharedText() {
        assertEquals("https://youtu.be/abc?t=5", findLink("https://youtu.be/abc?t=5"))
        assertEquals("https://example.com/a", findLink("Look at this (https://example.com/a)."))
        assertEquals("http://example.com", findLink("First http://example.com then https://example.org"))
    }

    @Test fun ignoresTextWithoutAWebLink() {
        listOf(null, "", "hello", "file:///etc/hosts", "javascript:alert(1)").forEach { assertNull(findLink(it)) }
    }
}

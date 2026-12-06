package com.example.mattermost

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageQuoteTest {
    @Test
    fun aLoneLinkIsOnlyALink() {
        assertTrue(isOnlyLink("https://chat.example/kitctf/pl/abc123"))
        assertTrue(isOnlyLink("  https://chat.example/kitctf/pl/abc123\n"))
    }

    @Test
    fun textAroundALinkKeepsTheMessage() {
        assertFalse(isOnlyLink("see https://chat.example/kitctf/pl/abc123"))
        assertFalse(isOnlyLink("https://chat.example/kitctf/pl/abc123 is the one"))
        assertFalse(isOnlyLink("https://a.example/x https://b.example/y"))
        assertFalse(isOnlyLink(""))
    }
}

package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private val quote = PostQuote("abc123", "Alice", "u1", "#web", "text", 0, 0)

    @Test
    fun anAnswerEndsInALinkToTheMessageItAnswers() {
        val message = withQuoteLink("Agreed.", "https://chat.example/_redirect/pl/abc123")
        assertEquals("Agreed.\n\nhttps://chat.example/_redirect/pl/abc123", message)
        assertEquals("Agreed.", withoutTrailingQuoteLink(message, quote))
    }

    @Test
    fun anAnswerWithNoTextIsJustTheLink() {
        assertEquals("https://chat.example/_redirect/pl/abc123", withQuoteLink("  ", "https://chat.example/_redirect/pl/abc123"))
        assertEquals("", withoutTrailingQuoteLink("https://chat.example/kitctf/pl/abc123", quote))
    }

    @Test
    fun aMessageWithoutAQuoteIsSentAsItIs() {
        assertEquals("  keep my spaces ", withQuoteLink("  keep my spaces ", null))
    }

    @Test
    fun onlyAFinalLinkToTheQuotedMessageIsLeftToTheQuoteCard() {
        assertNull(withoutTrailingQuoteLink("see https://chat.example/kitctf/pl/other", quote))
        assertNull(withoutTrailingQuoteLink("https://chat.example/kitctf/pl/abc123 is the one", quote))
        assertNull(withoutTrailingQuoteLink("no link here", quote))
        assertEquals("a b", withoutTrailingQuoteLink("a b https://chat.example/kitctf/pl/abc123 \n", quote))
    }
}

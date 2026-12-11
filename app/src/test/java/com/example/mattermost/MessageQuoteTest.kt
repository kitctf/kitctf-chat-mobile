package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageQuoteTest {
    private val quote = PostQuote("abc123", "Alice", "u1", "#web", "text", 0, 0)

    @Test
    fun anAnswerEndsInALinkToTheMessageItAnswers() {
        val message = withQuoteLink("Agreed.", "https://chat.example/_redirect/pl/abc123")
        assertEquals("Agreed.\n\nhttps://chat.example/_redirect/pl/abc123", message)
        assertEquals("Agreed.", textBesideQuote(message, quote))
    }

    @Test
    fun anAnswerWithNoTextIsJustTheLink() {
        assertEquals("https://chat.example/_redirect/pl/abc123", withQuoteLink("  ", "https://chat.example/_redirect/pl/abc123"))
        assertEquals("", textBesideQuote("https://chat.example/kitctf/pl/abc123", quote))
    }

    @Test
    fun aMessageWithoutAQuoteIsSentAsItIs() {
        assertEquals("  keep my spaces ", withQuoteLink("  keep my spaces ", null))
    }

    @Test
    fun onlyAFinalLinkToTheQuotedMessageIsLeftToTheQuoteCard() {
        assertEquals("see https://chat.example/kitctf/pl/other", textBesideQuote("see https://chat.example/kitctf/pl/other", quote))
        assertEquals(
            "https://chat.example/kitctf/pl/abc123 is the one",
            textBesideQuote("https://chat.example/kitctf/pl/abc123 is the one", quote),
        )
        assertEquals("no link here", textBesideQuote("no link here", quote))
        assertEquals("a b", textBesideQuote("a b https://chat.example/kitctf/pl/abc123 \n", quote))
    }

    @Test
    fun aMessageWithoutAQuoteKeepsItsLinks() {
        assertEquals("a https://chat.example/kitctf/pl/abc123", textBesideQuote("a https://chat.example/kitctf/pl/abc123", null))
    }
}

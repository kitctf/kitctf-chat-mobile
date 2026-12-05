package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextQueriesTest {
    @Test
    fun findsMentionBeforeCursor() {
        assertEquals(MentionQuery(0, 4, "ali"), findMention("@alic", 4).let { it?.copy(end = 4) })
        assertEquals(MentionQuery(6, 12, "al"), findMention("hello @alice", 9))
        assertEquals(MentionQuery(0, 1, ""), findMention("@", 1))
        assertEquals(MentionQuery(1, 5, "bob"), findMention("(@Bob)", 5))
        assertEquals(MentionQuery(3, 12, "jo.doe-x"), findMention("hi @jo.doe-x", 12))
    }

    @Test
    fun ignoresNonMentions() {
        assertNull(findMention("mail me at a@b.de", 17))
        assertNull(findMention("@alice and more", 15))
        assertNull(findMention("plain text", 5))
        assertNull(findMention("", 0))
        assertNull(findMention("@a", 3))
    }

    @Test
    fun completesMentionAndMovesCursor() {
        val text = "ping @al please"
        val query = findMention(text, 8)!!
        assertEquals(TextEdit("ping @alice please", 12), completeMention(text, query, "alice"))
        val middle = findMention("@alxyz rest", 3)!!
        assertEquals(TextEdit("@alice rest", 7), completeMention("@alxyz rest", middle, "alice"))
        assertEquals(TextEdit("@here ", 6), completeMention("@he", findMention("@he", 3)!!, "here"))
    }

    @Test
    fun extractsSearchTerms() {
        assertEquals(listOf("heap", "overf", "use after free"),
            searchTerms("from:alice heap in:pwn overf* \"use after free\" -excluded after:2026-01-01"))
        assertEquals(listOf("tag", "bob"), searchTerms("#tag @bob"))
        assertEquals(emptyList<String>(), searchTerms("from:alice"))
    }

    @Test
    fun snippetsHighlightMatchesAroundTheFirstHit() {
        val (text, ranges) = searchSnippet("Needle in\na haystack, needle again", listOf("needle"))
        assertEquals("Needle in a haystack, needle again", text)
        assertEquals(listOf(0..5, 22..27), ranges)

        val long = "x".repeat(200) + " needle"
        val (cut, hit) = searchSnippet(long, listOf("needle"), context = 20)
        assertEquals('…', cut.first())
        assertEquals("needle", cut.substring(hit.single().first, hit.single().last + 1))

        assertEquals(listOf(0..7), searchSnippet("heapheap!!", listOf("heap", "pheap")).second)
    }

    @Test
    fun recognisesPermalinksToTheServer() {
        val id = "5oausotmgiyfibhq1jsi6pzogo"
        assertEquals(id, permalinkPostId("https://chat.kitctf.de/kitctf/pl/$id", "https://chat.kitctf.de"))
        assertEquals(id, permalinkPostId("https://Chat.KITCTF.de:443/kitctf/pl/$id/", "https://chat.kitctf.de"))
        assertEquals(id, permalinkPostId("http://localhost:8065/_redirect/pl/$id", "http://localhost:8065"))
        assertEquals(id, permalinkPostId("https://example.org/mm/kitctf/pl/$id", "https://example.org/mm"))
    }

    @Test
    fun ignoresOtherLinks() {
        val id = "5oausotmgiyfibhq1jsi6pzogo"
        assertNull(permalinkPostId("https://evil.example/kitctf/pl/$id", "https://chat.kitctf.de"))
        assertNull(permalinkPostId("https://chat.kitctf.de:8443/kitctf/pl/$id", "https://chat.kitctf.de"))
        assertNull(permalinkPostId("http://localhost:9000/kitctf/pl/$id", "http://localhost:8065"))
        assertNull(permalinkPostId("https://chat.kitctf.de/kitctf/channels/off-topic", "https://chat.kitctf.de"))
        assertNull(permalinkPostId("https://chat.kitctf.de/kitctf/pl/short", "https://chat.kitctf.de"))
        assertNull(permalinkPostId("https://chat.kitctf.de/pl/$id", "https://chat.kitctf.de"))
        assertNull(permalinkPostId("https://chat.kitctf.de/a/b/pl/$id", "https://chat.kitctf.de"))
        assertNull(permalinkPostId("https://example.org/kitctf/pl/$id", "https://example.org/mm"))
        assertNull(permalinkPostId("ftp://chat.kitctf.de/kitctf/pl/$id", "https://chat.kitctf.de"))
        assertNull(permalinkPostId("not a url", "https://chat.kitctf.de"))
    }
}

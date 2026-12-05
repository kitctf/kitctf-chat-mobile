package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Test

class TextQueriesTest {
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
}

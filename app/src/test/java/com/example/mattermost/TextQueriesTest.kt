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
    fun findsEmojiBeingTyped() {
        assertEquals(EmojiQuery(4, 8, "smi"), findEmoji("hey :smi", 8))
        assertEquals(EmojiQuery(0, 8, "th"), findEmoji(":thumbs: x", 3))
        assertNull(findEmoji("hey :s", 6))
        assertNull(findEmoji("at 10:30", 8))
        assertNull(findEmoji("https://x", 9))
        val edit = completeEmoji("hey :smi", EmojiQuery(4, 8, "smi"), "smile")
        assertEquals(TextEdit("hey :smile: ", 12), edit)
    }

    @Test
    fun insertsAnEmojiFromThePickerAtTheCursor() {
        assertEquals(TextEdit(":smile: ", 8), insertEmoji("", 0, 0, "smile"))
        // A space keeps it from sticking to the word before, and none is doubled before the next word.
        assertEquals(TextEdit("hi :smile: there", 11), insertEmoji("hi there", 2, 2, "smile"))
        assertEquals(TextEdit("hi :smile: there", 11), insertEmoji("hi there", 3, 3, "smile"))
        // It replaces what is selected.
        assertEquals(TextEdit("a :smile: c", 10), insertEmoji("a bb c", 2, 4, "smile"))
    }

    @Test
    fun recognisesPermalinksToTheServer() {
        val id = "5oausotmgiyfibhq1jsi6pzogo"
        val post = ServerLink.Post(id)
        assertEquals(post, parseServerLink("https://chat.kitctf.de/kitctf/pl/$id", "https://chat.kitctf.de"))
        assertEquals(post, parseServerLink("https://Chat.KITCTF.de:443/kitctf/pl/$id/", "https://chat.kitctf.de"))
        assertEquals(post, parseServerLink("http://localhost:8065/_redirect/pl/$id", "http://localhost:8065"))
        assertEquals(post, parseServerLink("https://example.org/mm/kitctf/pl/$id", "https://example.org/mm"))
    }

    @Test
    fun recognisesChannelAndDirectLinks() {
        val server = "https://chat.kitctf.de"
        assertEquals(ServerLink.Channel("kitctf", "off-topic"), parseServerLink("$server/kitctf/channels/off-topic", server))
        assertEquals(ServerLink.Channel("kitctf", "pwn"), parseServerLink("$server/kitctf/channels/pwn/", server))
        assertEquals(ServerLink.Direct("kitctf", "alice.b"), parseServerLink("$server/kitctf/messages/@alice.b", server))
        assertNull(parseServerLink("$server/kitctf/messages/alice", server))
        assertNull(parseServerLink("$server/_redirect/channels/pwn", server))
        assertNull(parseServerLink("$server/kitctf/channels/a%2Fb", server))
    }

    @Test
    fun ignoresOtherLinks() {
        val id = "5oausotmgiyfibhq1jsi6pzogo"
        assertNull(parseServerLink("https://evil.example/kitctf/pl/$id", "https://chat.kitctf.de"))
        assertNull(parseServerLink("https://chat.kitctf.de:8443/kitctf/pl/$id", "https://chat.kitctf.de"))
        assertNull(parseServerLink("http://localhost:9000/kitctf/pl/$id", "http://localhost:8065"))
        assertNull(parseServerLink("https://chat.kitctf.de/kitctf/pl/short", "https://chat.kitctf.de"))
        assertNull(parseServerLink("https://chat.kitctf.de/pl/$id", "https://chat.kitctf.de"))
        assertNull(parseServerLink("https://chat.kitctf.de/a/b/pl/$id", "https://chat.kitctf.de"))
        assertNull(parseServerLink("https://example.org/kitctf/pl/$id", "https://example.org/mm"))
        assertNull(parseServerLink("ftp://chat.kitctf.de/kitctf/pl/$id", "https://chat.kitctf.de"))
        assertNull(parseServerLink("https://chat.kitctf.de/kitctf/emoji", "https://chat.kitctf.de"))
        assertNull(parseServerLink("not a url", "https://chat.kitctf.de"))
    }

    @Test
    fun quickReactionsPutRecentOnesFirst() {
        assertEquals(listOf("+1", "heart", "joy", "eyes", "tada", "white_check_mark"), quickReactions(emptyList()))
        assertEquals(listOf("rocket", "heart", "+1", "joy", "eyes", "tada"), quickReactions(listOf("rocket", "heart")))
    }

    @Test
    fun plainTextKeepsCode() {
        assertEquals("see x = 1", plainText("see\n```py\nx = 1\n```"))
        assertEquals("x", plainText("    x"))
        assertEquals("bold and code", plainText("**bold** and `code`"))
    }

    @Test
    fun commandInputIsAOneLineCommandBeingTyped() {
        assertEquals("/gi", commandInput("/gi", 3))
        assertEquals("/call st", commandInput("/call st", 8))
        assertNull(commandInput("/gi", 1))
        assertNull(commandInput("hi /gi", 6))
        assertNull(commandInput("/code\nmore", 10))
    }

    @Test
    fun findsMentionsOfAWholeChannelOutsideOfCode() {
        assertEquals(listOf("channel", "here"), channelMentions("Hey @channel, @here and @Channel!"))
        assertEquals(listOf("all"), channelMentions("@all"))
        assertEquals(emptyList<String>(), channelMentions("write to me@all.example or @alice or @channeling"))
        assertEquals(emptyList<String>(), channelMentions("use `@channel` or\n```\n@all\n```"))
        assertEquals(listOf("here"), channelMentions("(@here)"))
    }

    @Test
    fun findsChannelBeingTyped() {
        assertEquals(ChannelQuery(0, 4, "pw"), findChannelMention("~pwn", 3))
        assertEquals(ChannelQuery(4, 5, ""), findChannelMention("see ~ ", 5))
        assertEquals(ChannelQuery(1, 11, "off-to"), findChannelMention("(~Off-Topic)", 8))
        assertNull(findChannelMention("cd ~/src", 5))
        assertNull(findChannelMention("a~b", 3))
        assertNull(findChannelMention("plain", 3))
    }

    @Test
    fun completesChannelAndMovesCursor() {
        val text = "go to ~off now"
        assertEquals(TextEdit("go to ~off-topic now", 17), completeChannelMention(text, findChannelMention(text, 10)!!, "off-topic"))
    }
}

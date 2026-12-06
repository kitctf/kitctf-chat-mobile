package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelSearchTest {
    private val pwn = Channel("pwn", "pwn", "O", lastPost = 10, slug = "pwn")
    private val pwnBeginner = Channel("pwn-beginner", "Pwn Beginner", "O", lastPost = 30, slug = "pwn-beginner")
    private val webPwn = Channel("web-pwn", "web-pwn", "O", lastPost = 50, slug = "web-pwn")
    private val xpwnx = Channel("xpwnx", "xpwnx", "O", lastPost = 90, slug = "xpwnx")
    private val crypto = Channel("crypto", "crypto", "O", lastPost = 20, slug = "crypto")
    private val alice = Channel("alice", "Alice Example", "D", lastPost = 5, slug = "u1__u2")

    private fun ids(hits: List<ChannelHit>) = hits.map { it.channel.id }

    @Test
    fun ranksNamesThatStartWithTheQueryBeforeLaterWordsBeforeAnywhereInside() {
        val hits = channelHits("pwn", listOf(xpwnx, webPwn, pwn), emptyList(), emptyList())
        assertEquals(listOf("pwn", "web-pwn", "xpwnx"), ids(hits))
    }

    @Test
    fun puttingTheBusiestAndNewestFirstAmongEqualMatches() {
        val busy = pwnBeginner.copy(mentions = 1)
        val unread = pwn.copy(unread = true)
        assertEquals(listOf("pwn-beginner", "pwn"), ids(channelHits("pwn", listOf(unread, busy), emptyList(), emptyList())))
        assertEquals(listOf("pwn", "pwn-beginner"), ids(channelHits("pwn", listOf(unread, pwnBeginner), emptyList(), emptyList())))
        assertEquals(listOf("pwn-beginner", "pwn"), ids(channelHits("pwn", listOf(pwn, pwnBeginner), emptyList(), emptyList())))
    }

    @Test
    fun listsChannelsTheUserIsInBeforeOnesTheyCouldJoinBeforeArchivedOnes() {
        val archived = Channel("old", "pwn-2023", "O", lastPost = 1, slug = "pwn-2023")
        val hits = channelHits("pwn", listOf(xpwnx), listOf(pwnBeginner), listOf(archived))
        assertEquals(listOf("xpwnx", "pwn-beginner", "old"), ids(hits))
        assertEquals(listOf(ChannelState.Member, ChannelState.Joinable, ChannelState.Archived), hits.map { it.state })
    }

    @Test
    fun doesNotOfferToJoinOrReadWhatTheUserAlreadyHas() {
        val hits = channelHits("pwn", listOf(pwn), listOf(pwn, pwnBeginner), listOf(pwn))
        assertEquals(listOf("pwn", "pwn-beginner"), ids(hits))
    }

    @Test
    fun matchesTheDisplayNameAndTheUrlNameButNotADirectMessagesUserIds() {
        assertEquals(listOf("pwn-beginner"), ids(channelHits("beginner", listOf(pwnBeginner), emptyList(), emptyList())))
        val renamed = pwn.copy(name = "Binary Exploitation")
        assertEquals(listOf("pwn"), ids(channelHits("pwn", listOf(renamed), emptyList(), emptyList())))
        assertEquals(emptyList<String>(), ids(channelHits("u1", listOf(alice), emptyList(), emptyList())))
        assertEquals(listOf("alice"), ids(channelHits("exam", listOf(alice), emptyList(), emptyList())))
    }

    @Test
    fun ignoresCaseAndThePrefixesPeopleTypeBeforeAName() {
        assertEquals(listOf("pwn"), ids(channelHits("#PWN", listOf(pwn, crypto), emptyList(), emptyList())))
        assertEquals(listOf("alice"), ids(channelHits("@alice", listOf(alice, pwn), emptyList(), emptyList())))
        assertEquals(emptyList<ChannelHit>(), channelHits("  #", listOf(pwn), emptyList(), emptyList()))
    }

    @Test
    fun leavesOutClosedDirectMessagesUnlessTheyHaveNews() {
        val closed = alice.copy(closed = true)
        assertEquals(emptyList<String>(), ids(channelHits("alice", listOf(closed), emptyList(), emptyList())))
        assertEquals(listOf("alice"), ids(channelHits("alice", listOf(closed.copy(unread = true)), emptyList(), emptyList())))
    }

    @Test
    fun offersTheConversationsWithNewsThenTheLatestBeforeAnythingIsTyped() {
        val recent = recentChannels(listOf(crypto, pwn.copy(unread = true), webPwn, xpwnx.copy(mentions = 2), alice.copy(closed = true)))
        assertEquals(listOf("xpwnx", "pwn", "web-pwn", "crypto"), recent.map { it.id })
        assertEquals(2, recentChannels(listOf(pwn, crypto, webPwn), limit = 2).size)
    }

    @Test
    fun noticesSearchOperators() {
        assertTrue(hasSearchOperators("pwn from:alice"))
        assertTrue(hasSearchOperators("\"exact phrase\""))
        assertTrue(hasSearchOperators("pwn -heap"))
        assertTrue(hasSearchOperators("IN:web"))
        assertFalse(hasSearchOperators("pwn"))
        assertFalse(hasSearchOperators("web-pwn"))
    }

    @Test
    fun waitsToSearchMessagesUntilTheQueryIsWholeAndMeansSomething() {
        assertFalse(worthSearchingWhileTyping(""))
        assertFalse(worthSearchingWhileTyping("p"))
        assertFalse(worthSearchingWhileTyping("pwn from:"))
        assertFalse(worthSearchingWhileTyping("\"half a phrase"))
        assertTrue(worthSearchingWhileTyping("pwn"))
        assertTrue(worthSearchingWhileTyping("pwn from:alice"))
        assertTrue(worthSearchingWhileTyping("\"whole phrase\""))
    }
}

package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelOrderTest {
    @Test
    fun favouritesComeFirstThenTheLatestConversation() {
        val quiet = Channel("1", "quiet", "O", lastPost = 10, favorite = true)
        val busy = Channel("2", "busy", "O", lastPost = 30)
        val pinned = Channel("3", "pinned", "O", lastPost = 20, favorite = true)
        val older = Channel("4", "older", "D", lastPost = 5)
        assertEquals(listOf(pinned, quiet, busy, older), listOf(older, busy, quiet, pinned).sortedWith(channelOrder))
    }
}

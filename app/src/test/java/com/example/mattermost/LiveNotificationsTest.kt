package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveNotificationsTest {
    // What a new account has.
    private val settings = NotifySettings(push = "mention", threads = "all")

    private fun NotifySettings.post(mentioned: Boolean = false, type: String = "O") =
        wants(type, reply = false, following = false, mentioned = mentioned)

    private fun NotifySettings.reply(following: Boolean = true, mentioned: Boolean = false) =
        wants("O", reply = true, following = following, mentioned = mentioned)

    @Test
    fun byDefaultOnlyWhatConcernsTheUser() {
        assertFalse(settings.post())
        assertTrue(settings.post(mentioned = true))
        assertTrue(settings.post(type = "G"))
        assertTrue(settings.reply())
        assertFalse(settings.reply(following = false))
        assertTrue(settings.reply(following = false, mentioned = true))
    }

    @Test
    fun aChannelsOwnSettingGoesBeforeTheUsers() {
        assertTrue(settings.copy(channelPush = "all").post())
        assertFalse(settings.copy(channelPush = "none").post(mentioned = true))
        assertFalse(settings.copy(channelPush = "none").reply(mentioned = true))
        assertFalse(settings.copy(channelPush = "mention", channelThreads = "mention").reply())
        assertTrue(settings.copy(channelPush = "default").post(mentioned = true))
    }

    @Test
    fun allMessagesLeavesOutThreadsNotFollowed() {
        assertFalse(settings.copy(push = "all").reply(following = false))
        assertTrue(settings.copy(push = "all").post())
    }

    @Test
    fun mutedChannelsAndDoNotDisturbKeepQuiet() {
        assertFalse(settings.copy(muted = true).post(mentioned = true))
        assertTrue(settings.copy(muted = true).reply())
        assertFalse(settings.copy(busy = true).post(mentioned = true))
        assertFalse(settings.copy(busy = true).reply())
        assertFalse(settings.copy(push = "none").post(mentioned = true))
    }

    @Test
    fun titledLikeTheServersPushes() {
        val posted = LiveEvent.Posted("c1", "O", "", "u1", 1, emptySet(), id = "p1", message = "hi", channelName = "Web")
        assertEquals("Web", posted.notification("Alice").title)
        assertEquals("c1", posted.notification("Alice").conversation)
        assertEquals("Alice", posted.copy(channelType = "D").notification("Alice").title)
        val reply = posted.copy(rootId = "r1").notification("Alice")
        assertEquals("Reply in Web", reply.title)
        assertEquals("r1", reply.conversation)
    }
}

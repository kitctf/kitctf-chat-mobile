package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Test

class CatchUpTest {
    private fun channel(id: String, lastPost: Long, unread: Boolean = true, mentions: Int = 0) =
        Channel(id, id, "O", lastPost, unread = unread, mentions = mentions)

    private fun post(id: String, created: Long, author: String = "alice") =
        Post(id, author, author, "", created, edited = false, system = false, replies = 0, files = emptyList())

    @Test
    fun mentionsComeFirstThenTheLatest() {
        val queue = catchUpQueue(listOf(
            channel("quiet", 50, unread = false),
            channel("old", 10),
            channel("new", 40),
            channel("mentioned", 20, mentions = 2),
            channel("muted-mention", 5, unread = false, mentions = 1),
        ))
        assertEquals(listOf("mentioned", "muted-mention", "new", "old"), queue.map { it.key })
    }

    @Test
    fun unreadThreadsQueueAmongTheConversations() {
        fun thread(id: String, channelId: String, lastReplyAt: Long, replies: Int = 1, mentions: Int = 0) =
            FollowedThread(channelId, post(id, 1), lastReplyAt, lastViewedAt = 0, unreadReplies = replies, unreadMentions = mentions)
        val queue = catchUpQueue(
            listOf(channel("read", 90, unread = false), channel("unread", 20)),
            listOf(
                thread("later", "read", 30),
                thread("mentioned", "unread", 10, mentions = 1),
                thread("seen", "read", 40, replies = 0),
                thread("elsewhere", "gone", 50),
            ),
        )
        assertEquals(listOf("mentioned", "later", "unread"), queue.map { it.key })
    }

    @Test
    fun newMessagesAreThoseOfOthersFromTheLineOn() {
        val posts = listOf(post("d", 40), post("c", 30, author = "me"), post("b", 20), post("a", 10))
        assertEquals(2, newMessages(posts, unreadFrom = "b", me = "me"))
        assertEquals(0, newMessages(posts, unreadFrom = null, me = "me"))
    }
}

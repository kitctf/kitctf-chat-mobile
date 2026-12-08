package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class ThreadReadStateUiTest : WorkspaceTestCase() {
    private val requests = ConcurrentLinkedQueue<String>()
    private val markedAllRead = AtomicBoolean(false)

    private fun json(body: String) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun inboxWorkspace(request: RecordedRequest): MockResponse? {
        val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4") ?: return null
        requests.add("${request.method} $path")
        return when (path) {
            "/users/me/teams/team/threads" -> {
                val unreadReplies = if (markedAllRead.get()) 0 else 3
                if (unreadReplies == 0 && request.requestUrl?.queryParameter("unread") == "true") {
                    return json("""{"total_unread_threads":0,"threads":[]}""")
                }
                json("""{
                    "total_unread_threads":${if (unreadReplies > 0) 1 else 0},
                    "threads":[{
                        "id":"root","post":{
                            "id":"root","channel_id":"alpha","user_id":"other",
                            "message":"Followed unread root","create_at":1000
                        },
                        "reply_count":3,"last_reply_at":3000,"last_viewed_at":1000,
                        "unread_replies":$unreadReplies,"unread_mentions":0
                    }]
                }""")
            }
            "/users/ids" -> json("""[{"id":"other","username":"other"}]""")
            "/users/me/teams/team/threads/read" -> {
                markedAllRead.set(true)
                json("{}")
            }
            else -> null
        }
    }

    @Test
    fun markAllThreadsReadClearsPopulatedUnreadInbox() {
        launchWorkspace(respond = ::inboxWorkspace)
        waitForText("Bravo")
        compose.onNodeWithContentDescription("Threads", substring = true).performClick()
        waitForText("Followed unread root")
        compose.onNodeWithText("Unread 1").assertIsDisplayed()
        compose.onNodeWithText("Unread 1").performClick()
        waitForText("Followed unread root")

        compose.onNodeWithContentDescription("Mark all as read").performClick()
        waitForText("Mark all threads as read?")
        compose.onNodeWithText("Mark as read").performClick()

        compose.waitUntil(10_000) { markedAllRead.get() && requests.count { it == "GET /users/me/teams/team/threads" } >= 2 }
        waitForText("No unread threads")
        compose.onNodeWithText("Followed unread root").assertDoesNotExist()
        compose.onNodeWithText("All").performClick()
        waitForText("Followed unread root")
        compose.onNodeWithText("Followed unread root").assertIsDisplayed()
        assertTrue(requests.contains("PUT /users/me/teams/team/threads/read"))
    }

    /** The inbox workspace, with [unread] as the messages the user has not read in the thread's channel. */
    private fun channelWithUnread(vararg unread: String): (RecordedRequest) -> MockResponse? = { request ->
        fun page(vararg posts: Pair<String, String>) = json("""{"order":[${posts.joinToString { "\"${it.first}\"" }}],
            "posts":{${posts.joinToString { (id, root) ->
                val created = mapOf("root" to 1000, "reply" to 2000, "later" to 4000).getValue(id)
                """"$id":{"id":"$id","root_id":"$root","channel_id":"alpha","user_id":"other",
                    "message":"Message $id","create_at":$created}"""
            }}}}""")
        when (request.requestUrl?.encodedPath?.removePrefix("/api/v4")) {
            "/posts/root/thread" -> page("root" to "", "reply" to "root")
            "/channels/alpha/members/me" -> json("""{"last_viewed_at":500}""")
            "/users/tester/channels/alpha/posts/unread" -> {
                requests.add("unread")
                page(*unread.map { it to "" }.toTypedArray())
            }
            else -> inboxWorkspace(request)
        }
    }

    private fun openThreadFromInbox() {
        waitForText("Bravo")
        compose.onNodeWithContentDescription("Threads", substring = true).performClick()
        waitForText("Followed unread root")
        compose.onNodeWithText("Followed unread root").performClick()
        waitForText("Message reply")
    }

    @Test
    fun seeingAThreadsStartReadsTheChannelWhenOnlyItsMessageIsUnread() {
        launchWorkspace(respond = channelWithUnread("root"))
        openThreadFromInbox()
        compose.waitUntil(10_000) { "POST /channels/members/me/view" in requests }
    }

    @Test
    fun seeingAThreadsStartLeavesOtherUnreadMessagesAlone() {
        launchWorkspace(respond = channelWithUnread("later", "root"))
        openThreadFromInbox()
        compose.waitUntil(10_000) { "unread" in requests }
        Thread.sleep(1_000)
        assertFalse("POST /channels/members/me/view" in requests)
    }
}

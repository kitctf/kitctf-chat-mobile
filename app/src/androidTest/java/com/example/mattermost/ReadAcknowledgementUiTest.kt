package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.filters.MediumTest
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class ReadAcknowledgementUiTest : WorkspaceTestCase() {
    private val requests = ConcurrentLinkedQueue<String>()
    private val lastReply = 60
    private val lastReplyTime = 2000L + lastReply * 1000L
    private val readPath = "/users/me/teams/team/threads/root/read/"

    private fun json(body: String) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun response(request: RecordedRequest): MockResponse? {
        val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4") ?: return null
        requests.add("${request.method} $path")
        return when (path) {
            "/channels/alpha" -> json("""{"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"}""")
            "/users/ids" -> json("""[{"id":"other","username":"other"}]""")
            "/users/me/teams/team/threads" -> json("""{
                "total_unread_threads":1,
                "threads":[{"id":"root","post":{"id":"root","channel_id":"alpha","user_id":"other",
                    "message":"Long followed thread","create_at":1000},
                    "reply_count":${lastReply + 1},"last_reply_at":$lastReplyTime,"last_viewed_at":2000,
                    "unread_replies":$lastReply,"unread_mentions":0}]
            }""")
            "/posts/root" -> json("""{"id":"root","channel_id":"alpha","user_id":"other","message":"Long followed thread","create_at":1000,"reply_count":20}""")
            "/posts/root/thread" -> {
                val replies = (0..lastReply).map { index ->
                    JSONObject().put("id", "reply-$index").put("root_id", "root")
                        .put("channel_id", "alpha").put("user_id", "other")
                        .put("message", if (index == 1) "First unread reply" else "Long thread reply $index")
                        .put("create_at", 2000L + index * 1000)
                }
                val root = JSONObject().put("id", "root").put("channel_id", "alpha")
                    .put("user_id", "other").put("message", "Long followed thread")
                    .put("create_at", 1000).put("reply_count", 20)
                val ordered = replies.reversed() + root
                val posts = JSONObject().apply { ordered.forEach { put(it.getString("id"), it) } }
                json(JSONObject().put("order", JSONArray(ordered.map { it.getString("id") }))
                    .put("posts", posts).toString())
            }
            "/users/me/teams/team/threads/root" -> json("""{"last_viewed_at":2000,"unread_replies":$lastReply}""")
            else -> if (path.startsWith(readPath)) json("{}") else null
        }
    }

    @Test
    fun followedThreadAcknowledgesOnlyAfterScrollingToLatestReply() {
        launchWorkspace(respond = ::response)
        waitForText("Bravo")
        compose.onNodeWithContentDescription("Threads", substring = true).performClick()
        waitForText("Long followed thread")
        compose.onNodeWithText("Long followed thread").performClick()

        waitForText("First unread reply")
        compose.onNodeWithText("First unread reply").assertIsDisplayed()
        val latest = compose.onNodeWithText("Long thread reply $lastReply")
        assertFalse("The fixture must open well above the newest reply", latest.isDisplayed())
        assertFalse("Viewing the first unread reply must not acknowledge the thread: $requests",
            requests.any { it.startsWith("PUT $readPath") })

        // Not by swiping: a fling into the end of the list starts a bounce that never settles on the test's clock.
        // The newest reply is the first item of the reversed list.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.waitUntil(10_000) { latest.isDisplayed() }
        latest.assertIsDisplayed()
        compose.waitUntil(10_000) { requests.any { it.startsWith("PUT $readPath") } }
        val timestamp = requests.first { it.startsWith("PUT $readPath") }.substringAfterLast('/').toLong()
        assertTrue("Read acknowledgement should include the latest reply", timestamp >= lastReplyTime)
    }
}

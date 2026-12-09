package com.example.mattermost

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

@MediumTest
class CatchUpUiTest : WorkspaceTestCase() {
    private val paths = ConcurrentLinkedQueue<String>()

    @Test
    fun catchUpLoadsUnreadFollowedThreadsBeforeInboxWasVisited() {
        launchWorkspace(respond = ::threadWorkspace)
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        compose.waitUntil(10_000) { paths.any { it.contains("threads?per_page=30&unread=true") } }
    }

    private fun threadWorkspace(request: RecordedRequest): MockResponse? {
        fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
        paths += request.requestUrl.toString()
        return when (request.requestUrl?.encodedPath?.removePrefix("/api/v4")) {
            "/users/me/teams/team/threads" -> json("""{
                "total_unread_threads":1,
                "threads":[{"id":"root","post":{"id":"root","channel_id":"alpha","user_id":"other",
                    "message":"Followed thread root","create_at":1000,"reply_count":1,"is_following":true},
                    "reply_count":1,"last_reply_at":2000,"last_viewed_at":1500,
                    "unread_replies":1,"unread_mentions":0}]
            }""")
            "/users/ids" -> json("""[{"id":"other","username":"other"}]""")
            "/posts/root" -> json(post("root", "Followed thread root", 1000, replies = 1).toString())
            "/posts/root/thread" -> {
                val root = post("root", "Followed thread root", 1000, replies = 1)
                val reply = post("reply", "Unread followed reply", 2000).put("root_id", "root")
                val ordered = listOf(reply, root)
                val posts = JSONObject().apply { ordered.forEach { put(it.getString("id"), it) } }
                json(JSONObject().put("order", JSONArray(ordered.map { it.getString("id") }))
                    .put("posts", posts).toString())
            }
            else -> null
        }
    }

    private fun post(id: String, message: String, created: Long, replies: Int = 0) = JSONObject()
        .put("id", id).put("channel_id", "alpha").put("user_id", "other")
        .put("message", message).put("create_at", created).put("reply_count", replies)
}

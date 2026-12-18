package com.example.mattermost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.filters.MediumTest
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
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

    @Test
    fun followedThreadCardsShowUnreadRepliesAndSwipeToKeepOrMarkRead() {
        launchWorkspace(respond = ::threadWorkspace)
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        waitForText("Unread reply one")
        compose.onNodeWithText("Unread reply one").performTouchInput { swipeLeft() }

        waitForText("Unread reply two")
        compose.onNodeWithText("Unread reply two").assertIsDisplayed()
        compose.onNodeWithText("Unread reply two").performTouchInput { swipeRight() }
        waitForText("All caught up")
        compose.onNodeWithText("You read 1 of 2; the rest stay unread.").assertIsDisplayed()

        compose.waitUntil(10_000) { paths.any { it.contains("/threads/root-two/read/") } }
        assertTrue("Swiping left should leave the first thread unread", paths.none {
            it.contains("/threads/root-one/read/")
        })
    }

    @Test
    fun aCardFollowsTheFingerUpAndSidewaysAndFliesOffWhenLetGoPastTheEdge() {
        launchWorkspace(respond = ::threadWorkspace)
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        waitForText("Unread reply one")
        compose.onNodeWithText("Unread reply one").performTouchInput {
            down(center)
            moveBy(Offset(width * 0.15f, -height * 0.1f))
            moveBy(Offset(width * 0.25f, -height * 0.1f))
            moveBy(Offset(width * 0.2f, 0f))
            up()
        }
        waitForText("Unread reply two")
        compose.waitUntil(10_000) { paths.any { it.contains("/threads/root-one/read/") } }
    }

    @Test
    fun aCardLetGoBeforeTheEdgeComesBack() {
        launchWorkspace(respond = ::threadWorkspace)
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        waitForText("Unread reply one")
        compose.onNodeWithText("Unread reply one").performTouchInput {
            down(center)
            moveBy(Offset(width * 0.15f, -height * 0.1f))
            moveBy(Offset(-width * 0.1f, height * 0.05f))
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Unread reply one").assertIsDisplayed()
        assertTrue("It was not given up", paths.none { "/threads/root-one/read/" in it })
    }

    @Test
    fun undoBringsBackACardThatWasLeftUnread() {
        launchWorkspace(respond = ::threadWorkspace)
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        waitForText("Unread reply one")
        compose.onNode(hasText("Keep unread") and hasClickAction()).performClick()
        waitForText("Unread reply two")

        compose.onNodeWithText("Undo").performClick()
        waitForText("Unread reply one")
        compose.onNodeWithText("Unread reply one").assertIsDisplayed()
        compose.onAllNodesWithText("Undo").assertCountEquals(0)
        assertTrue("Nothing was read, so nothing needs to be unread again", paths.none { "/set_unread/" in it })
    }

    @Test
    fun undoMarksAThreadThatWasReadUnreadAgainAndBringsItBack() {
        launchWorkspace(respond = ::threadWorkspace)
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        waitForText("Unread reply one")
        compose.onNode(hasText("Mark as read") and hasClickAction()).performClick()
        waitForText("Unread reply two")
        compose.waitUntil(10_000) { paths.any { it.contains("/threads/root-one/read/") } }

        compose.onNodeWithText("Undo").performClick()
        waitForText("Unread reply one")
        compose.onNodeWithText("Unread reply one").assertIsDisplayed()
        compose.waitUntil(10_000) { paths.any { it.contains("/threads/root-one/set_unread/reply-one") } }
    }

    @Test
    fun openButtonFromFollowedThreadCardOpensThatThread() {
        launchWorkspace(respond = ::threadWorkspace)
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        waitForText("Unread reply one")
        compose.onNodeWithText("Open").performClick()

        waitForText("Thread")
        compose.onNodeWithText("Followed thread one").assertIsDisplayed()
        compose.onNodeWithText("Unread reply one").assertIsDisplayed()
    }

    @Test
    fun tappingAReplyOnACatchUpCardOpensItsThread() {
        launchWorkspace(respond = ::threadWorkspace)
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        waitForText("Unread reply one")
        compose.onNodeWithText("Unread reply one").performClick()

        waitForText("Thread")
        compose.onNodeWithText("Followed thread one").assertIsDisplayed()
        compose.onNodeWithText("Unread reply one").assertIsDisplayed()
    }

    private fun threadWorkspace(request: RecordedRequest): MockResponse? {
        fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
        paths += request.requestUrl.toString()
        val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4").orEmpty()
        if (path.startsWith("/users/me/teams/team/threads/") && ("/read/" in path || "/set_unread/" in path)) {
            return json("{}")
        }
        return when (path) {
            "/users/me/teams/team/threads" -> json("""{
                "total_unread_threads":2,
                "threads":[
                    {"id":"root-one","post":{"id":"root-one","channel_id":"alpha","user_id":"other",
                    "message":"Followed thread one","create_at":3000,"reply_count":1,"is_following":true},
                    "reply_count":1,"last_reply_at":4000,"last_viewed_at":3500,
                    "unread_replies":1,"unread_mentions":0},
                    {"id":"root-two","post":{"id":"root-two","channel_id":"alpha","user_id":"other",
                    "message":"Followed thread two","create_at":1000,"reply_count":1,"is_following":true},
                    "reply_count":1,"last_reply_at":2000,"last_viewed_at":1500,
                    "unread_replies":1,"unread_mentions":0}
                ]
            }""")
            "/users/ids" -> json("""[{"id":"other","username":"other"}]""")
            "/posts/root-one/thread", "/posts/root-two/thread" -> {
                val rootId = path.substringAfter("/posts/").substringBefore('/')
                val number = if (rootId == "root-one") "one" else "two"
                val time = if (number == "one") 3000L else 1000L
                val root = post(rootId, "Followed thread $number", time, replies = 1)
                val reply = post("reply-$number", "Unread reply $number", time + 1000).put("root_id", rootId)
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

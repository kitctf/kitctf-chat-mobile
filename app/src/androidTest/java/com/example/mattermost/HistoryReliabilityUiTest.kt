package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class HistoryReliabilityUiTest : WorkspaceTestCase() {
    @Test
    fun overlappingOlderPageKeepsOneCopyOfEachMessage() {
        val cursors = mutableListOf<String>()
        launchWorkspace { request ->
            if (request.requestUrl?.encodedPath != "/api/v4/channels/alpha/posts") null else {
                val before = request.requestUrl?.queryParameter("before")
                synchronized(cursors) { cursors.add(before ?: "initial") }
                val posts = if (before == null) {
                    listOf(historyPost("new", "Newest message", 3), historyPost("overlap", "Shared boundary", 2))
                } else {
                    listOf(historyPost("overlap", "Shared boundary", 2), historyPost("old", "Older message", 1))
                }
                historyResponse(posts, hasOlder = before == null)
            }
        }
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Older message")
        compose.onNodeWithText("Newest message").assertIsDisplayed()
        compose.onNodeWithText("Older message").assertIsDisplayed()
        assertEquals(1, compose.onAllNodes(hasText("Shared boundary")).fetchSemanticsNodes().size)
        assertTrue(synchronized(cursors) { "overlap" in cursors })
    }

    @Test
    fun liveEventsAndReconnectReconcileVisibleHistory() {
        val socket = AtomicReference<WebSocket>()
        val current = AtomicReference(listOf(historyPost("live", "Original message", 1)))
        launchWorkspace { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/channels/alpha/posts" -> historyResponse(current.get())
                "/api/v4/websocket" -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        socket.set(webSocket)
                        webSocket.send("""{"event":"hello"}""")
                    }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                    }
                })
                else -> null
            }
        }
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Original message")
        compose.waitUntil(10_000) { socket.get() != null }

        val edited = historyPost("live", "Edited message", 1)
        current.set(listOf(edited))
        socket.get().send(historyEvent("post_edited", edited))
        waitForText("Edited message")
        compose.onNodeWithText("Edited message").assertIsDisplayed()
        compose.onNodeWithText("Original message").assertDoesNotExist()

        current.set(emptyList())
        socket.get().send(historyEvent("post_deleted", edited))
        waitForText("No messages yet")
        compose.onNodeWithText("Edited message").assertDoesNotExist()

        // The server changes silently while the live socket goes away.
        val disconnected = socket.get()
        current.set(listOf(historyPost("offline", "Message missed while disconnected", 2)))
        assertTrue(disconnected.close(1012, "Fixture restarts"))
        compose.waitUntil(10_000) { socket.get() !== disconnected }
        waitForText("Message missed while disconnected")
        compose.onNodeWithText("Message missed while disconnected").assertIsDisplayed()
    }
}

private fun historyPost(id: String, message: String, second: Int) = JSONObject()
    .put("id", id)
    .put("message", message)
    .put("channel_id", "alpha")
    .put("user_id", "tester")
    .put("create_at", 1_760_000_000_000L + second * 1_000L)

private fun historyResponse(posts: List<JSONObject>, hasOlder: Boolean = false): MockResponse {
    val body = JSONObject()
        .put("order", JSONArray(posts.map { it.getString("id") }))
        .put("posts", JSONObject(posts.associateBy { it.getString("id") }))
        .put("prev_post_id", if (hasOlder) "more" else "")
    return MockResponse().setHeader("Content-Type", "application/json").setBody(body.toString())
}

private fun historyEvent(event: String, post: JSONObject): String = JSONObject()
    .put("event", event)
    .put("broadcast", JSONObject().put("channel_id", "alpha"))
    .put("data", JSONObject().put("post", post.toString()))
    .toString()

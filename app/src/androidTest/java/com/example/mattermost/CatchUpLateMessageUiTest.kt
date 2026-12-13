package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.filters.MediumTest
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Somebody writes while a Catch up card is open. */
@MediumTest
class CatchUpLateMessageUiTest : WorkspaceTestCase() {
    private val requests = Collections.synchronizedList(mutableListOf<String>())
    private val written = AtomicBoolean(false)

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun post(id: String, message: String, created: Long) =
        """"$id":{"id":"$id","channel_id":"alpha","user_id":"other","message":"$message","create_at":$created}"""

    private fun workspace(request: RecordedRequest): MockResponse? {
        val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4")
        requests += "${request.method} $path"
        val unread = post("new", "Alpha unread message", 2000)
        val earlier = post("old", "Earlier message", 500)
        val late = post("late", "Written while you read", 3000)
        return when (path) {
            "/users/me/teams/team/channels" -> json("""[
                {"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team","total_msg_count_root":2,"last_post_at":2000},
                {"id":"bravo","name":"bravo","display_name":"Bravo","type":"O","team_id":"team","total_msg_count_root":1,"last_post_at":100}
            ]""")
            "/users/me/teams/team/channels/members" -> json("""[
                {"channel_id":"alpha","msg_count_root":1}, {"channel_id":"bravo","msg_count_root":1}
            ]""")
            "/channels/alpha/members/me" -> json("""{"last_viewed_at":1000}""")
            "/users/tester/channels/alpha/posts/unread" ->
                json("""{"order":["new","old"],"posts":{$unread,$earlier}}""")
            // The latest messages, which include what came after the card loaded.
            "/channels/alpha/posts" -> if (written.get()) {
                json("""{"order":["late","new","old"],"posts":{$late,$unread,$earlier}}""")
            } else json("""{"order":["new","old"],"posts":{$unread,$earlier}}""")
            "/users/tester/posts/late/set_unread" -> json("{}")
            else -> null
        }
    }

    /** Returns once the app has stopped asking the server for things. */
    private fun waitForQuiet() {
        var before: Int
        do {
            before = requests.size
            Thread.sleep(700)
        } while (requests.size != before)
    }

    private fun openCard() = launchWorkspace(respond = ::workspace).also {
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        waitForText("Alpha unread message")
    }

    @Test
    fun aMessageThatArrivesWhileACardIsOpenAppearsOnIt() {
        val server = openCard()
        written.set(true)
        server.emit("""{"event":"posted","broadcast":{"channel_id":"alpha"}}""")
        waitForText("Written while you read")
        compose.onNodeWithText("Written while you read").assertIsDisplayed()

        compose.onNodeWithText("Alpha unread message").performTouchInput { swipeRight() }
        waitForText("All caught up")
        compose.waitUntil(10_000) { requests.contains("POST /channels/members/me/view") }
        assertTrue("What the card showed is read, so nothing is to be unread again: $requests",
            requests.none { it.endsWith("/set_unread") })
    }

    @Test
    fun aMessageTheCardNeverShowedStaysUnreadWhenItIsMarkedRead() {
        val server = openCard()
        // Once the websocket is up and the card has settled. Marking one that is still refreshing reads it without
        // looking for what it didn't show, as it can't tell what the refresh will bring.
        compose.waitUntil(10_000) { runCatching { server.emit("{}") }.isSuccess }
        waitForQuiet()
        // Nothing told the app, so the card doesn't have it.
        written.set(true)
        compose.onNodeWithText("Alpha unread message").performTouchInput { swipeRight() }
        waitForText("All caught up")
        compose.waitUntil(10_000) { requests.contains("POST /users/tester/posts/late/set_unread") }
        val seen = requests.toList()
        assertEquals("The channel is read, and then unread from the message that wasn't shown: $seen", true,
            seen.indexOf("POST /channels/members/me/view") in 0 until seen.indexOf("POST /users/tester/posts/late/set_unread"))
    }
}

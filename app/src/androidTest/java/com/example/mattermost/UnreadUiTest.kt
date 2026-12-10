package com.example.mattermost

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.filters.MediumTest
import java.util.Collections
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

@MediumTest
class UnreadUiTest : WorkspaceTestCase() {
    private val viewed = Collections.synchronizedList(mutableListOf<String>())

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun unreadWorkspace(request: RecordedRequest): MockResponse? {
        val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4")
        return when (path) {
            "/users/me/teams/team/channels" -> json("""[
                {"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team","total_msg_count_root":2,"last_post_at":2000},
                {"id":"bravo","name":"bravo","display_name":"Bravo","type":"O","team_id":"team","total_msg_count_root":2,"last_post_at":3000}
            ]""")
            "/users/me/teams/team/channels/members" -> json("""[
                {"channel_id":"alpha","msg_count_root":1}, {"channel_id":"bravo","msg_count_root":1}
            ]""")
            "/channels/alpha" -> json("""{"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"}""")
            "/channels/alpha/members/me", "/channels/bravo/members/me" -> json("""{"last_viewed_at":1000}""")
            "/users/tester/channels/alpha/posts/unread" -> json(posts("alpha", "Alpha unread message"))
            "/users/tester/channels/bravo/posts/unread" -> json(posts("bravo", "Bravo unread message"))
            // The latest messages are the same ones; a refresh of a card must not change what it shows.
            "/channels/alpha/posts" -> json(posts("alpha", "Alpha unread message"))
            "/channels/bravo/posts" -> json(posts("bravo", "Bravo unread message"))
            "/channels/members/me/view" -> {
                viewed.add(JSONObject(request.body.readUtf8()).getString("channel_id"))
                json("{}")
            }
            else -> null
        }
    }

    private fun posts(channel: String, message: String): String = """{
        "order":["new-$channel","old-$channel"],
        "posts":{
          "new-$channel":{"id":"new-$channel","channel_id":"$channel","user_id":"other","message":"$message","create_at":2000},
          "old-$channel":{"id":"old-$channel","channel_id":"$channel","user_id":"other","message":"Earlier message in $channel","create_at":500}
        }
    }"""

    @Test
    fun catchUpSwipesKeepFirstUnreadAndMarkSecondRead() {
        launchWorkspace(respond = ::unreadWorkspace)
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        waitForText("Bravo unread message")
        compose.onNodeWithText("Bravo unread message").assertIsDisplayed()
        compose.onNodeWithText("Bravo unread message").performTouchInput { swipeLeft() }

        waitForText("Alpha unread message")
        assertEquals(emptyList<String>(), viewed.toList())
        compose.onNodeWithText("Alpha unread message").performTouchInput { swipeRight() }
        waitForText("All caught up")
        compose.onNodeWithText("You read 1 of 2; the rest stay unread.").assertIsDisplayed()
        compose.waitUntil(10_000) { viewed.contains("alpha") }
        assertEquals(listOf("alpha"), viewed.toList())
    }

    @Test
    fun notificationLaunchOpensChannelAtFirstUnreadMessage() {
        val intent = Intent(context, MainActivity::class.java).setAction(Notifier.ACTION_OPEN)
            .putExtra(Notifier.EXTRA_CHANNEL, "alpha")
            .putExtra(Notifier.EXTRA_POST, "new-alpha")
        launchWorkspace(intent, ::unreadWorkspace)
        waitForText("Alpha unread message")
        compose.onNodeWithText("Alpha unread message").assertIsDisplayed()
        compose.onNodeWithText("New messages").assertIsDisplayed()
    }

    @Test
    fun backArrowSignalsUnreadMessagesInAnotherChannel() {
        launchWorkspace(respond = ::unreadWorkspace)
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Alpha unread message")

        compose.onNodeWithContentDescription("Back, more unread").assertIsDisplayed()
    }
}

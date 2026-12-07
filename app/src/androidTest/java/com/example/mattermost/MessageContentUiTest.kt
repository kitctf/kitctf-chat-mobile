package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicReference
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

@MediumTest
class MessageContentUiTest : WorkspaceTestCase() {
    @Test
    fun channelInfoShowsMembersAndOpensPinnedPost() {
        val pin = message().put("message", "Pinned channel rules")
        val timeline = """{"order":["card"],"posts":{"card":$pin}}"""
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users" -> MockResponse().setBody("""[{"id":"alice","username":"alice","first_name":"Alice"}]""")
                "/api/v4/channels/alpha/pinned", "/api/v4/channels/alpha/posts" -> MockResponse().setBody(timeline)
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Pinned channel rules")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Members (1)")
        compose.onNodeWithText("Channel info").assertIsDisplayed()
        compose.onNodeWithText("Alice").assertIsDisplayed()
        compose.onNodeWithText("Pinned channel rules").performClick()
        waitForText("Alpha")
        compose.waitUntil(10_000) { compose.onNodeWithText("Pinned channel rules").isDisplayed() }
        compose.onNodeWithText("Channel info").assertDoesNotExist()
    }

    @Test
    fun longPressReactionShowsWhoReactedAndOpensTheirProfile() {
        val user = """{"id":"alice","username":"alice","first_name":"Alice","last_name":"Example","position":"CTF teammate"}"""
        val post = message().put("metadata", JSONObject("""{
            "reactions":[{"user_id":"alice","emoji_name":"thumbsup"}]
        }"""))
        openPost(post) { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users/ids" -> MockResponse().setBody("[$user]")
                "/api/v4/users/alice" -> MockResponse().setBody(user)
                else -> null
            }
        }
        compose.onNodeWithContentDescription(":thumbsup:, 1 person").performTouchInput { longClick() }
        waitForText("Alice Example")
        compose.onNodeWithText("Alice Example").assertIsDisplayed().performClick()
        waitForText("CTF teammate")
        compose.onNodeWithText("CTF teammate").assertIsDisplayed()
    }

    @Test
    fun integrationCardSendsActionCookie() {
        val body = AtomicReference<String>()
        val post = message().put("props", JSONObject("""{
            "attachments":[{"title":"GIF preview","actions":[
                {"id":"send","name":"Send GIF"},
                {"id":"shuffle","name":"Shuffle","cookie":"gif-selection"},
                {"id":"cancel","name":"Cancel"}
            ]}]
        }"""))
        openPost(post) { request ->
            if (request.requestUrl?.encodedPath == "/api/v4/posts/card/actions/shuffle" && request.method == "POST") {
                body.set(request.body.readUtf8())
                MockResponse().setBody("{}")
            } else null
        }
        compose.onNodeWithText("GIF preview").assertIsDisplayed()
        compose.onNodeWithText("Send GIF").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Shuffle").performClick()
        compose.waitUntil(10_000) { body.get() != null }
        assertEquals("gif-selection", JSONObject(body.get()).getString("cookie"))
    }

    private fun openPost(post: JSONObject, respond: (RecordedRequest) -> MockResponse?) {
        launchWorkspace(respond = { request ->
            if (request.requestUrl?.encodedPath == "/api/v4/channels/alpha/posts") {
                MockResponse().setBody("""{"order":["card"],"posts":{"card":$post}}""")
            } else respond(request)
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("A test post")
    }

    private fun message() = JSONObject().put("id", "card").put("channel_id", "alpha")
        .put("user_id", "tester").put("message", "A test post").put("create_at", 1_760_000_000_000L)
}

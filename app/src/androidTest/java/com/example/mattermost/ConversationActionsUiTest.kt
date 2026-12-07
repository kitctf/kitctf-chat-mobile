package com.example.mattermost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicReference
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

@MediumTest
class ConversationActionsUiTest : WorkspaceTestCase() {
    @Test
    fun swipeQuotesAndTapOpensThread() {
        openAlpha { request ->
            if (request.requestUrl?.encodedPath == "/api/v4/posts/welcome/thread") {
                val root = welcomePost("Welcome to Alpha")
                val reply = JSONObject().put("id", "reply").put("root_id", "welcome")
                    .put("channel_id", "alpha").put("user_id", "tester")
                    .put("message", "This is a thread reply").put("create_at", 1_760_000_001_000L)
                MockResponse().setBody("""{"order":["reply","welcome"],"posts":{"welcome":$root,"reply":$reply}}""")
            } else null
        }
        val message = compose.onNodeWithText("Welcome to Alpha")
        message.performTouchInput {
            swipe(Offset(width * 0.15f, center.y), Offset(width * 0.8f, center.y))
        }
        compose.onNodeWithText("Replying to tester").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cancel reply").performClick()
        compose.onNodeWithText("Replying to tester").assertDoesNotExist()

        message.performClick()
        waitForText("This is a thread reply")
        compose.onNodeWithText("Thread").assertIsDisplayed()
        compose.onNodeWithText("This is a thread reply").assertIsDisplayed()
    }

    @Test
    fun longPressOpensSlimMenuAndEditUsesComposer() {
        val edit = AtomicReference<String>()
        openAlpha { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/posts/welcome/patch" -> {
                    assertEquals("PUT", request.method)
                    val message = JSONObject(request.body.readUtf8()).getString("message")
                    edit.set(message)
                    MockResponse().setBody(welcomePost(message).toString())
                }
                "/api/v4/channels/alpha/posts" -> edit.get()?.let { message ->
                    val post = welcomePost(message)
                    MockResponse().setBody("""{"order":["welcome"],"posts":{"welcome":$post}}""")
                }
                else -> null
            }
        }
        compose.onNodeWithText("Welcome to Alpha").performTouchInput { longClick() }
        waitForText("Edit")
        compose.onNodeWithText("Copy text").assertIsDisplayed()
        compose.onNodeWithText("Reply in thread").assertDoesNotExist()
        compose.onNodeWithText("Quote").assertDoesNotExist()
        compose.onNodeWithText("Select text").assertDoesNotExist()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Editing message").assertIsDisplayed()

        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        composer.check(matches(withText("Welcome to Alpha")))
        composer.perform(replaceText("Edited from the composer"))
        compose.onNodeWithContentDescription("Save").performClick()
        waitForText("Edited from the composer")
        compose.onNodeWithText("Edited from the composer").assertIsDisplayed()
        compose.onNodeWithText("Editing message").assertDoesNotExist()
        assertEquals("Edited from the composer", edit.get())
    }

    private fun openAlpha(respond: (RecordedRequest) -> MockResponse?) {
        launchWorkspace(respond = respond)
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
    }

    private fun welcomePost(message: String): JSONObject = JSONObject()
        .put("id", "welcome").put("channel_id", "alpha").put("user_id", "tester")
        .put("message", message).put("create_at", 1_760_000_000_000L).put("edit_at", 1_760_000_002_000L)
}

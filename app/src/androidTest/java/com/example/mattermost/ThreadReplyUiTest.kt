package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import okhttp3.mockwebserver.MockResponse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class ThreadReplyUiTest : WorkspaceTestCase() {
    @Test
    fun sendsReplyToThreadAndRequiresConfirmationToDeleteIt() {
        val submitted = AtomicReference<String>()
        val deleted = AtomicBoolean()
        val root = JSONObject().put("id", "welcome").put("channel_id", "alpha")
            .put("user_id", "tester").put("message", "Welcome to Alpha").put("create_at", 1_760_000_000_000L)
        val text = "Reply sent to the thread"
        val reply = JSONObject().put("id", "test-reply").put("root_id", "welcome").put("channel_id", "alpha")
            .put("user_id", "tester").put("message", text).put("create_at", 1_760_000_001_000L)
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/posts/welcome/thread" -> {
                    val body = if (submitted.get() == null || deleted.get()) {
                        """{"order":["welcome"],"posts":{"welcome":$root}}"""
                    } else {
                        """{"order":["test-reply","welcome"],"posts":{"test-reply":$reply,"welcome":$root}}"""
                    }
                    MockResponse().setBody(body)
                }
                "/api/v4/posts" -> {
                    submitted.set(request.body.readUtf8())
                    MockResponse().setBody(reply.toString())
                }
                "/api/v4/posts/test-reply" -> {
                    deleted.set(request.method == "DELETE")
                    MockResponse().setBody("{}")
                }
                else -> null
            }
        })
        waitForText("Bravo")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
        compose.onNodeWithText("Welcome to Alpha").performClick()
        waitForText("Thread")
        onView(isAssignableFrom(MessageEditText::class.java)).perform(replaceText(text))
        compose.onNodeWithContentDescription("Send").performClick()
        waitForText(text)
        compose.onNodeWithText(text).assertIsDisplayed()
        val body = JSONObject(submitted.get())
        assertEquals("welcome", body.getString("root_id"))
        assertEquals(text, body.getString("message"))

        fun requestDeletion() {
            compose.onNodeWithText(text).performTouchInput { longClick() }
            compose.onNodeWithText("Delete").performClick()
            compose.onNodeWithText("Delete message?").assertIsDisplayed()
        }
        requestDeletion()
        compose.onNodeWithText("Cancel").performClick()
        assertFalse(deleted.get())
        compose.onNodeWithText(text).assertIsDisplayed()

        requestDeletion()
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil(10_000) { deleted.get() && !compose.onNodeWithText(text).isDisplayed() }
        assertTrue(deleted.get())
        compose.onNodeWithText(text).assertDoesNotExist()
    }
}

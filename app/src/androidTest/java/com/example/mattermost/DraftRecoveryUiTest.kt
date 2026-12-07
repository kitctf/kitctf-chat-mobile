package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.filters.MediumTest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import okhttp3.mockwebserver.MockResponse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class DraftRecoveryUiTest : WorkspaceTestCase() {
    @Test
    fun failedSendSurvivesRelaunchAndRetryUsesTheSamePendingId() {
        val attempts = ConcurrentLinkedQueue<Pair<String, String>>()
        val delivered = AtomicReference<String>()
        val draft = "Keep this draft after the send fails"
        val workspace = launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/posts" -> {
                    val body = JSONObject(request.body.readUtf8())
                    val message = body.getString("message")
                    attempts += body.getString("pending_post_id") to message
                    if (attempts.size == 1) MockResponse().setResponseCode(500)
                    else {
                        val post = JSONObject().put("id", "retry-post").put("channel_id", "alpha")
                            .put("user_id", "tester").put("message", message).put("create_at", 1_760_000_001_000L)
                        delivered.set(post.toString())
                        MockResponse().setBody(post.toString())
                    }
                }
                "/api/v4/channels/alpha/posts" -> delivered.get()?.let { post ->
                    MockResponse().setBody("""{"order":["retry-post"],"posts":{"retry-post":$post}}""")
                }
                else -> null
            }
        })
        openAlpha()
        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        composer.perform(replaceText(draft))
        compose.onNodeWithContentDescription("Send").performClick()
        waitForText("Couldn’t send. Your draft is still here.")

        val store = DraftStore(context, workspace.session.server, Person("tester", "tester", "tester"))
        compose.waitUntil(10_000) { store.read().values.any { it.message == draft && it.error != null } }
        relaunchWorkspace()
        openAlpha()
        waitForText("Check the conversation before retrying this draft.")
        composer.check(matches(withText(draft)))
        compose.onNodeWithContentDescription("Send").performClick()
        waitForText(draft)

        compose.onNodeWithText(draft).assertIsDisplayed()
        composer.check(matches(withText("")))
        val requests = attempts.toList()
        assertEquals(2, requests.size)
        assertTrue(requests.first().first.startsWith("tester:"))
        assertEquals(requests.first(), requests.last())
        assertEquals(draft, requests.last().second)
    }

    private fun openAlpha() {
        waitForText("Bravo")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
    }
}

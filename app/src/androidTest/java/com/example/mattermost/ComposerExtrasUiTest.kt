package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@MediumTest
class ComposerExtrasUiTest : WorkspaceTestCase() {
    @Test
    fun theEmojiButtonInsertsTheChosenEmojiAtTheCursor() {
        launchWorkspace()
        openAlpha()
        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        composer.perform(click(), typeText("hi"))
        compose.onNodeWithContentDescription("Add an emoji").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(":grinning:").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription(":grinning:").onFirst().performClick()
        composer.check(matches(withText("hi :grinning: ")))
    }

    @Test
    fun holdingAnEmojiOffersItsSkinTonesAndTheOneChosenBecomesTheDefault() {
        InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("emoji", Context.MODE_PRIVATE)
            .edit().clear().commit()
        launchWorkspace()
        openAlpha()
        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        compose.onNodeWithContentDescription("Add an emoji").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("People & body").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("People & body").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(":wave:").fetchSemanticsNodes().isNotEmpty() }
        // Each emoji is there once, without its variants.
        compose.onAllNodesWithContentDescription(":wave_dark_skin_tone:").assertCountEquals(0)
        compose.onAllNodesWithContentDescription(":wave:").onFirst().performTouchInput { longClick() }
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(":wave_dark_skin_tone:").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(":wave_dark_skin_tone:").performClick()
        composer.check(matches(withText(":wave_dark_skin_tone: ")))
        // The panel stays up, and the emoji now comes in that tone.
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(":wave:").fetchSemanticsNodes().isEmpty() }
        compose.onAllNodesWithContentDescription(":wave_dark_skin_tone:").assertCountEquals(1)
    }

    @Test
    fun theEmojiPanelStaysUpWhileEmojisArePickedAndGivesWayToTheKeyboard() {
        launchWorkspace()
        openAlpha()
        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        composer.perform(click(), typeText("hi"))
        compose.onNodeWithContentDescription("Add an emoji").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(":grinning:").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Show the keyboard").assertIsDisplayed()
        compose.onAllNodesWithContentDescription(":grinning:").onFirst().performClick()
        compose.onAllNodesWithContentDescription(":smiley:").onFirst().performClick()
        composer.check(matches(withText("hi :grinning: :smiley: ")))
        // Still there for another, and the button goes back to the emoji.
        compose.onNodeWithContentDescription("Show the keyboard").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Add an emoji").fetchSemanticsNodes().isNotEmpty() }
        // The panel goes once the keyboard has come up in its place.
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(":grinning:").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun serverCommandSuggestionCompletesAndExecutesInChannel() {
        val lookup = AtomicReference<HttpUrl>()
        val execution = AtomicReference<String>()
        val workspace = launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/teams/team/commands/autocomplete_suggestions" -> {
                    if (request.requestUrl?.queryParameter("user_input") == "/gi") lookup.set(request.requestUrl)
                    MockResponse().setBody("""[{"Complete":"gif","Suggestion":"gif","Description":"Find an animated GIF"}]""")
                }
                "/api/v4/commands/execute" -> {
                    execution.set(request.body.readUtf8())
                    MockResponse().setBody("{}")
                }
                else -> null
            }
        })
        openAlpha()
        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        composer.perform(click(), typeText("/gi"))
        waitForText("Find an animated GIF")
        assertEquals("/gi", lookup.get().queryParameter("user_input"))
        assertEquals("alpha", lookup.get().queryParameter("channel_id"))
        assertEquals("", lookup.get().queryParameter("root_id"))
        compose.onNodeWithText("Find an animated GIF").performClick()
        composer.check(matches(withText("/gif ")))
        composer.perform(typeText("cats"))
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitUntil(10_000) { execution.get() != null }
        val body = JSONObject(execution.get())
        assertEquals("/gif cats", body.getString("command"))
        assertEquals("alpha", body.getString("channel_id"))
        assertEquals("team", body.getString("team_id"))
        assertEquals("", body.getString("root_id"))
        assertNull(workspace.sentMessage)
    }

    @Test
    fun tappingReactionAddsAndRemovesOwnReaction() {
        val added = AtomicReference<String>()
        val removed = AtomicReference<String>()
        val reacted = AtomicBoolean(false)
        launchWorkspace(respond = { request ->
            when {
                request.requestUrl?.encodedPath == "/api/v4/channels/alpha/posts" -> {
                    val reactions = JSONArray().put(JSONObject().put("user_id", "alice").put("emoji_name", "heart"))
                    if (reacted.get()) reactions.put(JSONObject().put("user_id", "tester").put("emoji_name", "heart"))
                    val post = JSONObject().put("id", "card").put("channel_id", "alpha")
                        .put("user_id", "tester").put("message", "A test post").put("create_at", 1_760_000_000_000L)
                        .put("metadata", JSONObject().put("reactions", reactions))
                    MockResponse().setBody("""{"order":["card"],"posts":{"card":$post}}""")
                }
                request.requestUrl?.encodedPath == "/api/v4/reactions" && request.method == "POST" -> {
                    reacted.set(true)
                    added.set(request.body.readUtf8())
                    MockResponse().setBody("{}")
                }
                request.requestUrl?.encodedPath == "/api/v4/users/me/posts/card/reactions/heart" && request.method == "DELETE" -> {
                    reacted.set(false)
                    removed.set(request.method)
                    MockResponse().setBody("{}")
                }
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("A test post")
        compose.onNodeWithContentDescription(":heart:, 1 person").performClick()
        compose.waitUntil(10_000) { added.get() != null && compose.onNodeWithContentDescription(":heart:, 2 people").isDisplayed() }
        val body = JSONObject(added.get())
        assertEquals("tester", body.getString("user_id"))
        assertEquals("card", body.getString("post_id"))
        assertEquals("heart", body.getString("emoji_name"))
        compose.onNodeWithContentDescription(":heart:, 2 people").performClick()
        compose.waitUntil(10_000) { removed.get() != null && compose.onNodeWithContentDescription(":heart:, 1 person").isDisplayed() }
        compose.onNodeWithContentDescription(":heart:, 1 person").assertIsDisplayed()
    }

    private fun openAlpha() {
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
    }
}

package com.example.mattermost

import android.content.ClipboardManager
import android.content.res.Configuration
import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun tappingAnAtMentionOpensThatPersonsProfile() {
        val user = """{"id":"alice","username":"alice","first_name":"Alice","last_name":"Example","position":"CTF teammate"}"""
        val paths = ConcurrentLinkedQueue<String>()
        val post = message().put("message", "@alice")
        openPost(post, "@alice") { request ->
            paths += request.requestUrl?.encodedPath.orEmpty()
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users/username/alice", "/api/v4/users/alice" -> MockResponse().setBody(user)
                "/api/v4/users/alice/status" -> MockResponse().setBody("""{"status":"online"}""")
                else -> null
            }
        }

        compose.onNodeWithText("@alice", substring = true, useUnmergedTree = true).performTouchInput { click() }
        compose.waitUntil(10_000) { paths.any { it == "/api/v4/users/username/alice" || it == "/api/v4/posts/card/thread" } }
        assertTrue("Should request the mentioned user's profile: $paths", "/api/v4/users/username/alice" in paths)
        waitForText("CTF teammate")
        compose.onNodeWithText("Alice Example").assertIsDisplayed()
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

    @Test
    fun codeBlockCopiesItsSourceText() {
        val source = "val answer = 42"
        val post = message().put("message", "A test post\n\n```kotlin\n$source\n```")
        openPost(post) { null }

        compose.onNodeWithContentDescription("Copy code").performClick()
        val clipboard = context.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals(source, clipboard?.getItemAt(0)?.text?.toString()?.trimEnd())
    }

    @Test
    fun ownMessageBubbleUsesTheLightOrDarkPalette() {
        openPost(message()) { null }
        val bitmap = compose.onNodeWithTag("message-bubble-card", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        val density = context.resources.displayMetrics.density
        val bubble = bitmap.getPixel((8 * density).toInt(), bitmap.height / 2)
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val expected = if (dark) Color.rgb(0x47, 0x28, 0x2A) else Color.rgb(0xFB, 0xE3, 0xE0)
        assertEquals("Own-message bubble fill should match the light/dark palette", expected, bubble)
    }

    @Test
    fun consecutiveMessagesFromOnePersonHaveGroupedBubbleCorners() {
        val first = message().put("id", "first").put("user_id", "alice").put("message", "First grouped")
        val second = message().put("id", "second").put("user_id", "alice").put("message", "Second grouped")
        val rows = JSONObject().put("first", first).put("second", second)
        val timeline = JSONObject().put("order", JSONArray().put("first").put("second")).put("posts", rows).toString()
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/channels/alpha/posts" -> MockResponse().setBody(timeline)
                "/api/v4/users/ids" -> MockResponse().setBody("""[{"id":"alice","username":"alice","first_name":"Alice"}]""")
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Second grouped")

        val firstBounds = compose.onNodeWithText("First grouped").fetchSemanticsNode().boundsInRoot
        val secondBounds = compose.onNodeWithText("Second grouped").fetchSemanticsNode().boundsInRoot
        val density = context.resources.displayMetrics.density
        val upper = listOf(firstBounds, secondBounds).minBy { it.top }
        val lower = listOf(firstBounds, secondBounds).maxBy { it.top }
        val gap = lower.top - upper.bottom
        assertTrue("Messages in one run should have a compact gap, got $gap px", gap in 0f..(12 * density))
        compose.onAllNodesWithText("Alice", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun emojiOnlyMessageRendersLargerThanRegularMessageText() {
        val emoji = message().put("id", "emoji").put("message", "🎉")
        val regular = message().put("id", "regular").put("message", "Regular text")
        val rows = JSONObject().put("emoji", emoji).put("regular", regular)
        val timeline = JSONObject().put("order", JSONArray().put("emoji").put("regular"))
            .put("posts", rows).toString()
        launchWorkspace(respond = { request ->
            if (request.requestUrl?.encodedPath == "/api/v4/channels/alpha/posts") {
                MockResponse().setBody(timeline)
            } else null
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Regular text")

        val emojiBounds = compose.onNodeWithText("🎉").fetchSemanticsNode().boundsInRoot
        val textBounds = compose.onNodeWithText("Regular text").fetchSemanticsNode().boundsInRoot
        assertTrue("Emoji-only posts should use the larger display size: emoji=$emojiBounds, text=$textBounds",
            emojiBounds.height > textBounds.height * 1.5f)
    }

    private fun openPost(post: JSONObject, expectedText: String = "A test post", respond: (RecordedRequest) -> MockResponse?) {
        launchWorkspace(respond = { request ->
            if (request.requestUrl?.encodedPath == "/api/v4/channels/alpha/posts") {
                MockResponse().setBody("""{"order":["card"],"posts":{"card":$post}}""")
            } else respond(request)
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText(expectedText)
    }

    private fun message() = JSONObject().put("id", "card").put("channel_id", "alpha")
        .put("user_id", "tester").put("message", "A test post").put("create_at", 1_760_000_000_000L)
}

package com.example.mattermost

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

/** A reply names the message it answers, so its quote shows even where the server embedded another link instead. */
@MediumTest
class QuoteMarkerUiTest : WorkspaceTestCase() {
    private val original = JSONObject().put("id", "orig").put("channel_id", "bravo").put("user_id", "tester")
        .put("message", "The original words").put("create_at", 1_760_000_000_000L)

    private fun open(reply: String, props: JSONObject = JSONObject().put("quote_of", "orig")) {
        val post = JSONObject().put("id", "reply").put("channel_id", "alpha").put("user_id", "tester")
            .put("message", reply).put("props", props).put("create_at", 1_760_000_001_000L)
        val requested = mutableListOf<String>()
        launchWorkspace(respond = { request ->
            val path = request.requestUrl?.encodedPath.orEmpty()
            requested += path
            when (path) {
                "/api/v4/channels/alpha/posts" -> MockResponse().setBody("""{"order":["reply"],"posts":{"reply":$post}}""")
                "/api/v4/posts/orig" -> MockResponse().setBody(original.toString())
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("agreed", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        this.requested = requested
    }

    private var requested: List<String> = emptyList()

    @Test
    fun aReplyShowsTheMessageItAnswersEvenAfterAnotherLink() {
        open("per https://example.com/foo agreed\n\nhttps://chat.example/kitctf/pl/orig")
        waitForText("The original words")
    }

    @Test
    fun aMessageWithoutTheMarkerShowsNoQuoteWhereTheServerGaveNone() {
        open("per https://example.com/foo agreed\n\nhttps://chat.example/kitctf/pl/orig", props = JSONObject())
        assertTrue("Nothing should look the message up: $requested", "/api/v4/posts/orig" !in requested)
    }

    @Test
    fun anEditThatRemovedTheLinkTakesTheQuoteWithIt() {
        open("per https://example.com/foo agreed")
        assertTrue("Nothing should look the message up: $requested", "/api/v4/posts/orig" !in requested)
    }
}

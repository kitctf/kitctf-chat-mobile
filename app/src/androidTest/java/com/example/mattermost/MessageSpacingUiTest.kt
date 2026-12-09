package com.example.mattermost

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class MessageSpacingUiTest : WorkspaceTestCase() {
    private fun post(id: String, message: String, at: Long) = JSONObject()
        .put("id", id).put("channel_id", "alpha").put("user_id", "alice").put("message", message).put("create_at", at)

    /** The gaps between the bubbles of one person's messages in a row, from the oldest on. */
    private fun gapsBetween(ids: List<String>): List<Float> {
        val bounds = ids.map { compose.onNodeWithTag("message-bubble-$it", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        return bounds.zipWithNext { above, below -> below.top - above.bottom }
    }

    @Test
    fun theGapBetweenMessagesInARunIsTheSameForShortAndTallOnes() {
        val tall = "A tall message\nthat takes\nthree lines"
        // Short, short, tall, tall, short: the gap must not depend on how tall either of the two neighbours is.
        val texts = listOf("ok", "yes", tall, tall, "k")
        val ids = texts.indices.map { "m$it" }
        val posts = ids.zip(texts).mapIndexed { index, (id, text) -> post(id, text, 1_760_000_000_000L + index * 1_000L) }
        val timeline = JSONObject().put("order", JSONArray(ids.reversed()))
            .put("posts", JSONObject().apply { posts.forEach { put(it.getString("id"), it) } }).toString()
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/channels/alpha/posts" -> MockResponse().setBody(timeline)
                "/api/v4/users/ids" -> MockResponse().setBody("""[{"id":"tester","username":"tester"},{"id":"alice","username":"alice"}]""")
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("yes")

        val gaps = gapsBetween(ids)
        val density = context.resources.displayMetrics.density
        assertTrue("The gaps between one person's messages differ: $gaps px", gaps.max() - gaps.min() <= 1f)
        assertTrue("Messages in one run should sit close together, got $gaps px", gaps.all { it in 0f..(8 * density) })
    }
}

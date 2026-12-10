package com.example.mattermost

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

@MediumTest
class MessageListUiTest : WorkspaceTestCase() {
    private fun open(text: String) {
        val post = JSONObject().put("id", "card").put("channel_id", "alpha")
            .put("user_id", "tester").put("message", text).put("create_at", 1_760_000_000_000L)
        launchWorkspace(respond = { request ->
            if (request.requestUrl?.encodedPath == "/api/v4/channels/alpha/posts")
                MockResponse().setBody("""{"order":["card"],"posts":{"card":$post}}""") else null
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
    }

    @Test
    fun numberedItemsStartAtTheSameEdgeWhateverTheWidthOfTheirNumbers() {
        open("9. nine\n10. ten\n11. eleven")
        waitForText("nine")
        val left = listOf("nine", "ten", "eleven").map { compose.onNodeWithText(it, useUnmergedTree = true).getUnclippedBoundsInRoot().left }
        assertEquals("Items should line up, not start at $left", 1, left.toSet().size)
    }

    @Test
    fun itemsOfAListAreEquallySpacedAndNoFartherApartThanLinesOfText() {
        open("- one\n- two\n- three\n- four")
        waitForText("one")
        val bounds = listOf("one", "two", "three", "four").map { compose.onNodeWithText(it, useUnmergedTree = true).getUnclippedBoundsInRoot() }
        val gaps = bounds.zipWithNext { a, b -> (b.top - a.top).value }
        assertEquals("Spacing should be even: $gaps", 1, gaps.map { Math.round(it) }.toSet().size)
        assert(gaps.all { it <= 24f }) { "Items should sit close together, not $gaps dp apart" }
    }
}

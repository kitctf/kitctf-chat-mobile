package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

@MediumTest
class DiscoveryUiTest : WorkspaceTestCase() {
    @Test
    fun combinedSearchShowsEmptyAndMatchedMessageResults() {
        launchWorkspace(respond = ::searchResponse)
        waitForText("Bravo")
        compose.onNodeWithText("Search channels and messages").performClick()

        compose.onNodeWithText("Search channels and messages").performTextInput("pwn")
        waitForText("Join")
        compose.onNode(hasText("pwn") and !hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithText("Join").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Search channels and messages").performClick()

        compose.onNodeWithText("Search channels and messages").performTextInput("nothingfound")
        waitForText("No results")
        compose.onNodeWithText("No results").assertIsDisplayed()

        // Clear the query, then search for the result returned by the mock server.
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNodeWithText("Search channels and messages").performTextInput("needle")
        waitForText("A needle in Alpha")
        compose.onNodeWithText("A needle in Alpha").assertIsDisplayed()
        compose.onNodeWithText("A needle in Alpha").performClick()
        waitForText("Alpha")
        compose.waitUntil(10_000) { compose.onNodeWithText("A needle in Alpha").isDisplayed() }
        compose.onNodeWithText("A needle in Alpha").assertIsDisplayed()
    }

    @Test
    fun recentMentionsOpensFromThreadsAndGoesBackToThem() {
        launchWorkspace(respond = ::searchResponse)
        waitForText("Bravo")
        compose.onNodeWithContentDescription("Threads").performClick()
        compose.onNodeWithContentDescription("Recent mentions").performClick()
        waitForText("No mentions yet")
        compose.onNodeWithText("No mentions yet").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Threads")
        compose.onNodeWithText("Threads").assertIsDisplayed()
    }

    @Test
    fun browseChannelsShowsPublicChannelsAndNewDmOpensPersonSearch() {
        launchWorkspace(respond = ::discoveryResponse)
        waitForText("Bravo")
        compose.onNodeWithContentDescription("New").performClick()
        compose.onNodeWithText("Browse channels").performClick()
        waitForText("Browse channels")
        waitForText("pwn")
        compose.onNodeWithText("pwn").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithContentDescription("New").performClick()
        compose.onNodeWithText("New direct message").performClick()
        waitForText("Find a person")
        compose.onNodeWithText("Find a person").assertIsDisplayed()
    }

    @Test
    fun sidebarCanSwipeFromChannelsToDirectMessages() {
        launchWorkspace()
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performTouchInput {
            swipeLeft()
        }
        waitForText("No direct messages yet")
        compose.onNodeWithText("No direct messages yet").assertIsDisplayed()
    }

    @Test
    fun sidebarCanSwipeBackFromDirectMessagesToChannels() {
        launchWorkspace()
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performTouchInput { swipeLeft() }
        waitForText("No direct messages yet")

        compose.onNodeWithText("No direct messages yet").performTouchInput { swipeRight() }
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").assertIsDisplayed()
    }

    private fun searchResponse(request: RecordedRequest): MockResponse? {
        val path = request.requestUrl?.encodedPath.orEmpty()
        if (path == "/api/v4/teams/team/channels") return json("""[
            {"id":"pwn","name":"pwn","display_name":"pwn","type":"O","team_id":"team","purpose":"Binary exploitation"}
        ]""")
        val empty = """{"order":[],"posts":{}}"""
        val post = JSONObject().put("id", "needle-post").put("message", "A needle in Alpha")
            .put("channel_id", "alpha").put("user_id", "tester").put("create_at", 1_760_000_002_000L)
        val results = JSONObject().put("order", JSONArray().put("needle-post"))
            .put("posts", JSONObject().put("needle-post", post)).toString()
        return when (path) {
            "/api/v4/posts/needle-post" -> json(post.toString())
            "/api/v4/channels/alpha/posts" -> {
                val url = checkNotNull(request.requestUrl)
                json(if (url.queryParameter("before") != null || url.queryParameter("after") != null) empty else results)
            }
            "/api/v4/teams/team/posts/search" -> {
                val terms = JSONObject(request.body.readUtf8()).optString("terms")
                json(if (terms == "needle") results else empty)
            }
            else -> null
        }
    }

    private fun discoveryResponse(request: RecordedRequest): MockResponse? {
        val path = request.requestUrl?.encodedPath.orEmpty()
        return when {
            path == "/api/v4/teams/team/channels" -> json("""[
                {"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"},
                {"id":"bravo","name":"bravo","display_name":"Bravo","type":"O","team_id":"team"},
                {"id":"pwn","name":"pwn","display_name":"pwn","type":"O","team_id":"team","purpose":"Binary exploitation"}
            ]""")
            path.endsWith("/users/search") -> json("[]")
            else -> null
        }
    }

    private fun json(body: String) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)
}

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
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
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
    fun combinedSearchShowsAnErrorWhenTheServerRejectsTheQuery() {
        launchWorkspace(respond = { request ->
            if (request.requestUrl?.encodedPath == "/api/v4/teams/team/posts/search" &&
                JSONObject(request.body.clone().readUtf8()).optString("terms") == "broken"
            ) MockResponse().setResponseCode(500) else searchResponse(request)
        })
        waitForText("Alpha")
        compose.onNodeWithText("Search channels and messages").performClick()
        compose.onNodeWithText("Search channels and messages").performTextInput("broken")

        waitForText("Couldn’t search messages. Try again.")
        compose.onNodeWithText("Couldn’t search messages. Try again.").assertIsDisplayed()
    }

    @Test
    fun archivedSearchChannelStaysBelowJoinableChannelsAndOpensReadOnly() {
        val requests = ConcurrentLinkedQueue<String>()
        launchWorkspace(respond = { request ->
            requests += "${request.method} ${request.requestUrl}"
            when (request.requestUrl?.encodedPath) {
                "/api/v4/teams/team/channels" -> json("""[
                    {"id":"pwn","name":"pwn","display_name":"pwn","type":"O","team_id":"team"}
                ]""")
                "/api/v4/users/me/teams/team/channels" -> if (
                    request.requestUrl?.queryParameter("include_deleted") == "true"
                ) json("""[
                    {"id":"pwn-archive","name":"pwn-archive","display_name":"Pwn archive","type":"O",
                     "team_id":"team","purpose":"Old exploit channel","delete_at":1000}
                ]""") else null
                "/api/v4/teams/team/posts/search" -> json("""{"order":[],"posts":{}}""")
                "/api/v4/channels/pwn-archive/posts" -> {
                    val post = JSONObject().put("id", "archived-post").put("channel_id", "pwn-archive")
                        .put("user_id", "tester").put("message", "Archived channel history")
                        .put("create_at", 1_760_000_002_000L)
                    json(JSONObject().put("order", JSONArray().put("archived-post"))
                        .put("posts", JSONObject().put("archived-post", post)).toString())
                }
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Search channels and messages").performClick()
        compose.onNodeWithText("Search channels and messages").performTextInput("pwn")
        waitForText("Archived · Old exploit channel")

        compose.onNodeWithText("Join").assertIsDisplayed()
        compose.onNodeWithText("Archived · Old exploit channel").assertIsDisplayed()
        val joinTop = compose.onNodeWithText("Join").fetchSemanticsNode().boundsInRoot.top
        val archivedTop = compose.onNodeWithText("Archived · Old exploit channel").fetchSemanticsNode().boundsInRoot.top
        assertTrue("Archived channels should follow channels that can still be joined", joinTop < archivedTop)
        compose.onNodeWithText("Archived · Old exploit channel").performClick()
        waitForText("Archived channel history")
        compose.onNodeWithText("This channel is archived. You can read it, but not post in it.")
            .assertIsDisplayed()
        compose.onNodeWithContentDescription("Send").assertDoesNotExist()
        assertTrue("Opening an archived result should not attempt to join it", requests.none {
            it.startsWith("POST http") && it.contains("/channels/pwn-archive/members")
        })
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
    fun personPickerExplainsWhenNoOneMatches() {
        launchWorkspace(respond = ::discoveryResponse)
        waitForText("Alpha")
        compose.onNodeWithContentDescription("New").performClick()
        compose.onNodeWithText("New direct message").performClick()
        waitForText("Find a person")
        compose.onNodeWithText("Find a person").performTextInput("nobody-matches")

        waitForText("No matching people.")
        compose.onNodeWithText("No matching people.").assertIsDisplayed()
    }

    @Test
    fun personPickerShowsAnErrorWhenTheServerCannotSearch() {
        launchWorkspace(respond = { request ->
            if (request.requestUrl?.encodedPath?.endsWith("/users/search") == true) {
                MockResponse().setResponseCode(500)
            } else discoveryResponse(request)
        })
        waitForText("Alpha")
        compose.onNodeWithContentDescription("New").performClick()
        compose.onNodeWithText("New direct message").performClick()
        waitForText("Find a person")
        compose.onNodeWithText("Find a person").performTextInput("alice")

        waitForText("Couldn’t search for people.")
        compose.onNodeWithText("Couldn’t search for people.").assertIsDisplayed()
    }

    @Test
    fun channelBrowserExplainsWhenNoChannelsMatch() {
        launchWorkspace(respond = ::discoveryResponse)
        waitForText("Alpha")
        compose.onNodeWithContentDescription("New").performClick()
        compose.onNodeWithText("Browse channels").performClick()
        waitForText("pwn")
        compose.onNodeWithText("Find a channel").performTextInput("no-channel-matches")

        waitForText("No matching channels.")
        compose.onNodeWithText("No matching channels.").assertIsDisplayed()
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

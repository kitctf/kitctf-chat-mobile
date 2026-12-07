package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

@MediumTest
class SearchThreadUiTest : WorkspaceTestCase() {
    @Test
    fun searchReplyOpensItsThreadAtTheMatchAndBackPreservesResults() {
        launchWorkspace(respond = ::searchResponse)
        waitForText("Bravo")
        compose.onNodeWithText("Search channels and messages").performClick()
        compose.onNodeWithText("Search channels and messages").performTextInput("needle")
        waitForText("A needle in the thread")

        compose.onNodeWithText("A needle in the thread").performClick()
        waitForText("Thread")
        waitForText("A needle in the thread")
        compose.onNodeWithText("A needle in the thread").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()

        compose.waitUntil(10_000) { compose.onNodeWithText("A needle in the thread").isDisplayed() }
        compose.onNodeWithText("A needle in the thread").assertIsDisplayed()
    }

    private fun searchResponse(request: RecordedRequest): MockResponse? {
        val path = request.requestUrl?.encodedPath.orEmpty()
        if (path == "/api/v4/teams/team/channels") return json("""[
            {"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"}
        ]""")
        val root = JSONObject().put("id", "thread-root").put("channel_id", "alpha")
            .put("user_id", "tester").put("message", "Thread root message").put("create_at", 1_760_000_001_000L)
            .put("reply_count", 1)
        val reply = JSONObject().put("id", "thread-reply").put("root_id", "thread-root")
            .put("channel_id", "alpha").put("user_id", "tester").put("message", "A needle in the thread")
            .put("create_at", 1_760_000_002_000L)
        val result = JSONObject().put("order", JSONArray().put("thread-reply"))
            .put("posts", JSONObject().put("thread-reply", reply)).toString()
        val thread = JSONObject().put("order", JSONArray().put("thread-reply").put("thread-root"))
            .put("posts", JSONObject().put("thread-reply", reply).put("thread-root", root)).toString()
        return when (path) {
            "/api/v4/teams/team/posts/search" -> {
                val terms = JSONObject(request.body.readUtf8()).optString("terms")
                json(if (terms == "needle") result else """{"order":[],"posts":{}}""")
            }
            "/api/v4/posts/thread-root" -> json(root.toString())
            "/api/v4/posts/thread-root/thread" -> json(thread)
            else -> null
        }
    }

    private fun json(body: String) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)
}

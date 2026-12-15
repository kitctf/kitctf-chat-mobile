package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import org.junit.Test

/** A `~channel` mention of a channel the user has opens it; one that names no channel is plain text. */
@MediumTest
class ChannelMentionUiTest : WorkspaceTestCase() {
    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun tappingAChannelMentionOpensTheChannel() {
        launchWorkspace { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/channels/alpha/posts" -> json("""{"order":["m1","m2"],"posts":{
                    "m1":{"id":"m1","channel_id":"alpha","user_id":"tester","message":"~bravo","create_at":1760000001000},
                    "m2":{"id":"m2","channel_id":"alpha","user_id":"tester","message":"~100ms","create_at":1760000002000}}}""")
                "/api/v4/channels/bravo/posts" -> json("""{"order":["b1"],"posts":{
                    "b1":{"id":"b1","channel_id":"bravo","user_id":"tester","message":"Hello from Bravo","create_at":1760000003000}}}""")
                else -> null
            }
        }
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("~100ms")
        compose.onNodeWithText("~bravo", useUnmergedTree = true).performTouchInput { click() }
        waitForText("Hello from Bravo")
        compose.onNodeWithText("Hello from Bravo").assertIsDisplayed()
    }
}

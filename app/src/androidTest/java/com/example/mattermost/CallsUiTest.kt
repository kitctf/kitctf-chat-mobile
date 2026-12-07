package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import org.junit.Test

@MediumTest
class CallsUiTest : WorkspaceTestCase() {
    @Test
    fun startingPublicChannelCallRequiresConfirmation() {
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/plugins/com.mattermost.calls/channels" -> MockResponse().setBody("[]")
                "/plugins/com.mattermost.calls/config" -> MockResponse().setBody("{}")
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Start a call")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Start a call").performClick()
        compose.onNodeWithText("Start a call?").assertIsDisplayed()
        compose.onNodeWithText("Everyone in ~Alpha will see that there is a call.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Start a call?").assertDoesNotExist()
        compose.onNodeWithContentDescription("Start a call").assertIsDisplayed()
    }
}

package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.mockwebserver.MockResponse
import org.junit.Test

@MediumTest
class WorkspaceCacheUiTest : WorkspaceTestCase() {
    @Test
    fun relaunchShowsCachedChannelsWhenWorkspaceRefreshFails() {
        val unavailable = AtomicBoolean(false)
        launchWorkspace(respond = { request ->
            if (unavailable.get() && request.requestUrl?.encodedPath == "/api/v4/users/me") {
                MockResponse().setResponseCode(503)
            } else null
        })
        waitForText("Bravo")
        compose.onNodeWithText("Alpha").assertIsDisplayed()

        unavailable.set(true)
        relaunchWorkspace()
        waitForText("Couldn’t load channels. Try again.")
        compose.onNodeWithText("@tester").assertIsDisplayed()
        compose.onNodeWithText("Alpha").assertIsDisplayed()
        compose.onNodeWithText("Bravo").assertIsDisplayed()
    }
}

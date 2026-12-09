package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.filters.MediumTest
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class SidebarCategoryUiTest : WorkspaceTestCase() {
    private val savedCollapsed = ConcurrentLinkedQueue<Boolean>()

    @Test
    fun categoryCanCollapseAndExpand() {
        launchWorkspace(respond = ::categorizedWorkspace)
        waitForText("CTF")
        compose.onNodeWithText("CHANNELS").performClick()
        compose.waitUntil(10_000) { savedCollapsed.contains(true) }
        compose.onNodeWithText("CHANNELS").performClick()
        compose.waitUntil(10_000) { savedCollapsed.contains(false) }
        assertTrue("Collapse and expand were not persisted: $savedCollapsed",
            savedCollapsed.contains(true) && savedCollapsed.contains(false))
    }

    @Test
    fun categoryMenuCanReverseItsAlphabeticalSort() {
        launchWorkspace(respond = ::categorizedWorkspace)
        waitForText("CTF")
        compose.onNodeWithText("CTF").performTouchInput { longClick() }
        compose.onNodeWithText("Z–A").performClick()

        compose.onNodeWithText("Charlie").assertIsDisplayed()
        val charlie = compose.onNodeWithText("Charlie")
        val bravo = compose.onNodeWithText("Bravo")
        compose.waitUntil(10_000) {
            charlie.fetchSemanticsNode().boundsInRoot.top < bravo.fetchSemanticsNode().boundsInRoot.top
        }
    }

    private fun categorizedWorkspace(request: RecordedRequest): MockResponse? {
        fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
        if (request.requestUrl?.encodedPath?.contains("/channels/categories/") == true) {
            savedCollapsed += JSONObject(request.body.readUtf8()).optBoolean("collapsed")
            return MockResponse().setResponseCode(200)
        }
        return when (request.requestUrl?.encodedPath) {
            "/api/v4/users/me/teams/team/channels" -> json("""[
                {"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"},
                {"id":"bravo","name":"bravo","display_name":"Bravo","type":"O","team_id":"team"},
                {"id":"charlie","name":"charlie","display_name":"Charlie","type":"O","team_id":"team"}
            ]""")
            "/api/v4/users/tester/teams/team/channels/categories" -> json("""{
                "categories":[
                    {"id":"channels","type":"channels","display_name":"Channels","sorting":"alpha","channel_ids":["alpha"]},
                    {"id":"custom","type":"custom","display_name":"CTF","sorting":"alpha","channel_ids":["bravo","charlie"]}
                ],
                "order":["channels","custom"]
            }""")
            else -> null
        }
    }
}

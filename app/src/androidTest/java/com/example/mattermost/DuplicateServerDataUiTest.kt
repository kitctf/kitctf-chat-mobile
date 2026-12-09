package com.example.mattermost

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import org.junit.Test

/**
 * What the real server sends is not always tidy: it keeps a favourite in its own category too, and a conversation
 * can be listed twice. The lists key their rows by id, so a duplicate once crashed the app on every start.
 */
@MediumTest
class DuplicateServerDataUiTest : WorkspaceTestCase() {
    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun withCategories(categories: String): (okhttp3.mockwebserver.RecordedRequest) -> MockResponse? = { request ->
        if (request.method == "GET" && request.requestUrl?.encodedPath == "/api/v4/users/tester/teams/team/channels/categories") json(categories)
        else null
    }

    @Test
    fun aFavouriteAlsoListedInItsOldCategoryIsShownOnce() {
        launchWorkspace(respond = withCategories("""{"categories":[
            {"id":"fav","type":"favorites","display_name":"Favorites","sorting":"","channel_ids":["alpha"]},
            {"id":"custom","type":"custom","display_name":"Meetings group","sorting":"alpha","channel_ids":["alpha","bravo"]},
            {"id":"channels","type":"channels","display_name":"Channels","sorting":"alpha","channel_ids":[]}
        ],"order":["fav","custom","channels"]}"""))
        waitForText("Bravo")

        compose.onAllNodesWithText("Alpha").assertCountEquals(1)
        compose.onAllNodesWithText("Bravo").assertCountEquals(1)
        compose.onNodeWithText("FAVORITES").assertIsDisplayed()
    }

    @Test
    fun aConversationInTwoOrdinaryCategoriesIsShownOnce() {
        launchWorkspace(respond = withCategories("""{"categories":[
            {"id":"one","type":"custom","display_name":"One","sorting":"alpha","channel_ids":["alpha","bravo"]},
            {"id":"two","type":"custom","display_name":"Two","sorting":"alpha","channel_ids":["bravo","alpha"]},
            {"id":"channels","type":"channels","display_name":"Channels","sorting":"alpha","channel_ids":["alpha"]}
        ],"order":["one","two","channels"]}"""))
        waitForText("Bravo")

        compose.onAllNodesWithText("Alpha").assertCountEquals(1)
        compose.onAllNodesWithText("Bravo").assertCountEquals(1)
    }

    @Test
    fun aConversationListedTwiceInOneCategoryIsShownOnce() {
        launchWorkspace(respond = withCategories("""{"categories":[
            {"id":"channels","type":"channels","display_name":"Channels","sorting":"alpha","channel_ids":["alpha","alpha","bravo","alpha"]}
        ],"order":["channels"]}"""))
        waitForText("Bravo")

        compose.onAllNodesWithText("Alpha").assertCountEquals(1)
    }

    @Test
    fun aPostListedTwiceInATimelineIsShownOnce() {
        val post = """{"id":"welcome","channel_id":"alpha","user_id":"tester","message":"Said once","create_at":1760000000000}"""
        launchWorkspace(respond = { request ->
            if (request.requestUrl?.encodedPath == "/api/v4/channels/alpha/posts")
                json("""{"order":["welcome","welcome"],"posts":{"welcome":$post}}""")
            else null
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Said once")

        compose.onAllNodesWithText("Said once").assertCountEquals(1)
    }
}

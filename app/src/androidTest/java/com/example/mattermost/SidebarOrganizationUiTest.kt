package com.example.mattermost

import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.filters.MediumTest
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class SidebarOrganizationUiTest : WorkspaceTestCase() {
    @Test
    fun channelMenuCanFavoriteAndMuteAChannel() {
        val writes = ConcurrentLinkedQueue<Pair<String, String>>()
        launchWorkspace(respond = { request ->
            val path = request.requestUrl?.encodedPath.orEmpty()
            if (request.method == "PUT" && (path.endsWith("/users/tester/preferences") || path.endsWith("/notify_props"))) {
                writes += path to request.body.readUtf8()
                MockResponse().setHeader("Content-Type", "application/json").setBody("[]")
            } else null
        })
        waitForText("Alpha")

        compose.onNodeWithText("Alpha").performTouchInput { longClick() }
        compose.onNodeWithText("Add to favourites").performClick()
        compose.waitUntil(10_000) { writes.size >= 1 }
        val favorite = writes.first().second
        assertTrue("favorite preference should identify Alpha", favorite.contains("\"name\":\"alpha\""))
        assertTrue("favorite preference should be enabled", favorite.contains("\"value\":\"true\""))
        assertTrue("favorite preference should use the channel favorite category", favorite.contains("favorite_channel"))

        compose.onNodeWithText("Alpha").performTouchInput { longClick() }
        compose.onNodeWithText("Mute").performClick()
        compose.waitUntil(10_000) { writes.size >= 2 }
        val mute = writes.firstOrNull { it.first.endsWith("/notify_props") }?.second.orEmpty()
        assertTrue("mute request should identify Alpha", mute.contains("\"channel_id\":\"alpha\""))
        assertTrue("mute request should mark only mentions unread", mute.contains("\"mark_unread\":\"mention\""))
    }
}

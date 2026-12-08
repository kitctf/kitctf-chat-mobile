package com.example.mattermost

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class NavigationCompletionUiTest : WorkspaceTestCase() {
    @Test
    fun postLinkOpensTargetAndBackReturnsToPreviousConversation() {
        val id = "abcdefghijklmnopqrstuvwxyz"
        val message = "Message opened from the permalink"
        val post = """{"id":"$id","channel_id":"bravo","user_id":"tester",
            "message":"$message","create_at":1760000001000}"""
        val workspace = launchWorkspace { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/posts/$id" -> json(post)
                "/api/v4/channels/bravo/posts" -> json("""{"order":[],"posts":{}}""")
                else -> null
            }
        }
        waitForText("Bravo")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")

        context.startActivity(Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("${workspace.session.server.address.url}/_redirect/pl/$id")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        waitForText("Bravo")
        compose.waitUntil(10_000) { compose.onNodeWithText(message).isDisplayed() }
        compose.onNodeWithText(message).assertIsDisplayed()
        compose.onNodeWithContentDescription("Back", substring = true).performClick()
        waitForText("Welcome to Alpha")
        compose.onNodeWithText("Welcome to Alpha").assertIsDisplayed()
    }

    @Test
    fun joiningBrowseChannelOpensIt() {
        val joined = AtomicBoolean(false)
        launchWorkspace { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/teams/team/channels" -> json("""[
                    {"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"},
                    {"id":"bravo","name":"bravo","display_name":"Bravo","type":"O","team_id":"team"},
                    {"id":"pwn","name":"pwn","display_name":"pwn","type":"O","team_id":"team"}
                ]""")
                "/api/v4/channels/pwn/members" -> {
                    joined.set(true)
                    json("""{"channel_id":"pwn","user_id":"tester"}""")
                }
                "/api/v4/channels/pwn/posts" -> json("""{"order":[],"posts":{}}""")
                else -> null
            }
        }
        waitForText("Bravo")
        compose.onNodeWithContentDescription("New").performClick()
        compose.onNodeWithText("Browse channels").performClick()
        waitForText("pwn")
        compose.onNodeWithText("pwn").performClick()

        compose.waitUntil(10_000) { joined.get() }
        compose.onNodeWithText("pwn").assertIsDisplayed()
        compose.onNodeWithText("Browse channels").assertDoesNotExist()
        assertTrue("join request should have completed", joined.get())
    }

    @Test
    fun selectingPersonFromDirectoryOpensDirectMessage() {
        val opened = AtomicBoolean(false)
        launchWorkspace { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users/search" -> json("""[
                    {"id":"bob-id","username":"bob","first_name":"Bob","last_name":"Builder"}
                ]""")
                "/api/v4/channels/direct" -> {
                    opened.set(true)
                    json("""{"id":"dm-bob","name":"tester__bob","type":"D","team_id":""}""")
                }
                "/api/v4/users/tester/preferences" -> json("[]")
                "/api/v4/channels/dm-bob/posts" -> json("""{"order":[],"posts":{}}""")
                else -> null
            }
        }
        waitForText("Bravo")
        compose.onNodeWithContentDescription("New").performClick()
        compose.onNodeWithText("New direct message").performClick()
        waitForText("Find a person")
        compose.onNodeWithText("Find a person").performTextInput("bob")
        waitForText("Bob Builder")
        compose.onNodeWithText("Bob Builder").performClick()

        compose.waitUntil(10_000) { opened.get() }
        compose.onNodeWithText("Bob Builder").assertIsDisplayed()
        compose.onNodeWithText("New direct message").assertDoesNotExist()
        assertTrue("direct channel request should have completed", opened.get())
    }

    private fun json(body: String) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)
}

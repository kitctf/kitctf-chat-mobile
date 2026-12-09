package com.example.mattermost

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import java.io.ByteArrayOutputStream
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

/** What the app says about how people are doing: the dots on direct messages, and custom statuses. */
@MediumTest
class StatusUiTest : WorkspaceTestCase() {
    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun person(id: String, name: String, customStatus: JSONObject? = null) = JSONObject()
        .put("id", id).put("username", id).put("first_name", name).apply {
            customStatus?.let { put("props", JSONObject().put("customStatus", it.toString())) }
        }

    private fun direct(id: String) = """{"id":"dm-$id","name":"${id}__tester","display_name":"","type":"D","team_id":""}"""

    private fun pngOfAParrot(): Buffer {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        return Buffer().write(ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
    }

    @Test
    fun directMessagesShowHowTheOtherPersonIsDoing() {
        val people = mapOf("bob" to "online", "carol" to "away", "dave" to "dnd", "erin" to "offline")
        val statusRequests = mutableListOf<String>()
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users/me/teams/team/channels" -> json(
                    "[${listOf("alpha", "bravo").joinToString(",") { """{"id":"$it","name":"$it","display_name":"${it.replaceFirstChar(Char::uppercase)}","type":"O","team_id":"team"}""" }},${people.keys.joinToString(",") { direct(it) }}]",
                )
                "/api/v4/users/ids" -> json(JSONArray(people.keys.map { person(it, it.replaceFirstChar(Char::uppercase)) } + person("tester", "Tess")).toString())
                "/api/v4/users/status/ids" -> {
                    statusRequests += request.body.readUtf8()
                    json(JSONArray(people.map { (id, status) -> JSONObject().put("user_id", id).put("status", status) }).toString())
                }
                else -> null
            }
        })
        waitForText("Bravo")
        compose.onNodeWithText("Direct messages").performClick()
        waitForText("Bob")

        for ((id, status) in mapOf("bob" to "Online", "carol" to "Away", "dave" to "Do not disturb", "erin" to "Offline")) {
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasContentDescription(status) and hasAnyAncestor(hasTestTag("channel-row-dm-$id")), useUnmergedTree = true)
                    .fetchSemanticsNodes().size == 1
            }
        }
        // The channels have nobody to be online, and the label that said so is gone: the dot is all there is.
        compose.onAllNodesWithText("Online").assertCountEquals(0)
    }

    @Test
    fun yourOwnCustomEmojiStatusShowsInTheChannelListWithoutAnExpiry() {
        // A status that never clears has Mattermost's "year 1" for when it ends, which once hid it.
        val status = JSONObject().put("emoji", "partyparrot").put("text", "Partying").put("duration", "")
            .put("expires_at", "0001-01-01T00:00:00Z")
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users/me" -> json(JSONObject().put("id", "tester").put("username", "tester")
                    .put("props", JSONObject().put("customStatus", status.toString())).toString())
                "/api/v4/users/me/status" -> json("""{"status":"online"}""")
                "/api/v4/emoji" -> json("""[{"id":"parrot-id","name":"partyparrot"}]""")
                "/api/v4/emoji/parrot-id/image" -> MockResponse().setHeader("Content-Type", "image/png").setBody(pngOfAParrot())
                else -> null
            }
        })
        waitForText("Partying")

        // The picture, once it is loaded; until then it is just the name.
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription(":partyparrot:"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Partying").assertIsDisplayed()
    }

    @Test
    fun aDirectMessagesInfoPageShowsThePersonsStatusAndCustomStatus() {
        val lunch = JSONObject().put("emoji", "taco").put("text", "Out for lunch").put("duration", "")
            .put("expires_at", "0001-01-01T00:00:00Z")
        launchWorkspace(respond = { request: RecordedRequest ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users/me/teams/team/channels" -> json("""[{"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"},${direct("bob")}]""")
                "/api/v4/users/ids" -> json(JSONArray(listOf(person("bob", "Bob"), person("tester", "Tess"))).toString())
                "/api/v4/users/bob" -> json(person("bob", "Bob", lunch).toString())
                "/api/v4/users/bob/status" -> json("""{"status":"away"}""")
                "/api/v4/users/status/ids" -> json("""[{"user_id":"bob","status":"away"}]""")
                "/api/v4/channels/dm-bob/posts" -> json("""{"order":[],"posts":{}}""")
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Direct messages").performClick()
        waitForText("Bob")
        compose.onNodeWithText("Bob").performClick()
        // Its title opens the information page.
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Bob").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Bob").performClick()

        waitForText("Out for lunch")
        compose.onAllNodesWithContentDescription("Away").assertCountEquals(1)
    }
}

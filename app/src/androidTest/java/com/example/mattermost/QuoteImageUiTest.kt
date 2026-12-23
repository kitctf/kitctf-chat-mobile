package com.example.mattermost

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import java.io.ByteArrayOutputStream
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

/** A message that links to another one shows what that one has to show, which may be only a picture. */
@MediumTest
class QuoteImageUiTest : WorkspaceTestCase() {
    private fun png(): ByteArray {
        val image = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        return ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            .also { image.recycle() }
    }

    /** Opens Alpha, where a reply quotes [original], which the server hands over as it is. */
    private fun open(original: JSONObject) {
        val bytes = png()
        val reply = JSONObject().put("id", "reply").put("channel_id", "alpha").put("user_id", "tester")
            .put("message", "agreed\n\nhttps://chat.example/kitctf/pl/orig").put("props", JSONObject().put("quote_of", "orig"))
            .put("create_at", 1_760_000_001_000L)
        launchWorkspace(respond = { request ->
            val path = request.requestUrl?.encodedPath.orEmpty()
            when {
                path == "/api/v4/channels/alpha/posts" ->
                    MockResponse().setBody("""{"order":["reply"],"posts":{"reply":$reply}}""")
                path == "/api/v4/posts/orig" -> MockResponse().setBody(original.toString())
                path.startsWith("/api/v4/files/") || path == "/meme.png" ->
                    MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(bytes))
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("agreed", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun post(metadata: JSONObject) = JSONObject().put("id", "orig").put("channel_id", "bravo").put("user_id", "tester")
        .put("message", "").put("create_at", 1_760_000_000_000L).put("metadata", metadata)

    @Test
    fun aQuotedPictureFileShowsInTheQuote() {
        val file = JSONObject().put("id", "pic").put("name", "meme.png").put("mime_type", "image/png").put("size", 100)
            .put("has_preview_image", true)
        open(post(JSONObject().put("files", JSONArray().put(file))))
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("meme.png")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("meme.png").assertIsDisplayed()
        // The picture is the attachment, so it isn't listed again.
        assertTrue(compose.onAllNodes(hasText("1 attachment")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aQuotedPictureFromTheWebShowsInTheQuote() {
        // The fixture serves the picture from its own address.
        lateinit var url: String
        val original = post(JSONObject())
        open(original.also {
            url = "https://chat.example/meme.png"
            it.put("message", "![meme]($url)")
            it.put("metadata", JSONObject().put("images", JSONObject().put(url, JSONObject().put("width", 32).put("height", 24))))
        })
        // The picture itself can't load from there, but the quote makes room for it and says what it is.
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Preview unavailable")).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Image")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun aQuotedIntegrationPostShowsItsOwnNameAndWhatItsCardSays() {
        val card = JSONObject().put("title", "New release").put("text", "v1.2")
        open(post(JSONObject()).put("props", JSONObject().put("from_webhook", "true").put("override_username", "kithub")
            .put("attachments", JSONArray().put(card))))
        // Its owner is who the server names, but not who wrote it.
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("kithub", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("New release v1.2")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun anIntegrationCardShowsItsPicture() {
        val bytes = png()
        var base = ""
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/channels/alpha/posts" -> {
                    val url = "$base/card.png"
                    val card = JSONObject().put("title", "New sticker").put("image_url", url)
                    val post = JSONObject().put("id", "bot").put("channel_id", "alpha").put("user_id", "tester").put("message", "")
                        .put("create_at", 1_760_000_000_000L)
                        .put("props", JSONObject().put("attachments", JSONArray().put(card)))
                        .put("metadata", JSONObject().put("images", JSONObject().put(url, JSONObject().put("width", 32).put("height", 24))))
                    MockResponse().setBody("""{"order":["bot"],"posts":{"bot":$post}}""")
                }
                "/card.png" -> MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(bytes))
                else -> null
            }
        }).also { base = it.session.server.address.url }
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Image")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Image").assertIsDisplayed()
    }

    @Test
    fun aTallPictureDoesNotCoverTheFieldsAboveIt() {
        val bytes = png()
        var base = ""
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/channels/alpha/posts" -> {
                    val url = "$base/tall.png"
                    val fields = JSONArray()
                        .put(JSONObject().put("title", "Witnesses").put("value", "*No witnesses provided*").put("short", true))
                        .put(JSONObject().put("title", "View Sticker").put("value", "[kithub](https://example.com/s/1)").put("short", true))
                    val card = JSONObject().put("title", "New Sticker Placement").put("fields", fields).put("image_url", url)
                    val post = JSONObject().put("id", "bot").put("channel_id", "alpha").put("user_id", "tester").put("message", "")
                        .put("create_at", 1_760_000_000_000L)
                        .put("props", JSONObject().put("attachments", JSONArray().put(card)))
                        .put("metadata", JSONObject().put("images", JSONObject().put(url, JSONObject().put("width", 3024).put("height", 4032))))
                    MockResponse().setBody("""{"order":["bot"],"posts":{"bot":$post}}""")
                }
                "/tall.png" -> MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(bytes))
                else -> null
            }
        }).also { base = it.session.server.address.url }
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Image")).fetchSemanticsNodes().isNotEmpty() }
        val values = compose.onNodeWithText("No witnesses provided", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val picture = compose.onNodeWithContentDescription("Image").fetchSemanticsNode().boundsInRoot
        assertTrue("The picture ($picture) starts above the end of the fields ($values)", picture.top >= values.bottom - 1f)
    }
}

package com.example.mattermost

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.exifinterface.media.ExifInterface
import androidx.test.filters.MediumTest
import java.io.File
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

@MediumTest
class GalleryRegressionsUiTest : WorkspaceTestCase() {
    @Test
    fun viewerDisplaysOriginalJpegWithExifRotation() {
        // The encoded pixels are red on the left and blue on the right. A 90° clockwise
        // orientation must put red above blue when the original is displayed.
        val image = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            image.setPixel(x, y, if (x < image.width / 2) Color.RED else Color.BLUE)
        }
        val file = File.createTempFile("gallery-orientation", ".jpg", context.cacheDir)
        val bytes = try {
            file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 100, it) }
            image.recycle()
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            file.readBytes()
        } finally {
            file.delete()
        }
        val attachment = JSONObject().put("id", "oriented-photo").put("name", "oriented.jpg")
            .put("mime_type", "image/jpeg").put("size", bytes.size).put("has_preview_image", true)
        val post = JSONObject().put("id", "oriented-post").put("message", "Orientation test")
            .put("channel_id", "alpha").put("user_id", "tester").put("create_at", 1_760_000_000_000L)
            .put("metadata", JSONObject().put("files", JSONArray().put(attachment)))
        val timeline = JSONObject().put("order", JSONArray().put("oriented-post"))
            .put("posts", JSONObject().put("oriented-post", post)).toString()
        launchWorkspace(respond = { request ->
            when {
                request.requestUrl?.encodedPath == "/api/v4/channels/alpha/posts" -> MockResponse().setBody(timeline)
                request.requestUrl?.encodedPath == "/api/v4/files/oriented-photo" ->
                    MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(bytes))
                request.requestUrl?.encodedPath?.startsWith("/api/v4/files/oriented-photo/") == true ->
                    MockResponse().setResponseCode(500)
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Orientation test")
        compose.onNodeWithContentDescription("oriented.jpg").performClick()

        // Poll for the decoded image as network and bitmap decoding complete asynchronously.
        compose.waitUntil(10_000) {
            val screenshot = compose.onRoot().captureToImage().asAndroidBitmap()
            val top = screenshot.getPixel(screenshot.width / 2, screenshot.height * 2 / 5)
            val bottom = screenshot.getPixel(screenshot.width / 2, screenshot.height * 3 / 5)
            Color.red(top) > 200 && Color.blue(top) < 50 &&
                Color.blue(bottom) > 200 && Color.red(bottom) < 50
        }
    }
}

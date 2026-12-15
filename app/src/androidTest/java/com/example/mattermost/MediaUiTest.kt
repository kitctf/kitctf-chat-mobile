package com.example.mattermost

import android.graphics.Bitmap
import android.graphics.Color
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click as clickView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.filters.MediumTest
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasType
import java.io.ByteArrayOutputStream
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.anyOf

@MediumTest
class MediaUiTest : WorkspaceTestCase() {
    private fun openMediaConversation() {
        val image = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val bytes = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        image.recycle()
        val files = JSONArray().apply {
            repeat(7) { index -> put(JSONObject().put("id", "image$index").put("name", "image$index.png")
                .put("mime_type", "image/png").put("size", bytes.size).put("has_preview_image", true)) }
            put(JSONObject().put("id", "document").put("name", "notes.txt")
                .put("mime_type", "text/plain").put("size", 20))
        }
        val post = JSONObject().put("id", "media-post").put("message", "Gallery caption")
            .put("channel_id", "alpha").put("user_id", "tester").put("create_at", 1_760_000_000_000L)
            .put("metadata", JSONObject().put("files", files))
        val timeline = JSONObject().put("order", JSONArray().put("media-post"))
            .put("posts", JSONObject().put("media-post", post)).toString()
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/channels/alpha/posts" -> MockResponse().setBody(timeline)
                "/api/v4/files/document" -> MockResponse().setResponseCode(500)
                else -> if (request.requestUrl?.encodedPath?.startsWith("/api/v4/files/image") == true) {
                    MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(bytes))
                } else null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Gallery caption")
    }

    @Test
    fun galleryShowsOverflowAndSwipesThroughAllPictures() {
        openMediaConversation()
        compose.onNodeWithContentDescription("image5.png, and 1 more").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("6 of 7").assertIsDisplayed()
        compose.onRoot().performTouchInput { swipe(Offset(width * .8f, height * .5f), Offset(width * .2f, height * .5f), 400) }
        compose.onNodeWithContentDescription("7 of 7").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Gallery caption").assertIsDisplayed()
    }

    @Test
    fun openingAPictureHidesTheKeyboard() {
        openMediaConversation()
        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        fun keyboardShown(): Boolean {
            var shown = false
            composer.check { view, _ ->
                shown = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
            return shown
        }
        composer.perform(clickView())
        compose.waitUntil(10_000) { keyboardShown() }
        compose.onNodeWithContentDescription("image0.png").performClick()
        compose.onNodeWithContentDescription("1 of 7").assertIsDisplayed()
        compose.waitUntil(10_000) { !keyboardShown() }
    }

    @Test
    fun viewerTogglesControlsAndVerticalDragDismisses() {
        openMediaConversation()
        compose.onNodeWithContentDescription("image0.png").performClick()
        compose.onNodeWithContentDescription("1 of 7").assertIsDisplayed()
        compose.onRoot().performTouchInput { click(Offset(width * .5f, height * .45f)) }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription("1 of 7")).fetchSemanticsNodes().isEmpty()
        }
        compose.onRoot().performTouchInput { click(Offset(width * .5f, height * .45f)) }
        waitForText("1 / 7")
        compose.onNodeWithContentDescription("1 of 7").assertIsDisplayed()
        compose.onRoot().performTouchInput { swipe(Offset(width * .5f, height * .4f), Offset(width * .5f, height * .85f), 400) }
        compose.onNodeWithText("Gallery caption").assertIsDisplayed()
    }

    @Test
    fun doubleTapZoomPreventsPagingUntilZoomedOut() {
        openMediaConversation()
        compose.onNodeWithContentDescription("image0.png").performClick()
        compose.onNodeWithContentDescription("1 of 7").assertIsDisplayed()
        compose.onRoot().performTouchInput { doubleClick(Offset(width * .5f, height * .45f)) }
        compose.onRoot().performTouchInput { swipe(Offset(width * .8f, height * .5f), Offset(width * .2f, height * .5f), 400) }
        compose.onNodeWithContentDescription("1 of 7").assertIsDisplayed()
        compose.onRoot().performTouchInput { doubleClick(Offset(width * .5f, height * .45f)) }
        compose.onRoot().performTouchInput { swipe(Offset(width * .8f, height * .5f), Offset(width * .2f, height * .5f), 400) }
        compose.onNodeWithContentDescription("2 of 7").assertIsDisplayed()
    }

    @Test
    fun pinchZoomKeepsPagingLockedUntilZoomIsReset() {
        openMediaConversation()
        compose.onNodeWithContentDescription("image0.png").performClick()
        compose.onNodeWithContentDescription("1 of 7").assertIsDisplayed()

        compose.onRoot().performTouchInput {
            down(0, Offset(width * .4f, height * .5f))
            down(1, Offset(width * .6f, height * .5f))
            moveTo(0, Offset(width * .2f, height * .5f))
            moveTo(1, Offset(width * .8f, height * .5f))
            up(0)
            up(1)
        }
        compose.onRoot().performTouchInput {
            swipe(Offset(width * .8f, height * .5f), Offset(width * .2f, height * .5f), 400)
        }
        compose.onNodeWithContentDescription("1 of 7").assertIsDisplayed()

        compose.onRoot().performTouchInput { doubleClick(Offset(width * .5f, height * .45f)) }
        compose.onRoot().performTouchInput {
            swipe(Offset(width * .8f, height * .5f), Offset(width * .2f, height * .5f), 400)
        }
        compose.onNodeWithContentDescription("2 of 7").assertIsDisplayed()
    }

    @Test
    fun attachmentSheetOffersSources() {
        openMediaConversation()
        compose.onNodeWithContentDescription("Attach files").performClick()
        compose.onNodeWithText("Gallery").assertIsDisplayed()
        compose.onNodeWithText("Camera").assertIsDisplayed()
        compose.onNodeWithText("File").assertIsDisplayed()
    }

    @Test
    fun fileActionOpensTheSystemDocumentPicker() {
        Intents.init()
        try {
            Intents.intending(hasAction(Intent.ACTION_OPEN_DOCUMENT))
                .respondWith(Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null))
            openMediaConversation()
            compose.onNodeWithContentDescription("Attach files").performClick()
            compose.onNodeWithText("File").performClick()

            Intents.intended(allOf(hasAction(Intent.ACTION_OPEN_DOCUMENT), hasType("*/*")))
        } finally {
            Intents.release()
        }
    }

    @Test
    fun cameraActionLaunchesTheSystemCamera() {
        Intents.init()
        try {
            Intents.intending(hasAction(MediaStore.ACTION_IMAGE_CAPTURE))
                .respondWith(Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null))
            openMediaConversation()
            compose.onNodeWithContentDescription("Attach files").performClick()
            compose.onNodeWithText("Camera").performClick()

            Intents.intended(hasAction(MediaStore.ACTION_IMAGE_CAPTURE))
        } finally {
            Intents.release()
        }
    }

    @Test
    fun galleryActionLaunchesTheSystemPhotoPicker() {
        val picker = anyOf(
            hasAction(MediaStore.ACTION_PICK_IMAGES),
            hasAction(Intent.ACTION_GET_CONTENT),
        )
        Intents.init()
        try {
            Intents.intending(picker).respondWith(Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null))
            openMediaConversation()
            compose.onNodeWithContentDescription("Attach files").performClick()
            compose.onNodeWithText("Gallery").performClick()

            Intents.intended(picker)
        } finally {
            Intents.release()
        }
    }

    @Test
    fun failedFileDownloadShowsError() {
        openMediaConversation()
        compose.onNodeWithText("notes.txt").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Couldn’t download this file", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Couldn’t download this file", substring = true).assertIsDisplayed()
    }
}

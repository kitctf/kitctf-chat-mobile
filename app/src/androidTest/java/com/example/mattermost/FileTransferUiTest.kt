package com.example.mattermost

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasExtra
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.TimeUnit
import java.io.File
import okhttp3.mockwebserver.MockResponse
import org.json.JSONObject
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.hamcrest.CoreMatchers.allOf
import org.junit.Test

@MediumTest
class FileTransferUiTest : WorkspaceTestCase() {
    @Test
    fun savesFileThroughDocumentPickerAndRemembersCopyAfterRelaunch() {
        val bytes = "Saved attachment contents\n".toByteArray()
        val post = """{"id":"save-post","message":"A file to save","channel_id":"alpha","user_id":"tester",
            "create_at":1760000000000,"metadata":{"files":[{"id":"saved-file","name":"report.txt",
            "mime_type":"text/plain","size":${bytes.size}}]}}"""
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/channels/alpha/posts" -> MockResponse().setBody("""{"order":["save-post"],"posts":{"save-post":$post}}""")
                "/api/v4/files/saved-file" -> MockResponse().setBody(Buffer().write(bytes))
                else -> null
            }
        })

        fun openReport() {
            waitForText("Bravo")
            compose.onNodeWithText("Alpha").performClick()
            waitForText("report.txt")
        }

        openReport()
        val destination = Shares.newPhoto(context)
        context.contentResolver.openOutputStream(destination)!!.close()
        val picker = allOf(hasAction(Intent.ACTION_CREATE_DOCUMENT), hasExtra(Intent.EXTRA_TITLE, "report.txt"))
        Intents.init()
        try {
            Intents.intending(picker).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(destination)))
            compose.onNodeWithContentDescription("Save a copy").performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasContentDescription("Show in Files")).fetchSemanticsNodes().isNotEmpty()
            }
            Intents.intended(picker)
            assertArrayEquals(bytes, context.contentResolver.openInputStream(destination)!!.use { it.readBytes() })

            relaunchWorkspace()
            openReport()
            compose.onNodeWithContentDescription("Show in Files").assertIsDisplayed()
        } finally {
            Intents.release()
            context.contentResolver.delete(destination, null, null)
        }
    }

    @Test
    fun sharedFileIsUploadedAndAttachedToSentPost() {
        val bytes = "shared attachment contents\n".toByteArray()
        val source = Shares.newPhoto(context)
        context.contentResolver.openOutputStream(source)!!.use { it.write(bytes) }
        val uploaded = AtomicReference<ByteArray>()
        val posted = AtomicReference<String>()
        launchWorkspace(intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, source)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/files" -> {
                    uploaded.set(request.body.readByteArray())
                    MockResponse().setBody("""{"file_infos":[{"id":"shared-upload","name":"shared.jpg","mime_type":"image/jpeg","size":${bytes.size}}]}""")
                }
                "/api/v4/posts" -> {
                    posted.set(request.body.readUtf8())
                    MockResponse().setBody("""{"id":"sent-file","channel_id":"alpha","user_id":"tester","message":"","create_at":1760000001000}""")
                }
                else -> null
            }
        })
        waitForText("Choose a conversation to share to")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
        val attachmentName = source.lastPathSegment!!.substringAfterLast('/')
        waitForText(attachmentName)
        compose.onNodeWithText(attachmentName).assertIsDisplayed()
        compose.onNodeWithContentDescription("Send").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { posted.get() != null }
        assertArrayEquals(bytes, uploaded.get())
        val post = JSONObject(posted.get()!!)
        assertEquals("alpha", post.getString("channel_id"))
        assertEquals("shared-upload", post.getJSONArray("file_ids").getString(0))
        assertEquals(1, post.getJSONArray("file_ids").length())
    }

    @Test
    fun downloadContinuesAfterLeavingConversationAndCanBeCancelled() {
        val fileId = "transfer-navigation-test"
        File(context.cacheDir, "opened/$fileId").deleteRecursively()
        val size = 1024 * 1024
        val timeline = """{"order":["transfer-post"],"posts":{"transfer-post":{
            "id":"transfer-post","message":"Transfer example","channel_id":"alpha","user_id":"tester",
            "create_at":1760000000000,"metadata":{"files":[{"id":"$fileId","name":"large.txt",
            "mime_type":"text/plain","size":$size}]}}}}"""
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/channels/alpha/posts" -> MockResponse().setBody(timeline)
                "/api/v4/files/$fileId" -> MockResponse()
                    .setBody(Buffer().write(ByteArray(size) { 42 }))
                    .throttleBody(16 * 1024, 1, TimeUnit.SECONDS)
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("large.txt")
        compose.onNodeWithText("large.txt").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("% of", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Back", substring = true).performClick()
        waitForText("Bravo")
        compose.onNodeWithContentDescription("1 download running").assertIsDisplayed().performClick()
        compose.onNodeWithText("large.txt").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cancel download of large.txt").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("1 download running")).fetchSemanticsNodes().isEmpty()
        }
        compose.waitUntil(10_000) { !File(context.cacheDir, "opened/$fileId/.part").exists() }
    }

}

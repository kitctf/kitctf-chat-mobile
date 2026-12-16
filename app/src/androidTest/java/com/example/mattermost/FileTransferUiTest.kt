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
import androidx.compose.ui.test.assertCountEquals
import androidx.test.espresso.Espresso
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasExtra
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.TimeUnit
import android.graphics.Bitmap
import android.graphics.Color
import java.io.File
import java.net.InetAddress
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.hamcrest.CoreMatchers.allOf
import org.junit.Test

@MediumTest
class FileTransferUiTest : WorkspaceTestCase() {
    @Test
    fun uploadRejectsFilesOverTheSignedInServerLimitBeforeSendingBytes() {
        val bytes = "too large".toByteArray()
        val source = Shares.newPhoto(context)
        context.contentResolver.openOutputStream(source)!!.use { it.write(bytes) }
        val server = MockWebServer()
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        try {
            val address = ServerAddress.parse(server.url("/").toString().trimEnd('/'), localHttp = true)
            val session = Session(Server(address, "Test", maxFileSize = 4), "token")
            val file = Attachment(source, "too-large.txt", "text/plain", bytes.size.toLong())

            assertThrows(FileTooLarge::class.java) {
                MattermostApi().upload(session, Channel("alpha", "alpha", "O", 0), file,
                    context.contentResolver)
            }
            assertNull("The client should reject an oversized file before creating a request",
                server.takeRequest(100, TimeUnit.MILLISECONDS))
        } finally {
            server.shutdown()
            context.contentResolver.delete(source, null, null)
        }
    }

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
    fun anImageAttachmentShowsAPictureInTheComposerWhereOtherFilesShowTheirName() {
        val source = Shares.newPhoto(context)
        val picture = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        context.contentResolver.openOutputStream(source)!!.use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        launchWorkspace(intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, source)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        waitForText("Choose a conversation to share to")
        compose.onNodeWithText("Alpha").performClick()
        val name = source.lastPathSegment!!.substringAfterLast('/')
        // The picture is described by the file's name, and the name itself isn't written out.
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasText(name)).assertCountEquals(0)
        compose.onNodeWithContentDescription("Remove $name").assertIsDisplayed()
    }

    @Test
    fun tappingTheAttachmentPictureShowsItLargeAndBackReturnsToTheComposer() {
        val source = Shares.newPhoto(context)
        val picture = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        context.contentResolver.openOutputStream(source)!!.use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        launchWorkspace(intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, source)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        waitForText("Choose a conversation to share to")
        compose.onNodeWithText("Alpha").performClick()
        val name = source.lastPathSegment!!.substringAfterLast('/')
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Remove $name")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(name).performClick()
        // The viewer covers the conversation, so the composer's own button is gone.
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Remove $name")).fetchSemanticsNodes().isEmpty()
        }
        // The picture is read and decoded before it shows.
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(name).assertIsDisplayed()
        Espresso.pressBack()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Remove $name")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun keepsAnAttachmentAfterUploadFailureSoItCanBeRetried() {
        val bytes = "retry this attachment\n".toByteArray()
        val source = Shares.newPhoto(context)
        context.contentResolver.openOutputStream(source)!!.use { it.write(bytes) }
        val attempts = AtomicInteger()
        val posted = AtomicReference<String>()
        launchWorkspace(intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, source)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/files" -> if (attempts.incrementAndGet() == 1) {
                    MockResponse().setResponseCode(500)
                } else MockResponse().setBody("""{"file_infos":[{"id":"retried-file","name":"share.jpg",
                    "mime_type":"image/jpeg","size":${bytes.size}}]}""")
                "/api/v4/posts" -> {
                    posted.set(request.body.readUtf8())
                    MockResponse().setBody("""{"id":"retried-post","channel_id":"alpha","user_id":"tester",
                        "message":"","create_at":1760000001000}""")
                }
                else -> null
            }
        })
        waitForText("Choose a conversation to share to")
        compose.onNodeWithText("Alpha").performClick()
        val attachmentName = source.lastPathSegment!!.substringAfterLast('/')
        waitForText(attachmentName)
        compose.onNodeWithContentDescription("Send").performClick()
        waitForText("Couldn’t send. Your draft is still here.")
        compose.onNodeWithText(attachmentName).assertIsDisplayed()

        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitUntil(10_000) { posted.get() != null }
        assertEquals(2, attempts.get())
        assertEquals("retried-file", JSONObject(posted.get()!!).getJSONArray("file_ids").getString(0))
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

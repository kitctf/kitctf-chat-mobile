package com.example.mattermost

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import java.util.concurrent.atomic.AtomicReference
import okhttp3.mockwebserver.MockResponse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

@MediumTest
@SdkSuppress(minSdkVersion = 33)
class NotificationActionsUiTest : WorkspaceTestCase() {
    @Test
    fun groupsMessagesAndDispatchesReplyAndReadActions() {
        assumeTrue("Grant the test APK notification access with -PgrantUiTestPermissions",
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        val reply = AtomicReference<String>()
        val read = AtomicReference<String>()
        val readThread = AtomicReference<String>()
        val workspace = launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/posts" -> {
                    reply.set(request.body.readUtf8())
                    MockResponse().setBody("{}")
                }
                "/api/v4/channels/members/me/view" -> {
                    read.set(request.body.readUtf8())
                    MockResponse().setBody("{}")
                }
                "/api/v4/posts/five" -> MockResponse().setBody("""{"id":"five","create_at":5000}""")
                "/api/v4/users/me/teams/team/threads/root" -> MockResponse().setBody("""{"last_viewed_at":1000}""")
                else -> request.requestUrl?.encodedPath?.takeIf { "/threads/root/read/" in it }?.let {
                    readThread.set("${request.method} $it")
                    MockResponse().setBody("{}")
                }
            }
        })
        waitForText("Bravo")
        val manager = context.getSystemService(NotificationManager::class.java)
        Notifier.cancelAll(context)
        try {
            val api = MattermostApi()
            val alpha = PushMessage(type = "message", postId = "one", channelId = "alpha", channelName = "Alpha",
                senderName = "Alice", message = "First update", category = PushMessage.CAN_REPLY)
            Notifier.show(context, api, workspace.session, alpha)
            compose.waitUntil(5_000) { manager.activeNotifications.any { it.tag == "alpha" } }
            Notifier.show(context, api, workspace.session, alpha.copy(postId = "two", message = "Second update"))
            compose.waitUntil(5_000) { messages(manager, "alpha").size == 2 }
            Notifier.show(context, api, workspace.session, alpha.copy(postId = "two", message = "Second update"))
            Notifier.show(context, api, workspace.session, alpha.copy(postId = "three", channelId = "bravo", channelName = "Bravo"))

            compose.waitUntil(5_000) {
                manager.activeNotifications.any {
                    it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 &&
                        it.notification.extras.getCharSequence(Notification.EXTRA_TEXT) == "New messages in 2 conversations"
                }
            }
            assertEquals(listOf("First update", "Second update"), messages(manager, "alpha"))

            val notification = manager.activeNotifications.single { it.tag == "alpha" }.notification
            val replyAction = notification.actions.single { it.title == "Reply" }
            val fillIn = Intent()
            RemoteInput.addResultsToIntent(replyAction.remoteInputs, fillIn, Bundle().apply {
                putCharSequence(Notifier.REPLY_TEXT, "Reply from Android")
            })
            replyAction.actionIntent.send(context, 0, fillIn)
            compose.waitUntil(5_000) { messages(manager, "alpha").lastOrNull() == "Reply from Android" }
            val post = JSONObject(reply.get())
            assertEquals("alpha", post.getString("channel_id"))
            assertEquals("Reply from Android", post.getString("message"))

            notification.actions.single { it.title == "Mark as read" }.actionIntent.send()
            compose.waitUntil(5_000) { read.get() != null && manager.activeNotifications.none { it.tag == "alpha" } }
            assertEquals("alpha", JSONObject(read.get()).getString("channel_id"))
            assertEquals(listOf("First update"), messages(manager, "bravo"))

            // A reply in a followed thread of a direct message, which has no team of its own.
            Notifier.show(context, api, workspace.session, alpha.copy(postId = "four", rootId = "root", threads = true))
            Notifier.show(context, api, workspace.session, alpha.copy(postId = "five", rootId = "root", threads = true))
            compose.waitUntil(5_000) { messages(manager, "root").size == 2 }
            manager.activeNotifications.single { it.tag == "root" }.notification
                .actions.single { it.title == "Mark as read" }.actionIntent.send()
            compose.waitUntil(5_000) { manager.activeNotifications.none { it.tag == "root" } }
            // Up to the newest reply it listed, not up to now.
            assertEquals("PUT /api/v4/users/me/teams/team/threads/root/read/5000", readThread.get())
        } finally {
            Notifier.cancelAll(context)
        }
    }

    private fun messages(manager: NotificationManager, tag: String): List<String> {
        val notification = manager.activeNotifications.firstOrNull { it.tag == tag }?.notification ?: return emptyList()
        return NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            ?.messages.orEmpty().map { it.text.toString() }
    }
}

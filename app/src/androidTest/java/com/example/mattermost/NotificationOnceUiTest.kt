package com.example.mattermost

import android.Manifest
import android.app.NotificationManager
import android.content.pm.PackageManager
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.NotificationCompat
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A message reaches the app twice: over its websocket, and as a push. */
@MediumTest
@SdkSuppress(minSdkVersion = 33)
class NotificationOnceUiTest : WorkspaceTestCase() {
    private val api = MattermostApi()
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    @Test
    fun eachMessageIsNotifiedOfOnce() {
        assumeTrue("Grant the test APK notification access with -PgrantUiTestPermissions",
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        val workspace = launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users/alice" -> MockResponse().setBody("""{"id":"alice","username":"alice"}""")
                "/api/v4/users/me/status", "/api/v4/channels/alpha/members/me", "/api/v4/channels/bravo/members/me" ->
                    MockResponse().setBody("{}")
                else -> null
            }
        })
        waitForText("Bravo")
        Notifier.cancelAll(context)

        fun live(channel: String, id: String) = LiveNotifications.handle(context, api, workspace.session,
            Person("tester", "tester", "tester"),
            LiveEvent.Posted(channel, "O", "", "alice", 1, setOf("tester"), id = id, message = id, channelName = channel))

        fun push(channel: String, id: String) = PushHandler.handle(context, mapOf("type" to "message",
            "channel_id" to channel, "channel_name" to channel, "post_id" to id, "sender_id" to "alice",
            "sender_name" to "alice", "message" to "alice: $id"))

        try {
            live("bravo", "socket-first")
            waitForMessages("bravo", "socket-first")
            push("bravo", "socket-first")
            push("bravo", "push-first")
            waitForMessages("bravo", "socket-first", "push-first")
            live("bravo", "push-first")
            live("bravo", "next")
            waitForMessages("bravo", "socket-first", "push-first", "next")

            // Dismissed or read, and then the push comes in late.
            Notifier.cancel(context, "bravo")
            waitForMessages("bravo")
            push("bravo", "next")
            push("bravo", "after")
            waitForMessages("bravo", "after")

            // Seen as it arrived, and the push comes once the conversation is closed.
            compose.onNodeWithText("Alpha").performClick()
            waitForText("Welcome to Alpha")
            compose.waitUntil(5_000) { Foreground.conversation?.channel?.id == "alpha" }
            live("alpha", "on-screen")
            compose.onNodeWithContentDescription("Back", substring = true).performClick()
            compose.waitUntil(5_000) { Foreground.conversation == null }
            push("alpha", "on-screen")
            push("alpha", "unseen")
            waitForMessages("alpha", "unseen")
            assertEquals(listOf("after"), messages("bravo"))
        } finally {
            Notifier.cancelAll(context)
        }
    }

    private fun waitForMessages(tag: String, vararg expected: String) =
        compose.waitUntil(5_000) { messages(tag) == expected.toList() }

    private fun messages(tag: String): List<String> {
        val notification = manager.activeNotifications.firstOrNull { it.tag == tag }?.notification ?: return emptyList()
        return NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            ?.messages.orEmpty().map { it.text.toString() }
    }
}

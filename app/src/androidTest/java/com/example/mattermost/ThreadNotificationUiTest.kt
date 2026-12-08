package com.example.mattermost

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import java.util.Collections
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class ThreadNotificationUiTest : WorkspaceTestCase() {
    private val requests = Collections.synchronizedList(mutableListOf<String>())
    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun post(id: String, message: String, created: Long, root: Boolean = false) = JSONObject()
        .put("id", id).put("channel_id", "alpha").put("user_id", "other")
        .put("message", message).put("create_at", created)
        .apply { if (!root) put("root_id", "root") }

    private val root by lazy { post("root", "Original thread message", 500, root = true) }

    private fun response(request: RecordedRequest): MockResponse? {
        val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4") ?: return null
        requests.add(path)
        return when (path) {
            "/channels/alpha" -> json("""{"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"}""")
            "/posts/root" -> json(root.toString())
            "/channels/alpha/posts" -> json(JSONObject().put("order", JSONArray(listOf("root")))
                .put("posts", JSONObject().put("root", JSONObject(root.toString()).put("reply_count", 16))).toString())
            "/users/me/teams/team/threads/root" -> json("""{"last_viewed_at":1000,"unread_replies":16}""")
            "/posts/root/thread" -> {
                val replies = (0..15).map { index ->
                    post("reply-$index", if (index == 0) "First unread reply" else "Later reply $index", 2000L + index)
                }
                val ordered = replies.reversed() + root
                val posts = JSONObject()
                ordered.forEach { posts.put(it.getString("id"), it) }
                json(JSONObject().put("order", JSONArray(ordered.map { it.getString("id") }))
                    .put("posts", posts).toString())
            }
            else -> null
        }
    }

    @Test
    fun threadOpenedFromItsChannelAsksTheServerWhatIsUnread() {
        // The thread list is empty here, as it is for a thread older than what it has loaded.
        launchWorkspace(respond = ::response)
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("16 replies")
        compose.onNodeWithText("16 replies").performClick()

        waitForText("First unread reply")
        compose.onNodeWithText("First unread reply").assertIsDisplayed()
        compose.onNodeWithText("New messages").assertIsDisplayed()
    }

    @Test
    fun notificationLaunchFindsFirstUnreadReplyBeforeNotifiedReply() {
        val intent = Intent(context, MainActivity::class.java).setAction(Notifier.ACTION_OPEN)
            .putExtra(Notifier.EXTRA_CHANNEL, "alpha")
            .putExtra(Notifier.EXTRA_ROOT, "root")
            .putExtra(Notifier.EXTRA_POST, "reply-15")
            .putExtra(Notifier.EXTRA_THREADS, true)
        launchWorkspace(intent, ::response)

        waitForText("First unread reply")
        compose.onNodeWithText("First unread reply").assertIsDisplayed()
        compose.onNodeWithText("New messages").assertIsDisplayed()
        assertTrue(
            "The unread divider should precede the first unread reply",
            compose.onNodeWithText("New messages").fetchSemanticsNode().boundsInRoot.bottom <=
                compose.onNodeWithText("First unread reply").fetchSemanticsNode().boundsInRoot.top,
        )
        assertTrue(requests.contains("/users/me/teams/team/threads/root"))
        assertTrue(requests.contains("/posts/root/thread"))
    }
}

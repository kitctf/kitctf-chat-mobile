package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

/** Where a Catch up card of a thread starts. */
@MediumTest
class UnreadPlacementUiTest : WorkspaceTestCase() {
    private fun post(id: String, message: String, created: Long, root: String = "") = JSONObject()
        .put("id", id).put("channel_id", "alpha").put("user_id", "other")
        .put("message", message).put("create_at", created).put("root_id", root)

    /** Two followed threads: [first] and [second] are the unread replies of each, oldest first. */
    private fun open(first: List<String>, second: List<String> = listOf("Another reply")) {
        fun replies(root: String, since: Long, unread: List<String>) =
            List(20) { post("$root-read$it", "Read reply $it", since - 100 + it, root) } +
                unread.mapIndexed { index, text -> post("$root-new$index", text, since + 1 + index, root) }
        fun thread(root: String, since: Long, unread: List<String>): String {
            val posts = listOf(post(root, "Start of $root", since - 200)) + replies(root, since, unread)
            return JSONObject().put("order", JSONArray(posts.reversed().map { it.getString("id") }))
                .put("posts", JSONObject(posts.associateBy { it.getString("id") })).toString()
        }
        fun summary(root: String, since: Long, unread: Int) = """{"id":"$root",
            "post":${post(root, "Start of $root", since - 200)},"reply_count":${20 + unread},
            "last_reply_at":${since + unread},"last_viewed_at":$since,"unread_replies":$unread,"unread_mentions":0}"""
        launchWorkspace(respond = { request: RecordedRequest ->
            when (request.requestUrl?.encodedPath?.removePrefix("/api/v4")) {
                "/users/me/teams/team/threads" -> MockResponse().setBody("""{"total_unread_threads":2,"threads":[
                    ${summary("one", 5000, first.size)},${summary("two", 3000, second.size)}]}""")
                "/posts/one/thread" -> MockResponse().setBody(thread("one", 5000, first))
                "/posts/two/thread" -> MockResponse().setBody(thread("two", 3000, second))
                else -> null
            }
        })
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
    }

    private val long = "Start of the long writeup\n\n" + List(40) { "Step $it of the exploit" }.joinToString("\n\n")

    @Test
    fun aThreadCardStartsAtTheBeginningOfALongFirstUnreadReply() {
        open(listOf(long, "Short one", "Short two"))
        waitForText("New messages")
        compose.waitForIdle()
        compose.onNodeWithText("New messages").assertIsDisplayed()
    }

    @Test
    fun aThreadCardStartsAtTheFirstOfManyUnreadReplies() {
        open(List(30) { "Unread number $it" })
        waitForText("Unread number 0")
        compose.waitForIdle()
        compose.onNodeWithText("New messages").assertIsDisplayed()
    }

    @Test
    fun theNextThreadCardAlsoStartsAtItsFirstUnreadReply() {
        open(listOf("Only reply"), List(30) { "Unread number $it" })
        waitForText("Only reply")
        compose.onNodeWithText("Only reply").performTouchInput { swipeLeft() }
        waitForText("Unread number 0")
        compose.waitForIdle()
        compose.onNodeWithText("New messages").assertIsDisplayed()
    }
}

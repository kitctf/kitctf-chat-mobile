package com.example.mattermost

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import java.util.concurrent.ConcurrentLinkedQueue
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A thread the server counts unread only for a mention, as the thread list shows with a red @, is read when opened. */
@MediumTest
class ThreadMentionUiTest : WorkspaceTestCase() {
    private val requests = ConcurrentLinkedQueue<String>()

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun openingAThreadWithOnlyAnUnreadMentionMarksItReadFromNow() {
        val started = System.currentTimeMillis()
        launchWorkspace(respond = { request ->
            val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4")
            if (path?.contains("/threads/root/read/") == true) requests.add(path)
            when (path) {
                "/channels/alpha/posts" -> json("""{"order":["root"],"posts":{"root":{
                    "id":"root","channel_id":"alpha","user_id":"other","message":"Thread start",
                    "create_at":1000,"reply_count":1,"is_following":true}}}""")
                "/posts/root/thread" -> json("""{"order":["reply","root"],"posts":{
                    "root":{"id":"root","channel_id":"alpha","user_id":"other","message":"Thread start",
                        "create_at":1000,"reply_count":1,"is_following":true},
                    "reply":{"id":"reply","root_id":"root","channel_id":"alpha","user_id":"other",
                        "message":"A reply","create_at":2000}}}""")
                // The reply was read, but a mention is still counted: the server's last-viewed time is behind it.
                "/users/me/teams/team/threads/root" -> json("""{"id":"root","last_viewed_at":1500,
                    "unread_replies":0,"unread_mentions":1}""")
                "/users/ids" -> json("""[{"id":"other","username":"other"}]""")
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Thread start")
        compose.onNodeWithText("1 reply").performClick()
        waitForText("A reply")
        compose.waitUntil(10_000) { requests.isNotEmpty() }
        val stamp = requests.first().substringAfterLast("/").toLong()
        // Marking it read at the newest reply's time of 2000 would leave the mention counted.
        assertTrue("The thread should be read as of now, not at $stamp", stamp >= started)
    }

    @Test
    fun aThreadUnreadOnlyForAMentionCountsOnTheThreadsIcon() {
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath?.removePrefix("/api/v4")) {
                // The server's total leaves it out: the last view is after the last reply.
                "/users/me/teams/team/threads" -> json("""{"total_unread_threads":0,"total_unread_mentions":1,"threads":[{
                    "id":"root","post":{"id":"root","channel_id":"alpha","user_id":"other","message":"Mentioned","create_at":1000},
                    "reply_count":1,"last_reply_at":2000,"last_viewed_at":3000,"unread_replies":0,"unread_mentions":1}]}""")
                "/users/ids" -> json("""[{"id":"other","username":"other"}]""")
                else -> null
            }
        })
        waitForText("Alpha")
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Threads, 1 unread")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun aThreadIsReadFromJustAfterItsNewestReplyWhichTheServerCountsAMentionAtTheSameTimeAs() {
        launchWorkspace(respond = { request ->
            val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4")
            if (path?.contains("/threads/root/read/") == true) requests.add(path)
            when (path) {
                "/channels/alpha/posts" -> json("""{"order":["root"],"posts":{"root":{
                    "id":"root","channel_id":"alpha","user_id":"other","message":"Thread start",
                    "create_at":1000,"reply_count":1,"is_following":true}}}""")
                "/posts/root/thread" -> json("""{"order":["reply","root"],"posts":{
                    "root":{"id":"root","channel_id":"alpha","user_id":"other","message":"Thread start",
                        "create_at":1000,"reply_count":1,"is_following":true},
                    "reply":{"id":"reply","root_id":"root","channel_id":"alpha","user_id":"other",
                        "message":"A reply that mentions you","create_at":2000}}}""")
                "/users/me/teams/team/threads/root" -> json("""{"id":"root","last_viewed_at":0,
                    "unread_replies":0,"unread_mentions":0}""")
                "/users/ids" -> json("""[{"id":"other","username":"other"}]""")
                else -> null
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Thread start")
        compose.onNodeWithText("1 reply").performClick()
        waitForText("A reply that mentions you")
        compose.waitUntil(10_000) { requests.isNotEmpty() }
        assertEquals("/users/me/teams/team/threads/root/read/2001", requests.first())
    }

    @Test
    fun catchUpGoesThroughAThreadUnreadOnlyForAMention() {
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath?.removePrefix("/api/v4")) {
                // The server's list of unread threads leaves it out, as does its count; the list of all has it.
                "/users/me/teams/team/threads" ->
                    if (request.requestUrl?.queryParameter("unread") == "true") {
                        json("""{"total":0,"total_unread_threads":0,"total_unread_mentions":1,"threads":[]}""")
                    } else {
                        json("""{"total":1,"total_unread_threads":0,"total_unread_mentions":1,"threads":[{
                            "id":"root","post":{"id":"root","channel_id":"alpha","user_id":"other","message":"Mentioned","create_at":1000},
                            "reply_count":1,"last_reply_at":2000,"last_viewed_at":2000,"unread_replies":0,"unread_mentions":1}]}""")
                    }
                "/users/ids" -> json("""[{"id":"other","username":"other"}]""")
                else -> null
            }
        })
        waitForText("Catch up")
        compose.onNodeWithText("Catch up").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("1 mention", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}

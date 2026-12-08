package com.example.mattermost

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Test

@MediumTest
class CallThreadUiTest : WorkspaceTestCase() {
    private fun call(replies: Int) = """{"id":"call","channel_id":"alpha","user_id":"tester","type":"custom_calls",
        "message":"","reply_count":$replies,"create_at":1760000000000,
        "props":{"start_at":1760000000000,"end_at":1760000060000}}"""

    private val reply = """{"id":"reply","channel_id":"alpha","root_id":"call","user_id":"tester",
        "message":"Notes from the call","create_at":1760000030000}"""

    private fun respond(request: RecordedRequest): MockResponse? {
        fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
        return when (request.requestUrl?.encodedPath?.removePrefix("/api/v4")) {
            "/channels/alpha/posts" -> json("""{"order":["call"],"posts":{"call":${call(1)}}}""")
            "/posts/call/thread" -> json("""{"order":["call","reply"],"posts":{"call":${call(1)},"reply":$reply}}""")
            else -> null
        }
    }

    @Test
    fun opensTheThreadOfACall() {
        launchWorkspace(respond = ::respond)
        waitForText("Bravo")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("1 reply")
        compose.onNodeWithText("1 reply").performClick()
        waitForText("Notes from the call")
    }
}

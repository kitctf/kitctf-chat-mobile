package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performImeAction
import androidx.test.filters.MediumTest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class AccountSettingsUiTest : WorkspaceTestCase() {
    /** What the app last sent to each path. */
    private val sent = ConcurrentHashMap<String, String>()

    private fun account(request: RecordedRequest): MockResponse? {
        val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4") ?: return null
        if (request.method == "PUT") sent[path] = request.body.clone().readUtf8()
        fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
        return when (path) {
            "/users/me" -> json("""{"id":"tester","username":"tester","first_name":"Tess",
                "notify_props":{"push":"mention","desktop":"all","channel":"true","mention_keys":"pwn"}}""")
            "/users/me/status" -> json("""{"status":"online"}""")
            "/config/client" -> json("""{"EnableCustomUserStatuses":"true","TeammateNameDisplay":"nickname_full_name"}""")
            "/users/tester/status", "/users/me/status/custom", "/channels/alpha/members/tester/notify_props" -> json("{}")
            "/users/tester/patch" -> json("""{"id":"tester","username":"tester"}""")
            "/channels/alpha/members/me" -> json("""{"notify_props":{"mark_unread":"all","push":"default"}}""")
            else -> null
        }
    }

    private fun openSheet() {
        waitForText("Bravo")
        compose.onNodeWithText("@tester").performClick()
        waitForText("Set a status")
    }

    @Test
    fun switchesTeamsFromTheSheet() {
        launchWorkspace(respond = { request ->
            fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
            when (request.requestUrl?.encodedPath?.removePrefix("/api/v4")) {
                "/users/me/teams" -> json("""[{"id":"team","name":"test-team","display_name":"Test Team"},
                    {"id":"other","name":"other","display_name":"Zeta Team"}]""")
                "/users/me/teams/other/channels" ->
                    json("""[{"id":"zulu","name":"zulu","display_name":"Zulu","type":"O","team_id":"other"}]""")
                "/users/me/teams/other/channels/members" -> json("[]")
                else -> account(request)
            }
        })
        openSheet()
        compose.onNodeWithText("Zeta Team").performClick()
        waitForText("Zulu")
    }

    private fun body(path: String): JSONObject {
        compose.waitUntil(10_000) { sent.containsKey(path) }
        return JSONObject(sent.getValue(path))
    }

    @Test
    fun keepsAChangeMadeWhileTheStatusWasReloading() {
        // The app loads the status at start; opening the sheet loads it again, slowly.
        val loads = AtomicInteger()
        launchWorkspace(respond = { request ->
            val response = account(request)
            if (request.requestUrl?.encodedPath == "/api/v4/users/me/status" && loads.incrementAndGet() > 1) {
                response?.setBodyDelay(3, TimeUnit.SECONDS)
            }
            response
        })
        openSheet()
        compose.onNodeWithText("1 hour").performClick()
        // Sent only once the reload is through, as both take turns.
        body("/users/tester/status")
        compose.onNodeWithText("Turn off").assertIsDisplayed()
    }

    @Test
    fun setsDoNotDisturbAndACustomStatus() {
        launchWorkspace(respond = ::account)
        openSheet()
        compose.onNodeWithText("1 hour").performClick()
        val status = body("/users/tester/status")
        assertEquals("dnd", status.getString("status"))
        assertTrue(status.getLong("dnd_end_time") > System.currentTimeMillis() / 1000 + 3000)
        waitForText("Turn off")
        compose.onNodeWithText("Turn off").performClick()
        compose.waitUntil(10_000) {
            sent["/users/tester/status"]?.let { JSONObject(it).optString("status") == "online" } == true
        }
        assertEquals("online", body("/users/tester/status").getString("status"))

        compose.onNodeWithText("Set a status").performClick()
        waitForText("Playing a CTF")
        compose.onNodeWithText("Playing a CTF").performClick()
        val custom = body("/users/me/status/custom")
        assertEquals("Playing a CTF", custom.getString("text"))
        assertEquals("today", custom.getString("duration"))
        assertTrue(custom.getString("expires_at").endsWith("Z"))
    }

    @Test
    fun signsOutFromTheSheetAfterAsking() {
        launchWorkspace(respond = ::account)
        openSheet()
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        waitForText("Sign out?")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        // The dialog's button, above the sheet's row of the same name.
        compose.onAllNodesWithText("Sign out").onLast().performClick()
        waitForText("Continue with KITCTF SSO")
    }

    @Test
    fun backFromAPageReturnsToTheSheet() {
        launchWorkspace(respond = ::account)
        openSheet()
        for (row in listOf("Edit profile", "Notifications", "Settings")) {
            compose.onNodeWithText(row).performScrollTo().performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            waitForText("Set a status")
        }
    }

    @Test
    fun theAccountInSettingsOpensTheProfile() {
        launchWorkspace(respond = ::account)
        openSheet()
        compose.onNodeWithText("Settings").performScrollTo().performClick()
        compose.onNodeWithText("Signed in as @tester").performScrollTo().performClick()
        waitForText("Nickname")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Signed in as @tester")
    }

    @Test
    fun savesTheNickname() {
        launchWorkspace(respond = ::account)
        openSheet()
        compose.onNodeWithText("Edit profile").performScrollTo().performClick()
        waitForText("Nickname")
        compose.onNodeWithText("Nickname").performTextInput("countess")
        compose.onNodeWithText("Save").performClick()
        assertEquals("countess", body("/users/tester/patch").getString("nickname"))
    }

    @Test
    fun changesWhatNotifiesWithoutLosingOtherSettings() {
        launchWorkspace(respond = ::account)
        openSheet()
        compose.onNodeWithText("Notifications").performScrollTo().performClick()
        waitForText("Mentions & DMs")
        compose.onNodeWithText("Nothing").performClick()
        val props = body("/users/tester/patch").getJSONObject("notify_props")
        assertEquals("none", props.getString("push"))
        assertEquals("all", props.getString("desktop"))
    }

    @Test
    fun failedNotificationSaveRestoresTheServerChoice() {
        val ownLoads = AtomicInteger()
        launchWorkspace(respond = { request ->
            if (request.method == "PUT" && request.requestUrl?.encodedPath == "/api/v4/users/tester/patch") {
                account(request)
                MockResponse().setResponseCode(500)
            } else {
                if (request.requestUrl?.encodedPath == "/api/v4/users/me") ownLoads.incrementAndGet()
                account(request)
            }
        })
        openSheet()
        compose.onNodeWithText("Notifications").performScrollTo().performClick()
        waitForText("Mentions & DMs")
        val loadsBeforeSave = ownLoads.get()
        compose.onNodeWithText("Nothing").performClick()
        assertEquals("none", body("/users/tester/patch").getJSONObject("notify_props").getString("push"))

        compose.waitUntil(10_000) {
            ownLoads.get() > loadsBeforeSave &&
                compose.onAllNodes(isSelected() and hasText("Mentions & DMs")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun failedProfileSaveReloadsTheServerNickname() {
        val ownLoads = AtomicInteger()
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users/tester/patch" -> {
                    account(request)
                    MockResponse().setResponseCode(500)
                }
                "/api/v4/users/me" -> {
                    ownLoads.incrementAndGet()
                    MockResponse().setHeader("Content-Type", "application/json")
                        .setBody("""{"id":"tester","username":"tester","first_name":"Tess","nickname":"original"}""")
                }
                else -> account(request)
            }
        })
        openSheet()
        compose.onNodeWithText("Edit profile").performScrollTo().performClick()
        waitForText("Nickname")
        compose.onNodeWithText("Nickname").performTextReplacement("countess")
        val loadsBeforeSave = ownLoads.get()
        compose.onNodeWithText("Save").performClick()
        assertEquals("countess", body("/users/tester/patch").getString("nickname"))
        waitForText("Set a status")
        compose.waitUntil(10_000) { ownLoads.get() > loadsBeforeSave }

        compose.onNodeWithText("Edit profile").performScrollTo().performClick()
        waitForText("Nickname")
        waitForText("original")
        compose.onNodeWithText("countess").assertDoesNotExist()
    }

    @Test
    fun failedChannelNotificationSaveReloadsTheServerChoice() {
        val channelLoads = AtomicInteger()
        launchWorkspace(respond = { request ->
            if (request.method == "PUT" && request.requestUrl?.encodedPath ==
                "/api/v4/channels/alpha/members/tester/notify_props"
            ) {
                account(request)
                MockResponse().setResponseCode(500)
            } else {
                if (request.requestUrl?.encodedPath == "/api/v4/channels/alpha/members/me") channelLoads.incrementAndGet()
                account(request)
            }
        })
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Mute, mentions and threads")
        compose.onNodeWithText("Mute, mentions and threads").performClick()
        waitForText("Send to my phone")
        val loadsBeforeSave = channelLoads.get()
        compose.onNodeWithText("Send to my phone").performClick()
        compose.onNodeWithText("Nothing").performClick()
        assertEquals("none", body("/channels/alpha/members/tester/notify_props").getString("push"))

        compose.waitUntil(10_000) {
            channelLoads.get() > loadsBeforeSave &&
                compose.onAllNodesWithText("As usual (mentions)").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun addsAKeywordChipAndSavesItWithExistingKeywords() {
        launchWorkspace(respond = ::account)
        openSheet()
        compose.onNodeWithText("Notifications").performScrollTo().performClick()
        waitForText("Add word")
        compose.onNodeWithText("Add word").performClick()
        compose.onNodeWithText("Word that notifies me").performTextInput("heap")
        compose.onNodeWithText("Word that notifies me").performImeAction()

        waitForText("heap")
        val props = body("/users/tester/patch").getJSONObject("notify_props")
        assertEquals("pwn,heap", props.getString("mention_keys"))
    }

    @Test
    fun mutesAChannelFromItsInfo() {
        launchWorkspace(respond = ::account)
        waitForText("Bravo")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Mute, mentions and threads")
        compose.onNodeWithText("Mute, mentions and threads").performClick()
        waitForText("Follow all new threads")
        compose.onNodeWithText("Mute").performClick()
        assertEquals("mention", body("/channels/alpha/members/tester/notify_props").getString("mark_unread"))
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Muted")
    }

    @Test
    fun setsAPerChannelNotificationLevel() {
        launchWorkspace(respond = ::account)
        waitForText("Bravo")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Mute, mentions and threads")
        compose.onNodeWithText("Mute, mentions and threads").performClick()
        waitForText("Send to my phone")
        compose.onNodeWithText("Send to my phone").performClick()
        compose.onNodeWithText("Nothing").performClick()

        assertEquals("none", body("/channels/alpha/members/tester/notify_props").getString("push"))
    }
}

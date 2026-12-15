package com.example.mattermost

import android.text.InputType
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.filters.MediumTest
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class ComposerUiTest : WorkspaceTestCase() {
    @Test
    fun nativeComposerKeepsSpellcheckAndAutocorrectEnabled() {
        launchWorkspace()
        openAlpha()
        onView(isAssignableFrom(MessageEditText::class.java)).check { view, _ ->
            val inputType = (view as MessageEditText).inputType
            assertTrue(inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT != 0)
            assertFalse(inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0)
        }
    }

    @Test
    fun insertsServerMentionIntoNativeComposer() {
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/users/autocomplete" -> MockResponse().setBody(
                    """{"users":[{"id":"alice","username":"alice","first_name":"Alice","last_name":"Example"}]}""",
                )
                else -> null
            }
        })
        openAlpha()
        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        composer.perform(click(), typeText("@ali"))
        waitForText("Alice Example")
        compose.onNodeWithText("Alice Example").performClick()
        composer.check(matches(withText("@alice ")))
        compose.onNodeWithText("Alice Example").assertDoesNotExist()
    }

    @Test
    fun completesAChannelMentionFromTheUsersChannels() {
        launchWorkspace()
        openAlpha()
        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        composer.perform(click(), typeText("see ~bra"))
        waitForText("~bravo")
        compose.onNodeWithText("~bravo").performClick()
        composer.check(matches(withText("see ~bravo ")))
        compose.onNodeWithText("~bravo").assertDoesNotExist()
    }

    @Test
    fun offersPublicChannelsTheUserHasNotJoinedFromTheServer() {
        launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/teams/team/channels/search" -> MockResponse().setHeader("Content-Type", "application/json").setBody(
                    """[{"id":"pwn","name":"pwn","display_name":"Pwn","type":"O","team_id":"team"},
                        {"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"}]""",
                )
                else -> null
            }
        })
        openAlpha()
        val composer = onView(isAssignableFrom(MessageEditText::class.java))
        composer.perform(click(), typeText("~p"))
        waitForText("~pwn · not joined")
        // One the user is in is offered once, as theirs.
        compose.onNodeWithText("~alpha · not joined").assertDoesNotExist()
        compose.onNodeWithText("~pwn · not joined").performClick()
        composer.check(matches(withText("~pwn ")))
    }

    @Test
    fun channelWideMentionRequiresConfirmationWithServerCounts() {
        val workspace = launchWorkspace(respond = { request ->
            when (request.requestUrl?.encodedPath) {
                "/api/v4/config/client" -> MockResponse().setBody("""{"EnableConfirmNotificationsToChannel":"true"}""")
                "/api/v4/channels/alpha/stats" -> MockResponse().setBody("""{"member_count":7}""")
                "/api/v4/channels/alpha/timezones" -> MockResponse().setBody("""["Europe/Berlin","America/New_York"]""")
                else -> null
            }
        })
        openAlpha()
        val message = "@channel Ready to begin?"
        onView(isAssignableFrom(MessageEditText::class.java)).perform(replaceText(message))
        val send = compose.onNodeWithContentDescription("Send")
        send.performClick()
        waitForText("Confirm sending notifications to entire channel")
        compose.onNodeWithText("6 people in 2 timezones", substring = true).assertIsDisplayed()
        assertNull(workspace.sentMessage)

        compose.onNodeWithText("Cancel").performClick()
        onView(isAssignableFrom(MessageEditText::class.java)).check(matches(withText(message)))
        send.performClick()
        waitForText("Confirm sending notifications to entire channel")
        compose.onNodeWithText("Confirm").performClick()
        compose.waitUntil(10_000) { workspace.sentMessage != null }
        assertEquals(message, workspace.sentMessage)
    }

    private fun openAlpha() {
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
    }
}

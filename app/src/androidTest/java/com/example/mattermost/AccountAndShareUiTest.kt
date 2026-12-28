package com.example.mattermost

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.filters.MediumTest
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class AccountAndShareUiTest : WorkspaceTestCase() {
    @Test
    fun settingsReportsRegistrationStatusAndSignOutClearsSession() {
        val logout = AtomicBoolean()
        launchWorkspace(respond = { request ->
            if (request.requestUrl?.encodedPath == "/api/v4/users/logout") {
                logout.set(request.method == "POST")
                MockResponse().setBody("{}")
            } else null
        })
        waitForText("Bravo")
        compose.onNodeWithText("@tester").performClick()
        compose.onNodeWithText("Settings").performScrollTo().performClick()
        compose.onNodeWithText("Re-register with Firebase Cloud Messaging").assertIsDisplayed()
        compose.onNodeWithText("Re-register notifications").performClick()
        waitForText("This build has no notification service to register with.")
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("Version ${BuildConfig.VERSION_NAME}").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        waitForText("Continue with KITCTF SSO")
        assertTrue("Sign-out request should be sent", logout.get())
        assertNull(SessionStore(context, localHttp = true).load())
    }

    @Test
    fun aboutShowsTheReleaseAndTheCommitItWasBuiltFrom() {
        launchWorkspace()
        waitForText("Bravo")
        compose.onNodeWithText("@tester").performClick()
        compose.onNodeWithText("Settings").performScrollTo().performClick()
        compose.onNodeWithText("About KITCTF Chat").performScrollTo().performClick()
        compose.onNodeWithText("Version ${BuildConfig.VERSION_NAME}").assertIsDisplayed()
        compose.onNodeWithText(BuildConfig.COMMIT).assertIsDisplayed()
        compose.onNodeWithText("Copy version details").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Sign out").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun sharedTextOpensAConversationDraft() {
        val text = "Shared from another Android app"
        launchWorkspace(intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        })
        waitForText("Choose a conversation to share to")
        compose.onNodeWithText("Choose a conversation to share to").assertIsDisplayed()
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
        onView(isAssignableFrom(MessageEditText::class.java)).check(matches(withText(text)))
    }
}

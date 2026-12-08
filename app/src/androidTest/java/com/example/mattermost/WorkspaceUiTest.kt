package com.example.mattermost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.Espresso
import androidx.test.filters.MediumTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@MediumTest
class WorkspaceUiTest : WorkspaceTestCase() {
    private lateinit var workspace: WorkspaceFixture

    @Before
    fun openWorkspace() {
        workspace = launchWorkspace()
        waitForText("Bravo")
    }

    @Test
    fun sendsMessageInChannel() {
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
        compose.onNodeWithText("Welcome to Alpha").assertIsDisplayed()

        val message = "Message from the UI test"
        onView(isAssignableFrom(MessageEditText::class.java)).perform(replaceText(message))
        compose.onNodeWithContentDescription("Send").performClick()

        waitForText(message)
        compose.onNodeWithText(message).assertIsDisplayed()
        assertEquals(message, workspace.sentMessage)
    }

    @Test
    fun dragsChannelAndSavesNewOrder() {
        compose.onNodeWithText("Alpha").performTouchInput { longClick() }
        compose.onNodeWithText("Rearrange…").performClick()

        val alpha = compose.onNodeWithContentDescription("Drag to rearrange #Alpha")
        val bravo = compose.onNodeWithContentDescription("Drag to rearrange #Bravo")
        val distance = bravo.fetchSemanticsNode().boundsInRoot.center.y - alpha.fetchSemanticsNode().boundsInRoot.center.y
        assertTrue("Alpha should start above Bravo", distance > 0)
        alpha.performTouchInput { swipe(center, center + Offset(0f, distance), durationMillis = 600) }

        compose.waitUntil(10_000) { workspace.savedOrder != null }
        assertEquals(listOf("bravo", "alpha"), workspace.savedOrder)
        compose.onNodeWithText("Done").performClick()
        // Make a new workspace load read back the saved order instead of racing the initial live refresh.
        relaunchWorkspace()
        val bravoRow = compose.onNodeWithText("Bravo")
        val alphaRow = compose.onNodeWithText("Alpha")
        compose.waitUntil(10_000) {
            bravoRow.isDisplayed() && alphaRow.isDisplayed() &&
                bravoRow.fetchSemanticsNode().boundsInRoot.top < alphaRow.fetchSemanticsNode().boundsInRoot.top
        }
    }

    @Test
    fun opensSettingsAndReturnsToChannels() {
        compose.onNodeWithText("@tester").performClick()
        compose.onNodeWithText("Settings").performScrollTo().performClick()
        compose.onNodeWithText("Signed in as @tester").assertIsDisplayed()
        // Back to the sheet the settings were opened from, and from there to the channels.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Sign out").performScrollTo().assertIsDisplayed()
        Espresso.pressBack()
        compose.onNodeWithText("Alpha").assertIsDisplayed()
    }

    @Test
    fun showsEmptyThreadInboxAndUnreadFilter() {
        compose.onNodeWithContentDescription("Threads").performClick()
        waitForText("No followed threads")
        compose.onNodeWithText("No followed threads").assertIsDisplayed()
        compose.onNodeWithText("Unread").performClick()
        waitForText("No unread threads")
        compose.onNodeWithText("No unread threads").assertIsDisplayed()
    }
}

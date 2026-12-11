package com.example.mattermost

import androidx.activity.BackEventCompat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.filters.MediumTest
import org.junit.Assert.assertFalse
import org.junit.Test

/** The back gesture shows the screen Back leads to under the one it drags away. */
@MediumTest
class PredictiveBackUiTest : WorkspaceTestCase() {
    private fun event(progress: Float) = BackEventCompat(0.02f, 0.5f, progress, BackEventCompat.EDGE_LEFT)

    private fun openAlpha() {
        launchWorkspace()
        waitForText("Alpha")
        compose.onNodeWithText("Alpha").performClick()
        waitForText("Welcome to Alpha")
    }

    private fun below() = compose.onNodeWithTag("screen-below")

    @Test
    fun draggingBackShowsTheChannelListUnderTheConversationAndLettingGoCancelsIt() {
        openAlpha()
        onActivity { it.onBackPressedDispatcher.dispatchOnBackStarted(event(0f)) }
        onActivity { it.onBackPressedDispatcher.dispatchOnBackProgressed(event(0.5f)) }
        compose.waitUntil(10_000) { below().isDisplayed() }
        compose.onNodeWithText("Welcome to Alpha").assertIsDisplayed()

        onActivity { it.onBackPressedDispatcher.dispatchOnBackCancelled() }
        compose.waitUntil(10_000) { !below().isDisplayed() }
        compose.onNodeWithText("Welcome to Alpha").assertIsDisplayed()
    }

    @Test
    fun finishingTheGestureLeavesTheConversationForTheChannelList() {
        openAlpha()
        onActivity { it.onBackPressedDispatcher.dispatchOnBackStarted(event(0f)) }
        onActivity { it.onBackPressedDispatcher.dispatchOnBackProgressed(event(0.7f)) }
        compose.waitUntil(10_000) { below().isDisplayed() }
        onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(10_000) { !compose.onNodeWithText("Welcome to Alpha").isDisplayed() }
        waitForText("Bravo")
        compose.onNodeWithText("Bravo").assertIsDisplayed()
        assertFalse("What was below is the screen now", below().isDisplayed())
    }

    @Test
    fun theBackButtonStillGoesStraightBack() {
        openAlpha()
        onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText("Bravo")
        assertFalse(below().isDisplayed())
    }
}

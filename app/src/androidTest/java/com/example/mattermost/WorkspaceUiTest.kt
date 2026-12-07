package com.example.mattermost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@MediumTest
class WorkspaceUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val sessions = SessionStore(context, localHttp = true)
    private var workspace: WorkspaceFixture? = null
    private var activity: ActivityScenario<MainActivity>? = null

    @Before
    fun openWorkspace() {
        val fixture = WorkspaceFixture().also { workspace = it }
        PushStore(context).askedPermission = true
        sessions.save(fixture.session)
        activity = ActivityScenario.launch(MainActivity::class.java)
        waitForText("Bravo")
    }

    @After
    fun closeWorkspace() {
        activity?.close()
        sessions.clear()
        workspace?.close()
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
        assertEquals(message, checkNotNull(workspace).sentMessage)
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

        val fixture = checkNotNull(workspace)
        compose.waitUntil(10_000) { fixture.savedOrder != null }
        assertEquals(listOf("bravo", "alpha"), fixture.savedOrder)
        compose.onNodeWithText("Done").performClick()
        assertTrue(
            "Bravo should appear above Alpha after leaving rearrange mode",
            compose.onNodeWithText("Bravo").fetchSemanticsNode().boundsInRoot.top <
                compose.onNodeWithText("Alpha").fetchSemanticsNode().boundsInRoot.top,
        )
    }

    @Test
    fun opensSettingsAndReturnsToChannels() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Signed in as @tester").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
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

    private fun waitForText(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }
}

package com.example.mattermost

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.filters.MediumTest
import org.junit.Assert.assertTrue
import org.junit.Test

@MediumTest
class SidebarVisualUiTest : WorkspaceTestCase() {
    @Test
    fun channelRowsStayCompactAndRemainReachable() {
        launchWorkspace()
        waitForText("Bravo")

        val row = compose.onNodeWithTag("channel-row-alpha")
        val height = row.fetchSemanticsNode().boundsInRoot.height /
            context.resources.displayMetrics.density
        assertTrue("A one-line channel row should retain a usable compact height, got $height dp",
            height in 48f..56f)
        row.assertHasClickAction()
        compose.onNodeWithContentDescription("Threads").assertIsDisplayed().assertHasClickAction()
    }
}

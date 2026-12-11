package com.example.mattermost

import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.StandardTestDispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Rule

@OptIn(ExperimentalTestApi::class)
abstract class WorkspaceTestCase {
    // Effects wait their turn, as in the app. The rule's default runs them at once, even in the middle of a layout,
    // where a LaunchedEffect that scrolls a list crashes with "performMeasureAndLayout called during measure layout".
    @get:Rule val compose = createEmptyComposeRule(StandardTestDispatcher())

    protected val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val sessions = SessionStore(context, localHttp = true)
    private var workspace: WorkspaceFixture? = null
    private var activity: ActivityScenario<MainActivity>? = null

    /** Runs [block] on the app's activity, on the main thread. */
    protected fun onActivity(block: (MainActivity) -> Unit) = checkNotNull(activity).onActivity(block)

    internal fun launchWorkspace(
        intent: Intent = Intent(context, MainActivity::class.java),
        respond: (RecordedRequest) -> MockResponse? = { null },
    ): WorkspaceFixture {
        check(workspace == null)
        val fixture = WorkspaceFixture(respond).also { workspace = it }
        // A seeded session represents a signed-in install that has already settled legacy migration.
        LegacySession.settle(context)
        PushStore(context).askedPermission = true
        sessions.save(fixture.session)
        activity = ActivityScenario.launch(intent)
        return fixture
    }

    protected fun relaunchWorkspace() {
        checkNotNull(activity).close()
        activity = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun closeWorkspace() {
        activity?.close()
        sessions.clear()
        workspace?.close()
    }

    protected fun waitForText(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }
}

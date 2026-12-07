package com.example.mattermost

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.web.assertion.WebViewAssertions.webMatches
import androidx.test.espresso.web.sugar.Web.onWebView
import androidx.test.espresso.web.webdriver.DriverAtoms.findElement
import androidx.test.espresso.web.webdriver.DriverAtoms.getText
import androidx.test.espresso.web.webdriver.DriverAtoms.webClick
import androidx.test.espresso.web.webdriver.Locator
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import org.hamcrest.CoreMatchers.containsString
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@LargeTest
class DevSsoUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val sessions = SessionStore(instrumentation.targetContext, localHttp = true)
    private var activity: ActivityScenario<MainActivity>? = null

    @Before
    fun openSignedOut() {
        val ping = URL("${BuildConfig.DEFAULT_SERVER}/api/v4/system/ping").openConnection() as HttpURLConnection
        try {
            ping.connectTimeout = 3_000
            ping.readTimeout = 3_000
            check(ping.responseCode == 200)
        } catch (e: Exception) {
            throw AssertionError("Start the Mattermost dev VM and set up adb reverse for ports 8065 and 8090.", e)
        } finally {
            ping.disconnect()
        }
        sessions.clear()
        PushStore(instrumentation.targetContext).askedPermission = true
        activity = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun closeApp() {
        activity?.close()
        sessions.clear()
    }

    @Test
    fun signsInThroughPatchedMobileSso() {
        waitForText("Connect")
        compose.onNodeWithText("Connect").performClick()
        waitForText("Continue with KITCTF SSO")
        compose.onNodeWithText("Continue with KITCTF SSO").performClick()

        val alice = findElement(Locator.CSS_SELECTOR, "button[value=alice]")
        compose.waitUntil(15_000) {
            runCatching { onWebView().withElement(alice).check(webMatches(getText(), containsString("alice"))) }
                .isSuccess
        }
        onWebView().withElement(alice).perform(webClick())

        waitForText("@alice")
        compose.onNodeWithText("@alice").assertIsDisplayed()
        waitForText("Town Square")
        compose.onNodeWithText("Town Square").assertIsDisplayed()
    }

    private fun waitForText(text: String) = compose.waitUntil(15_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }
}

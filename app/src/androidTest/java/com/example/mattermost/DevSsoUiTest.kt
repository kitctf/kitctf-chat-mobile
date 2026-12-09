package com.example.mattermost

import android.Manifest
import android.content.pm.PackageManager
import android.webkit.WebView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.web.sugar.Web.onWebView
import androidx.test.espresso.web.webdriver.DriverAtoms.findElement
import androidx.test.espresso.web.webdriver.DriverAtoms.webClick
import androidx.test.espresso.web.webdriver.Locator
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.webrtc.RTCStatsReport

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
        signInAsAlice()
    }

    @Test
    fun cancelFromTheIdpReturnsToSignInAndCanRetry() {
        openSsoLogin()
        compose.onNodeWithText("Cancel").performClick()
        waitForText("Continue with KITCTF SSO")
        startSsoFromSignInScreen()
    }

    @Test
    fun canReturnToTheServerAddressBeforeSigningIn() {
        waitForText("Connect")
        compose.onNodeWithText("Connect").performClick()
        waitForText("Continue with KITCTF SSO")
        compose.onNodeWithText("Change server").performClick()
        waitForText("Connect")
        compose.onNode(hasSetTextAction()).performTextReplacement("http://localhost:8090")
        compose.onNodeWithText("Connect").performClick()
        waitForText("Couldn’t connect to Mattermost. Check the address and try again.")
    }

    @Test
    fun successfullySwitchesToAnotherMattermostServerBeforeSigningIn() {
        val other = MockWebServer()
        other.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/api/v4/system/ping" -> MockResponse().setBody("""{"status":"OK"}""")
                "/api/v4/config/client" -> MockResponse().setBody(
                    """{"EnableSignUpWithOpenId":"true","SiteName":"Secondary Test Server"}""",
                )
                else -> MockResponse().setResponseCode(404)
            }.setHeader("Content-Type", "application/json")
        }
        other.start(InetAddress.getByName("127.0.0.1"), 0)
        try {
            waitForText("Connect")
            compose.onNodeWithText("Connect").performClick()
            waitForText("Continue with KITCTF SSO")
            compose.onNodeWithText("Change server").performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("http://127.0.0.1:${other.port}")
            compose.onNodeWithText("Connect").performClick()

            waitForText("Secondary Test Server")
            compose.onNodeWithText("127.0.0.1").assertIsDisplayed()
            compose.onNodeWithText("Continue with KITCTF SSO").assertIsDisplayed()
        } finally {
            other.shutdown()
        }
    }

    @Test
    fun rejectsAnInvalidServerAddress() {
        waitForText("Connect")
        compose.onNode(hasSetTextAction()).performTextReplacement("not a server")
        compose.onNodeWithText("Connect").performClick()
        waitForText("Enter a valid HTTPS server address.")
    }

    @Test
    fun giphyCancelAndSendUpdateTheRealChannel() {
        assumeTrue("Start the dev VM with mock Giphy", InstrumentationRegistry.getArguments().getString("giphyMock") == "true")
        signInAsAlice()
        val api = MattermostApi()
        val session = checkNotNull(sessions.load())
        val alice = api.me(session)
        val channel = api.channelByName(session, "kitctf", "town-square", alice)
        val before = api.posts(session, channel).posts.map { it.id }.toSet()
        compose.onNodeWithText("Town Square").performClick()

        fun newGif() = api.posts(session, channel).posts.firstOrNull {
            it.id !in before && it.authorId == alice.id && it.message.contains("/gifs/")
        }

        fun previewGif() {
            onView(isAssignableFrom(MessageEditText::class.java)).perform(replaceText("/gif cat"))
            compose.onNodeWithContentDescription("Send").performClick()
            waitForText("Shuffle")
        }

        previewGif()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(15_000) { !compose.onNodeWithText("Shuffle").isDisplayed() }
        check(newGif() == null)

        previewGif()
        compose.onNodeWithText("Send").performClick()
        compose.waitUntil(15_000) { !compose.onNodeWithText("Shuffle").isDisplayed() }
        val gif = newGif()
        assertNotNull("Send should turn the preview into a channel post", gif)
        gif?.let { api.delete(session, it) }
    }

    @Test
    fun joinsRunningCallAndUsesCallControls() {
        assumeTrue("Start the dev Calls bot and set the callsBot runner argument",
            InstrumentationRegistry.getArguments().getString("callsBot") == "true")
        check(instrumentation.targetContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Grant the test APK microphone access with -PgrantUiTestPermissions."
        }
        signInAsAlice()
        waitForText("pwn")
        compose.onNodeWithText("pwn").performClick()
        val join = SemanticsMatcher("Join the call") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Join the call"
        }
        compose.waitUntil(15_000) { compose.onAllNodes(join).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(join).performClick()
        try {
            compose.waitUntil(30_000) { Calls.active?.phase == CallPhase.Connected }
            waitForText("Ada Admin")
            compose.onNodeWithContentDescription("Mute").assertIsOn().performClick()
            compose.waitUntil(5_000) { Calls.active?.muted == false }
            compose.onNodeWithContentDescription("Mute").assertIsOff()
            waitForTwoWayAudio()
            compose.onNodeWithContentDescription("Raise hand").performClick()
            waitForText("Lower hand")
            compose.onNodeWithContentDescription("Lower hand").performClick()
            waitForText("Raise hand")

            compose.onNodeWithContentDescription("Back to the chat").performClick()
            compose.onNodeWithContentDescription("Leave the call").performClick()
            compose.waitUntil(10_000) { Calls.active == null }
        } finally {
            compose.runOnIdle { if (Calls.active != null) Calls.leave() }
        }
    }

    private fun waitForTwoWayAudio() {
        val report = AtomicReference<RTCStatsReport>()
        val collecting = AtomicBoolean(false)
        compose.waitUntil(15_000) {
            if (collecting.compareAndSet(false, true)) {
                compose.runOnIdle {
                    Calls.collectMediaStats {
                        report.set(it)
                        collecting.set(false)
                    }
                }
            }
            val audio = report.get()?.statsMap?.values.orEmpty().filter { it.members["kind"] == "audio" }
            audio.any { it.type == "inbound-rtp" && (it.members["packetsReceived"] as? Number)?.toLong()?.let { n -> n >= 15 } == true } &&
                audio.any { it.type == "outbound-rtp" && (it.members["packetsSent"] as? Number)?.toLong()?.let { n -> n >= 15 } == true }
        }
    }

    private fun signInAsAlice() {
        openSsoLogin()
        val ready = AtomicBoolean()
        compose.waitUntil(15_000) {
            checkNotNull(activity).onActivity { current ->
                val webView = current.window.decorView.allViews.filterIsInstance<WebView>().firstOrNull()
                if (webView?.title == "Mock KITCTF SSO") {
                    webView.evaluateJavascript("document.querySelector('button[value=alice]') !== null") { result ->
                        if (result == "true") ready.set(true)
                    }
                }
            }
            ready.get()
        }
        onWebView().withElement(findElement(Locator.CSS_SELECTOR, "button[value=alice]")).perform(webClick())

        waitForText("@alice")
        compose.onNodeWithText("@alice").assertIsDisplayed()
        waitForText("Town Square")
        compose.onNodeWithText("Town Square").assertIsDisplayed()
        waitForText("pwn")
        compose.onNodeWithText("pwn").assertIsDisplayed()
        compose.onNodeWithText("web").assertIsDisplayed()
        compose.onNodeWithText("secret").assertIsDisplayed()
        compose.onAllNodesWithText("crypto").assertCountEquals(0)
    }

    private fun openSsoLogin() {
        waitForText("Connect")
        compose.onNodeWithText("Connect").performClick()
        waitForText("Continue with KITCTF SSO")
        startSsoFromSignInScreen()
    }

    private fun startSsoFromSignInScreen() {
        compose.onNodeWithText("Continue with KITCTF SSO").performClick()
        val ready = AtomicBoolean()
        compose.waitUntil(15_000) {
            checkNotNull(activity).onActivity { current ->
                val webView = current.window.decorView.allViews.filterIsInstance<WebView>().firstOrNull()
                if (webView?.title == "Mock KITCTF SSO") ready.set(true)
            }
            ready.get()
        }
    }

    private fun waitForText(text: String) = compose.waitUntil(15_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }
}

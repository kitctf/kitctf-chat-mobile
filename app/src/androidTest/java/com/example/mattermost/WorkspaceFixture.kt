package com.example.mattermost

import java.net.InetAddress
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject

/** A local workspace with real HTTP requests and a fresh sidebar and timeline for each test. */
internal class WorkspaceFixture(
    private val respond: (RecordedRequest) -> MockResponse? = { null },
) : AutoCloseable {
    private val user = """{"id":"tester","username":"tester"}"""
    private val sidebarPath = "/users/tester/teams/team/channels/categories"
    private val welcome = post("welcome", "Welcome to Alpha")
    @Volatile private var sent: String? = null
    @Volatile private var savedSidebar: String? = null
    @Volatile private var socket: WebSocket? = null

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                respond(request)?.let { return it }
                val path = request.requestUrl?.encodedPath?.removePrefix("/api/v4")
                val json = when (path) {
                    "/config/client" -> "{}"
                    "/users/me", "/users/tester" -> user
                    "/users/ids" -> "[$user]"
                    "/users/me/teams" -> """[{"id":"team","name":"test-team","display_name":"Test Team"}]"""
                    "/users/me/teams/team/channels" -> """[
                        {"id":"alpha","name":"alpha","display_name":"Alpha","type":"O","team_id":"team"},
                        {"id":"bravo","name":"bravo","display_name":"Bravo","type":"O","team_id":"team"}
                    ]"""
                    "/users/me/teams/team/channels/members", "/users/me/preferences", "/emoji" -> "[]"
                    "/channels/members/me/view", "/users/me/teams/team/threads" -> "{}"
                    sidebarPath -> categories(request)
                    "/channels/alpha/posts" -> timeline()
                    "/posts" -> send(request)
                    "/websocket" -> return MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                            socket = webSocket
                            webSocket.send("""{"event":"hello"}""")
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(code, reason)
                        }
                    })
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setHeader("Content-Type", "application/json").setBody(json)
            }
        }
        start(InetAddress.getByName("127.0.0.1"), 0)
    }

    val session = Session(Server(ServerAddress.parse("http://127.0.0.1:${server.port}", true), "Test Workspace"), "fixture")
    val sentMessage: String? get() = sent?.let { JSONObject(it).getString("message") }
    val savedOrder: List<String>?
        get() = savedSidebar?.let {
            val ids = JSONArray(it).getJSONObject(0).getJSONArray("channel_ids")
            List(ids.length()) { index -> ids.getString(index) }
        }

    /** Sends [event] over the websocket, as the server does when something happens. */
    fun emit(event: String) = checkNotNull(socket) { "The app hasn't connected its websocket" }.send(event)

    private fun categories(request: RecordedRequest): String {
        if (request.method == "PUT") {
            savedSidebar = request.body.readUtf8()
            return checkNotNull(savedSidebar)
        }
        val rows = savedSidebar ?: """[{"id":"channels","type":"channels","display_name":"Channels",
            "sorting":"alpha","channel_ids":["alpha","bravo"]}]"""
        return """{"categories":$rows,"order":["channels"]}"""
    }

    private fun timeline(): String {
        val posts = listOfNotNull(sent, welcome).map(::JSONObject)
        return JSONObject()
            .put("order", JSONArray(posts.map { it.getString("id") }))
            .put("posts", JSONObject(posts.associateBy { it.getString("id") }))
            .toString()
    }

    private fun send(request: RecordedRequest): String {
        val body = JSONObject(request.body.readUtf8())
        check(body.getString("channel_id") == "alpha")
        return post("sent", body.getString("message")).also { sent = it }
    }

    private fun post(id: String, message: String): String = JSONObject()
        .put("id", id)
        .put("message", message)
        .put("channel_id", "alpha")
        .put("user_id", "tester")
        .put("create_at", if (id == "welcome") 1_760_000_000_000L else 1_760_000_001_000L)
        .toString()

    override fun close() = server.close()
}

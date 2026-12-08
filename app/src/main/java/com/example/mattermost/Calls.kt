package com.example.mattermost

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.RTCStatsCollectorCallback

/** The call this device is in. Who else is in it is in the [CallRoster]. */
internal data class ActiveCall(
    val channelId: String,
    val title: String,
    val direct: Boolean,
    val phase: CallPhase = CallPhase.Joining,
    val muted: Boolean = true,
    val sessionId: String = "",
    val micAllowed: Boolean = false,
    val routes: List<CallRoute> = emptyList(),
    val route: CallRoute? = null,
    val startedAt: Long = System.currentTimeMillis(),
)

/** Why a call's audio didn't connect: [message] for the user, [details] for whoever looks into it. */
internal data class CallFailure(val message: String, val details: String)

/** A call that someone started in a direct or group message and that the user hasn't joined or dismissed. */
internal data class IncomingCall(val channelId: String, val callId: String, val starterId: String)

/**
 * Calls, for the whole app. The screens read what is going on from here, and what they ask for goes to the call's
 * [CallSession]. The call lives here rather than in a screen or in the chat controller so that it goes on when the
 * app is in the background, which [CallService] makes Android allow, and when the screen is turned.
 */
internal object Calls {
    /** The calls that are running and the channels where calls are off. */
    var roster by mutableStateOf(CallRoster())
        private set

    /** Whether the server has the Calls plugin, and it works for this user. */
    var available by mutableStateOf(false)
        private set
    var active: ActiveCall? by mutableStateOf(null)
        private set

    /** The call screen is open, rather than the small bar. */
    var expanded by mutableStateOf(false)
    var incoming: IncomingCall? by mutableStateOf(null)
        private set

    /** The people in calls, by user id, as far as they are known. */
    val people = androidx.compose.runtime.mutableStateMapOf<String, Person>()

    /** Something the user should be told, once. */
    var notice: String? by mutableStateOf(null)

    /** A call whose audio never connected, until the user has seen it. */
    var failure: CallFailure? by mutableStateOf(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var context: Context? = null
    private var api: MattermostApi? = null
    private var session: Session? = null
    private var me: Person? = null

    /** The signed-in user's id. */
    val myId: String get() = me?.id.orEmpty()
    private var directChannel: (String) -> Channel? = { null }
    private var running: CallSession? = null
    private var audio: CallAudio? = null
    private var config: JSONObject? = null

    fun bind(context: Context, api: MattermostApi, session: Session, me: Person, channel: (String) -> Channel?) {
        this.context = context.applicationContext
        this.api = api
        this.session = session
        this.me = me
        this.directChannel = channel
    }

    /** Signing out, or an expired session: the call goes with it. */
    fun unbind() {
        leave()
        roster = CallRoster()
        available = false
        incoming = null
        config = null
        session = null
        api = null
        me = null
    }

    /** Loads the names of [ids] that aren't known yet. */
    fun know(ids: Collection<String>) {
        val api = api ?: return
        val session = session ?: return
        val missing = ids.filter { it.isNotBlank() && it !in people }.toSet()
        if (missing.isEmpty()) return
        scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { api.users(session, missing) }.getOrDefault(emptyMap()) }
            people.putAll(found)
        }
    }

    fun nameOf(userId: String): String = people[userId]?.let { it.name.ifBlank { it.username } } ?: ""

    fun forgetTimeLeft() {
        roster = roster.withoutReactionsBefore(System.currentTimeMillis() - REACTION_MILLIS)
    }

    /** Asks the plugin which calls are running, which tells too whether there is one. */
    fun refresh() {
        val api = api ?: return
        val session = session ?: return
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val calls = CallRoster.parse(JSONArray(api.calls(session, "/channels?mobilev2=true")))
                    val config = JSONObject(api.calls(session, "/config"))
                    calls to config
                }
            }
            if (this@Calls.session !== session) return@launch
            loaded.onSuccess { (calls, loadedConfig) ->
                config = loadedConfig
                available = true
                // The call this device is in is better known live than from a snapshot a moment old.
                roster = calls.copy(disabled = calls.disabled)
            }.onFailure {
                // 404: no plugin. Anything else may come right by the next time.
                if ((it as? HttpError)?.status == 404) available = false
            }
        }
    }

    fun onLive(event: LiveEvent.Call) {
        if (!available && event.event != "call_start") return
        roster = roster.apply(event.event, event.channelId, event.data)
        val me = me ?: return
        if (event.event == "call_start" && event.data.optString("owner_id") != me.id) ring(event)
        if (event.event == "call_end" || event.event == "user_dismissed_notification") {
            if (incoming?.channelId == event.channelId.ifBlank { event.data.optString("channelID") } || event.event == "call_end") incoming = null
        }
    }

    private fun ring(event: LiveEvent.Call) {
        val channel = event.channelId.ifBlank { event.data.optString("channelID") }
        val known = directChannel(channel) ?: return
        // Only for conversations with people, and only when the server rings.
        if (!rings(known.type)) return
        incoming = IncomingCall(channel, event.data.optString("id"), event.data.optString("owner_id"))
        val context = context ?: return
        if (!Foreground.visible) CallNotifications.incoming(context, known)
    }

    /** Whether a call that starts now in a conversation of [type] rings. */
    fun rings(type: String): Boolean = (type == "D" || type == "G") && config?.optBoolean("EnableRinging") == true &&
        active == null

    fun canCall(channel: Channel): Boolean = available && !channel.archived && channel.id !in roster.disabled &&
        (channel.type != "G" || config?.optBoolean("GroupCallsAllowed", true) != false)

    fun ongoing(channelId: String): OngoingCall? = roster.calls[channelId]

    /** Joins the call in [channel], starting it if there is none. [micAllowed] says whether Android lets the app listen. */
    fun join(channel: Channel, micAllowed: Boolean) {
        val context = context ?: return
        val api = api ?: return
        val session = session ?: return
        val config = config ?: run {
            notice = "Calls aren’t available right now."
            refresh()
            return
        }
        if (running != null) return
        incoming = null
        CallNotifications.cancelIncoming(context)
        val call = ActiveCall(
            channelId = channel.id,
            title = if (channel.isDirect) channel.name else "~${channel.name}",
            direct = channel.isDirect,
            // Calling a person, you speak first; in a channel, you listen.
            muted = !(micAllowed && channel.isDirect),
            micAllowed = micAllowed,
        )
        active = call
        expanded = true
        val routes = CallAudio(context) { routes, route -> active = active?.copy(routes = routes, route = route) }
        audio = routes
        routes.start()
        CallService.start(context)
        val created = CallSession(context, api, session, channel.id, config, scope, object : CallListener {
            override fun phase(phase: CallPhase) {
                active = active?.copy(phase = phase)
            }

            override fun session(id: String) {
                active = active?.copy(sessionId = id)
            }

            override fun event(event: String, channelId: String, data: JSONObject) {
                roster = roster.apply(event, channelId, data)
            }

            override fun ended(message: String?, details: String?) {
                finish(message, details)
            }
        })
        running = created
        created.start()
        if (!call.muted) created.setMuted(false)
    }

    fun setMuted(muted: Boolean, micAllowed: Boolean) {
        val call = active ?: return
        if (!muted && !micAllowed) return
        active = call.copy(muted = muted, micAllowed = micAllowed || call.micAllowed)
        running?.setMuted(muted)
    }

    @VisibleForTesting
    fun collectMediaStats(callback: RTCStatsCollectorCallback) {
        running?.collectMediaStats(callback)
    }

    fun setHandRaised(raised: Boolean) {
        running?.setHandRaised(raised)
    }

    fun route(route: CallRoute) {
        audio?.select(route)
    }

    fun leave() {
        running?.leave()
        // The session calls back when it is done; if there was none, the call is only a shell.
        if (running == null) finish(null)
    }

    /** Ends the call for everyone, as the host or an administrator can. */
    fun endForEveryone() {
        val call = active ?: return
        val api = api ?: return
        val session = session ?: return
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { api.calls(session, "/calls/${call.channelId}/end", JSONObject()) } }
            leave()
        }
    }

    /** Dismisses the ring of a call, which the plugin also tells the user's other devices. */
    fun dismiss(channelId: String) {
        val api = api ?: return
        val session = session ?: return
        if (incoming?.channelId == channelId) incoming = null
        context?.let { CallNotifications.cancelIncoming(it) }
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { api.calls(session, "/calls/$channelId/dismiss-notification", JSONObject()) } }
        }
    }

    private fun finish(message: String?, details: String? = null) {
        running = null
        audio?.stop()
        audio = null
        active = null
        expanded = false
        if (message != null && details != null) failure = CallFailure(message, details) else if (message != null) notice = message
        context?.let { CallService.stop(it) }
        // The roster follows the plugin's events; ask again in case the end of this call was missed.
        scope.launch {
            delay(1_000)
            refresh()
        }
    }

    private const val REACTION_MILLIS = 4_000L
}

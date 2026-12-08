package com.example.mattermost

import android.content.Context
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsCollectorCallback
import org.webrtc.RTCStatsReport
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Locale
import java.util.zip.DeflaterOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal enum class CallPhase { Joining, Connected, Reconnecting }

internal interface CallListener {
    fun phase(phase: CallPhase)
    /** This device's session in the call, once the server has named it. */
    fun session(id: String)
    /** One of the Calls plugin's events about the call. */
    fun event(event: String, channelId: String, data: JSONObject)
    /**
     * The call is over for this device, and why if it isn't because the user left. [details] says what was tried, if
     * the audio never connected.
     */
    fun ended(message: String?, details: String? = null)
}

/**
 * This device's connection to one call: a websocket to the Calls plugin for joining and for the setup of the media
 * connection, and a WebRTC connection to the plugin's media server that carries the sound. The setup follows the
 * Mattermost apps': the app offers the first connection with a data channel, the server offers each change after
 * that, and a lock on the data channel decides who may offer, so that two offers don't cross.
 */
internal class CallSession(
    private val context: Context,
    private val api: MattermostApi,
    private val session: Session,
    private val channelId: String,
    private val config: JSONObject,
    private val scope: CoroutineScope,
    private val listener: CallListener,
) {
    private var socket: WebSocket? = null
    private var outgoing = 1
    private var connectionId = ""
    private var originalConnectionId = ""
    private var received = 0L
    private var reconnecting: Job? = null
    private var lostSince = 0L
    @Volatile private var ended = false
    private var left = false
    private var signalledOpen = false

    private var peer: PeerConnection? = null
    private var data: DataChannel? = null
    private var pingJob: Job? = null
    /** Keeps the data channel from being disposed under a ping that is using it. */
    private val channelLock = Any()
    private var negotiated = false
    private var source: org.webrtc.AudioSource? = null
    private var track: AudioTrack? = null
    private var sender: RtpSender? = null
    private var micOn = false
    /** What the user last asked of the microphone. It can only be switched on once the connection is up. */
    private var micWanted = false
    private var channelOpen = false
    private var lockAnswer: CompletableDeferred<Boolean>? = null
    private val pendingCandidates = mutableListOf<IceCandidate>()
    private val receivers = mutableListOf<RtpReceiver>()
    // How connecting the audio went, for when it fails: what the server offered, what this device had, what happened.
    private val trail = mutableListOf<String>()
    private val began = System.currentTimeMillis()
    private var connected = false
    private var wsUp = false

    // One thing at a time for what changes the media connection, in the order it came in.
    private val work = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val worker = scope.launch { for (job in work) runCatching { job() }.onFailure { fail("Couldn’t set up the call’s audio.", it) } }

    fun start() {
        connect(first = true)
    }

    // ---- The websocket ----

    private fun connect(first: Boolean) {
        if (ended) return
        socket = api.callSocket(session, if (first) "" else connectionId, if (first) 0 else received, object : WebSocketListener() {
            private var mine = true
            override fun onOpen(webSocket: WebSocket, response: Response) {
                scope.launch {
                    if (socket !== webSocket) return@launch
                    if (!first) {
                        send("reconnect", mapOf("channelID" to channelId, "originalConnID" to originalConnectionId, "prevConnID" to connectionId))
                        wsUp = true
                        lostSince = 0
                        reconnecting = null
                        updatePhase()
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch { if (socket === webSocket) onMessage(text) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                scope.launch { if (socket === webSocket) onDisconnected() }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                scope.launch {
                    if (socket !== webSocket) return@launch
                    if (response?.code == 401) end("You were signed out.") else onDisconnected()
                }
            }
        })
    }

    private fun send(action: String, payload: Map<String, Any?>? = null, binary: Boolean = false) {
        val socket = socket ?: return
        val message = mapOf("action" to CALLS_EVENT_PREFIX + action, "seq" to outgoing++, "data" to payload)
        if (binary) socket.send(Msgpack.encode(message).toByteString()) else socket.send(JSONObject(message).toString())
    }

    private fun onMessage(text: String) {
        val message = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (message.has("seq")) received = message.optLong("seq") + 1
        val event = message.optString("event")
        val body = message.optJSONObject("data") ?: JSONObject()
        if (event == "hello") {
            val id = body.optString("connection_id")
            if (id != connectionId) {
                connectionId = id
                received = 0
            }
            if (originalConnectionId.isEmpty()) {
                originalConnectionId = id
                listener.session(id)
                wsUp = true
                send("join", mapOf("channelID" to channelId, "av1Support" to false, "dcSignaling" to false))
            }
            return
        }
        if (connectionId.isEmpty() || !event.startsWith(CALLS_EVENT_PREFIX)) return
        val kind = event.removePrefix(CALLS_EVENT_PREFIX)
        val target = body.optString("connID")
        // Some events are for one connection only; the others are for everyone in the channel.
        if (target.isNotEmpty() && target != connectionId && target != originalConnectionId) return
        val channel = message.optJSONObject("broadcast")?.optString("channel_id").orEmpty()
        when (kind) {
            "join" -> if (target.isNotEmpty()) joined()
            "signal" -> if (target.isNotEmpty()) signal(body.optString("data"))
            "error" -> end(body.optString("data").ifBlank { "The call couldn’t be joined." }.let {
                if (it.contains("limit", ignoreCase = true) || it.contains("max", ignoreCase = true)) "The call is full." else "Couldn’t join the call."
            })
            "call_end" -> if ((channel.ifBlank { body.optString("channelID") }) == channelId) end("The call ended.")
            "host_removed" -> if (body.optString("session_id") == originalConnectionId && body.optString("channel_id") == channelId) end("You were removed from the call.")
            else -> listener.event(kind, channel, body)
        }
    }

    private fun onDisconnected() {
        if (ended || left) return
        wsUp = false
        updatePhase()
        if (reconnecting?.isActive == true) return
        if (lostSince == 0L) lostSince = System.currentTimeMillis()
        reconnecting = scope.launch {
            var wait = 1_000L
            while (!ended) {
                if (System.currentTimeMillis() - lostSince > RECONNECT_LIMIT) {
                    end("Lost connection to the call.")
                    return@launch
                }
                delay(wait)
                wait = (wait + 500).coerceAtMost(5_000)
                connect(first = false)
                // Until the new socket opens, it is not up; if it fails, onDisconnected comes again but is ignored
                // while this loop is waiting.
                delay(4_000)
                if (wsUp) return@launch
            }
        }
    }

    // ---- The media connection ----

    private fun joined() {
        if (peer != null) return
        work.trySend {
            val servers = iceServers()
            val configuration = PeerConnection.RTCConfiguration(servers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            }
            val connection = factory(context).createPeerConnection(configuration, object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                    scope.launch { note("ICE ${state.name.lowercase()}") }
                }
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
                override fun onAddStream(stream: MediaStream) {}
                override fun onRemoveStream(stream: MediaStream) {}
                override fun onDataChannel(channel: DataChannel) {}
                override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                    // The sound plays by itself; keep the receiver so that it isn't collected.
                    scope.launch { receivers += receiver }
                }

                override fun onIceCandidate(candidate: IceCandidate) {
                    val json = JSONObject().put("candidate", candidate.sdp).put("sdpMid", candidate.sdpMid)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex)
                    scope.launch {
                        note("this device: ${describeCandidate(candidate.sdp)}")
                        send("ice", mapOf("data" to json.toString()))
                    }
                }

                override fun onRenegotiationNeeded() {
                    work.trySend { negotiate() }
                }

                override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
                    scope.launch { onConnection(state) }
                }
            }) ?: throw IllegalStateException("no peer connection")
            peer = connection
            scope.launch {
                // What WebRTC gives up on drops out of its figures, so note them while it is still trying.
                delay(STATS_AFTER)
                if (!signalledOpen && !ended && !left) connection.getStats { report ->
                    scope.launch { if (!signalledOpen && !ended) describeConnection(report).forEach(::note) }
                }
                // It doesn't always give up by itself, such as when nothing at all comes back from the server.
                delay(CONNECT_LIMIT - STATS_AFTER)
                if (!signalledOpen && !ended && !left) audioFailed()
            }
            // The data channel starts the first offer, so that the call needs no microphone to connect.
            data = connection.createDataChannel("calls-dc", DataChannel.Init())?.also { channel ->
                channel.registerObserver(object : DataChannel.Observer {
                    override fun onBufferedAmountChange(previous: Long) {}
                    override fun onStateChange() {
                        scope.launch {
                            if (!channel.isOpen()) return@launch
                            startPings()
                            channelOpen = true
                            if (micWanted && !micOn) setMuted(false)
                        }
                    }

                    override fun onMessage(buffer: DataChannel.Buffer) {
                        val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
                        scope.launch { onDataMessage(bytes) }
                    }
                })
            }
        }
    }

    private fun note(line: String) {
        trail += "%.1fs %s".format(Locale.ROOT, (System.currentTimeMillis() - began) / 1000.0, line)
        android.util.Log.i("Calls", line)
    }

    private suspend fun iceServers(): List<PeerConnection.IceServer> {
        val servers = mutableListOf<PeerConnection.IceServer>()
        fun add(urls: List<String>, user: String? = null, password: String? = null) {
            if (urls.isEmpty()) return
            note("ICE servers: ${urls.joinToString()}")
            val builder = PeerConnection.IceServer.builder(urls)
            if (user != null) builder.setUsername(user)
            if (password != null) builder.setPassword(password)
            servers += builder.createIceServer()
        }
        fun JSONArray?.strings() = List(this?.length() ?: 0) { this!!.optString(it) }.filter { it.isNotBlank() }
        val configured = config.optJSONArray("ICEServersConfigs")
        for (index in 0 until (configured?.length() ?: 0)) {
            val row = configured!!.optJSONObject(index) ?: continue
            val urls = row.optJSONArray("urls").strings().ifEmpty { listOfNotNull(row.optString("urls").takeIf { it.isNotBlank() }) }
            add(urls, row.optString("username").ifBlank { null }, row.optString("credential").ifBlank { null })
        }
        add(config.optJSONArray("ICEServers").strings())
        if (config.optBoolean("NeedsTURNCredentials")) {
            withContext(Dispatchers.IO) { runCatching { JSONArray(api.calls(session, "/turn-credentials")) } }
                .onFailure { note("no TURN credentials: ${it.message}") }.getOrNull()?.let { turn ->
                for (index in 0 until turn.length()) {
                    val row = turn.optJSONObject(index) ?: continue
                    val urls = row.optJSONArray("urls").strings().ifEmpty { listOfNotNull(row.optString("urls").takeIf { it.isNotBlank() }) }
                    add(urls, row.optString("username").ifBlank { null }, row.optString("credential").ifBlank { null })
                }
            }
        }
        return servers
    }

    private fun onConnection(state: PeerConnection.PeerConnectionState) {
        note("connection ${state.name.lowercase()}")
        when (state) {
            PeerConnection.PeerConnectionState.CONNECTED -> {
                connected = true
                lostSince = 0
                updatePhase()
            }
            PeerConnection.PeerConnectionState.DISCONNECTED -> {
                connected = false
                updatePhase()
                // A passing break mends by itself; a long one doesn't.
                scope.launch {
                    delay(RECONNECT_LIMIT)
                    if (!connected && !ended && !left) end("Lost connection to the call.")
                }
            }
            PeerConnection.PeerConnectionState.FAILED -> {
                connected = false
                if (signalledOpen) end("Lost connection to the call.") else audioFailed()
            }
            else -> {}
        }
        if (state == PeerConnection.PeerConnectionState.CONNECTED) signalledOpen = true
    }

    /** Ends the call that never got its audio, saying how far each way to the server got. */
    private fun audioFailed() {
        val message = "Couldn’t connect the audio. Check your network."
        val connection = peer ?: return end(message)
        connection.getStats { report ->
            scope.launch {
                if (ended) return@launch
                trail += describeConnection(report)
                android.util.Log.w("Calls", trail.joinToString("\n"))
                finish(message, trail.joinToString("\n"))
            }
        }
    }

    private fun updatePhase() {
        listener.phase(
            when {
                !connected && !signalledOpen -> CallPhase.Joining
                connected && wsUp -> CallPhase.Connected
                else -> CallPhase.Reconnecting
            },
        )
    }

    /** Offers a new state of the connection. A change the user made has taken the lock already; the first offer needs none. */
    private suspend fun negotiate() {
        val connection = peer ?: return
        try {
            val offer = connection.offer()
            connection.setLocal(offer)
            sendDescription(offer)
        } catch (e: Exception) {
            if (negotiated) unlock()
            throw e
        }
    }

    private fun signal(text: String) {
        val message = runCatching { JSONObject(text) }.getOrNull() ?: return
        work.trySend {
            val connection = peer ?: return@trySend
            when (message.optString("type")) {
                "candidate" -> {
                    val row = message.optJSONObject("candidate") ?: return@trySend
                    note("server: ${describeCandidate(row.optString("candidate"))}")
                    val candidate = IceCandidate(row.optString("sdpMid"), row.optInt("sdpMLineIndex"), row.optString("candidate"))
                    if (connection.remoteDescription != null) connection.addIceCandidate(candidate) else pendingCandidates += candidate
                }
                "offer" -> {
                    connection.setRemote(SessionDescription(SessionDescription.Type.OFFER, message.optString("sdp")))
                    flushCandidates(connection)
                    val answer = connection.answer()
                    connection.setLocal(answer)
                    sendDescription(answer)
                }
                "answer" -> {
                    message.optString("sdp").lineSequence().filter { it.startsWith("a=candidate:") }
                        .forEach { note("server: ${describeCandidate(it)}") }
                    try {
                        connection.setRemote(SessionDescription(SessionDescription.Type.ANSWER, message.optString("sdp")))
                        flushCandidates(connection)
                    } catch (e: Exception) {
                        if (negotiated) unlock()
                        throw e
                    }
                    if (negotiated) unlock() else negotiated = true
                }
            }
        }
    }

    private fun flushCandidates(connection: PeerConnection) {
        pendingCandidates.forEach { connection.addIceCandidate(it) }
        pendingCandidates.clear()
    }

    private fun sendDescription(description: SessionDescription) {
        val json = JSONObject().put("type", description.type.canonicalForm()).put("sdp", description.description)
        val compressed = ByteArrayOutputStream().also { out ->
            DeflaterOutputStream(out).use { it.write(json.toString().toByteArray()) }
        }.toByteArray()
        scope.launch { send("sdp", mapOf("data" to compressed), binary = true) }
    }

    // ---- The data channel: a lock on who offers, and pings ----

    /** Whether the data channel can carry a message. The channel is gone once the call is over, and asking it then throws. */
    private fun DataChannel?.isOpen(): Boolean =
        this != null && !ended && runCatching { state() == DataChannel.State.OPEN }.getOrDefault(false)

    private suspend fun acquireLock(): Boolean {
        val deadline = System.currentTimeMillis() + LOCK_TIMEOUT
        while (System.currentTimeMillis() < deadline) {
            val channel = data
            if (ended) return false
            if (channel == null || !channel.isOpen() || !negotiated) {
                delay(50)
                continue
            }
            val answer = CompletableDeferred<Boolean>()
            lockAnswer = answer
            if (!runCatching { channel.send(DataChannel.Buffer(ByteBuffer.wrap(Msgpack.encode(DC_LOCK)), true)) }.isSuccess) return false
            val locked = withTimeoutOrNull(deadline - System.currentTimeMillis()) { answer.await() }
            lockAnswer = null
            if (locked == true) return true
            if (locked == null) break
            delay(50)
        }
        return false
    }

    private fun unlock() {
        val channel = data ?: return
        if (channel.isOpen()) runCatching {
            channel.send(DataChannel.Buffer(ByteBuffer.wrap(Msgpack.encode(DC_UNLOCK)), true))
        }
    }

    private fun onDataMessage(bytes: ByteArray) {
        val values = runCatching { Msgpack.decodeAll(bytes) }.getOrNull() ?: return
        when ((values.firstOrNull() as? Long)?.toInt()) {
            DC_LOCK -> lockAnswer?.complete(values.getOrNull(1) == true)
        }
    }

    private fun startPings() {
        if (pingJob?.isActive == true) return
        // Off the main thread: asking the data channel anything waits for WebRTC's network thread, which on some
        // phones stalls for over a second at a time.
        pingJob = scope.launch(Dispatchers.IO) {
            while (!ended) {
                delay(1_000)
                synchronized(channelLock) {
                    val channel = data ?: return@launch
                    if (channel.isOpen()) runCatching {
                        channel.send(DataChannel.Buffer(ByteBuffer.wrap(Msgpack.encode(DC_PING)), true))
                    }
                }
            }
        }
    }

    // ---- What the user does ----

    @VisibleForTesting
    fun collectMediaStats(callback: RTCStatsCollectorCallback) {
        peer?.getStats(callback)
    }

    /** Starts sending the microphone, or stops. The first time takes a new offer, which the lock orders. */
    fun setMuted(muted: Boolean) {
        micWanted = !muted
        work.trySend {
            val connection = peer
            if (muted) {
                if (micOn) sender?.setTrack(null, false)
                micOn = false
                scope.launch { send("mute") }
            } else {
                // Asked too early: it is switched on when the connection is up. Waiting here would hold up
                // the signalling that brings it up.
                if (connection == null || !channelOpen) return@trySend
                if (track == null) {
                    val audio = factory(context).createAudioSource(MediaConstraints())
                    source = audio
                    track = factory(context).createAudioTrack("voice_${System.nanoTime()}", audio)
                }
                if (sender == null) {
                    val locked = negotiated && acquireLock()
                    if (negotiated && !locked) return@trySend
                    sender = try {
                        connection.addTrack(track, listOf("call"))
                    } catch (e: Exception) {
                        if (locked) unlock()
                        throw e
                    }
                } else sender?.setTrack(track, false)
                micOn = true
                scope.launch { send("unmute") }
            }
        }
    }

    fun setHandRaised(raised: Boolean) = send(if (raised) "raise_hand" else "unraise_hand")

    /** Leaves the call, and tells the server so. */
    fun leave() {
        if (left || ended) return
        left = true
        send("leave")
        finish(null)
    }

    private fun end(message: String?) {
        if (ended) return
        finish(message)
    }

    private fun fail(message: String, cause: Throwable) {
        android.util.Log.w("Calls", message, cause)
        end(message)
    }

    private fun finish(message: String?, details: String? = null) {
        ended = true
        reconnecting?.cancel()
        pingJob?.cancel()
        work.close()
        worker.cancel()
        socket?.close(1000, null)
        socket = null
        runCatching { sender?.setTrack(null, false) }
        synchronized(channelLock) {
            runCatching { data?.unregisterObserver() }
            runCatching { data?.close() }
            runCatching { data?.dispose() }
            data = null
        }
        runCatching { peer?.close() }
        runCatching { peer?.dispose() }
        runCatching { track?.dispose() }
        runCatching { source?.dispose() }
        peer = null
        track = null
        source = null
        sender = null
        receivers.clear()
        listener.ended(message, details)
    }

    companion object {
        private const val RECONNECT_LIMIT = 30_000L
        private const val CONNECT_LIMIT = 30_000L
        private const val STATS_AFTER = 5_000L
        private const val LOCK_TIMEOUT = 5_000L
        private const val DC_PING = 1
        private const val DC_LOCK = 7
        private const val DC_UNLOCK = 8
        private var factory: PeerConnectionFactory? = null

        private fun factory(context: Context): PeerConnectionFactory = factory ?: run {
            val app = context.applicationContext
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
            val audio = JavaAudioDeviceModule.builder(app)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .createAudioDeviceModule()
            // The monitor makes WebRTC tie each socket to one network. With a VPN on, Android refuses that for
            // Wi-Fi and mobile data, and the VPN may not reach the call, so nothing leaves the phone.
            // Without it, sockets follow the phone's ordinary routes.
            val options = PeerConnectionFactory.Options().apply { disableNetworkMonitor = true }
            PeerConnectionFactory.builder().setOptions(options).setAudioDeviceModule(audio)
                .createPeerConnectionFactory().also { factory = it }
        }
    }
}

/** A candidate's way to a device, from its SDP line: its kind, protocol and address. */
internal fun describeCandidate(sdp: String): String {
    val parts = sdp.trim().split(" ")
    return if (parts.size < 8) sdp else "${parts[7]} ${parts[2].lowercase()} ${parts[4]} port ${parts[5]}"
}

/** The pairs of addresses that were tried, and whether the server answered on them. */
private fun describeConnection(report: RTCStatsReport): List<String> {
    val stats = report.statsMap
    fun candidate(id: Any?): String = stats[id]?.members?.let {
        "${it["candidateType"]} ${it["protocol"]} ${it["address"] ?: it["ip"]}:${it["port"]}"
    } ?: "?"
    val pairs = stats.values.filter { it.type == "candidate-pair" }.map {
        "tried ${candidate(it.members["localCandidateId"])} to ${candidate(it.members["remoteCandidateId"])}: " +
            "${it.members["state"]}, ${it.members["requestsSent"] ?: 0} sent, ${it.members["responsesReceived"] ?: 0} answered"
    }
    val dtls = stats.values.filter { it.type == "transport" }.map { "DTLS ${it.members["dtlsState"]}" }
    return pairs.ifEmpty { listOf("no pair of addresses to try") } + dtls
}

private suspend fun PeerConnection.offer(): SessionDescription = suspendCoroutine { next ->
    createOffer(SdpResult({ next.resume(it) }, { next.resumeWith(Result.failure(IllegalStateException(it))) }), MediaConstraints())
}

private suspend fun PeerConnection.answer(): SessionDescription = suspendCoroutine { next ->
    createAnswer(SdpResult({ next.resume(it) }, { next.resumeWith(Result.failure(IllegalStateException(it))) }), MediaConstraints())
}

private suspend fun PeerConnection.setLocal(description: SessionDescription) = suspendCoroutine<Unit> { next ->
    setLocalDescription(SdpResult(onFailure = { next.resumeWith(Result.failure(IllegalStateException(it))) }, onSet = { next.resume(Unit) }), description)
}

private suspend fun PeerConnection.setRemote(description: SessionDescription) = suspendCoroutine<Unit> { next ->
    setRemoteDescription(SdpResult(onFailure = { next.resumeWith(Result.failure(IllegalStateException(it))) }, onSet = { next.resume(Unit) }), description)
}

private class SdpResult(
    private val onCreated: (SessionDescription) -> Unit = {},
    private val onFailure: (String) -> Unit = {},
    private val onSet: () -> Unit = {},
) : SdpObserver {
    override fun onCreateSuccess(description: SessionDescription) = onCreated(description)
    override fun onSetSuccess() = onSet()
    override fun onCreateFailure(error: String) = onFailure(error)
    override fun onSetFailure(error: String) = onFailure(error)
}

package com.example.mattermost

import org.json.JSONArray
import org.json.JSONObject

/** One person's connection to a call. A user who joins on two devices has two sessions. */
internal data class CallParticipant(
    val sessionId: String,
    val userId: String,
    val unmuted: Boolean = false,
    /** When the hand was raised, or 0. */
    val raisedHand: Long = 0,
    /** Talking right now, as the server hears it. */
    val voice: Boolean = false,
    val reaction: CallReaction? = null,
)

internal data class CallReaction(val emoji: String, val at: Long)

/** A call that is running in a channel. */
internal data class OngoingCall(
    val id: String,
    val channelId: String,
    val startAt: Long,
    val hostId: String = "",
    val ownerId: String = "",
    val threadId: String = "",
    val participants: List<CallParticipant> = emptyList(),
    /** The session that shares its screen, which this app can't show. */
    val sharing: String = "",
    /** Users who dismissed the ring for this call. */
    val dismissed: Set<String> = emptySet(),
) {
    val userIds: List<String> get() = participants.map { it.userId }.distinct()
}

/**
 * The calls that are running, as the Calls plugin reports them, and the channels where calls are turned off. A
 * value to be replaced, so that screens can read it as state and a test can feed it events.
 */
internal data class CallRoster(
    val calls: Map<String, OngoingCall> = emptyMap(),
    val disabled: Set<String> = emptySet(),
) {
    /** The roster after the plugin's event [event] (the part after `custom_com.mattermost.calls_`) in [channelId]. */
    fun apply(event: String, channelId: String, data: JSONObject, now: Long = System.currentTimeMillis()): CallRoster {
        val channel = channelId.ifBlank { data.optString("channelID").ifBlank { data.optString("channel_id") } }
        if (channel.isBlank()) return this
        val call = calls[channel]
        fun with(changed: OngoingCall?): CallRoster =
            copy(calls = if (changed == null) calls - channel else calls + (channel to changed))
        fun session(change: (CallParticipant) -> CallParticipant): CallRoster {
            val id = data.optString("session_id")
            if (call == null || call.participants.none { it.sessionId == id }) return this
            return with(call.copy(participants = call.participants.map { if (it.sessionId == id) change(it) else it }))
        }
        return when (event) {
            "call_start" -> with(
                OngoingCall(
                    id = data.optString("id"),
                    channelId = channel,
                    startAt = data.optLong("start_at", now),
                    hostId = data.optString("host_id"),
                    ownerId = data.optString("owner_id"),
                    threadId = data.optString("thread_id"),
                    participants = call?.participants.orEmpty(),
                ),
            )
            "call_end" -> with(null)
            "call_state" -> {
                val state = runCatching { JSONObject(data.optString("call")) }.getOrNull() ?: return this
                with(parseCall(channel, state))
            }
            "user_joined" -> {
                val id = data.optString("session_id")
                val user = data.optString("user_id")
                if (id.isBlank() || user.isBlank() || data.optBoolean("is_sip_participant")) return this
                // A call whose start was missed is still a call.
                val base = call ?: OngoingCall(id = "", channelId = channel, startAt = now)
                if (base.participants.any { it.sessionId == id }) with(base) else
                    with(base.copy(participants = base.participants + CallParticipant(id, user)))
            }
            "user_left" -> {
                val id = data.optString("session_id")
                if (call == null) this else {
                    val left = call.participants.filterNot { it.sessionId == id }
                    // The plugin sends no call_end when the last person leaves; the call is simply over.
                    with(if (left.isEmpty() && call.participants.isNotEmpty()) null else call.copy(participants = left))
                }
            }
            "user_muted" -> session { it.copy(unmuted = false, voice = false) }
            "user_unmuted" -> session { it.copy(unmuted = true) }
            "user_voice_on" -> session { it.copy(voice = true) }
            "user_voice_off" -> session { it.copy(voice = false) }
            "user_raise_hand" -> session { it.copy(raisedHand = data.optLong("raised_hand", now).takeIf { at -> at > 0 } ?: now) }
            "user_unraise_hand" -> session { it.copy(raisedHand = 0) }
            "user_reacted" -> {
                val emoji = reactionText(data.optJSONObject("emoji")) ?: return this
                session { it.copy(reaction = CallReaction(emoji, now)) }
            }
            "call_host_changed" -> if (call == null) this else with(call.copy(hostId = data.optString("hostID")))
            "user_screen_on" -> if (call == null) this else with(call.copy(sharing = data.optString("session_id")))
            "user_screen_off" -> if (call == null) this else with(call.copy(sharing = ""))
            "user_dismissed_notification" ->
                if (call == null) this else with(call.copy(dismissed = call.dismissed + data.optString("userID")))
            "channel_enable_voice" -> copy(disabled = disabled - channel)
            "channel_disable_voice" -> copy(disabled = disabled + channel)
            else -> this
        }
    }

    /** The roster without the reactions from before [time], which have been on show long enough. */
    fun withoutReactionsBefore(time: Long): CallRoster {
        if (calls.values.none { call -> call.participants.any { (it.reaction?.at ?: Long.MAX_VALUE) < time } }) return this
        return copy(calls = calls.mapValues { (_, call) ->
            call.copy(participants = call.participants.map {
                if ((it.reaction?.at ?: Long.MAX_VALUE) < time) it.copy(reaction = null) else it
            })
        })
    }

    companion object {
        /** The roster the plugin reports at `/channels`: for each channel whether calls are on and the call, if any. */
        fun parse(list: JSONArray): CallRoster {
            var roster = CallRoster()
            for (index in 0 until list.length()) {
                val row = list.optJSONObject(index) ?: continue
                val channel = row.optString("channel_id")
                if (channel.isBlank()) continue
                if (row.has("enabled") && !row.optBoolean("enabled")) roster = roster.copy(disabled = roster.disabled + channel)
                val call = row.optJSONObject("call")?.let { parseCall(channel, it) } ?: continue
                roster = roster.copy(calls = roster.calls + (channel to call))
            }
            return roster
        }

        fun parseCall(channel: String, state: JSONObject): OngoingCall {
            val sessions = state.optJSONArray("sessions")
            val participants = List(sessions?.length() ?: 0) { sessions!!.getJSONObject(it) }.map {
                CallParticipant(
                    sessionId = it.optString("session_id"),
                    userId = it.optString("user_id"),
                    unmuted = it.optBoolean("unmuted"),
                    raisedHand = it.optLong("raised_hand"),
                )
            }.filter { it.sessionId.isNotBlank() }
            val dismissed = state.optJSONObject("dismissed_notification")
            return OngoingCall(
                id = state.optString("id"),
                channelId = channel,
                startAt = state.optLong("start_at"),
                hostId = state.optString("host_id"),
                ownerId = state.optString("owner_id"),
                threadId = state.optString("thread_id"),
                participants = participants,
                sharing = state.optString("screen_sharing_session_id"),
                dismissed = dismissed?.keys()?.asSequence()?.filter { dismissed.optBoolean(it) }?.toSet().orEmpty(),
            )
        }

        /** An emoji as text: its characters if the plugin sent them, else the name. */
        private fun reactionText(emoji: JSONObject?): String? {
            emoji ?: return null
            val literal = emoji.optString("literal").takeIf { it.isNotBlank() }
            if (literal != null) return literal
            val unified = emoji.optString("unified").takeIf { it.isNotBlank() }
            if (unified != null) {
                val text = runCatching {
                    String(unified.split('-').map { it.toInt(16) }.toIntArray(), 0, unified.split('-').size)
                }.getOrNull()
                if (text != null) return text
            }
            return emoji.optString("name").takeIf { it.isNotBlank() }?.let { ":$it:" }
        }
    }
}

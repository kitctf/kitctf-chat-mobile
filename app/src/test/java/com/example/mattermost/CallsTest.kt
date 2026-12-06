package com.example.mattermost

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallsTest {
    @Test
    fun msgpackRoundTripsWhatCallsSend() {
        val message = mapOf("action" to "custom_com.mattermost.calls_sdp", "seq" to 300, "data" to mapOf("data" to ByteArray(300) { it.toByte() }))
        val decoded = Msgpack.decodeAll(Msgpack.encode(message)).single() as Map<*, *>
        assertEquals("custom_com.mattermost.calls_sdp", decoded["action"])
        assertEquals(300L, decoded["seq"])
        assertArrayEquals(ByteArray(300) { it.toByte() }, (decoded["data"] as Map<*, *>)["data"] as ByteArray)
    }

    @Test
    fun msgpackReadsDataChannelMessagesAsTheTypeThenThePayload() {
        // A lock reply: the type 7 and true, one after the other.
        assertEquals(listOf<Any?>(7L, true), Msgpack.decodeAll(byteArrayOf(7, 0xc3.toByte())))
        assertEquals(listOf<Any?>(2L), Msgpack.decodeAll(Msgpack.encode(2)))
        assertEquals(listOf<Any?>(-5L, 70000L, null), Msgpack.decodeAll(Msgpack.encode(-5) + Msgpack.encode(70000) + Msgpack.encode(null)))
    }

    private fun event(name: String, channel: String, vararg data: Pair<String, Any>) =
        { roster: CallRoster -> roster.apply(name, channel, JSONObject(mapOf(*data)), now = 1_000) }

    @Test
    fun rosterFollowsACallFromStartToEnd() {
        var roster = CallRoster()
        roster = event("call_start", "c1", "id" to "call", "start_at" to 5L, "owner_id" to "u1", "host_id" to "u1")(roster)
        roster = event("user_joined", "c1", "user_id" to "u1", "session_id" to "s1")(roster)
        roster = event("user_joined", "c1", "user_id" to "u2", "session_id" to "s2")(roster)
        roster = event("user_joined", "c1", "user_id" to "u2", "session_id" to "s2")(roster)
        roster = event("user_unmuted", "c1", "session_id" to "s2")(roster)
        roster = event("user_voice_on", "c1", "session_id" to "s2")(roster)
        roster = event("user_raise_hand", "c1", "session_id" to "s1", "raised_hand" to 50L)(roster)
        val call = roster.calls.getValue("c1")
        assertEquals(listOf("u1", "u2"), call.userIds)
        assertTrue(call.participants.first { it.sessionId == "s2" }.let { it.unmuted && it.voice })
        assertEquals(50L, call.participants.first { it.sessionId == "s1" }.raisedHand)
        roster = event("user_muted", "c1", "session_id" to "s2")(roster)
        assertTrue(roster.calls.getValue("c1").participants.first { it.sessionId == "s2" }.let { !it.unmuted && !it.voice })
        roster = event("user_left", "c1", "session_id" to "s1")(roster)
        assertEquals(listOf("u2"), roster.calls.getValue("c1").userIds)
        roster = event("call_end", "c1")(roster)
        assertNull(roster.calls["c1"])
    }

    @Test
    fun rosterDropsACallWhenItsLastPersonLeaves() {
        var roster = event("call_start", "c1", "id" to "call")(CallRoster())
        assertTrue(roster.calls.containsKey("c1"))
        roster = event("user_joined", "c1", "user_id" to "u1", "session_id" to "s1")(roster)
        roster = event("user_left", "c1", "session_id" to "s1")(roster)
        assertNull(roster.calls["c1"])
    }

    @Test
    fun rosterKeepsACallWhoseStartWasMissed() {
        val roster = event("user_joined", "c1", "user_id" to "u1", "session_id" to "s1")(CallRoster())
        assertEquals(1_000L, roster.calls.getValue("c1").startAt)
    }

    @Test
    fun rosterReadsTheChannelsListAndEnablement() {
        val roster = CallRoster.parse(
            JSONArray(
                """[{"channel_id":"c1","enabled":true,"call":{"id":"x","start_at":9,"host_id":"h",
                "sessions":[{"session_id":"s","user_id":"u","unmuted":true,"raised_hand":0}]}},
                {"channel_id":"c2","enabled":false}]""",
            ),
        )
        assertEquals(setOf("c2"), roster.disabled)
        assertEquals("h", roster.calls.getValue("c1").hostId)
        assertTrue(roster.calls.getValue("c1").participants.single().unmuted)
        assertNull(roster.calls["c2"])
    }

    @Test
    fun reactionsShowAsTheirEmoji() {
        val roster = event("user_joined", "c1", "user_id" to "u", "session_id" to "s")(CallRoster())
        val reacted = roster.apply("user_reacted", "c1", JSONObject("""{"session_id":"s","emoji":{"name":"tada","unified":"1f389"}}"""), now = 10)
        assertEquals("🎉", reacted.calls.getValue("c1").participants.single().reaction?.emoji)
        assertNull(reacted.withoutReactionsBefore(11).calls.getValue("c1").participants.single().reaction)
    }
}

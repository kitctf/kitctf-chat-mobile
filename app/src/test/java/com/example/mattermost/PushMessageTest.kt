package com.example.mattermost

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PushMessageTest {
    private val data = mapOf(
        "type" to "message", "ack_id" to "ack1", "post_id" to "p1", "root_id" to "r1", "channel_id" to "c1",
        "team_id" to "t1", "channel_name" to "Web", "sender_id" to "u1", "sender_name" to "alice",
        "message" to "alice: hello there", "category" to "CAN_REPLY", "is_crt_enabled" to "true",
    )

    @Test
    fun readsWhatTheProxySends() {
        val push = PushMessage.parse(data)
        assertEquals("Web", push.title)
        assertEquals("hello there", push.text)
        assertTrue(push.canReply)
        assertFalse(push.idLoaded)
    }

    @Test
    fun aReplyBelongsToItsThreadOnlyWhenThreadsAreFollowed() {
        assertEquals("r1", PushMessage.parse(data).conversation)
        assertTrue(PushMessage.parse(data).inThread)
        assertEquals("c1", PushMessage.parse(data + ("is_crt_enabled" to "false")).conversation)
        assertEquals("c1", PushMessage.parse(data + ("root_id" to "")).conversation)
    }

    @Test
    fun onlyWhatTheOpenConversationShowsIsInIt() {
        val reply = PushMessage.parse(data)
        assertTrue(reply.isIn("c1", "r1"))
        // A followed thread's reply is not among the channel's messages.
        assertFalse(reply.isIn("c1", null))
        assertTrue(PushMessage.parse(data + ("is_crt_enabled" to "false")).isIn("c1", null))

        val post = PushMessage.parse(data + ("root_id" to ""))
        assertTrue(post.isIn("c1", null))
        assertFalse(post.isIn("c2", null))
        assertFalse(post.isIn("c1", "r1"))
    }

    @Test
    fun aDirectMessageIsTitledByItsSender() {
        val push = PushMessage.parse(data - "channel_name")
        assertEquals("alice", push.title)
    }

    @Test
    fun takesTheRestFromTheServerForIdLoadedNotifications() {
        val bare = PushMessage.parse(mapOf("type" to "message", "ack_id" to "a", "post_id" to "p9", "id_loaded" to "true",
            "channel_id" to "c9"))
        assertTrue(bare.idLoaded)
        val full = bare.withAck(mapOf("message" to "@bob: hi", "sender_name" to "bob", "channel_name" to "Off", "root_id" to "",
            "category" to "CAN_REPLY", "channel_id" to "c9"))
        assertEquals("hi", full.text)
        assertEquals("Off", full.title)
        assertEquals("p9", full.postId)
        assertTrue(full.canReply)
    }

    @Test
    fun keepsWhatLooksLikeANameButIsntTheSenders() {
        assertEquals("note: this", PushMessage.withoutSender("note: this", "alice"))
        assertEquals("hi", PushMessage.withoutSender("@alice: hi", "alice"))
        assertEquals("hi", PushMessage.withoutSender(" hi ", ""))
    }

    @Test
    fun knowsWhenAnIntegrationPosted() {
        assertTrue(PushMessage.parse(mapOf("sender_id" to "owner", "from_webhook" to "true")).webhook)
        assertTrue(PushMessage.parse(mapOf("sender_id" to "owner", "override_username" to "kithub")).webhook)
        assertFalse(PushMessage.parse(mapOf("sender_id" to "alice", "sender_name" to "alice")).webhook)
        assertTrue(PushMessage(type = "message", senderId = "owner").withAck(mapOf("from_webhook" to "true")).webhook)
    }

    private fun token(ackId: String, device: String, expires: Long? = null, tamper: Boolean = false): Pair<String, String> {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val url = Base64.getUrlEncoder().withoutPadding()
        val header = url.encodeToString("""{"alg":"ES256","typ":"JWT"}""".toByteArray())
        val claims = """{"ack_id":"$ackId","device_id":"$device"${expires?.let { ""","exp":$it""" }.orEmpty()}}"""
        val body = url.encodeToString(claims.toByteArray())
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update("$header.$body".toByteArray())
            sign()
        }
        // The DER sequence holds two numbers; the token wants them as 32 bytes each.
        var offset = 4
        val rLength = der[3].toInt()
        val r = der.copyOfRange(offset, offset + rLength)
        offset += rLength + 2
        val s = der.copyOfRange(offset, der.size)
        fun fixed(n: ByteArray) = n.takeLast(32).toByteArray().let { ByteArray(32 - it.size) + it }
        val raw = fixed(r) + fixed(s)
        if (tamper) raw[0] = (raw[0].toInt() xor 1).toByte()
        return "$header.$body.${url.encodeToString(raw)}" to Base64.getEncoder().encodeToString(pair.public.encoded)
    }

    @Test
    fun acceptsTheServersSignature() {
        repeat(20) {
            val (signature, key) = token("ack1", "device1")
            assertTrue(PushSignature.verify(signature, key, "ack1", "device1", 100))
        }
    }

    @Test
    fun rejectsWhatTheServerDidNotSignForThisDevice() {
        val (signature, key) = token("ack1", "device1")
        assertFalse(PushSignature.verify(signature, key, "ack2", "device1", 100))
        assertFalse(PushSignature.verify(signature, key, "ack1", "device2", 100))
        assertFalse(PushSignature.verify(token("ack1", "device1", tamper = true).first, key, "ack1", "device1", 100))
        assertFalse(PushSignature.verify(signature, token("ack1", "device1").second, "ack1", "device1", 100))
        assertFalse(PushSignature.verify("nonsense", key, "ack1", "device1", 100))
    }

    @Test
    fun rejectsAnExpiredSignature() {
        val (signature, key) = token("ack1", "device1", expires = 50)
        assertFalse(PushSignature.verify(signature, key, "ack1", "device1", 100))
        assertTrue(PushSignature.verify(signature, key, "ack1", "device1", 10))
    }
}

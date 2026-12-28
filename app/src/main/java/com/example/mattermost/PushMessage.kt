package com.example.mattermost

import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import org.json.JSONObject

/**
 * A push notification as the server's push proxy delivers it, which is the same for every Mattermost app. With
 * "id loaded" contents it names only the post and the rest comes from the server when the app acknowledges it.
 */
internal data class PushMessage(
    val type: String,
    val ackId: String = "",
    val postId: String = "",
    val rootId: String = "",
    val channelId: String = "",
    val teamId: String = "",
    val channelName: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val message: String = "",
    val category: String = "",
    val threads: Boolean = false,
    val idLoaded: Boolean = false,
    val signature: String? = null,
    val iconUrl: String = "",
    /** Whether an integration posted it, which has a name but no picture of its own. */
    val webhook: Boolean = false,
) {
    /** What the notification is about: the thread when the user follows threads and this is a reply, else the channel. */
    val conversation: String get() = if (threads && rootId.isNotBlank()) rootId else channelId
    val inThread: Boolean get() = conversation != channelId
    val canReply: Boolean get() = category == CAN_REPLY && postId.isNotBlank()

    /** Whether the message shows up in the channel [channel], or with [root] in that thread of it. */
    fun isIn(channel: String, root: String?): Boolean = if (root == null) conversation == channel else rootId == root

    /** The conversation's title: the channel, or the sender in a direct message, which the server gives no name. */
    val title: String get() = channelName.ifBlank { senderName }.trim()

    /** The message without the sender's name that the server puts in front of it. */
    val text: String get() = withoutSender(message, senderName)

    /** Fills in what the server told when it was asked about an "id loaded" notification. */
    fun withAck(ack: Map<String, String>): PushMessage = copy(
        type = ack["type"]?.takeIf { it.isNotBlank() } ?: type,
        postId = ack["post_id"] ?: postId,
        rootId = ack["root_id"] ?: rootId,
        channelId = ack["channel_id"] ?: channelId,
        teamId = ack["team_id"] ?: teamId,
        channelName = ack["channel_name"] ?: channelName,
        senderId = ack["sender_id"] ?: senderId,
        senderName = ack["override_username"]?.takeIf { it.isNotBlank() } ?: ack["sender_name"] ?: senderName,
        message = ack["message"] ?: message,
        category = ack["category"] ?: category,
        webhook = webhook || fromWebhook(ack),
    )

    companion object {
        const val MESSAGE = "message"
        const val CLEAR = "clear"
        const val SESSION = "session"
        const val CAN_REPLY = "CAN_REPLY"

        fun parse(data: Map<String, String>): PushMessage = PushMessage(
            type = data["type"].orEmpty(),
            ackId = data["ack_id"].orEmpty(),
            postId = data["post_id"].orEmpty(),
            rootId = data["root_id"].orEmpty(),
            channelId = data["channel_id"].orEmpty(),
            teamId = data["team_id"].orEmpty(),
            channelName = data["channel_name"].orEmpty(),
            senderId = data["sender_id"].orEmpty(),
            senderName = data["override_username"]?.takeIf { it.isNotBlank() } ?: data["sender_name"].orEmpty(),
            message = data["message"] ?: data["body"].orEmpty(),
            category = data["category"].orEmpty(),
            threads = data["is_crt_enabled"] == "true",
            idLoaded = data["id_loaded"] == "true",
            signature = data["signature"],
            iconUrl = data["override_icon_url"].orEmpty(),
            webhook = fromWebhook(data),
        )

        /** Whether the server's [data] says that an integration posted: it sends the flag, and the name it posts as. */
        private fun fromWebhook(data: Map<String, String>): Boolean =
            data["from_webhook"] in setOf("true", "1") || !data["override_username"].isNullOrBlank()

        /** [message] without a leading "sender: ", which the server adds to messages in channels. */
        fun withoutSender(message: String, sender: String): String {
            val name = sender.trim().removePrefix("@")
            if (name.isEmpty()) return message.trim()
            for (prefix in listOf("@$name: ", "$name: ")) {
                if (message.startsWith(prefix)) return message.substring(prefix.length).trim()
            }
            return message.trim()
        }
    }
}

/**
 * Checks that a notification came from this user's own server, as the other Mattermost apps do: the server signs
 * the notification's id and the device it goes to with a key whose public half is in its client configuration.
 */
internal object PushSignature {
    /** The token that stands in for a signature when the proxy had no key; only servers older than 9.8 do that. */
    const val NONE = "NO_SIGNATURE"

    /** Whether [signature] is a valid ES256 token by [publicKey] (Base64 DER) for [ackId] and [deviceToken]. */
    fun verify(signature: String, publicKey: String, ackId: String, deviceToken: String, nowSeconds: Long): Boolean = try {
        val parts = signature.split(".")
        require(parts.size == 3)
        val header = JSONObject(String(decodeBase64(parts[0]), Charsets.UTF_8))
        require(header.optString("alg") == "ES256")
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decodeBase64(publicKey.filterNot { it.isWhitespace() })))
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(key)
        verifier.update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
        val valid = verifier.verify(derOf(decodeBase64(parts[2])))
        val claims = JSONObject(String(decodeBase64(parts[1]), Charsets.UTF_8))
        valid && claims.optString("ack_id") == ackId && claims.optString("device_id") == deviceToken &&
            (!claims.has("exp") || claims.getLong("exp") > nowSeconds)
    } catch (_: Exception) {
        false
    }

    /** A JWT's signature is the two numbers side by side; Java wants them as a DER sequence. */
    private fun derOf(raw: ByteArray): ByteArray {
        require(raw.size == 64)
        fun integer(bytes: ByteArray): ByteArray {
            val value = BigInteger(1, bytes).toByteArray()
            return byteArrayOf(0x02, value.size.toByte()) + value
        }
        val body = integer(raw.copyOfRange(0, 32)) + integer(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }
}

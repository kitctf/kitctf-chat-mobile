package com.example.mattermost

import android.content.Context
import android.util.Log

/**
 * What the user asked to be notified of in one channel: their own mobile settings, and the channel's, which are
 * blank or "default" where the user's apply. [busy] is Do Not Disturb or out of office.
 */
internal data class NotifySettings(
    val push: String = "",
    val threads: String = "",
    val channelPush: String = "",
    val channelThreads: String = "",
    val muted: Boolean = false,
    val busy: Boolean = false,
) {
    /**
     * Whether to notify of someone's message, by the rules the server has for its pushes. All but one: it also holds
     * them back from people who are active, which is for the app to judge by what is on screen.
     */
    fun wants(channelType: String, reply: Boolean, following: Boolean, mentioned: Boolean): Boolean {
        if (busy) return false
        val own = channelPush.isBlank() || channelPush == "default"
        if (reply && following) {
            val level = if (own) push else channelPush
            val replies = if (own) threads.ifBlank { "all" } else channelThreads
            // Muting a channel leaves the threads followed in it.
            if (level != "none" && (mentioned || replies == "all" || level == "all")) return true
        }
        if (muted) return false
        val level = when {
            !own -> channelPush
            channelType == "G" && push != "none" -> "all"
            else -> push
        }
        // Every message of a channel doesn't include the replies in its threads.
        return when (level) {
            "none" -> false
            "all" -> !reply || mentioned
            else -> mentioned
        }
    }
}

/** The notification for this message, in the shape of a push from the server. */
internal fun LiveEvent.Posted.notification(sender: String): PushMessage {
    val direct = channelType == "D"
    val reply = rootId.isNotBlank()
    return PushMessage(
        type = PushMessage.MESSAGE,
        postId = id,
        rootId = rootId,
        channelId = channelId,
        teamId = teamId,
        channelName = when {
            reply -> "Reply in ${if (direct) sender else channelName}"
            direct -> ""
            else -> channelName
        },
        senderId = senderId,
        senderName = sender,
        webhook = webhook,
        message = message,
        category = PushMessage.CAN_REPLY,
        threads = reply,
    )
}

/**
 * The app's own notifications, for messages that come over the websocket while it is open. The server's pushes go by
 * its idea of what the user is looking at, which lags behind, and take a detour through Google.
 */
internal object LiveNotifications {
    private const val TAG = "Push"

    /** Notifies of [post] if the user wants to hear of it and isn't looking at it. Blocks. */
    fun handle(context: Context, api: MattermostApi, session: Session, me: Person, post: LiveEvent.Posted) {
        if (post.system || post.senderId == me.id && !post.webhook) return
        if (!Push.allowed(context)) return
        // Seen as it arrives, or announced by ringing: the pushes for it are not to bring it up on top of that.
        if (post.call && Calls.rings(post.channelType) || Foreground.shows(post.notification(post.senderName))) {
            Notifier.note(context, post.id)
            return
        }
        runCatching {
            val wanted = api.notifySettings(session, post.channelId).wants(
                post.channelType,
                reply = post.rootId.isNotBlank(),
                following = me.id in post.followers,
                mentioned = me.id in post.mentions,
            )
            if (!wanted) return
            val sender = if (post.webhook) post.senderName else api.person(session, post.senderId).name
            val notification = post.notification(sender)
            // Asked again: the conversation may have been opened while the server was.
            if (!Foreground.shows(notification)) Notifier.show(context, api, session, notification)
        }.onFailure { Log.w(TAG, "Couldn’t notify of a new message", it) }
    }
}

package com.example.mattermost

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat

/**
 * Shows the server's push notifications the way the other Mattermost apps do: one notification for each channel, or
 * for each followed thread, that lists the new messages and lets the user reply or mark it read. Each is posted
 * under the id of its conversation, which is also how a later message or a read elsewhere finds it again.
 */
internal object Notifier {
    private const val CHANNEL = "messages"
    private const val GROUP = "messages"
    private const val SUMMARY = "summary"
    private const val SESSION = "session"
    private const val ID = 1
    private const val KEY = "conversation"
    private const val CHANNEL_ID = "channel_id"
    private const val SHOWN_POSTS = "post_ids"
    private const val HANDLED = "mattermost_notified"
    private const val POSTS = "posts"
    private const val KEPT_POSTS = 200
    const val ACTION_OPEN = "com.example.mattermost.OPEN_NOTIFICATION"
    const val ACTION_REPLY = "com.example.mattermost.REPLY"
    const val ACTION_READ = "com.example.mattermost.MARK_READ"
    const val EXTRA_CHANNEL = "channel_id"
    const val EXTRA_ROOT = "root_id"
    const val EXTRA_POST = "post_id"
    const val EXTRA_TEAM = "team_id"
    const val EXTRA_THREADS = "threads"
    const val EXTRA_KEY = "conversation"
    const val REPLY_TEXT = "reply"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL, "Messages", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Messages that mention you and messages in your direct messages."
            setShowBadge(true)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /**
     * Notes that the user was notified of the post [postId] or saw it arrive; false if that was noted already. The
     * websocket and the push bring the same message at different times, and the later one must not bring back what
     * was read or dismissed in between, even after Android has stopped the app.
     */
    @Synchronized
    fun note(context: Context, postId: String): Boolean {
        if (postId.isBlank()) return true
        val store = context.getSharedPreferences(HANDLED, Context.MODE_PRIVATE)
        val posts = store.getString(POSTS, null).orEmpty().split(' ')
        if (postId in posts) return false
        store.edit().putString(POSTS, (posts + postId).takeLast(KEPT_POSTS).joinToString(" ").trim()).apply()
        return true
    }

    /** Adds [push] to its conversation's notification, or posts a new one. */
    @Synchronized
    fun show(context: Context, api: MattermostApi, session: Session, push: PushMessage) {
        if (!Push.allowed(context) || push.channelId.isBlank()) return
        createChannel(context)
        val manager = NotificationManagerCompat.from(context)
        val key = push.conversation
        val existing = conversations(context).firstOrNull { it.tag == key }?.notification
        if (!note(context, push.postId)) return

        val style = existing?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }
            ?: NotificationCompat.MessagingStyle(Person.Builder().setKey("me").setName("Me").build())
        val direct = push.channelName.isBlank() || push.channelName == push.senderName
        // For a reply in a followed thread the server has titled it already, as in "Reply in ~web".
        val title = push.title
        style.conversationTitle = title.takeIf { !direct }
        style.isGroupConversation = !direct
        // An integration posts as the user who made it, but under a name of its own, so the picture isn't theirs.
        val avatar = push.senderId.takeIf { it.isNotBlank() && !push.webhook }
            ?.let { api.notificationImage(session, it) }?.let(::circle)
        val sender = Person.Builder()
            .setKey(if (push.webhook) push.senderName else push.senderId.ifBlank { push.senderName })
            .setName(push.senderName.ifBlank { push.title })
            .apply { avatar?.let { setIcon(IconCompat.createWithBitmap(it)) } }
            .build()
        style.addMessage(push.text.ifBlank { "New message" }, System.currentTimeMillis(), sender)

        val posts = existing?.extras?.getStringArrayList(SHOWN_POSTS).orEmpty() + push.postId
        val builder = base(context, push, key)
            .addExtras(android.os.Bundle().apply { putStringArrayList(SHOWN_POSTS, ArrayList(posts)) })
            .setContentTitle(title)
            .setStyle(style)
            .setLargeIcon(if (direct) avatar else null)
        if (push.canReply) builder.addAction(replyAction(context, push, key))
        builder.addAction(readAction(context, push, key))
        manager.notify(key, ID, builder.build())
        summarise(context, manager, posted = key)
    }

    /** A notification for the session that the server ended, which says why. */
    fun showSession(context: Context, push: PushMessage) {
        if (!Push.allowed(context)) return
        createChannel(context)
        val text = push.message.ifBlank { "Sign in again to keep receiving notifications." }
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_logo)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open(context, SESSION, Intent(context, MainActivity::class.java)))
        NotificationManagerCompat.from(context).notify(SESSION, ID, builder.build())
    }

    /** Takes down the notification of the conversation [key]: a channel's id, or a thread's root post. */
    fun cancel(context: Context, key: String) {
        val manager = NotificationManagerCompat.from(context)
        manager.cancel(key, ID)
        // Android takes the notification down a moment later, so the list may still have it.
        summarise(context, manager, except = key)
    }

    /** Takes down the notification of the conversation [key] if the message [postId] is all it is about. */
    fun cancelIfOnly(context: Context, key: String, postId: String) {
        val shown = conversations(context).firstOrNull { it.tag == key }?.notification ?: return
        if (shown.extras.getStringArrayList(SHOWN_POSTS) == listOf(postId)) cancel(context, key)
    }

    fun cancelAll(context: Context) {
        context.getSharedPreferences(HANDLED, Context.MODE_PRIVATE).edit().clear().apply()
        NotificationManagerCompat.from(context).cancelAll()
    }

    private fun conversations(context: Context): List<StatusBarNotification> =
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.id == ID && it.notification.extras.containsKey(KEY) }

    /** Groups the notifications under one summary, which is gone with the last of them. */
    private fun summarise(context: Context, manager: NotificationManagerCompat, posted: String? = null, except: String? = null) {
        // Android lists a notification a moment after it is posted or taken down.
        val shown = (conversations(context).map { it.tag } + listOfNotNull(posted)).toSet().filter { it != except }
        if (shown.isEmpty()) {
            manager.cancel(SUMMARY, ID)
            return
        }
        val summary = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_logo)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(if (shown.size == 1) "New messages" else "New messages in ${shown.size} conversations")
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setContentIntent(open(context, SUMMARY, Intent(context, MainActivity::class.java)))
            .build()
        manager.notify(SUMMARY, ID, summary)
    }

    private fun base(context: Context, push: PushMessage, key: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_logo)
            .setColor(context.getColor(R.color.notification_accent))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setGroup(GROUP)
            .setAutoCancel(true)
            .setShowWhen(true)
            .addExtras(android.os.Bundle().apply {
                putString(KEY, key)
                putString(CHANNEL_ID, push.channelId)
            })
            .setContentIntent(open(context, key, Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN
                putExtras(extras(push, key))
            }))

    private fun extras(push: PushMessage, key: String) = android.os.Bundle().apply {
        putString(EXTRA_CHANNEL, push.channelId)
        putString(EXTRA_ROOT, if (push.inThread) push.rootId else "")
        putString(EXTRA_POST, push.postId)
        putString(EXTRA_TEAM, push.teamId)
        putBoolean(EXTRA_THREADS, push.threads)
        putString(EXTRA_KEY, key)
    }

    private fun open(context: Context, key: String, intent: Intent): PendingIntent {
        // The data makes each notification's intent its own, so that one does not take over another's extras.
        intent.data = Uri.parse("mattermost-notification://$key")
        return PendingIntent.getActivity(context, key.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun replyAction(context: Context, push: PushMessage, key: String): NotificationCompat.Action {
        val intent = Intent(context, NotificationReceiver::class.java).apply {
            action = ACTION_REPLY
            data = Uri.parse("mattermost-notification://$key/reply")
            putExtras(extras(push, key))
        }
        // The reply goes into the intent when the user sends it, so it has to be mutable.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getBroadcast(context, key.hashCode(), intent, flags)
        return NotificationCompat.Action.Builder(R.drawable.ic_forum, "Reply", pending)
            .addRemoteInput(RemoteInput.Builder(REPLY_TEXT).setLabel("Reply").build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setAllowGeneratedReplies(true)
            .build()
    }

    private fun readAction(context: Context, push: PushMessage, key: String): NotificationCompat.Action {
        val intent = Intent(context, NotificationReceiver::class.java).apply {
            action = ACTION_READ
            data = Uri.parse("mattermost-notification://$key/read")
            putExtras(extras(push, key))
        }
        val pending = PendingIntent.getBroadcast(context, key.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Action.Builder(R.drawable.ic_done_all, "Mark as read", pending)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .build()
    }

    /**
     * Shows that the user's reply went out, or that it didn't, in the conversation's notification, which Android
     * otherwise keeps showing as sending. Quietly: the user is looking at it.
     */
    fun replied(context: Context, key: String, text: String, sent: Boolean) {
        val shown = conversations(context).firstOrNull { it.tag == key }?.notification ?: return
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(shown) ?: return
        if (sent) style.addMessage(text, System.currentTimeMillis(), null as Person?)
        else style.addMessage("Couldn’t send your reply.", System.currentTimeMillis(), Person.Builder().setKey("app").setName(context.getString(R.string.app_name)).build())
        val updated = NotificationCompat.Builder(context, shown)
            .setStyle(style)
            .setOnlyAlertOnce(true)
            .build()
        NotificationManagerCompat.from(context).notify(key, ID, updated)
    }

    private fun circle(bytes: ByteArray): Bitmap? {
        val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val size = minOf(source.width, source.height)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawOval(0f, 0f, size.toFloat(), size.toFloat(), paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val from = Rect((source.width - size) / 2, (source.height - size) / 2, (source.width + size) / 2, (source.height + size) / 2)
        canvas.drawBitmap(source, from, Rect(0, 0, size, size), paint)
        return output
    }
}

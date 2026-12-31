package com.example.mattermost

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Notifications for what the media viewer was asked to do and finished after the user left it: a quiet one while the
 * picture is on its way, and one that says it is done, which opens the result when tapped.
 */
internal object MediaNotices {
    private const val CHANNEL = "downloads"
    private const val TAG = "media"
    const val ACTION_CANCEL = "de.kitctf.chat.CANCEL_MEDIA"
    const val EXTRA_KEY = "media_key"
    private const val WORKING = "media-working"
    private const val TIMEOUT_MS = 15L * 60 * 1000

    private fun channel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Pictures and videos that are being downloaded, and those that are saved."
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun id(key: String): Int = key.hashCode()

    private fun builder(context: Context, title: String, text: String): NotificationCompat.Builder {
        channel(context)
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_logo)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
    }

    private fun post(context: Context, tag: String, key: String, notification: NotificationCompat.Builder): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        // Switched off by the user, for this kind of notification alone.
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        manager.notify(tag, id(key), notification.build())
        return true
    }

    /**
     * Says that [name] is being downloaded, until [clear]: how much of the [total] bytes is [received], if the total is
     * known. It goes by itself after a while, in case the app is stopped before it can take it down. False if the user
     * doesn't allow notifications.
     */
    fun working(context: Context, key: String, name: String, received: Long = 0, total: Long = -1): Boolean {
        val known = total > 0
        val percent = if (known) (received * 100 / total).toInt().coerceIn(0, 100) else 0
        val text = if (known) "${mebibytes(received)} of ${mebibytes(total)} · ${mebibytes((total - received).coerceAtLeast(0))} left"
        else "Downloading…"
        val cancel = PendingIntent.getBroadcast(
            context, id(key),
            Intent(context, NotificationReceiver::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_KEY, key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return post(
            context, WORKING, key,
            builder(context, name, text).setOngoing(true).setProgress(100, percent, !known).setTimeoutAfter(TIMEOUT_MS)
                .setOnlyAlertOnce(true).addAction(0, "Cancel", cancel),
        )
    }

    /** [bytes] in MiB, or in KiB below one. */
    internal fun mebibytes(bytes: Long): String = when {
        bytes < 1024 * 1024 -> String.format(java.util.Locale.getDefault(), "%.0f KiB", bytes / 1024.0)
        else -> String.format(java.util.Locale.getDefault(), "%.1f MiB", bytes / 1048576.0)
    }

    /** Says [text] about [name], and opens [intent] when tapped. False if the user doesn't allow notifications. */
    fun done(context: Context, key: String, name: String, text: String, intent: Intent?): Boolean {
        val notification = builder(context, name, text).setAutoCancel(true)
        if (intent != null) notification.setContentIntent(
            PendingIntent.getActivity(context, id(key), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        return post(context, TAG, key, notification)
    }

    /** Takes down the notice that [key] is on its way. */
    fun clear(context: Context, key: String) {
        NotificationManagerCompat.from(context).cancel(WORKING, id(key))
    }
}

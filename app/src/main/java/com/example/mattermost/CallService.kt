package com.example.mattermost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the app, and with it the call, running while the call lasts and the app is out of sight, and shows the
 * notification that says so, with a way back to the call and buttons to mute and leave.
 */
class CallService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: kotlinx.coroutines.Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_MUTE -> Calls.active?.let { Calls.setMuted(!it.muted, hasMicrophone(this)) }
            ACTION_LEAVE -> Calls.leave()
        }
        if (Calls.active == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        show()
        if (watching?.isActive != true) watching = scope.launch {
            snapshotFlow { Calls.active?.let { Triple(it.title, it.muted, it.phase) } }.distinctUntilChanged().collect {
                if (Calls.active == null) stopSelf() else show()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show() {
        val call = Calls.active ?: return
        val notification = notification(this, call)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // The microphone type needs the permission, which a call can do without while it only listens.
            val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or
                if (hasMicrophone(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            runCatching { startForeground(ID, notification, type) }
        } else {
            startForeground(ID, notification)
        }
    }

    companion object {
        private const val CHANNEL = "ongoing_call"
        private const val ID = 7_001
        const val ACTION_MUTE = "com.example.mattermost.CALL_MUTE"
        const val ACTION_LEAVE = "com.example.mattermost.CALL_LEAVE"
        const val ACTION_OPEN_CALL = "com.example.mattermost.OPEN_CALL"

        fun hasMicrophone(context: Context) =
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, CallService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CallService::class.java))
        }

        private fun notification(context: Context, call: ActiveCall): Notification {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(CHANNEL, "Ongoing call", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Shows while you are in a call." }
                context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            fun service(action: String) = PendingIntent.getService(
                context, action.hashCode(), Intent(context, CallService::class.java).setAction(action), flags,
            )
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_CALL)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), flags,
            )
            val status = when (call.phase) {
                CallPhase.Joining -> "Joining…"
                CallPhase.Reconnecting -> "Reconnecting…"
                CallPhase.Connected -> if (call.muted) "Muted" else "Speaking"
            }
            val builder = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_logo)
                .setColor(context.getColor(R.color.notification_accent))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setUsesChronometer(true)
                .setWhen(call.startedAt)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setStyle(
                    NotificationCompat.CallStyle.forOngoingCall(
                        Person.Builder().setName(call.title).setImportant(true).build(),
                        service(ACTION_LEAVE),
                    ),
                )
                .setContentTitle(call.title)
                .setContentText(status)
            if (call.micAllowed) {
                builder.addAction(
                    NotificationCompat.Action.Builder(
                        if (call.muted) R.drawable.ic_mic else R.drawable.ic_mic_off,
                        if (call.muted) "Unmute" else "Mute",
                        service(ACTION_MUTE),
                    ).build(),
                )
            }
            return builder.build()
        }
    }
}

/** The notification for a call someone started in a conversation with the user. */
internal object CallNotifications {
    private const val CHANNEL = "incoming_calls"
    private const val ID = 7_002

    fun incoming(context: Context, channel: Channel) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Incoming calls", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "Calls that people start in your direct messages." },
            )
        }
        val open = PendingIntent.getActivity(
            context, ID,
            Intent(context, MainActivity::class.java).setAction(Notifier.ACTION_OPEN)
                .putExtra(Notifier.EXTRA_CHANNEL, channel.id).putExtra(Notifier.EXTRA_KEY, channel.id)
                .setData(android.net.Uri.parse("mattermost-notification://call-${channel.id}")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_logo)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(channel.name)
            .setContentText("is calling")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .build()
        runCatching { manager.notify(ID, notification) }
    }

    fun cancelIncoming(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID)
    }
}

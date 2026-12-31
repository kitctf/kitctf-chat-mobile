package com.example.mattermost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import kotlin.concurrent.thread

/** The buttons of a notification: reply from it, and mark its channel or thread read. */
internal class NotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == MediaNotices.ACTION_CANCEL) {
            val key = intent.getStringExtra(MediaNotices.EXTRA_KEY).orEmpty()
            MediaJobs.cancel(key)
            // Also when nothing is running any more, as after the app was killed: the notification must not stay.
            MediaNotices.clear(context, key)
            return
        }
        val key = intent.getStringExtra(Notifier.EXTRA_KEY) ?: return
        val channel = intent.getStringExtra(Notifier.EXTRA_CHANNEL) ?: return
        val pending = goAsync()
        thread {
            try {
                val session = SessionStore(context, BuildConfig.LOCAL_DEV).load()
                val api = MattermostApi()
                when (intent.action) {
                    Notifier.ACTION_REPLY -> {
                        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.REPLY_TEXT)?.toString()
                        if (!text.isNullOrBlank()) {
                            val sent = session != null && runCatching {
                                api.reply(session, channel, intent.getStringExtra(Notifier.EXTRA_ROOT).orEmpty(), text)
                            }.isSuccess
                            Notifier.replied(context, key, text, sent)
                        }
                    }
                    Notifier.ACTION_READ -> {
                        // Only a followed thread's notification names a root.
                        val root = intent.getStringExtra(Notifier.EXTRA_ROOT).orEmpty()
                        val read = session != null && runCatching {
                            if (root.isBlank()) api.markViewed(session, channel)
                            else api.readThread(session, intent.getStringExtra(Notifier.EXTRA_TEAM).orEmpty(), root,
                                intent.getStringExtra(Notifier.EXTRA_POST).orEmpty())
                        }.isSuccess
                        if (read) Notifier.cancel(context, key)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

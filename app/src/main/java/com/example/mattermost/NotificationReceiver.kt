package com.example.mattermost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import kotlin.concurrent.thread

/** The buttons of a notification: reply from it, and mark its channel read. */
internal class NotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(Notifier.EXTRA_KEY) ?: return
        val channel = intent.getStringExtra(Notifier.EXTRA_CHANNEL) ?: return
        val pending = goAsync()
        thread {
            try {
                val session = SessionStore(context, BuildConfig.DEBUG).load()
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
                        if (session != null && runCatching { api.markViewed(session, channel) }.isSuccess) Notifier.cancel(context, key)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

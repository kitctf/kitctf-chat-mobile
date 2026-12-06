package com.example.mattermost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.concurrent.thread
import org.json.JSONObject

/**
 * Stands in for Firebase in debug builds, so that notifications can be tried against the dev server without a
 * Firebase project: `dev/mock-push-proxy.py` sends what the push proxy would send through `adb`.
 *
 * - `DEBUG_TOKEN` with the extra `token` registers it as the device's token.
 * - `DEBUG_PUSH` with the extra `data`, a JSON object, delivers it as a push notification.
 */
internal class DebugPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread {
            try {
                when (intent.action) {
                    "com.example.mattermost.DEBUG_TOKEN" -> {
                        PushStore(context).token = intent.getStringExtra("token")
                        SessionStore(context, true).load()?.let { Push.sync(context, MattermostApi(), it) }
                    }
                    "com.example.mattermost.DEBUG_PUSH" -> {
                        val json = JSONObject(intent.getStringExtra("data").orEmpty())
                        PushHandler.handle(context, json.keys().asSequence().associateWith { json.getString(it) })
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

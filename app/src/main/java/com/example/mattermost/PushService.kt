package com.example.mattermost

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import android.content.Context
import android.util.Log

/** Receives notifications from Firebase, which may start the app just for this. */
internal class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        PushStore(this).token = token
        val session = SessionStore(this, BuildConfig.LOCAL_DEV).load() ?: return
        runCatching { Push.sync(this, MattermostApi(), session) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        PushHandler.handle(this, message.data)
    }
}

private const val TAG = "Push"

internal object PushHandler {
    /** Acknowledges the push notification [data] to the server and shows it. Blocks, so not on the main thread. */
    fun handle(context: Context, data: Map<String, String>) {
        val session = SessionStore(context, BuildConfig.LOCAL_DEV).load()
        if (session == null) {
            Log.i(TAG, "Dropped a push notification: not signed in")
            return
        }
        val api = MattermostApi()
        var push = PushMessage.parse(data)
        if (push.ackId.isNotBlank()) {
            // A notification that carries only ids takes what it is about from the server's answer.
            val answer = runCatching { api.acknowledge(session, push) }
                .onFailure { Log.w(TAG, "Couldn’t acknowledge the push notification", it) }.getOrNull()
            if (push.idLoaded && answer != null) push = push.withAck(answer)
        }
        if (!trusted(context, push)) {
            Log.w(TAG, "Dropped a push notification that the server didn’t sign for this device")
            return
        }
        when (push.type) {
            PushMessage.MESSAGE ->
                if (Foreground.shows(push)) Notifier.note(context, push.postId) else Notifier.show(context, api, session, push)
            PushMessage.CLEAR -> Notifier.cancel(context, push.conversation)
            PushMessage.SESSION -> Notifier.showSession(context, push)
        }
    }

    /** Whether [push] is signed by the server, as the server's current version does; older ones don't sign. */
    private fun trusted(context: Context, push: PushMessage): Boolean {
        val signature = push.signature ?: return true
        if (signature == PushSignature.NONE) return false
        val state = PushStore(context)
        val key = state.signingKey ?: return false
        val token = state.token ?: return false
        return PushSignature.verify(signature, key, push.ackId, token, System.currentTimeMillis() / 1000)
    }
}

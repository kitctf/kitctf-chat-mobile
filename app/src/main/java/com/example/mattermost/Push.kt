package com.example.mattermost

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/** Whether the app is on screen, and with which conversation. */
internal object Foreground {
    @Volatile var visible = false
    @Volatile var conversation: ChatTarget? = null

    /** Whether [push]'s message is in the conversation on screen, so that a notification would only repeat it. */
    fun shows(push: PushMessage): Boolean = conversation?.let { push.isIn(it.channel.id, it.root?.id) } == true
}

/**
 * Push notifications, which reach the app through Firebase Cloud Messaging as in the other Mattermost apps. The
 * server sends them to its push proxy, which sends them on to the token that the app registers on its session.
 */
internal object Push {
    private const val TAG = "Push"

    /** Whether this build has a Firebase project to receive notifications from. */
    val available: Boolean get() = BuildConfig.FIREBASE_APP_ID.isNotEmpty() && BuildConfig.FIREBASE_API_KEY.isNotEmpty()

    /** Starts Firebase from the build's settings. Android may start the app just to deliver a notification. */
    fun start(context: Context) {
        if (!available || FirebaseApp.getApps(context).isNotEmpty()) return
        FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID.ifEmpty { null })
                .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID.ifEmpty { null })
                .build(),
        )
    }

    /** Whether Android lets the app show notifications. */
    fun allowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Opens Android's settings for this app's notifications, where the user can allow or silence them. */
    fun openSettings(context: Context) {
        runCatching {
            // The same settings page on every version, which only named it from Android 8 on.
            context.startActivity(
                Intent("android.settings.APP_NOTIFICATION_SETTINGS")
                    .putExtra("android.provider.extra.APP_PACKAGE", context.packageName)
                    .putExtra("app_package", context.packageName)
                    .putExtra("app_uid", context.applicationInfo.uid),
            )
        }
    }

    /** Whether the app still has to ask for the permission to show notifications, which Android 13 added. */
    fun needsPermission(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /** How registering for notifications went, in words for the user. */
    class Registration(val ok: Boolean, val message: String)

    /**
     * Makes sure the server knows where this session's notifications go: the device's token, and whether Android lets
     * the app show them. Does nothing when it already knows. Blocks, so call it off the main thread.
     */
    fun sync(context: Context, api: MattermostApi, session: Session) {
        register(context, api, session)
    }

    /**
     * Registers this session for notifications, and with [force] starts over first: the device's token is replaced
     * by a new one and everything the app knew about the registration is dropped. Says what went wrong, which
     * [sync] otherwise keeps to the log. Blocks, so call it off the main thread.
     */
    fun register(context: Context, api: MattermostApi, session: Session, force: Boolean = false): Registration {
        if (!available) return failed("This build has no notification service to register with.")
        val state = PushStore(context)
        if (force) {
            runCatching { start(context); Tasks.await(FirebaseMessaging.getInstance().deleteToken(), 15, TimeUnit.SECONDS) }
                .onFailure { Log.w(TAG, "Dropping the old token failed", it) }
            state.clear()
        }
        val token = state.token ?: run {
            val fetched = runCatching { fetchToken(context) }
            fetched.exceptionOrNull()?.let { return failed("Google gave this phone no notification token: ${reason(it)}. Check that you are online and that Google Play services is up to date.", it) }
            fetched.getOrNull()?.takeIf { it.isNotBlank() }?.also { state.token = it }
                ?: return failed("Google gave this phone no notification token. Check that you are online and that Google Play services is up to date.")
        }
        val disabled = !allowed(context)
        val signature = listOf(token, disabled, MessageDigest.getInstance("SHA-256").digest(session.token.toByteArray())
            .joinToString("") { "%02x".format(it) }, session.server.address.url).joinToString("|")
        if (state.registered == signature) return done(disabled)
        runCatching { api.attachDevice(session, deviceId(token), disabled, BuildConfig.VERSION_NAME) }.exceptionOrNull()?.let {
            return failed("The server didn’t take the registration: ${reason(it)}.", it)
        }
        // The key is not secret; without it the notifications can't be checked and are dropped.
        val key = runCatching { api.signingKey(session) }
        key.exceptionOrNull()?.let { return failed("Registered, but the server’s signing key couldn’t be fetched, which notifications need: ${reason(it)}.", it) }
        key.getOrNull()?.let { state.signingKey = it }
        state.registered = signature
        return done(disabled)
    }

    private fun done(disabled: Boolean): Registration = if (disabled) {
        Registration(true, "Registered, but Android is blocking notifications for this app. Allow them in Notification settings.")
    } else {
        Registration(true, "Notifications are registered for this sign-in.")
    }

    private fun failed(message: String, cause: Throwable? = null): Registration {
        Log.w(TAG, message, cause)
        return Registration(false, message)
    }

    private fun reason(error: Throwable): String = when (val cause = error.cause?.takeIf { error is ExecutionException } ?: error) {
        is HttpError -> "HTTP ${cause.status}${cause.message?.let { ", $it" }.orEmpty()}"
        is IOException -> "couldn’t reach the server"
        else -> cause.message?.takeIf { it.isNotBlank() } ?: cause.javaClass.simpleName
    }

    /** The token the push proxy needs, with the prefix that tells it to send through Firebase. */
    fun deviceId(token: String): String = "android_rn-v2:$token"

    private fun fetchToken(context: Context): String? {
        if (!available) return null
        start(context)
        return Tasks.await(FirebaseMessaging.getInstance().token, 15, TimeUnit.SECONDS)
    }

    /** Stops this device's notifications: when the user signs out, Android is told to forget the token as well. */
    fun forget(context: Context) {
        PushStore(context).clear()
        Notifier.cancelAll(context)
        if (available) runCatching { start(context); FirebaseMessaging.getInstance().deleteToken() }
    }
}

/** What the app keeps for notifications between runs: the device's token and the server's signing key. */
internal class PushStore(context: Context) {
    private val preferences = context.getSharedPreferences("mattermost_push", Context.MODE_PRIVATE)

    var token: String?
        get() = preferences.getString("token", null)
        set(value) { preferences.edit().putString("token", value).putString("registered", null).apply() }

    var signingKey: String?
        get() = preferences.getString("signing_key", null)
        set(value) { preferences.edit().putString("signing_key", value).apply() }

    /** Which token, session and permission the server was last told about. */
    var registered: String?
        get() = preferences.getString("registered", null)
        set(value) { preferences.edit().putString("registered", value).apply() }

    var askedPermission: Boolean
        get() = preferences.getBoolean("asked_permission", false)
        set(value) { preferences.edit().putBoolean("asked_permission", value).apply() }

    fun clear() {
        preferences.edit().remove("token").remove("registered").remove("signing_key").apply()
    }
}

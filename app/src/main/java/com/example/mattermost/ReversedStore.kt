package com.example.mattermost

import android.content.Context
import java.security.MessageDigest

/**
 * The categories this device lists back to front (Z–A, or oldest first). The server has no such order, so it is
 * kept here, for one account, and only applies while the category sorts by name or by latest message.
 */
internal class ReversedStore(private val context: Context, server: Server, user: Person) {
    private val file = "reversed_categories_" + MessageDigest.getInstance("SHA-256")
        .digest("${server.address.url}\u0000${user.id}".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    private val preferences get() = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    fun read(): Set<String> = preferences.getStringSet(KEY, null).orEmpty().toSet()

    @Synchronized
    fun write(categories: Set<String>) {
        check(preferences.edit().putStringSet(KEY, categories).commit())
    }

    fun clear() {
        context.deleteSharedPreferences(file)
    }

    private companion object {
        const val KEY = "ids"
    }
}

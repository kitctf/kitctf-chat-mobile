package com.example.mattermost

import android.content.Context
import android.net.Uri
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Where the user saved copies of attachments, by file ID, so that the button for a file stays "Show in Files" after
 * the app restarts. Only the most recent [LIMIT] are kept.
 */
internal class SavedFileStore(context: Context, server: Server, user: Person) {
    private val account = MessageDigest.getInstance("SHA-256")
        .digest("${server.address.url}\u0000${user.id}".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    private val preferences = context.getSharedPreferences("saved_files_$account", Context.MODE_PRIVATE)

    /** The saved copies, oldest first. */
    fun read(): List<Pair<String, Uri>> = runCatching {
        val rows = JSONArray(preferences.getString(KEY, null) ?: return emptyList())
        List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            row.getString("id") to Uri.parse(row.getString("uri"))
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(id: String, uri: Uri) {
        val rows = (read().filter { it.first != id } + (id to uri)).takeLast(LIMIT)
        val json = JSONArray(rows.map { (file, saved) -> JSONObject().put("id", file).put("uri", saved.toString()) })
        preferences.edit().putString(KEY, json.toString()).apply()
    }

    @Synchronized
    fun remove(id: String) {
        val rows = read().filter { it.first != id }
        val json = JSONArray(rows.map { (file, saved) -> JSONObject().put("id", file).put("uri", saved.toString()) })
        preferences.edit().putString(KEY, json.toString()).apply()
    }

    private companion object {
        const val KEY = "files"
        const val LIMIT = 500
    }
}

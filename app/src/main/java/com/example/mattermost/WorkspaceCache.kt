package com.example.mattermost

import android.content.Context
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * The last channel list the server sent, kept on the device so that the app can show it at once when it opens, while
 * the current one loads. It belongs to one sign-in: a different server, user or token reads nothing, and signing out
 * removes it.
 */
internal class WorkspaceCache(context: Context, session: Session) {
    class Snapshot(val person: Person, val workspace: Screen.Channels)

    private val context = context.applicationContext
    private val cipher = RecordCipher("mattermost_workspace")
    private val file = "workspace_" + MessageDigest.getInstance("SHA-256")
        .digest("${session.server.address.url}\u0000${session.token}".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    private val preferences get() = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    fun read(): Snapshot? = runCatching {
        val json = JSONObject(cipher.decrypt(preferences.getString(KEY, null) ?: return null))
        if (json.optInt("version") != VERSION) return null
        val person = json.getJSONObject("person").let { Person(it.getString("id"), it.getString("username"), it.getString("name")) }
        val teams = json.getJSONArray("teams").objects { Team(it.getString("id"), it.getString("name"), it.optString("slug")) }
        val team = json.optString("team").takeIf { it.isNotEmpty() }?.let { id -> teams.firstOrNull { it.id == id } }
        Snapshot(
            person,
            Screen.Channels(
                person.username,
                teams,
                team,
                json.getJSONArray("channels").objects(::channel),
                json.getJSONArray("categories").objects(::category),
            ),
        )
    }.getOrNull()

    fun write(person: Person, workspace: Screen.Channels) {
        val json = JSONObject()
            .put("version", VERSION)
            .put("person", JSONObject().put("id", person.id).put("username", person.username).put("name", person.name))
            .put("teams", JSONArray(workspace.teams.map {
                JSONObject().put("id", it.id).put("name", it.name).put("slug", it.slug)
            }))
            .put("team", workspace.team?.id.orEmpty())
            .put("channels", JSONArray(workspace.channels.map(::encode)))
            .put("categories", JSONArray(workspace.categories.map(::encode)))
        preferences.edit().putString(KEY, cipher.encrypt(json.toString())).apply()
    }

    fun clear() {
        context.deleteSharedPreferences(file)
    }

    private fun encode(channel: Channel): JSONObject = JSONObject()
        .put("id", channel.id).put("name", channel.name).put("type", channel.type).put("lastPost", channel.lastPost)
        .put("unread", channel.unread).put("mentions", channel.mentions).put("teamId", channel.teamId)
        .put("slug", channel.slug).put("header", channel.header).put("purpose", channel.purpose)
        .put("muted", channel.muted).put("closed", channel.closed).put("favorite", channel.favorite)

    private fun channel(row: JSONObject) = Channel(
        id = row.getString("id"),
        name = row.getString("name"),
        type = row.getString("type"),
        lastPost = row.getLong("lastPost"),
        unread = row.optBoolean("unread"),
        mentions = row.optInt("mentions"),
        teamId = row.optString("teamId"),
        slug = row.optString("slug"),
        header = row.optString("header"),
        purpose = row.optString("purpose"),
        muted = row.optBoolean("muted"),
        closed = row.optBoolean("closed"),
        favorite = row.optBoolean("favorite"),
    )

    private fun encode(category: Category): JSONObject = JSONObject()
        .put("id", category.id).put("name", category.name).put("type", category.type).put("sorting", category.sorting)
        .put("collapsed", category.collapsed).put("channelIds", JSONArray(category.channelIds)).put("json", category.json)

    private fun category(row: JSONObject) = Category(
        id = row.getString("id"),
        name = row.getString("name"),
        type = row.getString("type"),
        sorting = row.getString("sorting"),
        collapsed = row.optBoolean("collapsed"),
        channelIds = row.getJSONArray("channelIds").let { ids -> List(ids.length()) { ids.getString(it) } },
        json = row.optString("json", "{}"),
    )

    private fun <T> JSONArray.objects(transform: (JSONObject) -> T): List<T> = List(length()) { transform(getJSONObject(it)) }

    private companion object {
        const val KEY = "workspace"
        // Raise when what is stored changes shape, so that an older copy is dropped rather than misread.
        const val VERSION = 1
    }
}

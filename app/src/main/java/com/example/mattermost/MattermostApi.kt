package com.example.mattermost

import android.content.ContentResolver
import android.net.Uri
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import okio.source
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

internal class ServerAddress private constructor(val url: String) {
    val host: String get() = URI(url).host

    fun loginUrl(callback: String): String = Uri.parse("$url/oauth/openid/mobile_login")
        .buildUpon()
        .appendQueryParameter("redirect_to", callback)
        .build()
        .toString()

    companion object {
        fun parse(input: String, localHttp: Boolean): ServerAddress {
            val value = input.trim()
            val uri = URI(if ("://" in value) value else "https://$value")
            val host = requireNotNull(uri.host).lowercase(Locale.ROOT)
            val scheme = uri.scheme.lowercase(Locale.ROOT)
            require(scheme == "https" || (scheme == "http" && localHttp &&
                host in setOf("localhost", "127.0.0.1", "10.0.2.2")))
            require(uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null)
            require(uri.port == -1 || uri.port in 1..65535)
            val port = uri.port.takeUnless { it == -1 || it == if (scheme == "https") 443 else 80 }
            val authority = if (port == null) host else "$host:$port"
            return ServerAddress("$scheme://$authority${uri.normalize().rawPath.trimEnd('/')}")
        }
    }
}

internal data class Server(
    val address: ServerAddress,
    val name: String,
    val attachments: Boolean = true,
    val maxFileSize: Long = 50L * 1024 * 1024,
)

/** The signed-in user's token and server. The server's limits can be updated after the app has started. */
internal class Session(server: Server, val token: String) {
    @Volatile var server: Server = server
}
/** Like a chat app's list: favourites on top, then the conversation with the latest message first. */
internal val channelOrder: Comparator<Channel> = compareByDescending<Channel> { it.favorite }
    .thenByDescending { it.lastPost }
    .thenBy { it.name.lowercase(Locale.ROOT) }

internal data class Team(val id: String, val name: String, val slug: String = "")

/**
 * A sidebar category as the web app shows it: [type] is "favorites", "channels", "direct_messages" or "custom", and
 * [sorting] "alpha", "recent", "manual" or empty for the default. [json] is the server's copy, for updating it.
 */
internal data class Category(
    val id: String,
    val name: String,
    val type: String,
    val sorting: String,
    val collapsed: Boolean,
    val channelIds: List<String>,
    val json: String = "{}",
) {
    val isDirect: Boolean get() = type == DIRECT_MESSAGES
}

/** A category with its conversations, in its order; without a category for those the server didn't place. */
internal data class SidebarSection(val category: Category?, val channels: List<Channel>)

/**
 * Groups [channels] into [categories] in the server's order and sorts each like the web app: by the user's order,
 * by latest message, or by name, which is the default except for direct messages. Those sorted by name or by
 * latest message are listed back to front if their id is in [reversed]. Conversations in no category, such as one
 * joined a moment ago, join the default category for their kind. A conversation is listed once: the server keeps
 * a favourite in its own category too, which the web app hides, so favourites win and the first category has the rest.
 */
internal fun sidebar(
    channels: List<Channel>,
    categories: List<Category>,
    reversed: Set<String> = emptySet(),
): List<SidebarSection> {
    if (categories.isEmpty()) return listOf(SidebarSection(null, channels.sortedWith(channelOrder)))
    val byId = channels.associateBy { it.id }
    val placed = categories.flatMap { it.channelIds }.toSet()
    val unplaced = channels.filter { it.id !in placed }.groupBy { it.isDirect }
    val favourite = favoured(categories)
    val listed = mutableSetOf<String>()
    val sections = categories.map { category ->
        val default = when (category.type) {
            CHANNELS -> unplaced[false].orEmpty()
            DIRECT_MESSAGES -> unplaced[true].orEmpty()
            else -> emptyList()
        }
        val members = category.channelIds.filter { (category.type == FAVORITES || it !in favourite) && listed.add(it) }
            .mapNotNull { byId[it] } + default
        val byName = compareBy<Channel> { it.name.lowercase(Locale.ROOT) }
        val sorted = when (category.sorting.ifEmpty { if (category.isDirect) "recent" else "alpha" }) {
            "manual" -> return@map SidebarSection(category, members)
            "recent" -> members.sortedWith(compareByDescending<Channel> { it.lastPost }.then(byName))
            else -> members.sortedWith(byName)
        }
        SidebarSection(category, if (category.id in reversed) sorted.reversed() else sorted)
    }
    // Without a default category for them, they would be missing.
    val homeless = listOf(false, true).filter { direct ->
        categories.none { it.type == if (direct) DIRECT_MESSAGES else CHANNELS }
    }.flatMap { unplaced[it].orEmpty() }
    return sections + if (homeless.isEmpty()) emptyList() else listOf(SidebarSection(null, homeless.sortedWith(channelOrder)))
}

/** The size of a channel above which a message to all of it asks for confirmation, as in the web app. */
internal const val NOTIFY_ALL_MEMBERS = 5

/** How many people, in how many time zones, a message to a whole channel reaches. */
internal data class PingGuard(val members: Int, val timezones: Int)

internal const val FAVORITES = "favorites"
internal const val CHANNELS = "channels"
internal const val DIRECT_MESSAGES = "direct_messages"
internal data class Channel(
    val id: String,
    val name: String,
    val type: String,
    val lastPost: Long,
    val unread: Boolean = false,
    val mentions: Int = 0,
    val teamId: String = "",
    val slug: String = "",
    val header: String = "",
    val purpose: String = "",
    // Only mentions mark the channel unread.
    val muted: Boolean = false,
    // A direct or group message the user closed, listed only while it has unread messages.
    val closed: Boolean = false,
    val favorite: Boolean = false,
    // Nothing more can be posted in an archived channel; its members can still read it.
    val archived: Boolean = false,
) {
    val isPrivate: Boolean get() = type == "P"
    val isDirect: Boolean get() = type == "D" || type == "G"
    val title: String get() = if (isDirect) name else "#$name"
}

/** A failed request: the HTTP [status], and the server's error [id] and [message] when it sent them. */
internal class HttpError(val status: Int, val id: String? = null, override val message: String? = null) : IOException(message)
internal class UnsupportedSignIn : IOException()
internal class FileTooLarge : IOException()
internal class FileUnavailable : IOException()

internal class MattermostApi {
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()
    private val mediaHttp = http.newBuilder().readTimeout(45, TimeUnit.SECONDS).build()
    // Other sites: no cookies or credentials, which OkHttp only sends when asked to.
    private val webHttp = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    // The server waits up to 30 seconds for a command's integration to answer.
    private val commandHttp = http.newBuilder().readTimeout(40, TimeUnit.SECONDS).build()
    // A push notification has only a few seconds to be shown before Android stops the app again.
    private val pushHttp = http.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
    private val json = "application/json; charset=utf-8".toMediaType()

    fun connect(address: ServerAddress): Server {
        val ping = JSONObject(request(address, "/system/ping"))
        if (ping.optString("status") != "OK") throw IOException()
        val config = JSONObject(request(address, "/config/client?format=old"))
        if (!config.optString("EnableSignUpWithOpenId").equals("true", ignoreCase = true)) {
            throw UnsupportedSignIn()
        }
        return Server(
            address,
            config.optString("SiteName").ifBlank { address.host },
            config.optString("EnableFileAttachments", "true").equals("true", ignoreCase = true),
            config.optLong("MaxFileSize", 50L * 1024 * 1024),
        )
    }

    /**
     * [session] with the file limits the server reports to signed-in users. The settings anyone can read before
     * signing in leave out the largest file size, so [connect] can only guess it.
     */
    fun withServerLimits(session: Session): Session {
        val config = JSONObject(request(session, "/config/client?format=old"))
        val server = session.server
        return Session(
            server.copy(
                attachments = if (config.has("EnableFileAttachments")) {
                    config.optString("EnableFileAttachments").equals("true", ignoreCase = true)
                } else server.attachments,
                maxFileSize = config.optLong("MaxFileSize", 0L).takeIf { it > 0 } ?: server.maxFileSize,
            ),
            session.token,
        )
    }

    /**
     * Whether sending a message that notifies the whole channel needs the user's confirmation, as in the web app: the
     * server asks for it and the channel has more than [NOTIFY_ALL_MEMBERS] members. Null when it doesn't.
     */
    fun pingGuard(session: Session, channelId: String): PingGuard? {
        val config = JSONObject(request(session, "/config/client?format=old"))
        if (!config.optString("EnableConfirmNotificationsToChannel").equals("true", ignoreCase = true)) return null
        val members = JSONObject(request(session, "/channels/${Uri.encode(channelId)}/stats")).optInt("member_count", 0)
        if (members <= NOTIFY_ALL_MEMBERS) return null
        val zones = JSONArray(request(session, "/channels/${Uri.encode(channelId)}/timezones"))
        return PingGuard(members, zones.length())
    }

    fun me(session: Session): Person = person(JSONObject(request(session, "/users/me")))

    fun teams(session: Session): List<Team> = JSONArray(request(session, "/users/me/teams")).objects { team ->
        Team(
            team.getString("id"),
            team.optString("display_name").ifBlank { team.getString("name") },
            team.getString("name"),
        )
    }.sortedBy { it.name.lowercase(Locale.ROOT) }

    /** The user's sidebar categories in [team], in their order: favourites, their own, channels and direct messages. */
    fun categories(session: Session, me: Person, team: Team): List<Category> {
        val path = "/users/${Uri.encode(me.id)}/teams/${Uri.encode(team.id)}/channels/categories"
        val response = JSONObject(request(session, path))
        val categories = response.optJSONArray("categories")?.objects { it }.orEmpty().associateBy { it.optString("id") }
        val order = response.optJSONArray("order")?.let { ids -> List(ids.length()) { ids.getString(it) } }
            ?: categories.keys.toList()
        return order.mapNotNull { categories[it] }.map { row ->
            Category(
                id = row.getString("id"),
                name = row.optString("display_name"),
                type = row.optString("type"),
                sorting = row.optString("sorting"),
                collapsed = row.optBoolean("collapsed"),
                channelIds = row.optJSONArray("channel_ids")?.let { ids -> List(ids.length()) { ids.getString(it) } }
                    .orEmpty(),
                json = row.toString(),
            )
        }
    }

    /** Collapses or expands [category] in the sidebar, here and in the web app. */
    fun setCollapsed(session: Session, me: Person, category: Category, collapsed: Boolean) {
        val row = JSONObject(category.json).put("collapsed", collapsed)
        val team = row.optString("team_id")
        request(session.server.address,
            "/users/${Uri.encode(me.id)}/teams/${Uri.encode(team)}/channels/categories/${Uri.encode(category.id)}",
            session.token, row.toString().toRequestBody(json), method = "PUT")
    }

    /** Saves [changed] categories with the order and members they now have; the server keeps favourites in step. */
    fun updateCategories(session: Session, me: Person, team: Team, changed: List<Category>) {
        if (changed.isEmpty()) return
        request(session.server.address,
            "/users/${Uri.encode(me.id)}/teams/${Uri.encode(team.id)}/channels/categories",
            session.token,
            JSONArray(changed.map {
                JSONObject(it.json).put("channel_ids", JSONArray(it.channelIds)).put("sorting", it.sorting)
            }).toString()
                .toRequestBody(json),
            method = "PUT")
    }

    /** Makes a category of the user's own named [name], with no conversations in it yet. */
    fun createCategory(session: Session, me: Person, team: Team, name: String) {
        request(session, "/users/${Uri.encode(me.id)}/teams/${Uri.encode(team.id)}/channels/categories", JSONObject()
            .put("user_id", me.id)
            .put("team_id", team.id)
            .put("display_name", name)
            .put("type", "custom")
            .put("channel_ids", JSONArray()))
    }

    fun channels(session: Session, team: Team?, me: Person, categories: List<Category> = emptyList()): List<Channel> {
        val prefix = if (team == null) "/users/me" else "/users/me/teams/${Uri.encode(team.id)}"
        val rows = try {
            JSONArray(request(session, "$prefix/channels")).objects { it }
        } catch (e: HttpError) {
            if (e.status == 404) return emptyList()
            throw e
        }
        val members = if (team == null || rows.isEmpty()) emptyMap() else {
            JSONArray(request(session, "$prefix/channels/members")).objects { it }
                .associateBy { it.getString("channel_id") }
        }
        val peerIds = rows.filter { it.optString("type") == "D" }
            .mapNotNull { peerId(it, me.id) }.toSet()
        val peers = users(session, peerIds)
        val closed = closedConversations(session)
        val favorites = categories.filter { it.type == FAVORITES }.flatMap { it.channelIds }.toSet()
        return rows.filter {
            it.optLong("delete_at") == 0L && it.optString("type") in setOf("O", "P", "D", "G") &&
                (team != null || it.optString("type") in setOf("D", "G"))
        }.map { row ->
            val id = row.getString("id")
            val channel = channel(row, peers[peerId(row, me.id)]).copy(favorite = id in favorites)
            val member = members[id] ?: return@map channel
            val muted = member.optJSONObject("notify_props")?.optString("mark_unread") == "mention"
            channel.copy(
                unread = !muted && row.optLong("total_msg_count_root") > member.optLong("msg_count_root"),
                mentions = member.optInt("mention_count_root"),
                muted = muted,
            )
        }.mapNotNull { channel ->
            val key = if (channel.type == "D") peerId(channel.slug, me.id) else channel.id
            when {
                !channel.isDirect || key !in closed -> channel
                channel.unread || channel.mentions > 0 -> channel.copy(closed = true)
                else -> null
            }
        }.sortedWith(channelOrder)
    }

    /** Adds [channel] to the user's favourites, or takes it out; the server moves it in the sidebar categories too. */
    fun setFavorite(session: Session, me: Person, channel: Channel, favorite: Boolean) {
        val preference = JSONObject().put("user_id", me.id).put("category", FAVORITE_CHANNEL).put("name", channel.id)
            .put("value", favorite.toString())
        request(session.server.address, "/users/${Uri.encode(me.id)}/preferences", session.token,
            JSONArray(listOf(preference)).toString().toRequestBody(json), method = "PUT")
    }

    /** Mutes [channel], so that only mentions mark it unread, as the web app does, or unmutes it. */
    fun setMuted(session: Session, me: Person, channel: Channel, muted: Boolean) =
        setChannelNotify(session, me, channel, mapOf("mark_unread" to if (muted) "mention" else "all"))

    /** Changes [changes] of what the user set for [channel]; the rest stays. */
    fun setChannelNotify(session: Session, me: Person, channel: Channel, changes: Map<String, String>) {
        val props = JSONObject(changes).put("channel_id", channel.id).put("user_id", me.id)
        request(session.server.address,
            "/channels/${Uri.encode(channel.id)}/members/${Uri.encode(me.id)}/notify_props", session.token,
            props.toString().toRequestBody(json), method = "PUT")
    }

    fun channelNotify(session: Session, channelId: String): Map<String, String> =
        strings(JSONObject(request(session, "/channels/${Uri.encode(channelId)}/members/me"))
            .optJSONObject("notify_props"))

    fun notifyPreferences(session: Session): NotifyPreferences {
        val user = JSONObject(request(session, "/users/me"))
        val config = JSONObject(request(session, "/config/client?format=old"))
        return NotifyPreferences(
            userId = user.getString("id"),
            username = user.getString("username"),
            firstName = user.optString("first_name"),
            props = strings(user.optJSONObject("notify_props")),
            emailOffered = config.optString("SendEmailNotifications") == "true",
        )
    }

    /** Saves all of [preferences]: what the map leaves out, the server forgets. */
    fun saveNotifyPreferences(session: Session, preferences: NotifyPreferences) {
        val patch = JSONObject().put("notify_props", JSONObject(preferences.props))
        request(session.server.address, "/users/${Uri.encode(preferences.userId)}/patch", session.token,
            patch.toString().toRequestBody(json), method = "PUT")
    }

    fun account(session: Session): Account {
        val user = JSONObject(request(session, "/users/me"))
        val status = JSONObject(request(session, "/users/me/status"))
        val config = JSONObject(request(session, "/config/client?format=old"))
        val recent = JSONArray(request(session, "/users/me/preferences")).objects { it }
            .firstOrNull { it.optString("category") == "custom_status" && it.optString("name") == "recent_custom_statuses" }
            ?.let { runCatching { JSONArray(it.optString("value")).objects(::ownStatus) }.getOrNull() }
        return Account(
            id = user.getString("id"),
            username = user.getString("username"),
            fullName = listOf(user.optString("first_name"), user.optString("last_name"))
                .filter { it.isNotBlank() }.joinToString(" "),
            email = user.optString("email"),
            nickname = user.optString("nickname"),
            position = user.optString("position"),
            status = status.optString("status").ifBlank { "offline" },
            dndUntil = status.optLong("dnd_end_time") * 1000,
            custom = runCatching { JSONObject(user.optJSONObject("props")?.optString("customStatus").orEmpty()) }
                .getOrNull()?.let(::ownStatus),
            recent = recent.orEmpty().filterNotNull(),
            nicknameShown = config.optString("TeammateNameDisplay") == "nickname_full_name",
            customOffered = config.optString("EnableCustomUserStatuses") == "true",
        )
    }

    private fun ownStatus(row: JSONObject): OwnStatus? {
        val emoji = row.optString("emoji")
        val text = row.optString("text")
        if (emoji.isBlank() && text.isBlank()) return null
        return OwnStatus(emoji, text, parseIsoTime(row.optString("expires_at")), row.optString("duration"))
    }

    /** Sets the user's status; Do not disturb lasts until [dndUntil], or until it is changed if that is 0. */
    fun setStatus(session: Session, userId: String, status: String, dndUntil: Long) {
        val body = JSONObject().put("user_id", userId).put("status", status)
        if (dndUntil > 0) body.put("dnd_end_time", dndUntil / 1000)
        request(session.server.address, "/users/${Uri.encode(userId)}/status", session.token,
            body.toString().toRequestBody(json), method = "PUT")
    }

    fun setCustomStatus(session: Session, status: OwnStatus) {
        val body = JSONObject().put("emoji", status.emoji).put("text", status.text).put("duration", status.duration)
        if (status.expires > 0) body.put("expires_at", isoTime(status.expires))
        request(session.server.address, "/users/me/status/custom", session.token,
            body.toString().toRequestBody(json), method = "PUT")
    }

    fun clearCustomStatus(session: Session) {
        request(session.server.address, "/users/me/status/custom", session.token, method = "DELETE")
    }

    fun saveProfile(session: Session, userId: String, nickname: String, position: String) {
        val patch = JSONObject().put("nickname", nickname).put("position", position)
        // The answer is the user as they are now, whose name the app shows from here on.
        person(JSONObject(request(session.server.address, "/users/${Uri.encode(userId)}/patch", session.token,
            patch.toString().toRequestBody(json), method = "PUT")))
    }

    private fun strings(props: JSONObject?): Map<String, String> =
        props?.keys()?.asSequence()?.associateWith { props.optString(it) }.orEmpty()

    /** The peers of closed direct messages and the ids of closed group messages. */
    private fun closedConversations(session: Session): Set<String> =
        JSONArray(request(session, "/users/me/preferences")).objects { it }.filter {
            it.optString("category") in setOf(DIRECT_SHOW, GROUP_SHOW) && it.optString("value") == "false"
        }.map { it.optString("name") }.toSet()

    /** Shows or hides a direct or group message in the channel list. */
    fun setConversationShown(session: Session, me: Person, channel: Channel, shown: Boolean) =
        setConversationShown(session, me, channel.type, channel.id, if (channel.type == "D") peerId(channel.slug, me.id) else null, shown)

    /** Like the other overload, for a direct message with [peer] or the group message [channelId]. */
    fun setConversationShown(session: Session, me: Person, type: String, channelId: String, peer: String?, shown: Boolean) {
        val (category, name) = if (type == "D") DIRECT_SHOW to checkNotNull(peer) else GROUP_SHOW to channelId
        val preference = JSONObject().put("user_id", me.id).put("category", category).put("name", name)
            .put("value", shown.toString())
        request(session.server.address, "/users/${Uri.encode(me.id)}/preferences", session.token,
            JSONArray(listOf(preference)).toString().toRequestBody(json), method = "PUT")
    }

    /** The team's public channels, joined or not. */
    fun publicChannels(session: Session, teamId: String): List<Channel> {
        val rows = mutableListOf<JSONObject>()
        for (page in 0 until 10) {
            val batch = JSONArray(request(session, "/teams/${Uri.encode(teamId)}/channels?page=$page&per_page=200"))
                .objects { it }
            rows += batch
            if (batch.size < 200) break
        }
        return rows.filter { it.optLong("delete_at") == 0L }.map { channel(it, null) }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    /** The team's public channels that [term] matches, whether the user is in them or not. */
    fun searchPublicChannels(session: Session, teamId: String, term: String): List<Channel> =
        JSONArray(request(session, "/teams/${Uri.encode(teamId)}/channels/search", JSONObject().put("term", term)))
            .objects { it }.filter { it.optLong("delete_at") == 0L }.map { channel(it, null) }

    /** The channels in the team that were archived while the user was in them, which they can still read. */
    fun archivedChannels(session: Session, teamId: String): List<Channel> {
        val rows = JSONArray(request(session, "/users/me/teams/${Uri.encode(teamId)}/channels?include_deleted=true"))
            .objects { it }
        return rows.filter { it.optLong("delete_at") != 0L }.map { channel(it, null) }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    /** The channel's members by name, up to a thousand. */
    fun members(session: Session, channel: Channel): List<Person> {
        val people = mutableListOf<Person>()
        for (page in 0 until 5) {
            val batch = JSONArray(request(session,
                "/users?in_channel=${Uri.encode(channel.id)}&page=$page&per_page=200&active=true")).objects(::person)
            people += batch
            if (batch.size < 200) break
        }
        return people.sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    /** The channel's pinned messages, newest first. */
    fun pinned(session: Session, channel: Channel): List<Post> =
        parsePosts(session, JSONObject(request(session, "/channels/${Uri.encode(channel.id)}/pinned")))
            .map { it.second }.sortedByDescending { it.created }

    fun pin(session: Session, post: Post, pinned: Boolean) {
        request(session, "/posts/${Uri.encode(post.id)}/${if (pinned) "pin" else "unpin"}", ByteArray(0).toRequestBody())
    }

    fun join(session: Session, me: Person, channel: Channel) {
        request(session, "/channels/${Uri.encode(channel.id)}/members", JSONObject().put("user_id", me.id))
    }

    fun leave(session: Session, me: Person, channel: Channel) {
        request(session.server.address, "/channels/${Uri.encode(channel.id)}/members/${Uri.encode(me.id)}",
            session.token, method = "DELETE")
    }

    fun searchUsers(session: Session, query: String): List<Person> =
        JSONArray(request(session, "/users/search", JSONObject().put("term", query).put("limit", 20)))
            .objects(::person)

    fun direct(session: Session, me: Person, peer: Person): Channel {
        val body = JSONArray(listOf(me.id, peer.id)).toString().toRequestBody(json)
        val channel = channel(JSONObject(request(session, "/channels/direct", body)), peer)
        setConversationShown(session, me, channel, true)
        return channel
    }

    fun posts(
        session: Session,
        channel: Channel,
        before: String? = null,
        after: String? = null,
        perPage: Int = 50,
    ): TimelinePage {
        val cursor = before?.let { "&before=${Uri.encode(it)}" } ?: after?.let { "&after=${Uri.encode(it)}" }.orEmpty()
        val response = JSONObject(request(session,
            "/channels/${Uri.encode(channel.id)}/posts?per_page=$perPage&collapsedThreads=true$cursor"))
        val roots = parsePosts(session, response).filter { it.first.isBlank() }.map { it.second }
        if (after != null) {
            // The newest post of the page continues the window, even if it was deleted and filtered out.
            val newest = response.getJSONArray("order").let { if (it.length() == 0) null else it.getString(0) }
            return TimelinePage(roots, newer = newest?.takeIf { response.optString("next_post_id").isNotBlank() })
        }
        return TimelinePage(
            roots,
            roots.lastOrNull()?.id?.takeIf { it != before && response.optString("prev_post_id").isNotBlank() },
        )
    }

    /** Loads the channel's root posts around [postId], which must be a root post of [channel]. */
    fun around(session: Session, channel: Channel, postId: String): TimelinePage {
        val focus = post(session, postId)
        val older = posts(session, channel, before = postId, perPage = 30)
        val newer = posts(session, channel, after = postId, perPage = 30)
        return TimelinePage(newer.posts + focus + older.posts, older.older, newer.newer)
    }

    fun post(session: Session, id: String): Post {
        val row = JSONObject(request(session, "/posts/${Uri.encode(id)}"))
        if (row.optLong("delete_at") != 0L) throw HttpError(404)
        val author = users(session, setOfNotNull(row.optString("user_id").takeIf(String::isNotBlank)))
        loadQuotes(session, listOf(row))
        return post(row, author[row.optString("user_id")]?.name.orEmpty(), files(row))
    }

    /**
     * Searches the messages of [teamId]'s channels and the user's direct messages. The server only
     * returns posts from channels the user is a member of.
     */
    fun searchPosts(
        session: Session,
        teamId: String,
        terms: String,
        page: Int,
        me: Person,
        known: Map<String, Channel>,
    ): SearchPage {
        val perPage = 20
        val payload = JSONObject()
            .put("terms", terms)
            .put("is_or_search", false)
            .put("time_zone_offset", java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000)
            .put("include_deleted_channels", false)
            .put("page", page)
            .put("per_page", perPage)
        val response = JSONObject(request(session, "/teams/${Uri.encode(teamId)}/posts/search", payload))
        val count = response.getJSONArray("order").length()
        val posts = parsePosts(session, response).map { it.second }
        val channels = known.toMutableMap()
        for (id in posts.map { it.channelId }.toSet() - known.keys) {
            try {
                channels[id] = channel(session, id, me)
            } catch (e: HttpError) {
                if (e.status != 403 && e.status != 404) throw e
            }
        }
        val results = posts.mapNotNull { post -> channels[post.channelId]?.let { SearchResult(it, post) } }
        return SearchPage(results, count >= perPage)
    }

    fun channel(session: Session, id: String, me: Person): Channel {
        val row = JSONObject(request(session, "/channels/${Uri.encode(id)}"))
        val peer = peerId(row, me.id)
        return channel(row, peer?.let { users(session, setOf(it))[it] })
    }

    /** The channel [name] in the team [team], both by their URL names. */
    fun channelByName(session: Session, team: String, name: String, me: Person): Channel {
        val row = JSONObject(request(session, "/teams/name/${Uri.encode(team)}/channels/name/${Uri.encode(name)}"))
        val peer = peerId(row, me.id)
        return channel(row, peer?.let { users(session, setOf(it))[it] })
    }

    fun user(session: Session, username: String): Person =
        person(JSONObject(request(session, "/users/username/${Uri.encode(username)}")))

    /** [id]'s profile card details. Their status is optional: the card is still useful without it. */
    fun profile(session: Session, id: String): Profile {
        val row = JSONObject(request(session, "/users/${Uri.encode(id)}"))
        val status = runCatching { JSONObject(request(session, "/users/${Uri.encode(id)}/status")).optString("status") }
            .getOrNull()?.takeIf { it.isNotBlank() }
        val zone = row.optJSONObject("timezone")?.let { timezone ->
            val automatic = timezone.optString("useAutomaticTimezone") == "true"
            timezone.optString(if (automatic) "automaticTimezone" else "manualTimezone")
        }?.takeIf { it in TimeZone.getAvailableIDs() }
        val custom = runCatching {
            val data = JSONObject(row.optJSONObject("props")?.optString("customStatus").orEmpty())
            val expires = parseIsoTime(data.optString("expires_at"))
            val text = data.optString("text")
            val emoji = data.optString("emoji")
            if ((text.isBlank() && emoji.isBlank()) || (expires != 0L && expires < System.currentTimeMillis())) null
            else CustomStatus(emoji, text)
        }.getOrNull()
        return Profile(
            person = person(row),
            fullName = listOf(row.optString("first_name"), row.optString("last_name"))
                .filter { it.isNotBlank() }.joinToString(" "),
            nickname = row.optString("nickname"),
            position = row.optString("position"),
            email = row.optString("email"),
            timezone = zone,
            status = status,
            customStatus = custom,
            bot = row.optBoolean("is_bot"),
            deactivated = row.optLong("delete_at") > 0,
        )
    }

    /** Users for `@` autocomplete: channel members first, then team members outside the channel. */
    fun autocompleteUsers(
        session: Session,
        teamId: String,
        channelId: String,
        prefix: String,
    ): Pair<List<Person>, List<Person>> {
        val path = "/users/autocomplete?in_team=${Uri.encode(teamId)}&in_channel=${Uri.encode(channelId)}" +
            "&name=${Uri.encode(prefix)}&limit=25"
        val response = JSONObject(request(session, path))
        return response.optJSONArray("users")?.objects(::person).orEmpty() to
            response.optJSONArray("out_of_channel")?.objects(::person).orEmpty()
    }

    /**
     * Whether the user may notify a whole channel with @here, @channel and @all. Like the web app, this
     * checks the permission across the user's system, team and channel roles, which include the roles
     * of any team or channel scheme.
     */
    fun channelMentionsAllowed(session: Session, teamId: String, channel: Channel): Boolean {
        val roles = listOf(
            "/users/me",
            "/teams/${Uri.encode(teamId)}/members/me",
            "/channels/${Uri.encode(channel.id)}/members/me",
        ).flatMap { JSONObject(request(session, it)).optString("roles").split(' ') }
            .filter { it.isNotBlank() }.distinct()
        if (roles.isEmpty()) return false
        val body = JSONArray(roles).toString().toRequestBody(json)
        return JSONArray(request(session, "/roles/names", body)).objects { role ->
            val permissions = role.optJSONArray("permissions") ?: JSONArray()
            List(permissions.length()) { permissions.optString(it) }
        }.any { "use_channel_mentions" in it }
    }

    fun thread(session: Session, root: Post): TimelinePage {
        val response = JSONObject(request(session, "/posts/${Uri.encode(root.id)}/thread?collapsedThreads=true"))
        return TimelinePage(parsePosts(session, response).map { it.second })
    }

    fun followedThreads(session: Session, teamId: String, before: String?, unreadOnly: Boolean = false): ThreadInbox {
        val first = threadsPage(session, teamId, before, unreadOnly)
        var threads = first.threads
        if (unreadOnly && before == null) {
            // The server's unread list leaves out a thread that is unread only for a mention, which the app counts
            // and lists as unread. Those are found among all threads, newest first, until the server's count of
            // mentions is accounted for.
            var missing = first.mentions - threads.sumOf { it.unreadMentions }
            var cursor: String? = null
            var scanned = 0
            while (missing > 0 && scanned++ < MENTION_SCAN_PAGES) {
                val page = threadsPage(session, teamId, cursor, false)
                val known = threads.map { it.root.id }.toSet()
                val found = page.threads.filter { it.unread && it.root.id !in known }
                threads = threads + found
                missing -= found.sumOf { it.unreadMentions }
                cursor = page.next ?: break
            }
            threads = threads.sortedByDescending { it.lastReplyAt }
        }
        // The server's count leaves out a thread that is unread only for a mention, which the list still shows as
        // unread. Of those, the ones in this page are counted, and one if the server counts a mention anywhere else.
        // Those it counts have a reply after the last view.
        val mentionOnly = threads.count { it.unread && it.lastViewedAt >= it.lastReplyAt }
        val unread = first.unread + mentionOnly
        return ThreadInbox(threads, first.next, if (unread == 0 && first.mentions > 0) 1 else unread, first.mentions, unreadOnly = unreadOnly)
    }

    private class ThreadsPage(val threads: List<FollowedThread>, val next: String?, val unread: Int, val mentions: Int)

    private fun threadsPage(session: Session, teamId: String, before: String?, unreadOnly: Boolean): ThreadsPage {
        val cursor = before?.let { "&before=${Uri.encode(it)}" }.orEmpty() + if (unreadOnly) "&unread=true" else ""
        val path = "/users/me/teams/${Uri.encode(teamId)}/threads?per_page=30$cursor"
        val response = JSONObject(request(session, path))
        val rows = response.optJSONArray("threads")?.objects { it }.orEmpty()
        val active = rows.filter { it.optLong("delete_at") == 0L && it.optJSONObject("post") != null }
        val authors = users(session, active.map { it.getJSONObject("post").optString("user_id") }
            .filter { it.isNotBlank() }.toSet())
        val threads = active.map { row ->
            val root = row.getJSONObject("post")
            FollowedThread(
                channelId = root.getString("channel_id"),
                root = post(root, authors[root.optString("user_id")]?.name.orEmpty(), files(root))
                    .copy(following = true, replies = row.optInt("reply_count")),
                lastReplyAt = row.optLong("last_reply_at"),
                lastViewedAt = row.optLong("last_viewed_at"),
                unreadReplies = row.optInt("unread_replies"),
                unreadMentions = row.optInt("unread_mentions"),
            )
        }
        val next = rows.lastOrNull()?.optString("id")?.takeIf { rows.size >= 30 && it.isNotBlank() && it != before }
        return ThreadsPage(threads, next, response.optInt("total_unread_threads"), response.optInt("total_unread_mentions"))
    }

    /** Marks every followed thread in the team read. */
    fun markAllThreadsRead(session: Session, teamId: String) {
        val path = "/users/me/teams/${Uri.encode(teamId)}/threads/read"
        request(session.server.address, path, session.token, body = ByteArray(0).toRequestBody(), method = "PUT")
    }

    /** When the user last read the followed thread, if the server counts it unread: replies or mentions since. */
    fun unreadThreadSince(session: Session, teamId: String, rootId: String): Long? {
        val path = "/users/me/teams/${Uri.encode(teamId)}/threads/${Uri.encode(rootId)}"
        val thread = JSONObject(request(session, path))
        return thread.optLong("last_viewed_at").takeIf { thread.optInt("unread_replies") > 0 || thread.optInt("unread_mentions") > 0 }
    }

    /**
     * Marks the followed thread read as of [timestamp], the time of the newest reply seen. The server still counts a
     * mention made at exactly that time, which leaves the thread unread on other devices, so it is read from just after.
     */
    fun markThreadViewed(session: Session, teamId: String, rootId: String, timestamp: Long) {
        val path = "/users/me/teams/${Uri.encode(teamId)}/threads/${Uri.encode(rootId)}/read/${timestamp + 1}"
        request(session.server.address, path, session.token, body = ByteArray(0).toRequestBody(), method = "PUT")
    }

    fun followThread(session: Session, teamId: String, rootId: String, follow: Boolean) {
        val path = "/users/me/teams/${Uri.encode(teamId)}/threads/${Uri.encode(rootId)}/following"
        val body = if (follow) ByteArray(0).toRequestBody() else null
        request(session.server.address, path, session.token, body = body, method = if (follow) "PUT" else "DELETE")
    }

    fun markViewed(session: Session, channel: Channel) {
        request(session, "/channels/members/me/view",
            JSONObject().put("channel_id", channel.id).put("collapsed_threads_supported", true))
    }

    /**
     * Loads the channel's root posts around the user's last-read point. Also returns when the user last
     * viewed the channel: later posts are unread.
     */
    fun unread(session: Session, channel: Channel, me: Person): Pair<TimelinePage, Long> {
        val member = JSONObject(request(session, "/channels/${Uri.encode(channel.id)}/members/me"))
        val response = JSONObject(request(session, "/users/${Uri.encode(me.id)}/channels/${Uri.encode(channel.id)}" +
            "/posts/unread?limit_before=30&limit_after=50&collapsedThreads=true"))
        val roots = parsePosts(session, response).filter { it.first.isBlank() }.map { it.second }
        val order = response.getJSONArray("order")
        // As in posts(): the newest post continues the window, even if it was filtered out.
        val newest = if (order.length() == 0) null else order.getString(0)
        val page = TimelinePage(
            roots,
            older = roots.lastOrNull()?.id?.takeIf { response.optString("prev_post_id").isNotBlank() },
            newer = newest?.takeIf { response.optString("next_post_id").isNotBlank() },
        )
        return page to member.optLong("last_viewed_at")
    }

    /** Marks the channel unread from [postId] on, as if the user had last read the post before it. */
    fun markUnread(session: Session, me: Person, postId: String) {
        request(session, "/users/${Uri.encode(me.id)}/posts/${Uri.encode(postId)}/set_unread",
            JSONObject().put("collapsed_threads_supported", true))
    }

    /** Marks the followed thread unread from the reply [postId] on. */
    fun markThreadUnread(session: Session, teamId: String, rootId: String, postId: String) {
        val path = "/users/me/teams/${Uri.encode(teamId)}/threads/${Uri.encode(rootId)}/set_unread/${Uri.encode(postId)}"
        request(session.server.address, path, session.token, body = ByteArray(0).toRequestBody())
    }

    /**
     * Sends [draft]. [quote] is the message it answers: the draft then ends in a link to it, which the server shows
     * as a quote of it, and the post says which message that is, for when the server doesn't show one.
     */
    fun send(session: Session, target: ChatTarget, draft: Draft, me: Person, quote: QuoteLink? = null): Post {
        val payload = JSONObject()
            .put("channel_id", target.channel.id)
            .put("root_id", target.root?.id.orEmpty())
            .put("message", withQuoteLink(draft.message, quote?.url))
            .put("file_ids", JSONArray(draft.files.map { checkNotNull(it.uploaded).id }))
            .put("pending_post_id", "${me.id}:${draft.pendingId}")
        if (quote != null) payload.put("props", JSONObject().put(QUOTE_PROP, quote.postId))
        val result = JSONObject(request(session, "/posts", payload))
        loadQuotes(session, listOf(result))
        return post(result, me.name, draft.files.mapNotNull { it.uploaded })
    }

    /** Runs the slash command [command] in [target]; returns where the server wants the app to go, if anywhere. */
    fun command(session: Session, target: ChatTarget, teamId: String, command: String): String? {
        val payload = JSONObject()
            .put("channel_id", target.channel.id)
            .put("team_id", teamId)
            .put("root_id", target.root?.id.orEmpty())
            .put("parent_id", target.root?.id.orEmpty())
            .put("command", command)
        val result = JSONObject(request(session, "/commands/execute", payload.toString().toRequestBody(json), commandHttp))
        return result.optString("goto_location").takeIf { it.isNotBlank() }
    }

    /** Commands, or their parts, that complete [input], including the plugins' commands. */
    fun commandSuggestions(session: Session, teamId: String, channelId: String, rootId: String, input: String) =
        JSONArray(request(session, "/teams/${Uri.encode(teamId)}/commands/autocomplete_suggestions?user_input=" +
            "${Uri.encode(input)}&channel_id=${Uri.encode(channelId)}&root_id=${Uri.encode(rootId)}")).objects {
            CommandOption(
                complete = it.optString("Complete"),
                label = it.optString("Suggestion").ifBlank { it.optString("Complete") },
                hint = it.optString("Hint"),
                description = it.optString("Description"),
            )
        }.filter { it.complete.isNotBlank() }

    /** Presses [action] on [postId], or picks [option] from it if it is a menu. The integration answers by itself. */
    fun postAction(session: Session, postId: String, action: CardAction, option: String?) {
        val payload = JSONObject().put("cookie", action.cookie)
        if (option != null) payload.put("selected_option", option)
        request(session, "/posts/${Uri.encode(postId)}/actions/${Uri.encode(action.id)}",
            payload.toString().toRequestBody(json), commandHttp)
    }

    /** A post that only this user sees, sent over the websocket. */
    fun ephemeralPost(session: Session, row: JSONObject): Post {
        val userId = row.optString("user_id")
        val author = if (row.optString("type") == "system_ephemeral" || userId.isBlank()) null
        else runCatching { users(session, setOf(userId))[userId]?.name }.getOrNull()
        return post(row, author ?: "System", emptyList()).copy(system = false, ephemeral = true)
    }

    fun person(session: Session, id: String): Person = person(JSONObject(request(session, "/users/${Uri.encode(id)}")))

    /** The person called [username], or an [HttpError] with status 404 if there is none. */
    fun personByUsername(session: Session, username: String): Person =
        person(JSONObject(request(session, "/users/username/${Uri.encode(username)}")))

    fun edit(session: Session, post: Post, message: String): Post {
        val body = JSONObject().put("message", message).toString().toRequestBody(json)
        val response = request(session.server.address, "/posts/${Uri.encode(post.id)}/patch",
            token = session.token, body = body, method = "PUT")
        val row = JSONObject(response)
        loadQuotes(session, listOf(row))
        return post(row, post.author, post.files)
    }

    fun delete(session: Session, post: Post) {
        request(session.server.address, "/posts/${Uri.encode(post.id)}", token = session.token, method = "DELETE")
    }

    fun react(session: Session, me: Person, post: Post, emoji: String, remove: Boolean) {
        if (remove) {
            val path = "/users/me/posts/${Uri.encode(post.id)}/reactions/${Uri.encode(emoji)}"
            request(session.server.address, path, token = session.token, method = "DELETE")
        } else {
            request(session, "/reactions", JSONObject().put("user_id", me.id)
                .put("post_id", post.id).put("emoji_name", emoji))
        }
    }

    fun upload(
        session: Session,
        channel: Channel,
        file: Attachment,
        resolver: ContentResolver,
        // How many of the file's bytes have gone out so far, from the thread that sends them.
        onProgress: (sent: Long) -> Unit = {},
    ): FileInfo {
        val limit = session.server.maxFileSize
        if (file.size > limit) throw FileTooLarge()
        val path = "/files?channel_id=${Uri.encode(channel.id)}&filename=${Uri.encode(file.name)}"
        val body = object : RequestBody() {
            override fun contentType(): MediaType = "application/octet-stream".toMediaType()
            override fun contentLength(): Long = file.size
            override fun isOneShot(): Boolean = true
            override fun writeTo(sink: BufferedSink) {
                val input = resolver.openInputStream(file.uri) ?: throw FileUnavailable()
                input.source().use { source ->
                    val buffer = okio.Buffer()
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer, 64L * 1024)
                        if (count < 0) break
                        total += count
                        if (total > limit) throw FileTooLarge()
                        sink.write(buffer, count)
                        onProgress(total)
                    }
                }
            }
        }
        val result = JSONObject(request(session, path, body, mediaHttp))
        return file(result.getJSONArray("file_infos").getJSONObject(0))
    }

    fun fileUrl(session: Session, file: FileInfo, suffix: String = ""): String =
        "${session.server.address.url}/api/v4/files/${Uri.encode(file.id)}$suffix"

    /** The server's custom emojis, or none if it doesn't allow them. */
    fun customEmoji(session: Session): List<CustomEmoji> {
        val emojis = mutableListOf<CustomEmoji>()
        try {
            for (page in 0 until 25) {
                val batch = JSONArray(request(session, "/emoji?page=$page&per_page=200&sort=name")).objects {
                    CustomEmoji(it.getString("id"), it.getString("name"))
                }
                emojis += batch
                if (batch.size < 200) break
            }
        } catch (e: HttpError) {
            if (e.status != 501) throw e // Custom emojis are off.
        }
        return emojis
    }

    // When each user seen so far last changed their profile picture; 0 if they never set one.
    private val pictures = ConcurrentHashMap<String, Long>()
    /** The names that people were last seen under, by user id. */
    private val names = ConcurrentHashMap<String, String>()

    /** When [userId] last changed their profile picture: 0 if they have none, null for a user not seen yet. */
    fun pictureVersion(userId: String): Long? = pictures[userId]

    /** Takes the versions of pictures kept from an earlier run for the people not seen yet in this one. */
    fun rememberPictures(versions: Map<String, Long>) {
        versions.forEach { (id, version) -> pictures.putIfAbsent(id, version) }
    }

    fun userImage(session: Session, userId: String, version: Long): ByteArray {
        val request = Request.Builder()
            .url("${session.server.address.url}/api/v4/users/${Uri.encode(userId)}/image?_=$version")
            .header("Authorization", "Bearer ${session.token}").build()
        return mediaHttp.newCall(request).execute().use {
            if (!it.isSuccessful) throw HttpError(it.code)
            val body = it.body ?: throw IOException()
            if (body.contentLength() > 2 * 1024 * 1024) throw FileTooLarge()
            body.bytes()
        }
    }

    fun emojiImage(session: Session, emoji: CustomEmoji): ByteArray {
        val request = Request.Builder().url("${session.server.address.url}/api/v4/emoji/${Uri.encode(emoji.id)}/image")
            .header("Authorization", "Bearer ${session.token}").build()
        return mediaHttp.newCall(request).execute().use {
            if (!it.isSuccessful) throw HttpError(it.code)
            val body = it.body ?: throw IOException()
            if (body.contentLength() > 1024 * 1024) throw FileTooLarge()
            body.bytes()
        }
    }

    /** The user's recently used emojis with how often they used each, least used first as Mattermost keeps them. */
    fun recentEmoji(session: Session, me: Person): List<Pair<String, Int>> {
        val value = try {
            JSONObject(request(session, "/users/me/preferences/$RECENT_EMOJI/name/${Uri.encode(me.id)}")).optString("value")
        } catch (e: HttpError) {
            if (e.status == 404) return emptyList()
            throw e
        }
        val list = runCatching { JSONArray(value) }.getOrNull() ?: return emptyList()
        return List(list.length()) { list.optJSONObject(it) }.mapNotNull { entry ->
            entry?.optString("name")?.takeIf { it.isNotBlank() }?.let { it to entry.optInt("usageCount", 1) }
        }
    }

    fun saveRecentEmoji(session: Session, me: Person, recent: List<Pair<String, Int>>) {
        val value = JSONArray(recent.map { (name, count) -> JSONObject().put("name", name).put("usageCount", count) })
        val preference = JSONObject().put("user_id", me.id).put("category", RECENT_EMOJI).put("name", me.id)
            .put("value", value.toString())
        request(session.server.address, "/users/${Uri.encode(me.id)}/preferences", session.token,
            JSONArray(listOf(preference)).toString().toRequestBody(json), method = "PUT")
    }

    /** Calls for the server's files and its image proxy, signed in. */
    fun mediaCalls(session: Session): Call.Factory = object : Call.Factory {
        override fun newCall(request: Request): Call {
            check(serverMedia(session, request.url))
            return mediaHttp.newCall(request.newBuilder().header("Authorization", "Bearer ${session.token}").build())
        }
    }

    /**
     * Calls for the pictures messages show: through the server if it proxies them, otherwise straight to the site
     * they are on, without anything that identifies the user to it.
     */
    fun imageCalls(session: Session): Call.Factory {
        val signedIn = mediaCalls(session)
        return Call.Factory { request ->
            if (serverMedia(session, request.url)) signedIn.newCall(request) else webHttp.newCall(request)
        }
    }

    private fun HttpUrl.isOnServer(session: Session): Boolean {
        val server = session.server.address.url.toHttpUrl()
        return scheme == server.scheme && host == server.host && port == server.port
    }

    private fun serverMedia(session: Session, url: HttpUrl): Boolean {
        val api = session.server.address.url.toHttpUrl().encodedPath.trimEnd('/') + "/api/v4/"
        return url.isOnServer(session) &&
            (url.encodedPath.startsWith(api + "files/") || url.encodedPath == api + "image")
    }

    fun live(session: Session) = callbackFlow {
        val socket = http.newWebSocket(
            Request.Builder().url("${session.server.address.url}/api/v4/websocket")
                .header("Authorization", "Bearer ${session.token}").build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val message = runCatching { JSONObject(text) }.getOrNull() ?: return
                    val event = message.optString("event")
                    val channel = message.optJSONObject("broadcast")?.optString("channel_id")
                        ?.takeIf { it.isNotBlank() }
                    val data = message.optJSONObject("data")
                    if (event.startsWith(CALLS_EVENT_PREFIX)) {
                        trySend(LiveEvent.Call(event.removePrefix(CALLS_EVENT_PREFIX), channel.orEmpty(), data ?: JSONObject()))
                        return
                    }
                    when (event) {
                        "hello" -> trySend(LiveEvent.Connected)
                        "posted" -> trySend(posted(data) ?: LiveEvent.Changed(channel, true))
                        "post_edited" -> trySend(LiveEvent.PostChanged(postIn(data), false,
                            LiveEvent.Changed(channel, false, reconcile = true)))
                        "post_deleted" -> trySend(LiveEvent.PostChanged(postIn(data), true,
                            LiveEvent.Changed(channel, true, reconcile = true)))
                        "open_dialog" -> trySend(LiveEvent.DialogOpened)
                        "emoji_added" -> data?.optString("emoji")
                            ?.let { runCatching { JSONObject(it) }.getOrNull() }
                            ?.let { trySend(LiveEvent.EmojiAdded(CustomEmoji(it.optString("id"), it.optString("name")))) }
                        "reaction_added", "reaction_removed" -> trySend(LiveEvent.Changed(channel, false))
                        "ephemeral_message" -> data?.optString("post")
                            ?.let { runCatching { JSONObject(it) }.getOrNull() }
                            ?.let { trySend(LiveEvent.Ephemeral(it)) }
                        "channel_viewed" -> data?.optString("channel_id")?.takeIf { it.isNotBlank() }
                            ?.let { trySend(LiveEvent.Viewed(it)) }
                        "thread_updated", "thread_read_changed", "thread_follow_changed" -> {
                            val root = message.optJSONObject("data")?.optString("thread_id")
                            trySend(LiveEvent.ThreadChanged(root?.takeIf(String::isNotBlank)))
                        }
                        "multiple_channels_viewed", "channel_created",
                        "channel_updated", "channel_deleted", "direct_added", "group_added",
                        "user_added", "user_removed", "added_to_team", "leave_team",
                        "channel_member_updated", "sidebar_category_updated", "sidebar_category_created",
                        "sidebar_category_deleted", "sidebar_category_order_updated" ->
                            trySend(LiveEvent.Changed(null, true))
                        // Recent emojis are preferences too, and change with every reaction.
                        "preferences_changed", "preferences_deleted" -> {
                            val changed = runCatching { JSONArray(data?.optString("preferences")) }.getOrNull()
                            val categories = changed?.objects { it.optString("category") }.orEmpty()
                            if (categories.any { it in setOf(FAVORITE_CHANNEL, DIRECT_SHOW, GROUP_SHOW) }) {
                                trySend(LiveEvent.Changed(null, true))
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    trySend(LiveEvent.Failure(response?.code))
                    close()
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    trySend(LiveEvent.Failure(null))
                    close()
                }
            },
        )
        awaitClose { socket.cancel() }
    }

    private fun postIn(data: JSONObject?): JSONObject? =
        data?.optString("post")?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun posted(data: JSONObject?): LiveEvent.Posted? {
        val post = postIn(data) ?: return null
        // The server names the user here, or nobody, as it sends each their own copy of the event.
        fun users(field: String): Set<String> = data?.optString(field)?.takeIf { it.isNotBlank() }
            ?.let { runCatching { JSONArray(it) }.getOrNull() }
            ?.let { list -> List(list.length()) { list.optString(it) }.toSet() }.orEmpty()
        return LiveEvent.Posted(
            channelId = post.optString("channel_id").takeIf { it.isNotBlank() } ?: return null,
            channelType = data?.optString("channel_type").orEmpty(),
            rootId = post.optString("root_id"),
            senderId = post.optString("user_id"),
            created = post.optLong("create_at"),
            mentions = users("mentions"),
            followers = users("followers"),
            id = post.optString("id"),
            message = post.optString("message"),
            system = post.optString("type").startsWith("system_"),
            call = post.optString("type") == "custom_calls",
            webhook = post.optJSONObject("props")?.optString("from_webhook") == "true",
            senderName = data?.optString("sender_name").orEmpty().removePrefix("@"),
            channelName = data?.optString("channel_display_name").orEmpty().removePrefix("@"),
            teamId = data?.optString("team_id").orEmpty(),
        )
    }

    /** The settings that say what to notify the user of in [channelId], as they are now. */
    fun notifySettings(session: Session, channelId: String): NotifySettings {
        val user = JSONObject(request(session, "/users/me")).optJSONObject("notify_props")
        val channel = JSONObject(request(session, "/channels/${Uri.encode(channelId)}/members/me"))
            .optJSONObject("notify_props")
        val status = JSONObject(request(session, "/users/me/status")).optString("status")
        return NotifySettings(
            push = user?.optString("push").orEmpty(),
            threads = user?.optString("push_threads").orEmpty(),
            channelPush = channel?.optString("push").orEmpty(),
            channelThreads = channel?.optString("push_threads").orEmpty(),
            muted = channel?.optString("mark_unread") == "mention",
            busy = status == "dnd" || status == "ooo",
        )
    }

    /** A request to the Calls plugin, whose routes are under the server's own, not under /api/v4. */
    fun calls(session: Session, path: String, body: JSONObject? = null, post: Boolean = body != null): String {
        val request = Request.Builder().url("${session.server.address.url}/plugins/$CALLS_PLUGIN$path")
            .header("Accept", "application/json")
            .header("Authorization", "Bearer ${session.token}")
            .method(if (post) "POST" else "GET", if (post) (body?.toString() ?: "{}").toRequestBody(json) else null)
            .build()
        return http.newCall(request).execute().use {
            if (!it.isSuccessful) throw httpError(it.code, it.body?.string())
            it.body?.string().orEmpty()
        }
    }

    /**
     * The websocket that carries a call's signalling. It is its own connection, not the one that brings the
     * messages: the plugin answers on the connection that asked to join, and the live connection closes when the
     * app is in the background, which a call survives.
     */
    fun callSocket(session: Session, connectionId: String, sequence: Long, listener: WebSocketListener): WebSocket =
        http.newWebSocket(
            Request.Builder()
                .url("${session.server.address.url}/api/v4/websocket?calls=true&connection_id=$connectionId&sequence_number=$sequence")
                .header("Authorization", "Bearer ${session.token}").build(),
            listener,
        )

    /** Tells the server which device this session's push notifications go to, and whether Android lets it show them. */
    fun attachDevice(session: Session, deviceId: String, disabled: Boolean, version: String) {
        val payload = JSONObject()
            .put("device_id", deviceId)
            .put("device_notification_disabled", disabled.toString())
            .put("mobile_version", version)
        request(session.server.address, "/users/sessions/device", session.token,
            payload.toString().toRequestBody(json), method = "PUT")
    }

    /** The public key with which the server signs its push notifications, if it does. */
    fun signingKey(session: Session): String? =
        JSONObject(request(session, "/config/client?format=old")).optString("AsymmetricSigningPublicKey").ifBlank { null }

    /**
     * Tells the server that [push] arrived, as every Mattermost app does. For a notification that carries only ids,
     * the server answers with what it is about; for any other the answer is empty.
     */
    fun acknowledge(session: Session, push: PushMessage): Map<String, String> {
        val payload = JSONObject()
            .put("id", push.ackId)
            .put("received_at", System.currentTimeMillis())
            .put("platform", "android")
            .put("type", push.type)
            .put("post_id", push.postId)
            .put("is_id_loaded", push.idLoaded)
        val answer = request(session, "/notifications/ack", payload.toString().toRequestBody(json), pushHttp)
        val row = runCatching { JSONObject(answer) }.getOrNull() ?: return emptyMap()
        return row.keys().asSequence().filter { row.opt(it) is String }.associateWith { row.getString(it) }
    }

    /** Posts [message] to the channel, or as a reply in the thread [rootId] if it names one. */
    fun reply(session: Session, channelId: String, rootId: String, message: String) {
        val payload = JSONObject().put("channel_id", channelId).put("root_id", rootId).put("message", message)
        request(session, "/posts?set_online=false", payload.toString().toRequestBody(json), pushHttp)
    }

    fun markViewed(session: Session, channelId: String) {
        request(session, "/channels/members/me/view",
            JSONObject().put("channel_id", channelId).put("collapsed_threads_supported", true).toString().toRequestBody(json), pushHttp)
    }

    /**
     * Marks a followed thread read up to its reply [postId]: later replies stay unread, and a thread read further
     * elsewhere is left as it is. [teamId] is blank for a thread in a direct message, which any team reaches.
     */
    fun readThread(session: Session, teamId: String, rootId: String, postId: String) {
        val team = teamId.ifBlank { teams(session).first().id }
        val thread = "/users/me/teams/${Uri.encode(team)}/threads/${Uri.encode(rootId)}"
        // Just after the reply, as in markThreadViewed: a mention in the reply still counts at its own time.
        val upTo = JSONObject(request(session, "/posts/${Uri.encode(postId)}", client = pushHttp)).getLong("create_at") + 1
        if (JSONObject(request(session, thread, client = pushHttp)).optLong("last_viewed_at") >= upTo) return
        request(session.server.address, "$thread/read/$upTo", session.token, ByteArray(0).toRequestBody(), pushHttp, "PUT")
    }

    /** A profile picture for a notification, which can't wait for a slow server. */
    fun notificationImage(session: Session, userId: String): ByteArray? = runCatching {
        val request = Request.Builder().url("${session.server.address.url}/api/v4/users/${Uri.encode(userId)}/image")
            .header("Authorization", "Bearer ${session.token}").build()
        pushHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null
            else response.body?.takeIf { it.contentLength() <= 2 * 1024 * 1024 }?.bytes()
        }
    }.getOrNull()

    fun logout(session: Session) {
        request(session, "/users/logout", ByteArray(0).toRequestBody())
    }

    private fun parsePosts(session: Session, response: JSONObject): List<Pair<String, Post>> {
        val rows = response.getJSONObject("posts")
        val ordered = response.getJSONArray("order")
        val ids = List(ordered.length()) { ordered.getString(it) }
        val posts = ids.mapNotNull { rows.optJSONObject(it) }.filter { it.optLong("delete_at") == 0L }
        val authors = users(session, posts.mapNotNull { it.optString("user_id").takeIf(String::isNotBlank) }.toSet())
        loadQuotes(session, posts)
        return posts.map { row ->
            val author = authors[row.optString("user_id")]?.name.orEmpty()
            row.optString("root_id") to post(row, author, files(row))
        }
    }

    /** Whether the people with [ids] are online, away, dnd or offline, by id. */
    fun statuses(session: Session, ids: Set<String>): Map<String, String> = ids.chunked(100).flatMap { batch ->
        val body = JSONArray(batch).toString().toRequestBody(json)
        JSONArray(request(session, "/users/status/ids", body)).objects { it.getString("user_id") to it.getString("status") }
    }.toMap()

    /** The people with [ids], by id; those that no longer exist are left out. */
    fun users(session: Session, ids: Set<String>): Map<String, Person> =
        if (ids.isEmpty()) emptyMap() else ids.chunked(100).flatMap { batch ->
            val body = JSONArray(batch).toString().toRequestBody(json)
            JSONArray(request(session, "/users/ids", body)).objects(::person)
        }.associateBy { it.id }

    private fun person(row: JSONObject): Person {
        pictures[row.getString("id")] = row.optLong("last_picture_update")
        val username = row.getString("username")
        val fullName = listOf(row.optString("first_name"), row.optString("last_name"))
            .filter { it.isNotBlank() }.joinToString(" ")
        val name = row.optString("nickname").ifBlank { fullName.ifBlank { username } }
        names[row.getString("id")] = name
        return Person(row.getString("id"), username, name)
    }

    private fun peerId(name: String, me: String): String = name.split("__").firstOrNull { it != me } ?: me

    private fun peerId(row: JSONObject, me: String): String? =
        if (row.optString("type") == "D") row.optString("name").split("__").firstOrNull { it != me } ?: me
        else null

    private fun channel(row: JSONObject, peer: Person?): Channel {
        val type = row.getString("type")
        val name = peer?.name ?: row.optString("display_name").ifBlank {
            if (type == "D") "Direct message" else row.getString("name")
        }
        return Channel(
            row.getString("id"),
            name,
            type,
            row.optLong("last_post_at"),
            teamId = row.optString("team_id"),
            slug = row.optString("name"),
            header = row.optString("header"),
            purpose = row.optString("purpose"),
            archived = row.optLong("delete_at") != 0L,
        )
    }

    private fun post(row: JSONObject, author: String, files: List<FileInfo>): Post {
        val props = row.optJSONObject("props")
        val webhook = props?.optBoolean("from_webhook") == true
        val override = props?.optString("override_username").orEmpty().takeIf { webhook }
        val cards = props?.optJSONArray("attachments")?.objects { card ->
            val fields = card.optJSONArray("fields")?.objects {
                CardField(it.optString("title"), it.optString("value"), it.optBoolean("short"))
            }.orEmpty()
            val actions = card.optJSONArray("actions")?.objects { action ->
                CardAction(
                    id = action.optString("id"),
                    name = action.optString("name"),
                    menu = action.optString("type") == "select",
                    style = action.optString("style"),
                    cookie = action.optString("cookie"),
                    options = action.optJSONArray("options")?.objects { it.optString("text") to it.optString("value") }
                        .orEmpty(),
                    // Menus of users or channels need a search the app doesn't have.
                    disabled = action.optBoolean("disabled") || action.optString("data_source").isNotBlank(),
                )
            }?.filter { it.id.isNotBlank() }.orEmpty()
            MessageCard(card.optString("title"), card.optString("text", card.optString("fallback")), fields, actions,
                image = card.optString("image_url"), color = card.optString("color"), author = card.optString("author_name"),
                titleLink = card.optString("title_link"), pretext = card.optString("pretext"),
                footer = card.optString("footer"), thumb = card.optString("thumb_url"))
        }.orEmpty()
        val reactions = row.optJSONObject("metadata")?.optJSONArray("reactions")?.objects {
            Reaction(it.getString("user_id"), it.getString("emoji_name"))
        }.orEmpty()
        val metadata = row.optJSONObject("metadata")
        val images = webImages(row).associateBy { it.url }
        val preview = metadata?.optJSONArray("embeds")?.objects { linkPreview(it, images) }?.firstNotNullOfOrNull { it }
        val quote = metadata?.optJSONArray("embeds")?.objects(::quote)?.firstNotNullOfOrNull { it }
        val type = row.optString("type")
        return Post(
            id = row.getString("id"),
            author = override?.takeIf { it.isNotBlank() } ?: author.ifBlank { "Unknown user" },
            authorId = row.optString("user_id"),
            message = row.optString("message").ifBlank { if (type == "custom_calls") "Call started" else "" },
            created = row.optLong("create_at"),
            edited = row.optLong("edit_at") != 0L,
            system = type.startsWith("system_"),
            replies = row.optInt("reply_count"),
            webhook = webhook,
            files = files,
            following = row.optBoolean("is_following"),
            reactions = reactions,
            cards = cards,
            channelId = row.optString("channel_id"),
            rootId = row.optString("root_id"),
            pinned = row.optBoolean("is_pinned"),
            images = images,
            preview = preview,
            quote = quote,
            call = if (type == "custom_calls") CallPost(
                startAt = props?.optLong("start_at") ?: 0L,
                endAt = props?.optLong("end_at") ?: 0L,
                participants = props?.optJSONArray("participants")?.let { list -> List(list.length()) { list.optString(it) } }.orEmpty(),
            ) else null,
        )
    }

    /** The message quoted by one of the server's embeds, or null for embeds that aren't a message link. */
    private fun quote(embed: JSONObject): PostQuote? {
        if (embed.optString("type") != "permalink") return null
        val data = embed.optJSONObject("data") ?: return null
        val post = data.optJSONObject("post") ?: return null
        val id = post.optString("id").ifBlank { data.optString("post_id") }.takeIf { it.isNotBlank() } ?: return null
        val type = data.optString("channel_type")
        val name = data.optString("channel_display_name")
        val ownerId = post.optString("user_id")
        // An integration posts as the user who made it, under a name of its own, so neither name nor picture is theirs.
        val props = post.optJSONObject("props")
        val integration = props?.optBoolean("from_webhook") == true
        val override = props?.optString("override_username")?.takeIf { integration && it.isNotBlank() }
        return PostQuote(
            postId = id,
            author = override ?: names[ownerId].orEmpty(),
            authorId = if (integration) "" else ownerId,
            channel = when {
                type == "D" || type == "G" -> name.ifBlank { "a direct message" }
                name.isNotBlank() -> "#$name"
                else -> ""
            },
            text = post.optString("message").ifBlank { attachmentText(props) },
            created = post.optLong("create_at"),
            files = post.optJSONObject("metadata")?.optJSONArray("files")?.length() ?: 0,
            image = files(post).firstOrNull { it.isVisual } ?: webImages(post).firstOrNull(),
        )
    }

    /** What an integration's first card says, for a message that is only that: its title, then its text. */
    private fun attachmentText(props: JSONObject?): String {
        val card = props?.optJSONArray("attachments")?.optJSONObject(0) ?: return ""
        return listOf("title", "text").map { card.optString(it) }.filter { it.isNotBlank() }
            .joinToString("\n").ifBlank { card.optString("fallback") }
    }

    /** The pictures from the web that [row] links to or shows, which the server has measured. */
    private fun webImages(row: JSONObject): List<WebImage> =
        row.optJSONObject("metadata")?.optJSONObject("images")?.let { all ->
            all.keys().asSequence().map { url ->
                val image = all.optJSONObject(url)
                WebImage(
                    url,
                    width = image?.optInt("width") ?: 0,
                    height = image?.optInt("height") ?: 0,
                    animated = (image?.optInt("frame_count") ?: 0) > 1,
                )
            }.toList()
        }.orEmpty()

    /**
     * Makes [rows] ready for [quote]: adds the quote of a message that a reply says it answers where the server
     * showed none, and loads the names of those who wrote the quoted messages.
     */
    private fun loadQuotes(session: Session, rows: List<JSONObject>) {
        rows.forEach { runCatching { addAnsweredQuote(session, it) } }
        val missing = rows.flatMap { row ->
            row.optJSONObject("metadata")?.optJSONArray("embeds")?.objects {
                if (it.optString("type") == "permalink") it.optJSONObject("data")?.optJSONObject("post")?.optString("user_id")
                else null
            }.orEmpty()
        }.filterNotNull().filter { it.isNotBlank() && !names.containsKey(it) }.toSet()
        if (missing.isNotEmpty()) runCatching { users(session, missing) }
    }

    /**
     * The server only embeds the first link of a message, so a reply that has another link before the one to the
     * message it answers gets no quote. A reply from this app names that message in its props, which any client
     * that edits the post leaves alone; this adds the embed the server left out, in the shape it would have had.
     */
    private fun addAnsweredQuote(session: Session, row: JSONObject) {
        val id = row.optJSONObject("props")?.optString(QUOTE_PROP)?.takeIf { it.isNotBlank() } ?: return
        // An edit may have taken the link out, which takes the quote with it.
        if (!row.optString("message").contains("/pl/$id")) return
        val metadata = row.optJSONObject("metadata") ?: JSONObject().also { row.put("metadata", it) }
        val embeds = metadata.optJSONArray("embeds") ?: JSONArray().also { metadata.put("embeds", it) }
        if (embeds.objects(::quote).any { it != null }) return
        val answered = JSONObject(request(session, "/posts/${Uri.encode(id)}"))
        if (answered.optLong("delete_at") != 0L) return
        // Where it was written is a detail: the quote shows without it.
        val channel = runCatching { JSONObject(request(session, "/channels/${Uri.encode(answered.optString("channel_id"))}")) }
            .getOrDefault(JSONObject())
        embeds.put(JSONObject().put("type", "permalink").put("data", JSONObject()
            .put("post_id", id)
            .put("post", answered)
            .put("channel_display_name", channel.optString("display_name"))
            .put("channel_type", channel.optString("type"))))
    }

    /** A link preview from one of the server's embeds, or null for embeds that aren't one. */
    private fun linkPreview(embed: JSONObject, images: Map<String, WebImage>): LinkPreview? {
        val url = embed.optString("url").takeIf { it.isNotBlank() } ?: return null
        fun image(url: String) = images[url] ?: WebImage(url)
        return when (embed.optString("type")) {
            "image" -> LinkPreview(url, image = image(url))
            "opengraph" -> {
                val data = embed.optJSONObject("data") ?: return null
                val picture = data.optJSONArray("images")?.objects {
                    it.optString("secure_url").ifBlank { it.optString("url") }
                }?.firstOrNull { it.isNotBlank() }
                LinkPreview(
                    url,
                    site = data.optString("site_name"),
                    title = data.optString("title"),
                    description = data.optString("description"),
                    image = picture?.let(::image),
                ).takeIf { it.title.isNotBlank() || it.description.isNotBlank() || it.image != null }
            }
            else -> null
        }
    }

    private fun files(row: JSONObject): List<FileInfo> =
        row.optJSONObject("metadata")?.optJSONArray("files")?.objects(::file).orEmpty()

    private fun file(row: JSONObject) = FileInfo(
        row.getString("id"), row.optString("name", "Attachment"), row.optString("mime_type"),
        row.optLong("size"), row.optBoolean("has_preview_image"),
    )

    private fun request(session: Session, path: String, payload: JSONObject): String =
        request(session, path, payload.toString().toRequestBody(json))

    private fun request(session: Session, path: String, body: RequestBody? = null, client: OkHttpClient = http): String =
        request(session.server.address, path, session.token, body, client)

    private fun request(
        address: ServerAddress,
        path: String,
        token: String? = null,
        body: RequestBody? = null,
        client: OkHttpClient = http,
        method: String = if (body == null) "GET" else "POST",
    ): String {
        val request = Request.Builder().url("${address.url}/api/v4$path")
            .header("Accept", "application/json")
        if (token != null) request.header("Authorization", "Bearer $token")
        request.method(method, body)
        return client.newCall(request.build()).execute().use {
            if (!it.isSuccessful) throw httpError(it.code, it.body?.string())
            it.body?.string().orEmpty()
        }
    }

    private fun httpError(status: Int, body: String?): HttpError {
        val error = body?.let { runCatching { JSONObject(it) }.getOrNull() }
        return HttpError(
            status,
            error?.optString("id")?.takeIf { it.isNotBlank() },
            error?.optString("message")?.takeIf { it.isNotBlank() },
        )
    }

    private fun <T> JSONArray.objects(transform: (JSONObject) -> T): List<T> =
        List(length()) { transform(getJSONObject(it)) }
}

internal const val CALLS_PLUGIN = "com.mattermost.calls"
internal const val CALLS_EVENT_PREFIX = "custom_${CALLS_PLUGIN}_"
/** How many pages of threads to read for those that are unread only for a mention, 30 threads each. */
private const val MENTION_SCAN_PAGES = 5
private const val DIRECT_SHOW = "direct_channel_show"
private const val FAVORITE_CHANNEL = "favorite_channel"
private const val GROUP_SHOW = "group_channel_show"
private const val RECENT_EMOJI = "recent_emojis"

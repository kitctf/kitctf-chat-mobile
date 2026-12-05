package com.example.mattermost

import android.net.Uri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale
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

internal data class Server(val address: ServerAddress, val name: String)
internal class Session(val server: Server, val token: String)
internal data class Team(val id: String, val name: String)
internal data class Channel(val id: String, val name: String, val isPrivate: Boolean)

internal class HttpError(val status: Int) : IOException()
internal class UnsupportedSignIn : IOException()

internal class MattermostApi {
    fun connect(address: ServerAddress): Server {
        val ping = JSONObject(request(address, "/system/ping"))
        if (ping.optString("status") != "OK") throw IOException()
        val config = JSONObject(request(address, "/config/client?format=old"))
        if (!config.optString("EnableSignUpWithOpenId").equals("true", ignoreCase = true)) {
            throw UnsupportedSignIn()
        }
        return Server(address, config.optString("SiteName").ifBlank { address.host })
    }

    fun username(session: Session): String =
        JSONObject(request(session, "/users/me")).getString("username")

    fun teams(session: Session): List<Team> = JSONArray(request(session, "/users/me/teams")).map {
        Team(it.getString("id"), it.optString("display_name").ifBlank { it.getString("name") })
    }.sortedBy { it.name.lowercase(Locale.ROOT) }

    fun channels(session: Session, team: Team): List<Channel> =
        JSONArray(request(session, "/users/me/teams/${Uri.encode(team.id)}/channels")).map {
            val type = it.getString("type")
            if ((type == "O" || type == "P") && it.optLong("delete_at") == 0L) {
                Channel(it.getString("id"), it.optString("display_name").ifBlank { it.getString("name") }, type == "P")
            } else {
                null
            }
        }.filterNotNull().sortedBy { it.name.lowercase(Locale.ROOT) }

    fun logout(session: Session) {
        request(session, "/users/logout", method = "POST")
    }

    private fun request(session: Session, path: String, method: String = "GET"): String =
        request(session.server.address, path, session.token, method)

    private fun request(
        address: ServerAddress,
        path: String,
        token: String? = null,
        method: String = "GET",
    ): String {
        val connection = URI("${address.url}/api/v4$path").toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 12_000
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            val status = connection.responseCode
            if (status !in 200..299) throw HttpError(status)
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun <T> JSONArray.map(transform: (JSONObject) -> T): List<T> =
        List(length()) { transform(getJSONObject(it)) }
}

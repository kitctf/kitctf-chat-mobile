package com.example.mattermost

import android.app.Application
import android.net.Uri
import android.webkit.CookieManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface Screen {
    data class Connecting(val address: String, val busy: Boolean = false, val error: String? = null) : Screen
    data class SignIn(val server: Server, val error: String? = null) : Screen
    data class Browser(val server: Server) : Screen
    data class Progress(val label: String) : Screen
    data class Channels(
        val username: String,
        val teams: List<Team> = emptyList(),
        val team: Team? = null,
        val channels: List<Channel> = emptyList(),
        val busy: Boolean = false,
        val error: String? = null,
    ) : Screen
}

internal class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val api = MattermostApi()
    private val store = SessionStore(application, BuildConfig.DEBUG)
    private var session: Session? = null

    var screen: Screen by mutableStateOf(Screen.Progress("Opening Mattermost…"))
        private set

    init {
        viewModelScope.launch {
            val saved = task { store.load() }.getOrNull()
            if (saved == null) {
                screen = Screen.Connecting(BuildConfig.DEFAULT_SERVER)
            } else {
                session = saved
                loadWorkspace(saved)
            }
        }
    }

    fun editAddress(value: String) {
        val current = screen as? Screen.Connecting ?: return
        if (!current.busy) screen = current.copy(address = value, error = null)
    }

    fun connect() {
        val current = screen as? Screen.Connecting ?: return
        if (current.busy) return
        val address = runCatching { ServerAddress.parse(current.address, BuildConfig.DEBUG) }.getOrNull()
        if (address == null) {
            screen = current.copy(error = "Enter a valid HTTPS server address.")
            return
        }
        screen = current.copy(busy = true, error = null)
        viewModelScope.launch {
            screen = task { api.connect(address) }.fold(
                onSuccess = { Screen.SignIn(it) },
                onFailure = {
                    current.copy(error = if (it is UnsupportedSignIn) {
                        "This server doesn’t offer the required OpenID sign-in."
                    } else {
                        "Couldn’t connect to Mattermost. Check the address and try again."
                    })
                },
            )
        }
    }

    fun changeServer() {
        val current = screen as? Screen.SignIn ?: return
        screen = Screen.Connecting(current.server.address.url)
    }

    fun signIn() {
        val current = screen as? Screen.SignIn ?: return
        screen = Screen.Browser(current.server)
    }

    fun closeBrowser(error: String? = null) {
        val current = screen as? Screen.Browser ?: return
        screen = Screen.SignIn(current.server, error)
    }

    fun finishSignIn(callback: Uri) {
        val current = screen as? Screen.Browser ?: return
        if (callback.buildUpon().clearQuery().fragment(null).build().toString() != SSO_CALLBACK) return

        val server = callback.getQueryParameter("srv")?.let {
            runCatching { ServerAddress.parse(it, BuildConfig.DEBUG) }.getOrNull()
        }
        val token = callback.getQueryParameter("MMAUTHTOKEN")
        if (server?.url != current.server.address.url || token.isNullOrBlank() ||
            token.any { it.isWhitespace() || it.isISOControl() }
        ) {
            closeBrowser("Sign-in didn’t complete. Try again.")
            return
        }

        val candidate = Session(current.server, token)
        screen = Screen.Progress("Signing in…")
        viewModelScope.launch {
            task {
                val username = api.username(candidate)
                store.save(candidate)
                username
            }.onSuccess {
                session = candidate
                loadWorkspace(candidate, it)
            }.onFailure {
                screen = Screen.SignIn(current.server, "Couldn’t finish signing in. Try again.")
            }
        }
    }

    fun refresh() {
        val active = session ?: return
        val current = screen as? Screen.Channels ?: return
        if (current.busy) return
        viewModelScope.launch { loadWorkspace(active, current = current) }
    }

    fun selectTeam(team: Team) {
        val active = session ?: return
        val current = screen as? Screen.Channels ?: return
        if (current.busy || team == current.team) return
        viewModelScope.launch { loadWorkspace(active, current = current, selected = team) }
    }

    fun signOut() {
        val active = session ?: return
        val current = screen as? Screen.Channels ?: return
        if (current.busy) return
        screen = Screen.Progress("Signing out…")
        viewModelScope.launch {
            endSession(active, previous = current)
        }
    }

    private suspend fun loadWorkspace(
        active: Session,
        username: String = "",
        current: Screen.Channels = Screen.Channels(username),
        selected: Team? = current.team,
    ) {
        val previous = if (selected == current.team) current else current.copy(team = selected, channels = emptyList())
        screen = previous.copy(busy = true, error = null)
        task {
            val name = current.username.ifBlank { api.username(active) }
            val teams = api.teams(active)
            val team = teams.firstOrNull { it.id == selected?.id } ?: teams.firstOrNull()
            Screen.Channels(name, teams, team, team?.let { api.channels(active, it) }.orEmpty())
        }.onSuccess {
            screen = it
        }.onFailure {
            if (it is HttpError && it.status == 401) {
                endSession(active, expired = true)
            } else {
                screen = previous.copy(busy = false, error = "Couldn’t load channels. Try again.")
            }
        }
    }

    private suspend fun endSession(
        active: Session,
        previous: Screen.Channels? = null,
        expired: Boolean = false,
    ) {
        val cleared = task { store.clear() }
        if (cleared.isFailure && previous != null) {
            screen = previous.copy(error = "Couldn’t clear this session. Try signing out again.")
            return
        }
        session = null
        CookieManager.getInstance().removeAllCookies(null)
        if (!expired) task { api.logout(active) }
        screen = Screen.SignIn(active.server, if (expired) "Your session expired. Sign in again." else null)
    }

    private suspend fun <T> task(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

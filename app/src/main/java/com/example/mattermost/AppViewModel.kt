package com.example.mattermost

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch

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
        val categories: List<Category> = emptyList(),
        val busy: Boolean = false,
        val error: String? = null,
    ) : Screen
}

internal class AppViewModel(
    application: Application,
    // Keeps the open conversations when Android stops the app in the background.
    private val saved: SavedStateHandle,
) : AndroidViewModel(application) {
    private val api = MattermostApi()
    // One message at a time, so that a notification lists them in the order they came.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val notifying = Dispatchers.IO.limitedParallelism(1)
    private val store = SessionStore(application, BuildConfig.LOCAL_DEV)
    private var session: Session? = null
    private var person: Person? = null
    private var workspaceLoading = false
    // A team picked while the workspace was loading, which is switched to once that is done.
    private var pickedTeam: Team? = null
    private var expiring = false
    private data class WorkspaceLoad(
        val person: Person,
        val workspace: Screen.Channels,
        val draftStore: DraftStore?,
        val drafts: Map<String, Draft>,
    )
    var chat: ChatController? by mutableStateOf(null)
        private set

    var screen: Screen by mutableStateOf(Screen.Progress("Opening Mattermost…"))
        private set

    /** The categories listed back to front on this device, by id. */
    var reversed: Set<String> by mutableStateOf(emptySet())
        private set
    private var reversedStore: ReversedStore? = null

    // A share or link that arrived before the user signed in.
    private var pendingShare: IncomingShare? = null
    private var pendingLink: String? = null
    private var pendingNotification: Intent? = null

    init {
        viewModelScope.launch { io { Shares.sweep(application) } }
        viewModelScope.launch {
            val saved = io { store.load() }.getOrNull()
            if (saved == null) {
                // Coming from the app that this one replaces, the session it had carries over.
                val inherited = inheritSession()
                if (inherited != null) {
                    session = inherited.first
                    syncPush()
                    loadWorkspace(inherited.first, inherited.second)
                } else {
                    screen = Screen.Connecting(BuildConfig.DEFAULT_SERVER)
                }
            } else {
                session = saved
                syncPush()
                // The server's limits may have changed since the last sign-in; the stored ones serve until then.
                launch {
                    io { api.withServerLimits(saved) }.onSuccess { refreshed ->
                        if (session === saved && refreshed.server != saved.server) {
                            saved.server = refreshed.server
                            io { store.save(saved) }
                        }
                    }
                }
                val context = getApplication<Application>()
                val cached = io { WorkspaceCache(context, saved).read() }.getOrNull()
                if (cached == null) {
                    loadWorkspace(saved)
                } else {
                    // The last channel list at once; the current one loads behind it.
                    person = cached.person
                    loadReversed(saved, cached.person)
                    io {
                        val drafts = DraftStore(context, saved.server, cached.person)
                        drafts to drafts.read()
                    }.onSuccess { (draftStore, drafts) ->
                        if (session === saved && chat == null) chat = createChat(saved, cached.person, draftStore, drafts)
                    }
                    if (session === saved) screen = cached.workspace
                    // The person is asked for again too, so that a change to their name shows up.
                    loadWorkspace(saved, knownPerson = null, current = cached.workspace)
                }
            }
        }
    }

    /**
     * The session that the app this one replaced was signed in with, if it still works, saved as this app's own.
     * Nothing is tried again once the old session is taken over or turns out to be dead; a failed connection is.
     */
    private suspend fun inheritSession(): Pair<Session, Person>? {
        val context = getApplication<Application>()
        if (LegacySession.settled(context)) return null
        val found = io { LegacySession.read(context, BuildConfig.LOCAL_DEV, ServerAddress.parse(BuildConfig.DEFAULT_SERVER, BuildConfig.LOCAL_DEV).url) }
            .getOrNull().orEmpty()
        if (found.isEmpty()) {
            finishLegacy(context, found)
            return null
        }
        for (old in found) {
            val address = runCatching { ServerAddress.parse(old.serverUrl, BuildConfig.LOCAL_DEV) }.getOrNull() ?: continue
            val result = io {
                val server = runCatching { api.connect(address) }.getOrDefault(Server(address, address.host))
                val candidate = Session(server, old.token)
                val user = api.me(candidate)
                val ready = runCatching { api.withServerLimits(candidate) }.getOrDefault(candidate)
                store.save(ready)
                ready to user
            }
            result.onSuccess {
                finishLegacy(context, found)
                return it
            }
            // A token the server refuses is no use; a server that couldn't be reached may answer next time.
            if ((result.exceptionOrNull() as? HttpError)?.status == 401) continue
            return null
        }
        finishLegacy(context, found)
        return null
    }

    /** The old app's session is dealt with: its leftovers go, and nothing of it is looked for again. */
    private suspend fun finishLegacy(context: Application, found: List<LegacySession.Found>) {
        io { LegacySession.clean(context, found) }
        LegacySession.settle(context)
    }

    fun editAddress(value: String) {
        val current = screen as? Screen.Connecting ?: return
        if (!current.busy) screen = current.copy(address = value, error = null)
    }

    fun connect() {
        val current = screen as? Screen.Connecting ?: return
        if (current.busy) return
        val address = runCatching { ServerAddress.parse(current.address, BuildConfig.LOCAL_DEV) }.getOrNull()
        if (address == null) {
            screen = current.copy(error = "Enter a valid HTTPS server address.")
            return
        }
        screen = current.copy(busy = true, error = null)
        viewModelScope.launch {
            screen = io { api.connect(address) }.fold(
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
            runCatching { ServerAddress.parse(it, BuildConfig.LOCAL_DEV) }.getOrNull()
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
            io {
                val user = api.me(candidate)
                val ready = runCatching { api.withServerLimits(candidate) }.getOrDefault(candidate)
                store.save(ready)
                ready to user
            }.onSuccess { (ready, user) ->
                session = ready
                syncPush()
                loadWorkspace(ready, user)
            }.onFailure {
                screen = Screen.SignIn(current.server, "Couldn’t finish signing in. Try again.")
            }
        }
    }

    fun refresh() {
        val active = session ?: return
        val current = screen as? Screen.Channels ?: return
        if (workspaceLoading) return
        viewModelScope.launch { loadWorkspace(active, current = current) }
    }

    /** Collapses or expands [category], keeping its unread conversations in view as the web app does. */
    fun setCollapsed(category: Category, collapsed: Boolean) {
        val active = session ?: return
        val me = person ?: return
        fun apply(value: Boolean) {
            val state = screen as? Screen.Channels ?: return
            screen = state.copy(categories = state.categories.map { if (it.id == category.id) it.copy(collapsed = value) else it })
        }
        apply(collapsed)
        viewModelScope.launch {
            io { api.setCollapsed(active, me, category, collapsed) }.onFailure { apply(category.collapsed) }
        }
    }

    /**
     * Saves [changed] categories, which the user rearranged, here and in the web app. A conversation in a favourites
     * category is a favourite.
     */
    fun saveCategories(changed: List<Category>) {
        val active = session ?: return
        val me = person ?: return
        val state = screen as? Screen.Channels ?: return
        val team = state.team ?: return
        if (changed.isEmpty()) return
        // The user's own order has no direction to reverse.
        changed.filter { it.sorting == "manual" }.forEach { setReversed(it.id, false) }
        fun apply(categories: List<Category>) {
            val current = screen as? Screen.Channels ?: return
            if (current.team != team) return
            val byId = categories.associateBy { it.id }
            val updated = current.categories.map { byId[it.id] ?: it }
            val favourites = favoured(updated)
            screen = current.copy(
                categories = updated,
                channels = current.channels.map { if ((it.id in favourites) != it.favorite) it.copy(favorite = it.id in favourites) else it }
                    .sortedWith(channelOrder),
            )
        }
        val before = state.categories.filter { old -> changed.any { it.id == old.id } }
        apply(changed)
        viewModelScope.launch {
            io { api.updateCategories(active, me, team, changed) }.onFailure {
                apply(before)
                chat?.showNotice("Couldn’t save that change. Try again.")
            }
        }
    }

    private fun loadReversed(active: Session, user: Person) {
        val store = ReversedStore(getApplication(), active.server, user)
        reversedStore = store
        viewModelScope.launch { io { store.read() }.onSuccess { if (reversedStore === store) reversed = it } }
    }

    /** Lists the category [id] back to front on this device, or in its usual direction again. */
    fun setReversed(id: String, value: Boolean) {
        val store = reversedStore ?: return
        if ((id in reversed) == value) return
        val updated = if (value) reversed + id else reversed - id
        reversed = updated
        viewModelScope.launch { io { store.write(updated) }.onFailure { chat?.showNotice("Couldn’t keep that direction. Try again.") } }
    }

    /** Makes a category of the user's own named [name], with nothing in it yet. */
    fun createCategory(name: String) {
        val active = session ?: return
        val me = person ?: return
        val state = screen as? Screen.Channels ?: return
        val team = state.team ?: return
        viewModelScope.launch {
            io { api.createCategory(active, me, team, name) }
                .onSuccess {
                    val current = screen as? Screen.Channels
                    if (session === active && current != null && !workspaceLoading) loadWorkspace(active, current = current, quiet = true)
                }
                .onFailure { chat?.showNotice("Couldn’t make the category $name. Try again.") }
        }
    }

    fun selectTeam(team: Team) {
        val active = session ?: return
        val current = screen as? Screen.Channels ?: return
        if (workspaceLoading) {
            pickedTeam = team
            return
        }
        if (team == current.team) return
        viewModelScope.launch { loadWorkspace(active, current = current, selected = team) }
    }

    fun receiveIntent(intent: Intent) {
        if (intent.action == CallService.ACTION_OPEN_CALL) {
            Calls.expanded = true
            return
        }
        if (intent.action == Notifier.ACTION_OPEN) return openNotification(intent)
        if (intent.action != Intent.ACTION_VIEW) return receiveShare(intent)
        val url = intent.dataString ?: return
        val active = chat
        if (active != null) active.openExternalLink(url) else pendingLink = url
    }

    private fun openNotification(intent: Intent) {
        val active = chat
        if (active == null) pendingNotification = intent else showNotification(active, intent)
    }

    private fun showNotification(chat: ChatController, intent: Intent) {
        val threads = intent.getBooleanExtra(Notifier.EXTRA_THREADS, false)
        val root = intent.getStringExtra(Notifier.EXTRA_ROOT).orEmpty()
        chat.openNotification(
            intent.getStringExtra(Notifier.EXTRA_CHANNEL).orEmpty(),
            if (threads) root else "",
            intent.getStringExtra(Notifier.EXTRA_POST).orEmpty(),
        )
    }

    /** Tells the server where this session's notifications go, now and whenever the app comes back. */
    /** What registering for notifications said, for the user to read; null when there is nothing to show. */
    var pushStatus: String? by mutableStateOf(null)
        private set
    private var pushBusy = false

    /** Registers this sign-in for notifications from scratch, with a new token, and says how it went. */
    fun registerNotifications() {
        val active = session ?: return
        if (pushBusy) return
        pushBusy = true
        pushStatus = "Registering…"
        viewModelScope.launch {
            val result = io { Push.register(getApplication(), api, active, force = true) }
            pushBusy = false
            pushStatus = result.fold({ it.message }, { "Couldn’t register: ${it.message ?: it.javaClass.simpleName}" })
        }
    }

    fun dismissPushStatus() {
        if (!pushBusy) pushStatus = null
    }

    fun syncPush() {
        val active = session ?: return
        if (expiring) return
        viewModelScope.launch {
            io { Push.sync(getApplication(), api, active) }
        }
    }

    private fun receiveShare(intent: Intent) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            val share = io { Shares.read(context, intent) }.getOrNull() ?: return@launch
            val active = chat
            if (active != null) active.startShare(share) else pendingShare = share
        }
    }

    fun signOut() {
        val active = session ?: return
        val current = screen as? Screen.Channels ?: return
        if (current.busy) return
        expiring = true
        screen = Screen.Progress("Signing out…")
        viewModelScope.launch {
            endSession(active, previous = current)
        }
    }

    private suspend fun loadWorkspace(
        active: Session,
        knownPerson: Person? = person,
        current: Screen.Channels = Screen.Channels(knownPerson?.username.orEmpty()),
        selected: Team? = current.team,
        quiet: Boolean = false,
    ) {
        if (workspaceLoading) return
        workspaceLoading = true
        val previous = if (selected == current.team) current else current.copy(team = selected, channels = emptyList(), categories = emptyList())
        if (!quiet) screen = previous.copy(busy = true, error = null)
        val initialLoad = chat == null
        val context = getApplication<Application>()
        try {
            io {
                val user = knownPerson ?: api.me(active)
                val teams = api.teams(active)
                val team = teams.firstOrNull { it.id == selected?.id } ?: teams.firstOrNull()
                val drafts = if (initialLoad) DraftStore(context, active.server, user) else null
                // Without categories, as on an older server, the list still shows, in one piece.
                val categories = team?.let { runCatching { api.categories(active, user, it) }.getOrNull() }.orEmpty()
                val channels = api.channels(active, team, user, categories)
                WorkspaceLoad(user, Screen.Channels(user.username, teams, team, channels, categories),
                    drafts, drafts?.read().orEmpty())
            }.onSuccess { (user, workspace, draftStore, drafts) ->
                if (session !== active || expiring) return@onSuccess
                person = user
                if (reversedStore == null) loadReversed(active, user)
                if (chat == null && draftStore != null) chat = createChat(active, user, draftStore, drafts)
                io { runCatching { WorkspaceCache(context, active).write(user, workspace) } }
                screen = workspace
            }.onFailure {
                if (session !== active || expiring) return@onFailure
                if (it is HttpError && it.status == 401) {
                    expire(active)
                } else if (!quiet) {
                    screen = previous.copy(busy = false, error = "Couldn’t load channels. Try again.")
                }
            }
        } finally {
            workspaceLoading = false
        }
        pickedTeam?.let {
            pickedTeam = null
            selectTeam(it)
        }
    }

    /** The controller for the signed-in user's conversations, started with what was left open and any share or link. */
    private fun createChat(
        active: Session,
        user: Person,
        draftStore: DraftStore,
        drafts: Map<String, Draft>,
    ): ChatController {
        val context = getApplication<Application>()
        return ChatController(
            api, active, user, context.contentResolver, viewModelScope, draftStore,
            SavedFileStore(context, active.server, user), AvatarStore(context, active.server, user), drafts,
            knownChannels = { (screen as? Screen.Channels)?.channels.orEmpty() },
            onUnauthorized = { expire(active) },
            onRead = { conversation -> Notifier.cancel(context, conversation) },
            onSeen = { conversation, post -> Notifier.cancelIfOnly(context, conversation, post) },
            onMessage = { post ->
                viewModelScope.launch(notifying) { LiveNotifications.handle(context, api, active, user, post) }
            },
            onDirectoryChanged = {
                val state = screen as? Screen.Channels
                if (session === active && state != null && !workspaceLoading && !expiring) {
                    viewModelScope.launch { loadWorkspace(active, current = state, quiet = true) }
                }
            },
            updateChannel = { id, change ->
                val state = screen as? Screen.Channels
                val index = state?.channels?.indexOfFirst { it.id == id } ?: -1
                if (state != null && index >= 0) {
                    val channels = state.channels.toMutableList().apply { this[index] = change(this[index]) }
                    screen = state.copy(channels = channels.sortedWith(channelOrder))
                }
                index >= 0
            },
        ).also { controller ->
            Calls.bind(context, api, active, user) { id -> (screen as? Screen.Channels)?.channels?.firstOrNull { it.id == id } }
            Calls.refresh()
            controller.loadEmoji(context.assets, context.getSharedPreferences("emoji", Context.MODE_PRIVATE))
            // A notification says where to go instead. Showing the last conversation first could also mark the new
            // messages in it read before the notification gets to them.
            if (pendingNotification == null) saved.get<String>(SAVED_PATH)?.let(controller::restorePath)
            viewModelScope.launch {
                snapshotFlow { controller.savedPath() }.collect { saved[SAVED_PATH] = it }
            }
            pendingShare?.let(controller::startShare)
            pendingShare = null
            pendingLink?.let(controller::openExternalLink)
            pendingLink = null
            pendingNotification?.let { showNotification(controller, it) }
            pendingNotification = null
        }
    }

    private fun expire(active: Session) {
        if (session !== active || expiring) return
        expiring = true
        viewModelScope.launch { endSession(active, expired = true) }
    }

    private suspend fun endSession(
        active: Session,
        previous: Screen.Channels? = null,
        expired: Boolean = false,
    ) {
        val cleared = io { store.clear() }
        if (cleared.isFailure && previous != null) {
            expiring = false
            screen = previous.copy(error = "Couldn’t clear this session. Try signing out again.")
            return
        }
        io { runCatching { WorkspaceCache(getApplication(), active).clear() } }
        reversedStore?.let { store -> io { runCatching { store.clear() } } }
        reversedStore = null
        reversed = emptySet()
        io { Push.forget(getApplication()) }
        person?.let { who -> io { runCatching { AvatarStore(getApplication(), active.server, who).clear() } } }
        Calls.unbind()
        chat?.close()
        chat = null
        saved.remove<String>(SAVED_PATH)
        person = null
        session = null
        CookieManager.getInstance().removeAllCookies(null)
        if (!expired) {
            io { api.logout(active) }
            io { Shares.sweep(getApplication(), all = true) }
            pendingShare = null
            pendingLink = null
            pendingNotification = null
        }
        expiring = false
        screen = Screen.SignIn(active.server, if (expired) "Your session expired. Sign in again." else null)
    }
}

private const val SAVED_PATH = "path"

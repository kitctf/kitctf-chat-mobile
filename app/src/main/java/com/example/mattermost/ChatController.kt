package com.example.mattermost

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.SharedPreferences
import android.content.res.AssetManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.res.Resources
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toDrawable

/** A download under way: [percent] of it has arrived, null until the first bytes or if its size isn't known. */
internal class Transfer(
    val file: FileInfo,
    val saveTo: Uri?,
    val handle: DownloadHandle,
    /** The message the file is attached to, and the conversation it is in if the app knows it. */
    val postId: String? = null,
    val channel: Channel? = null,
) {
    var percent: Int? by mutableStateOf(null)
}

/** How a download ended. */
internal sealed interface TransferEnd {
    class Opened(val uri: Uri) : TransferEnd
    class Failed(val saving: Boolean) : TransferEnd
}

internal data class DirectSearch(
    val query: String = "",
    val people: List<Person> = emptyList(),
    val loading: Boolean = false,
    val creating: Boolean = false,
    val error: String? = null,
)

internal data class ChannelBrowse(
    val query: String = "",
    val channels: List<Channel> = emptyList(),
    val loading: Boolean = true,
    val joining: String? = null,
    val error: String? = null,
) {
    val matches: List<Channel> get() = query.trim().let { term ->
        if (term.isEmpty()) channels
        else channels.filter { it.name.contains(term, ignoreCase = true) || it.slug.contains(term, ignoreCase = true) }
    }
}

/** A message being edited in the composer, which holds [text] in place of what the user was writing. */
internal data class PostEdit(
    val post: Post,
    val text: String = post.message,
    val busy: Boolean = false,
    val error: String? = null,
)

/** A message the user asked to delete, waiting for confirmation. */
internal data class PostDeletion(
    val post: Post,
    val busy: Boolean = false,
    val error: String? = null,
)

internal class ChatController(
    val api: MattermostApi,
    val session: Session,
    private val me: Person,
    private val content: ContentResolver,
    private val scope: CoroutineScope,
    private val draftStore: DraftStore,
    private val savedStore: SavedFileStore,
    private val avatarStore: AvatarStore,
    initialDrafts: Map<String, Draft>,
    private val knownChannels: () -> List<Channel>,
    private val onUnauthorized: () -> Unit,
    private val onDirectoryChanged: () -> Unit,
    // Changes a channel in the directory; false if the directory doesn't have it.
    private val updateChannel: (String, (Channel) -> Channel) -> Boolean,
    // The user has read a channel, or a followed thread named by its root post; its notification can go.
    private val onRead: (conversation: String) -> Unit = {},
    private val onSeen: (conversation: String, postId: String) -> Unit = { _, _ -> },
    // A message has just been posted, by anyone, anywhere.
    private val onMessage: (LiveEvent.Posted) -> Unit = {},
) {
    private var pathState: List<ChatTarget> by mutableStateOf(emptyList())
    var path: List<ChatTarget>
        get() = pathState
        private set(value) {
            pathState = value
            // An edit or a quote is dropped with the conversation it was started in.
            val open = value.map { it.key }.toSet()
            edits.keys.retainAll(open)
            quotes.keys.retainAll(open)
        }
    private val edits = mutableStateMapOf<String, PostEdit>()
    // The message each conversation's composer is answering, which is quoted when the answer is sent.
    private val quotes = mutableStateMapOf<String, Post>()
    var media: ChatMedia? by mutableStateOf(null)
        private set
    var directorySearch: DirectSearch? by mutableStateOf(null)
        private set
    var channelBrowse: ChannelBrowse? by mutableStateOf(null)
        private set
    private var browseJob: Job? = null
    // A channel the user asked to leave, waiting for confirmation.
    var leaving: Channel? by mutableStateOf(null)
        private set
    var deletion: PostDeletion? by mutableStateOf(null)
        private set
    var liveConnected: Boolean by mutableStateOf(false)
        private set
    var inboxOpen: Boolean by mutableStateOf(false)
        private set
    var inbox: ThreadInbox by mutableStateOf(ThreadInbox())
        private set
    var catchUp: CatchUp? by mutableStateOf(null)
        private set
    // The items whose messages were asked for in this run of Catch up.
    private val catchUpLoaded = mutableSetOf<String>()
    var followBusy: Boolean by mutableStateOf(false)
        private set
    var visiblyAdvanced: Int by mutableStateOf(0)
        private set
    var messageSearch: MessageSearch? by mutableStateOf(null)
        private set
    var mentions: MentionSuggestions? by mutableStateOf(null)
        private set
    /** Slash commands for what is being typed; see [suggestCommands]. */
    var commands: CommandSuggestions? by mutableStateOf(null)
        private set
    /** A short message for a toast, such as why a link didn't open. */
    var notice: String? by mutableStateOf(null)
        private set
    // A link for the browser, such as where a slash command points outside the app.
    var browse: String? by mutableStateOf(null)
        private set
    private val ephemeral = mutableStateMapOf<String, List<Post>>()
    // How much of a draft's attachments has been uploaded, from 0 to 1, while it is being sent.
    private val uploadProgress = mutableStateMapOf<String, Float>()
    /** Where the user saved copies of attachments, by file ID. */
    val savedFiles = mutableStateMapOf<String, Uri>().apply { putAll(savedStore.read()) }

    /** Forgets the saved copy of [file], such as after the user deleted it. */
    fun forgetSaved(file: FileInfo) {
        savedFiles.remove(file.id)
        savedStore.remove(file.id)
    }

    /** The downloads under way, by file ID. They carry on when the user leaves the conversation. */
    val transfers = mutableStateMapOf<String, Transfer>()
    /** How a download ended, for the file's row to act on: open the file, or say why it didn't work. */
    val finished = mutableStateMapOf<String, TransferEnd>()
    // How many rows are showing each file: only one that is can open it when its download is done.
    private val watching = mutableMapOf<String, Int>()

    /** The row for [fileId] is on screen. */
    fun watch(fileId: String) {
        watching[fileId] = (watching[fileId] ?: 0) + 1
    }

    fun unwatch(fileId: String) {
        val left = (watching[fileId] ?: 1) - 1
        if (left <= 0) watching.remove(fileId) else watching[fileId] = left
    }

    /**
     * Downloads [file] to open it, or into [saveTo], a document the user picked. It goes on in the background: what
     * the row shows comes from [transfers], so it shows the progress again when the user comes back to it.
     */
    fun startTransfer(context: Context, file: FileInfo, saveTo: Uri? = null, post: Post? = null) {
        if (closed || file.id in transfers) return
        val app = context.applicationContext
        val channel = post?.let { p -> knownChannels().firstOrNull { it.id == p.channelId } }
        val transfer = Transfer(file, saveTo, DownloadHandle(), post?.id, channel)
        transfers[file.id] = transfer
        finished.remove(file.id)
        scope.launch {
            val progress = { received: Long ->
                if (file.size > 0) transfer.percent = (received * 100 / file.size).toInt().coerceIn(0, 100)
            }
            val result = io {
                if (saveTo != null) {
                    Downloads.save(this@ChatController, app, file, saveTo, transfer.handle, progress)
                    saveTo
                } else Downloads.fetch(this@ChatController, app, file, transfer.handle, progress)
            }
            transfers.remove(file.id)
            if (closed || transfer.handle.cancelled) return@launch
            val visible = (watching[file.id] ?: 0) > 0
            result.onSuccess { uri ->
                if (saveTo != null) {
                    // Lets the app still open the copy itself after a restart, if the Files app allows it.
                    runCatching {
                        app.contentResolver.takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    }
                    markSaved(file, uri)
                } else if (visible) finished[file.id] = TransferEnd.Opened(uri)
                else notice = "${file.name} is downloaded. Tap it to open."
            }.onFailure {
                reportMediaError(it)
                if (visible) finished[file.id] = TransferEnd.Failed(saveTo != null)
                else notice = "Couldn’t download ${file.name}."
            }
        }
    }

    /** Shows the message [id] in its conversation or thread, on top of the current screen. */
    fun openMessage(id: String) {
        if (!closed) scope.launch { openPostLink(id) }
    }

    /** Shows the message that [transfer]'s file is attached to. */
    fun showTransferMessage(transfer: Transfer) {
        openMessage(transfer.postId ?: return)
    }

    /** What the media viewer does with pictures; kept here so that it outlasts the screen. */
    internal var mediaActions: MediaActions? = null

    /** Runs [block] in the controller's own scope, which carries on after the screen that asked for it is gone. */
    fun background(block: suspend () -> Unit) {
        if (!closed) scope.launch { block() }
    }

    fun cancelTransfer(fileId: String) {
        transfers[fileId]?.handle?.cancel()
    }

    fun markSaved(file: FileInfo, uri: Uri) {
        savedFiles[file.id] = uri
        savedStore.add(file.id, uri)
    }
    var info: ChannelInfo? by mutableStateOf(null)
        private set
    private var infoJob: Job? = null
    /** The user's status, profile and notification settings. */
    val settings: AccountSettings by lazy {
        AccountSettings(api, session, me, scope, ::handleExpired, ::showNotice,
            channelMuted = { id, muted -> updateChannel(id) { it.copy(muted = muted, unread = it.unread && !muted) } },
            directoryChanged = onDirectoryChanged)
    }
    /** A message to a whole channel waiting for the user to confirm it. */
    internal class PingConfirm(val target: ChatTarget, val mentions: List<String>, val people: Int, val timezones: Int,
        val asMessage: Boolean)

    var pingConfirm: PingConfirm? by mutableStateOf(null)
        private set

    fun confirmPing() {
        val pending = pingConfirm ?: return
        pingConfirm = null
        send(pending.target, pending.asMessage, confirmed = true)
    }

    fun cancelPing() {
        pingConfirm = null
    }

    /** Whose profile card is open, if any. */
    var profile: ProfileCard? by mutableStateOf(null)
        private set
    private var profileJob: Job? = null
    // Something another app shared, while the user picks where it goes.
    var share: IncomingShare? by mutableStateOf(null)
        private set
    var emojis: Emojis by mutableStateOf(Emojis(image = ::emojiPicture, chooseTone = ::chooseEmojiTone))
        private set
    // The user's recent emojis, most used first.
    var recentEmoji: List<String> by mutableStateOf(emptyList())
        private set
    private var recentUsage: List<Pair<String, Int>> = emptyList()
    private val timelines = mutableStateMapOf<String, ChatTimeline>()
    private val drafts = mutableStateMapOf<String, Draft>().apply { putAll(initialDrafts) }
    private val draftWrites = mutableMapOf<String, Job>()
    private val fetches = mutableSetOf<String>()
    private val fetchAgain = mutableSetOf<String>()
    private val reconcileAgain = mutableSetOf<String>()
    private val seen = mutableMapOf<String, Long>()
    private val reading = mutableSetOf<String>()
    // Conversations the user marked unread: they stay unread until the user leaves them.
    private val heldUnread = mutableSetOf<String>()

    // Followed threads opened from the inbox while the server counts them unread. Nothing visible may be newer than
    // the server's last-viewed time (a deleted mention still counts), so reading one marks it read as of now.
    private val flaggedUnread = mutableSetOf<String>()
    private var draftRevision = 0L
    private var inboxTeam: String? = null
    private var inboxAgain = false
    private var liveJob: Job? = null
    private var syncJob: Job? = null
    private var searchJob: Job? = null
    private var messageSearchJob: Job? = null
    private var catchUpJob: Job? = null

    /** The last marking as read of a Catch up card, which Undo waits for. */
    private var catchUpWrite: Job? = null
    private var searchDebounce: Job? = null
    private var channelListJob: Job? = null
    private var mentionJob: Job? = null
    private var linkJob: Job? = null
    private val mentionCache = mutableMapOf<String, List<MentionOption>>()
    private val channelMentions = mutableMapOf<String, Boolean>()
    private val anchoring = mutableSetOf<String>()
    private var dirtyDirectory = false
    private var dirtyChannel = false
    private var reconcileChannel = false
    private var dirtyInbox = false
    private var closed = false
    val images = object : LruCache<String, Bitmap>(20 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    val target: ChatTarget? get() = path.lastOrNull()

    /** The conversation that live events keep up to date: the one open, or else the card Catch up is on. */
    private val liveTarget: ChatTarget? get() = onScreen.lastOrNull()

    /** What messages show on screen: the open conversations, or else the card Catch up is on. */
    private val onScreen: List<ChatTarget>
        get() = path.ifEmpty { listOfNotNull(catchUp?.current?.let(::catchUpTarget)) }

    /**
     * Whether anything else is unread, which Back leads toward: another conversation with new messages or a mention,
     * or, from a channel, a followed thread with unread replies. What's open doesn't count.
     */
    val unreadElsewhere: Boolean get() {
        val open = target ?: return false
        val others = knownChannels().any { (it.unread || it.mentions > 0) && (open.root != null || it.id != open.channel.id) }
        return others || (open.root == null && inbox.unread > 0)
    }
    val attachmentsAllowed: Boolean get() = session.server.attachments
    fun timeline(target: ChatTarget): ChatTimeline = timelines.getValue(target.key)
    fun draft(target: ChatTarget): Draft = drafts[target.key] ?: Draft()

    fun openChannel(channel: Channel, teamId: String? = inboxTeam) {
        val target = ChatTarget(channel, teamId = teamId)
        heldUnread -= target.key
        if (channel.unread && !closed && target.key !in anchoring) {
            openUnread(target)
            return
        }
        timelines[target.key]?.let { timelines[target.key] = it.copy(unreadFrom = null, focus = null, focusUnread = false) }
        show(target, listOf(target))
    }

    /** Opens [target] at the user's last-read point, with a line above the first unread post. */
    private fun openUnread(target: ChatTarget) {
        loadUnread(target)
        path = listOf(target)
    }

    /** [notified] is the post of the notification that asks for this, if one does. */
    private fun loadUnread(target: ChatTarget, notified: String? = null) {
        val previous = timelines[target.key]
        timelines[target.key] = ChatTimeline(
            target,
            focusRequest = previous?.focusRequest ?: 0,
            jumpToLatest = previous?.jumpToLatest ?: 0,
        )
        anchoring += target.key
        scope.launch {
            io { api.unread(session, target.channel, me) }.onSuccess { (page, lastViewed) ->
                anchoring -= target.key
                update(target) {
                    val loaded = withUnread(it.copy(posts = ordered(page.posts), older = page.older, newer = page.newer,
                        loading = false, error = null), lastViewed)
                    if (notified == null || loaded.unreadFrom != null) return@update loaded
                    // Read already, elsewhere perhaps. Still go to what the notification is about, or the list
                    // would stay wherever it was last left.
                    val post = loaded.posts.firstOrNull { post -> post.id == notified } ?: loaded.posts.firstOrNull()
                    loaded.copy(focus = post?.id, focusRequest = loaded.focusRequest + 1, focusUnread = false)
                }
            }.onFailure { error ->
                anchoring -= target.key
                // Show the latest messages instead.
                if (!handleExpired(error)) refresh(target)
            }
        }
    }

    /** Focuses the oldest loaded post by someone else after [since], if there is one. */
    private fun withUnread(timeline: ChatTimeline, since: Long): ChatTimeline {
        val first = timeline.posts.lastOrNull { it.created > since && it.authorId != me.id }
            ?: return timeline.copy(unreadFrom = null, unreadSince = null)
        return timeline.copy(unreadFrom = first.id, unreadSince = null, focus = first.id,
            focusRequest = timeline.focusRequest + 1, focusUnread = true)
    }

    fun openThread(target: ChatTarget, post: Post) {
        val thread = ChatTarget(target.channel, post, target.teamId)
        showThread(thread, listOf(target, thread), inbox.threads.firstOrNull { it.root.id == post.id })
    }

    /**
     * Shows a thread, and scrolls to its first unread reply if it has any. The server says whether it does; [followed],
     * from the thread list, stands in if asking fails. The list alone only holds the threads it has loaded.
     */
    private fun showThread(target: ChatTarget, newPath: List<ChatTarget>, followed: FollowedThread?) {
        heldUnread -= target.key
        val since = followed?.takeIf { it.unread }?.lastViewedAt
        timelines[target.key] = (timelines[target.key] ?: ChatTimeline(target))
            .copy(unreadFrom = null, unreadSince = since, askUnread = true, focus = null, focusUnread = false)
        show(target, newPath)
    }

    /** A link to [post] that opens it in Mattermost, including this app. */
    fun permalink(post: Post): String = "${session.server.address.url}/_redirect/pl/${post.id}"

    /** Whether [post] can be marked unread in [target]: any post in a channel, or a reply in a followed thread. */
    fun canMarkUnread(target: ChatTarget, post: Post): Boolean {
        if (post.system) return false
        val root = target.root ?: return true
        return post.id == root.id || (target.teamId != null && timeline(target).root?.following == true)
    }

    /** Marks [target] unread from [post] on, and keeps it unread while it stays open. */
    fun markUnread(target: ChatTarget, post: Post) {
        val team = target.teamId
        val inThread = target.root != null && post.id != target.root.id
        if (closed || (inThread && team == null)) return
        scope.launch {
            io {
                if (inThread) api.markThreadUnread(session, team!!, target.root!!.id, post.id)
                else api.markUnread(session, me, post.id)
            }.onSuccess {
                val held = if (inThread) target.key else target.channel.id
                heldUnread += held
                if (held != target.key) heldUnread += target.key
                seen.remove(held)
                timelines[held]?.let { update(it.target) { timeline -> timeline.copy(unreadFrom = post.id) } }
                if (inThread) reloadInbox() else onDirectoryChanged()
                notice = "Marked as unread"
            }.onFailure {
                if (!handleExpired(it)) notice = "Couldn’t mark this message unread. Try again."
            }
        }
    }

    fun setTeam(teamId: String?) {
        if (inboxTeam == teamId) return
        inboxTeam = teamId
        inbox = ThreadInbox()
        closeCatchUp()
        messageSearchJob?.cancel()
        searchDebounce?.cancel()
        channelListJob?.cancel()
        if (messageSearch != null) messageSearch = if (teamId == null) null else MessageSearch()
        if (messageSearch != null) loadSearchChannels()
        reloadInbox()
    }

    fun openInbox() {
        if (inboxTeam == null) return
        inboxOpen = true
        reloadInbox()
    }

    /** Opens a followed thread at its first unread reply, or at the message [at]. */
    fun openInboxThread(channel: Channel, thread: FollowedThread, at: String? = null) {
        if (thread.unread) {
            seen.remove(thread.root.id)
            flaggedUnread += thread.root.id
        } else seen[thread.root.id] = thread.lastViewedAt
        if (at != null) {
            heldUnread -= thread.root.id
            openThreadAt(channel, thread.root, at)
            return
        }
        val target = ChatTarget(channel, thread.root, inboxTeam)
        showThread(target, listOf(target), thread)
    }

    fun reloadInbox(older: Boolean = false) {
        val team = inboxTeam ?: return
        if (closed) return
        if (inbox.loading) {
            if (!older) inboxAgain = true
            return
        }
        val previous = inbox
        val cursor = if (older) previous.older ?: return else null
        val unreadOnly = previous.unreadOnly
        inbox = previous.copy(loading = true, error = null)
        scope.launch {
            io { api.followedThreads(session, team, cursor, unreadOnly) }.onSuccess { page ->
                // A page for the other list arrives after the user switched lists; that list is loading already.
                if (!closed && inboxTeam == team && inbox.unreadOnly == unreadOnly) {
                    if (older) {
                        inbox = page.copy(threads = (previous.threads + page.threads).distinctBy { it.root.id })
                    } else {
                        inbox = page
                    }
                }
            }.onFailure {
                if (!handleExpired(it) && inboxTeam == team && inbox.unreadOnly == unreadOnly) {
                    inbox = previous.copy(error = "Couldn’t load followed threads. Try again.")
                }
            }
            if (inboxTeam == team && inboxAgain) {
                inboxAgain = false
                reloadInbox()
            }
        }
    }

    /** Lists only the threads with unread replies, or all of them. */
    fun showUnreadThreads(unreadOnly: Boolean) {
        if (inbox.unreadOnly == unreadOnly) return
        inbox = ThreadInbox(unread = inbox.unread, mentions = inbox.mentions, unreadOnly = unreadOnly)
        inboxAgain = false
        reloadInbox()
    }

    fun markAllThreadsRead() {
        val team = inboxTeam ?: return
        if (closed) return
        scope.launch {
            io { api.markAllThreadsRead(session, team) }.onSuccess {
                if (inboxTeam == team) reloadInbox()
            }.onFailure {
                if (!handleExpired(it)) notice = "Couldn’t mark threads as read. Try again."
            }
        }
    }

    /** Starts going through the unread ones among [channels] and the team's followed threads. */
    fun openCatchUp(channels: List<Channel>, teamId: String?) {
        if (closed) return
        closeCatchUp()
        if (teamId == null) {
            catchUp = CatchUp(catchUpQueue(channels), teamId)
            loadCatchUp()
            return
        }
        catchUp = CatchUp(emptyList(), teamId, loading = true)
        catchUpJob = scope.launch {
            val result = io { api.followedThreads(session, teamId, null, unreadOnly = true) }
            if (result.exceptionOrNull()?.let { handleExpired(it) } == true) return@launch
            val page = result.getOrNull()
            val queue = catchUpQueue(channels, page?.threads.orEmpty())
            val others = (page?.unread ?: inbox.unread) - queue.count { it.thread != null }
            catchUp = CatchUp(queue, teamId, otherThreads = others.coerceAtLeast(0))
            loadCatchUp()
        }
    }

    /** Where the messages of a Catch up item are: its timeline is that of the conversation or thread. */
    fun catchUpTarget(item: CatchUpItem): ChatTarget = ChatTarget(item.channel, item.thread?.root, catchUp?.teamId)

    /** How many new messages the card of [item] has loaded. */
    fun catchUpNew(item: CatchUpItem): Int =
        timeline(catchUpTarget(item)).let { newMessages(it.posts, it.unreadFrom, me.id) }

    /** Loads the messages of the item on screen and of the next one, so that they are there when it comes up. */
    private fun loadCatchUp() {
        val state = catchUp ?: return
        for ((position, item) in state.items.drop(state.index).take(2).withIndex()) {
            if (catchUpLoaded.add(item.key)) loadCatchUp(item)
            // The next card was loaded a while ago, and live events only kept the one on screen up to date.
            else if (position == 0 && !timeline(catchUpTarget(item)).loading) refresh(catchUpTarget(item), quiet = true)
        }
    }

    /** Loads the messages around what is unread in [item]; also to try again after that failed. */
    fun loadCatchUp(item: CatchUpItem) {
        val target = catchUpTarget(item)
        val thread = item.thread
        if (thread == null) {
            loadUnread(target)
        } else {
            timelines[target.key] = ChatTimeline(target, unreadSince = thread.lastViewedAt,
                focusRequest = timelines[target.key]?.focusRequest ?: 0)
            refresh(target)
        }
    }

    /** Opens the thread of a message on a card, leaving the card to come back to. */
    fun catchUpOpenThread(target: ChatTarget, post: Post) {
        // Should the thread be a card of its own further on, it loads again when it comes up.
        catchUpLoaded -= post.id
        val thread = ChatTarget(target.channel, post, target.teamId)
        showThread(thread, listOf(thread), inbox.threads.firstOrNull { it.root.id == post.id })
    }

    /**
     * Marks the item on screen read and moves on to the next. What the card didn't show, because it came after the
     * card loaded, stays unread: it would be read unseen.
     */
    fun catchUpRead() {
        val state = catchUp ?: return
        val item = state.current ?: return
        val shown = timeline(catchUpTarget(item))
        val channel = item.channel
        val thread = item.thread
        val team = state.teamId
        // Without a settled list there is nothing to compare with; a window around older posts isn't meant to show the latest.
        val known = !shown.loading && shown.error == null && shown.newer == null
        val newest = shown.posts.maxOfOrNull { it.created } ?: 0L
        val shownIds = shown.posts.mapTo(HashSet()) { it.id }
        // Undo marks it unread from here, so it has to be something the card showed: the first unread post, or
        // when none can be told (a mention only, say) the newest one by someone else, which leaves that much unread.
        val firstUnread = (if (thread == null) shown.unreadFrom
        else shown.posts.lastOrNull { it.created > thread.lastViewedAt && it.authorId != me.id }?.id)
            ?: shown.posts.firstOrNull { it.authorId != me.id }?.id ?: shown.posts.firstOrNull()?.id
        catchUp = state.copy(index = state.index + 1, read = state.read + 1,
            last = CatchUpDone(item, true, firstUnread), returned = null)
        loadCatchUp()
        catchUpWrite = scope.launch {
            io {
                if (thread == null) {
                    val unseen = if (!known) null else api.posts(session, channel).posts
                        .filter { it.id !in shownIds && it.created > newest && it.authorId != me.id }
                        .minByOrNull { it.created }
                    api.markViewed(session, channel)
                    unseen?.also { api.markUnread(session, me, it.id) }
                } else {
                    api.markThreadViewed(session, team!!, thread.root.id,
                        if (known) maxOf(thread.lastReplyAt, newest) else maxOf(thread.lastReplyAt, System.currentTimeMillis()))
                    null
                }
            }.onSuccess { unseen ->
                if (unseen != null) {
                    // Some of it is still unread, so the conversation is too.
                    updateChannel(channel.id) { it.copy(unread = true) }
                    return@onSuccess
                }
                onRead(item.key)
                if (thread != null) reloadInbox()
                else if (!updateChannel(channel.id) { it.copy(unread = false, mentions = 0) }) onDirectoryChanged()
            }.onFailure {
                val name = if (thread == null) channel.title else "the thread in ${channel.title}"
                if (!handleExpired(it)) notice = "Couldn’t mark $name as read."
            }
        }
    }

    /** Leaves the item on screen unread and moves on to the next. */
    fun catchUpSkip() {
        val state = catchUp ?: return
        val item = state.current ?: return
        catchUp = state.copy(index = state.index + 1, last = CatchUpDone(item, read = false), returned = null)
        loadCatchUp()
    }

    /** Takes back what was done to the last card, marking it unread again if it was read, and brings it back. */
    fun catchUpUndo() {
        val state = catchUp ?: return
        val done = state.last ?: return
        catchUp = state.copy(
            index = state.index - 1, read = if (done.read) state.read - 1 else state.read,
            last = null, returned = done,
        )
        loadCatchUp()
        val firstUnread = done.firstUnread
        if (!done.read || firstUnread == null) return
        val item = done.item
        val channel = item.channel
        val thread = item.thread
        val team = state.teamId
        val earlier = catchUpWrite
        scope.launch {
            // Behind the marking as read, or it would undo the undo.
            earlier?.join()
            io {
                if (thread == null) api.markUnread(session, me, firstUnread)
                else api.markThreadUnread(session, team!!, thread.root.id, firstUnread)
            }.onSuccess {
                if (thread != null) reloadInbox()
                else if (!updateChannel(channel.id) { it.copy(unread = true, mentions = channel.mentions) }) onDirectoryChanged()
            }.onFailure {
                val name = if (thread == null) channel.title else "the thread in ${channel.title}"
                if (!handleExpired(it)) notice = "Couldn’t mark $name as unread again."
            }
        }
    }

    /** Opens the conversation or thread on screen, which reads it; coming back from it shows the next one. */
    fun catchUpOpen() = openCatchUpConversation(null)

    /** Like [catchUpOpen], but scrolls to [post], the message that was tapped. */
    fun catchUpOpenAt(post: Post) = openCatchUpConversation(post)

    private fun openCatchUpConversation(post: Post?) {
        val state = catchUp ?: return
        val item = state.current ?: return
        catchUp = state.copy(index = state.index + 1, read = state.read + 1, last = null, returned = null)
        loadCatchUp()
        val thread = item.thread
        when {
            thread != null -> openInboxThread(item.channel, thread, post?.id)
            post == null -> openChannel(item.channel, state.teamId)
            else -> openChannelAt(item.channel, post.id)
        }
    }

    fun closeCatchUp() {
        catchUpJob?.cancel()
        catchUp = null
        catchUpLoaded.clear()
    }

    /** Leaves Catch up for the followed threads, for those it didn't go through. */
    fun catchUpThreads() {
        closeCatchUp()
        openInbox()
    }

    fun toggleFollow(target: ChatTarget) {
        val team = target.teamId ?: return
        val root = timeline(target).root ?: return
        if (followBusy) return
        followBusy = true
        scope.launch {
            io { api.followThread(session, team, root.id, !root.following) }.onSuccess {
                val changed = root.copy(following = !root.following)
                update(target) { it.copy(root = changed) }
                timelines[target.channel.id]?.let { channel ->
                    update(channel.target) { it.copy(posts = it.posts.map { post ->
                        if (post.id == root.id) post.copy(following = changed.following) else post
                    }) }
                }
                reloadInbox()
            }.onFailure {
                if (!handleExpired(it)) update(target) { it.copy(error = "Couldn’t update followed threads.") }
            }
            followBusy = false
        }
    }

    private fun show(target: ChatTarget, newPath: List<ChatTarget>) {
        if (closed) return
        timelines[target.key] = timelines[target.key] ?: ChatTimeline(target)
        path = newPath
        refresh(target)
    }

    /** The screen that is showing, see [screenOf]. */
    val screen: ScreenSpec get() = screenOf(info, target, inboxOpen, catchUp, messageSearch)

    /**
     * The screen [back] leads to, shown under this one as the back gesture drags it away; null where Back only closes
     * something on this screen, like a picture or a draft. Follows [back], which decides.
     */
    fun screenBelow(): ScreenSpec? = when {
        media != null -> null
        info != null -> screenOf(null, target, inboxOpen, catchUp, messageSearch)
        directorySearch != null -> null
        target?.let { edits[it.key]?.busy == false } == true -> null
        target?.let { it.key in quotes } == true -> null
        path.isNotEmpty() -> screenOf(null, path.getOrNull(path.size - 2), inboxOpen, catchUp, messageSearch)
        inboxOpen -> screenOf(null, null, false, catchUp, messageSearch)
        catchUp != null -> screenOf(null, null, false, null, messageSearch)
        messageSearch != null -> if (messageSearch?.fromThreads == true) ScreenSpec.Inbox else ScreenSpec.Directory
        else -> null
    }

    fun back() {
        when {
            media != null -> media = null
            info != null -> closeInfo()
            directorySearch != null -> closeSearch()
            // Leaving the message being edited behind comes before leaving its conversation.
            target?.let { edits[it.key]?.busy == false } == true -> cancelEdit(target!!)
            target?.let { it.key in quotes } == true -> cancelQuote(target!!)
            path.isNotEmpty() -> {
                heldUnread -= path.last().key
                path = path.dropLast(1)
                val revealed = target
                when {
                    // Keep a window around a search result; its Jump to latest button returns to the latest messages.
                    revealed != null -> if (timeline(revealed).newer == null) refresh(revealed)
                    inboxOpen -> reloadInbox()
                    messageSearch == null -> onDirectoryChanged()
                }
            }
            inboxOpen -> inboxOpen = false
            catchUp != null -> closeCatchUp()
            messageSearch != null -> {
                val threads = messageSearch?.fromThreads == true
                closeMessageSearch()
                if (threads) openInbox()
            }
            share != null -> cancelShare()
        }
    }

    fun openMessageSearch() {
        if (inboxTeam == null || closed) return
        inboxOpen = false
        messageSearch = messageSearch ?: MessageSearch()
        if (messageSearch?.joinable == null) loadSearchChannels()
    }

    /** Fetches the channels that search can offer beyond those the user is in. */
    private fun loadSearchChannels() {
        val team = inboxTeam ?: return
        channelListJob?.cancel()
        channelListJob = scope.launch {
            // Each can fail without the other: not being allowed to see archived channels shouldn't hide the rest.
            val joinable = io { api.publicChannels(session, team) }
            val archived = io { api.archivedChannels(session, team) }
            if (closed || inboxTeam != team) return@launch
            joinable.exceptionOrNull()?.let { if (handleExpired(it)) return@launch }
            val joined = knownChannels().map { it.id }.toSet()
            messageSearch = messageSearch?.copy(
                joinable = joinable.getOrNull()?.filter { it.id !in joined }.orEmpty(),
                archived = archived.getOrNull().orEmpty(),
                channelsError = joinable.isFailure,
            )
        }
    }

    fun showAllSearchChannels() {
        messageSearch = messageSearch?.copy(showAllChannels = true)
    }

    /** Joins [channel], found by search, and opens it. */
    fun joinSearchChannel(channel: Channel) {
        val search = messageSearch ?: return
        if (search.joining != null || closed) return
        messageSearch = search.copy(joining = channel.id, error = null)
        val team = inboxTeam
        scope.launch {
            io { api.join(session, me, channel) }.onSuccess {
                if (closed) return@onSuccess
                messageSearch = messageSearch?.copy(
                    joining = null,
                    joinable = messageSearch?.joinable?.filter { it.id != channel.id },
                )
                onDirectoryChanged()
                openChannel(channel, team)
            }.onFailure {
                if (!handleExpired(it)) {
                    messageSearch = messageSearch?.copy(joining = null, error = "Couldn’t join ${channel.title}. Try again.")
                }
            }
        }
    }

    val username: String get() = me.username

    /** Searches for messages that mention the user, like Mattermost's Recent mentions. */
    fun openRecentMentions() {
        if (inboxTeam == null || closed) return
        val fromThreads = inboxOpen
        inboxOpen = false
        messageSearch = MessageSearch(query = "@${me.username}", fromThreads = fromThreads)
        submitMessageSearch()
    }

    private fun closeMessageSearch() {
        messageSearchJob?.cancel()
        searchDebounce?.cancel()
        channelListJob?.cancel()
        messageSearch = null
        onDirectoryChanged()
    }

    /** Takes what was typed. Messages are searched for once typing pauses, channels at every key. */
    fun editMessageSearch(query: String) {
        val search = messageSearch ?: return
        searchDebounce?.cancel()
        if (query.isBlank()) {
            messageSearchJob?.cancel()
            messageSearch = search.copy(query = query, submitted = "", results = emptyList(), page = 0, more = false,
                loading = false, error = null, showAllChannels = false)
            return
        }
        messageSearch = search.copy(query = query, showAllChannels = false)
        if (!worthSearchingWhileTyping(query)) return
        searchDebounce = scope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            if (messageSearch?.query == query && messageSearch?.submitted != query.trim()) submitMessageSearch()
        }
    }

    fun submitMessageSearch(more: Boolean = false) {
        val search = messageSearch ?: return
        val team = inboxTeam ?: return
        val terms = if (more) search.submitted else search.query.trim()
        if (terms.isEmpty() || (more && (!search.more || search.loading))) return
        val page = if (more) search.page + 1 else 0
        messageSearchJob?.cancel()
        // The last results stay until the new ones arrive, so the list doesn't empty at every pause in typing.
        val start = if (more) search.copy(loading = true, error = null) else
            search.copy(submitted = terms, page = 0, more = false, loading = true, error = null)
        messageSearch = start
        val known = knownChannels().associateBy { it.id }
        messageSearchJob = scope.launch {
            io { api.searchPosts(session, team, terms, page, me, known) }.onSuccess { result ->
                if (messageSearch?.submitted != terms || inboxTeam != team) return@onSuccess
                messageSearch = messageSearch?.copy(
                    results = if (more) (start.results + result.results).distinctBy { it.post.id } else result.results,
                    page = page,
                    more = result.more,
                    loading = false,
                )
            }.onFailure {
                if (!handleExpired(it) && messageSearch?.submitted == terms) {
                    messageSearch = messageSearch?.copy(loading = false, error = when {
                        it is HttpError && it.status == 400 -> "Mattermost couldn’t understand this search."
                        else -> "Couldn’t search messages. Try again."
                    })
                }
            }
        }
    }

    /** Opens a search result at the matching post: in its channel for root posts, or in its thread. */
    fun openSearchResult(result: SearchResult) {
        val search = messageSearch ?: return
        if (search.opening != null || closed) return
        val post = result.post
        if (post.rootId.isBlank()) {
            openChannelAt(result.channel, post.id)
            return
        }
        messageSearch = search.copy(opening = post.id, error = null)
        scope.launch {
            io { api.post(session, post.rootId) }.onSuccess { root ->
                val current = messageSearch ?: return@onSuccess
                messageSearch = current.copy(opening = null)
                openThreadAt(result.channel, root, post.id)
            }.onFailure {
                if (!handleExpired(it)) messageSearch = messageSearch?.copy(
                    opening = null,
                    error = if (it is HttpError && it.status in listOf(403, 404)) {
                        "This message is no longer available."
                    } else "Couldn’t open this message. Try again.",
                )
            }
        }
    }

    /**
     * Opens a permalink to a post on this server on top of the current screen, so that Back returns to it.
     * Returns false for links that aren't permalinks; those open in the browser.
     */
    fun openLink(url: String): Boolean {
        val link = parseServerLink(url, session.server.address.url) ?: return false
        if (closed || linkJob?.isActive == true) return true
        linkJob = scope.launch {
            when (link) {
                is ServerLink.Post -> openPostLink(link.id)
                is ServerLink.Channel -> openChannelLink {
                    // A direct message's name is the two user ids, and it belongs to no team.
                    val ids = link.name.split("__")
                    if (ids.size == 2) api.direct(session, me, api.person(session, ids.firstOrNull { it != me.id } ?: me.id))
                    else api.channelByName(session, link.team, link.name, me)
                }
                is ServerLink.Direct -> openChannelLink {
                    api.direct(session, me, api.user(session, link.username))
                }
            }
        }
        return true
    }

    /**
     * Opens what a notification is about: the thread it names, or else the channel, at its first unread message.
     * A thread with nothing unread opens at the notification's reply.
     * [rootId] is empty for a message outside a followed thread.
     */
    fun openNotification(channelId: String, rootId: String, postId: String) {
        if (closed || channelId.isBlank()) return
        scope.launch {
            io {
                val channel = knownChannels().firstOrNull { it.id == channelId } ?: api.channel(session, channelId, me)
                val root = rootId.takeIf { it.isNotBlank() }?.let { api.post(session, it) }
                val team = channel.teamId.ifBlank { inboxTeam }
                // Failing leaves the notification's reply to go to.
                val unreadSince = if (root == null || team == null) null
                else runCatching { api.unreadThreadSince(session, team, root.id) }.getOrNull()
                Triple(channel, root, unreadSince)
            }.onSuccess { (channel, root, unreadSince) ->
                if (closed) return@onSuccess
                if (root == null) openNotifiedChannel(channel, postId)
                else openThreadAt(channel, root, postId.ifBlank { root.id }, unreadSince = unreadSince)
            }.onFailure {
                if (!handleExpired(it)) notice = if (it is HttpError && it.status in listOf(403, 404)) {
                    "This conversation isn’t available to you."
                } else "Couldn’t open this conversation. Try again."
            }
        }
    }

    /**
     * Opens [channel] at its first unread message, which the server is asked about: the channel list can be older than
     * the notification, as when the app starts from its cache to open it.
     */
    private fun openNotifiedChannel(channel: Channel, postId: String) {
        val target = ChatTarget(channel, teamId = inboxTeam)
        heldUnread -= target.key
        if (target.key !in anchoring) loadUnread(target, notified = postId)
        path = listOf(target)
    }

    /**
     * The channels to offer for the `~` being typed, with [prefix] after it: the ones the user is in, not direct
     * messages. Without a prefix, those with news and the most recently active.
     */
    fun suggestChannels(prefix: String): List<Channel> {
        val channels = knownChannels().filter { !it.isDirect && !it.archived }
        return if (prefix.isEmpty()) recentChannels(channels, 20)
        else channelHits(prefix, channels, emptyList(), emptyList()).map { it.channel }.take(20)
    }

    // The public channels the user isn't in that the server found for what was typed after a `~`, by that text, and
    // by name for those found so far.
    private val lookedUpChannels = mutableMapOf<String, List<Channel>>()
    private val unjoinedChannels = mutableMapOf<String, Channel>()
    private var channelLookupJob: Job? = null

    /** The text after the `~` that [lookedUp] is for, and what the server found for it. */
    var channelLookup: Pair<String, List<Channel>>? by mutableStateOf(null)
        private set

    /**
     * Asks the server for the public channels beyond the user's own that [prefix], typed after a `~`, matches, once
     * typing pauses. Null or empty stops asking.
     */
    fun lookUpChannels(prefix: String?) {
        channelLookupJob?.cancel()
        val team = inboxTeam
        if (prefix.isNullOrEmpty() || team == null || closed) return
        lookedUpChannels[prefix]?.let {
            channelLookup = prefix to it
            return
        }
        channelLookupJob = scope.launch {
            delay(250)
            io { api.searchPublicChannels(session, team, prefix) }.onSuccess { found ->
                if (closed) return@onSuccess
                val joined = knownChannels().map { it.id }.toSet()
                val others = found.filter { it.id !in joined && !it.isDirect }
                if (lookedUpChannels.size > 100) lookedUpChannels.clear()
                lookedUpChannels[prefix] = others
                for (channel in others) unjoinedChannels[channel.slug] = channel
                channelLookup = prefix to others
            }.onFailure { handleExpired(it) }
        }
    }

    private fun mentionedChannel(name: String): Channel? =
        knownChannels().firstOrNull { !it.isDirect && it.slug == name } ?: unjoinedChannels[name]

    /** The name of the channel a `~name` mention is of, if the user is in it or the server offered it: not a direct message. */
    fun channelNamed(name: String): String? = mentionedChannel(name)?.slug

    /** Opens the channel a `~name` mention is of, on top of the current screen. */
    fun openChannelNamed(name: String) {
        val channel = mentionedChannel(name)
        if (closed || channel == null || linkJob?.isActive == true) return
        linkJob = scope.launch { openChannelLink { channel } }
    }

    /** Opens a link that Android handed to the app. */
    fun openExternalLink(url: String) {
        if (!openLink(url)) notice = "This link is for a different server."
    }

    private suspend fun openPostLink(id: String) {
        io {
            val post = api.post(session, id)
            val channel = knownChannels().firstOrNull { it.id == post.channelId }
                ?: api.channel(session, post.channelId, me)
            val root = post.rootId.takeIf { it.isNotBlank() }?.let { api.post(session, it) }
            Triple(post, channel, root)
        }.onSuccess { (post, channel, root) ->
            if (closed) return@onSuccess
            if (root == null) openChannelAt(channel, post.id, stacked = true)
            else openThreadAt(channel, root, post.id, stacked = true)
        }.onFailure {
            if (!handleExpired(it)) notice = if (it is HttpError && it.status in listOf(403, 404)) {
                "This message is no longer available."
            } else "Couldn’t open this link. Try again."
        }
    }

    private suspend fun openChannelLink(find: () -> Channel) {
        io(find).onSuccess { found ->
            if (closed) return@onSuccess
            val channel = knownChannels().firstOrNull { it.id == found.id } ?: found
            val target = ChatTarget(channel, teamId = channel.teamId.ifBlank { null } ?: inboxTeam)
            heldUnread -= target.key
            show(target, pathTo(target, stacked = true))
        }.onFailure {
            if (!handleExpired(it)) notice = if (it is HttpError && it.status in listOf(403, 404)) {
                "This conversation isn’t available to you."
            } else "Couldn’t open this link. Try again."
        }
    }

    fun clearNotice() {
        notice = null
    }

    /** Shows [message] in a toast, for what failed outside the conversations, such as moving one in the sidebar. */
    fun showNotice(message: String) {
        notice = message
    }

    fun clearBrowse() {
        browse = null
    }

    /** The posts to show in [target]: its timeline plus any replies only this user sees. */
    fun posts(target: ChatTarget): List<Post> {
        val timeline = timeline(target)
        val extra = ephemeral[target.key].orEmpty()
        return if (extra.isEmpty() || timeline.newer != null) timeline.posts else ordered(timeline.posts + extra)
    }

    fun dismiss(target: ChatTarget, post: Post) {
        ephemeral[target.key] = ephemeral[target.key].orEmpty().filter { it.id != post.id }
    }

    private fun addEphemeral(row: org.json.JSONObject) {
        scope.launch {
            io { api.ephemeralPost(session, row) }.onSuccess { post ->
                if (closed) return@onSuccess
                val key = post.rootId.ifBlank { post.channelId }
                ephemeral[key] = ephemeral[key].orEmpty().filter { it.id != post.id } + post
                val target = target
                if (target?.key == key && timeline(target).newer == null) update(target) {
                    it.copy(jumpToLatest = it.jumpToLatest + 1)
                }
            }
        }
    }

    /** Applies an edit or deletion, which for a post only this user sees comes only over the websocket. */
    private fun onPostChanged(event: LiveEvent.PostChanged) {
        val id = event.post?.optString("id")
        val key = ephemeral.entries.firstOrNull { (_, posts) -> posts.any { it.id == id } }?.key
        if (key == null || event.post == null) {
            val changed = event.changed
            scheduleSync(
                directory = changed.workspace,
                channel = changed.channelId == liveTarget?.channel?.id && changed.channelId != null,
                threads = changed.channelId != null,
                reconcile = changed.reconcile && changed.channelId == liveTarget?.channel?.id,
            )
            return
        }
        if (event.deleted) {
            ephemeral[key] = ephemeral[key].orEmpty().filter { it.id != id }
            return
        }
        scope.launch {
            io { api.ephemeralPost(session, event.post) }.onSuccess { post ->
                if (!closed) ephemeral[key] = ephemeral[key].orEmpty().map { if (it.id == post.id) post else it }
            }
        }
    }

    /** The post whose button or menu is being answered; its other buttons wait meanwhile. */
    var actionRunning: String? by mutableStateOf(null)
        private set

    /** Presses a button on [post], or picks [option] from a menu. Updates come back over the websocket. */
    fun runAction(post: Post, action: CardAction, option: String? = null) {
        if (actionRunning != null) return
        actionRunning = post.id
        scope.launch {
            io { api.postAction(session, post.id, action, option) }.onFailure { error ->
                if (!handleExpired(error)) notice = (error as? HttpError)?.message?.takeIf { it.isNotBlank() }
                    ?: "Couldn’t reach the integration. Try again."
            }
            actionRunning = null
        }
    }

    /** The path after opening [target]: just [target], or on top of the current path without repeating it. */
    private fun pathTo(target: ChatTarget, stacked: Boolean): List<ChatTarget> {
        if (!stacked) return listOf(target)
        val existing = path.indexOfFirst { it.key == target.key }
        return (if (existing >= 0) path.take(existing) else path) + target
    }

    private fun openChannelAt(channel: Channel, postId: String, stacked: Boolean = false) {
        val target = ChatTarget(channel, teamId = inboxTeam)
        val previous = timelines[target.key]
        // Its messages are already here: keep them, so that the list can glide to the one linked.
        if (previous != null && !previous.loading && previous.error == null && previous.posts.any { it.id == postId }) {
            timelines[target.key] = previous.copy(
                focus = postId,
                focusRequest = previous.focusRequest + 1,
                focusUnread = false,
                smoothFocus = true,
            )
            path = pathTo(target, stacked)
            return
        }
        timelines[target.key] = ChatTimeline(
            target,
            // What is on screen stays until the messages around the linked one arrive, rather than going blank.
            posts = previous?.posts.orEmpty(),
            focus = postId,
            focusRequest = (previous?.focusRequest ?: 0) + 1,
            jumpToLatest = previous?.jumpToLatest ?: 0,
        )
        path = pathTo(target, stacked)
        anchoring += target.key
        scope.launch {
            io { api.around(session, channel, postId) }.onSuccess { page ->
                anchoring -= target.key
                update(target) {
                    it.copy(posts = ordered(page.posts), older = page.older, newer = page.newer, loading = false, error = null)
                }
            }.onFailure { error ->
                anchoring -= target.key
                if (!handleExpired(error)) update(target) {
                    it.copy(loading = false, focus = null, error = if (error is HttpError && error.status in listOf(403, 404)) {
                        "This message is no longer available."
                    } else "Couldn’t load this message. Try again.")
                }
            }
        }
    }

    /** Opens the thread at [focus], or at its first reply by someone else after [unreadSince], if there is one. */
    private fun openThreadAt(
        channel: Channel, root: Post, focus: String, stacked: Boolean = false, unreadSince: Long? = null,
    ) {
        val target = ChatTarget(channel, root, inboxTeam)
        val previous = timelines[target.key]
        timelines[target.key] = (previous ?: ChatTimeline(target)).copy(
            focus = focus,
            focusRequest = (previous?.focusRequest ?: 0) + 1,
            focusUnread = false,
            smoothFocus = previous != null && !previous.loading && previous.posts.any { it.id == focus },
            unreadSince = unreadSince,
        )
        path = pathTo(target, stacked)
        refresh(target)
    }

    fun focusShown(target: ChatTarget, request: Int) {
        update(target) { it.copy(focusShown = request) }
    }

    fun clearFocus(target: ChatTarget, request: Int) {
        update(target) { if (it.focusRequest == request) it.copy(focus = null) else it }
    }

    /** Leaves a window around an older post and shows the channel's latest messages. */
    fun jumpToLatest(target: ChatTarget) {
        val current = timelines[target.key] ?: return
        if (current.newer == null || target.key in anchoring) return
        timelines[target.key] = ChatTimeline(target, jumpToLatest = current.jumpToLatest + 1,
            focusRequest = current.focusRequest, unreadFrom = current.unreadFrom)
        refresh(target, reconcile = false)
    }

    fun loadNewer(target: ChatTarget) {
        val current = timeline(target)
        val cursor = current.newer ?: return
        if (current.loading || current.loadingNewer || !fetches.add(target.key)) return
        update(target) { it.copy(loadingNewer = true, newerError = false) }
        scope.launch {
            try {
                io { api.posts(session, target.channel, after = cursor) }.onSuccess { page ->
                    update(target) {
                        if (it.newer != cursor) it.copy(loadingNewer = false)
                        else it.copy(posts = ordered(page.posts + it.posts), newer = page.newer, loadingNewer = false)
                    }
                }.onFailure {
                    if (!handleExpired(it)) update(target) { it.copy(loadingNewer = false, newerError = true) }
                }
            } finally {
                fetches.remove(target.key)
                if (fetchAgain.remove(target.key)) refresh(target, quiet = true, reconcile = reconcileAgain.remove(target.key))
            }
        }
    }

    /** Looks up `@` suggestions for [query] in [target]'s channel, or hides them when [query] is null. */
    private var commandJob: Job? = null
    private val commandCache = mutableMapOf<String, List<CommandOption>>()

    /** Suggests slash commands for [input], the message being typed, or stops suggesting them if it is null. */
    fun suggestCommands(target: ChatTarget, input: String?) {
        commandJob?.cancel()
        val team = target.teamId ?: inboxTeam
        if (input == null || team == null || closed) {
            commands = null
            return
        }
        val cacheKey = "${target.channel.id}\n$input"
        commandCache[cacheKey]?.let {
            commands = CommandSuggestions(target.key, input, it)
            return
        }
        commandJob = scope.launch {
            delay(150)
            io { api.commandSuggestions(session, team, target.channel.id, target.root?.id.orEmpty(), input) }
                .onSuccess { options ->
                    if (closed) return@onSuccess
                    if (commandCache.size > 200) commandCache.clear()
                    commandCache[cacheKey] = options
                    commands = CommandSuggestions(target.key, input, options)
                }.onFailure {
                    if (!handleExpired(it)) commands = null
                }
        }
    }

    fun suggestMentions(target: ChatTarget, query: MentionQuery?) {
        mentionJob?.cancel()
        val team = target.teamId ?: inboxTeam
        if (query == null || team == null || closed) {
            mentions = null
            return
        }
        val channel = target.channel
        val cacheKey = "${channel.id}\n${query.prefix}"
        mentionCache[cacheKey]?.let {
            mentions = MentionSuggestions(target.key, query, it)
            return
        }
        mentions = mentions?.takeIf { it.key == target.key }?.copy(query = query)
        val everyoneKnown = channelMentions[channel.id]
        mentionJob = scope.launch {
            delay(150)
            io {
                val (members, others) = api.autocompleteUsers(session, team, channel.id, query.prefix)
                // Null when the permission check failed: offer no channel-wide mentions, and ask again next time.
                val everyone = when {
                    channel.type != "O" && channel.type != "P" -> false
                    everyoneKnown != null -> everyoneKnown
                    else -> try {
                        api.channelMentionsAllowed(session, team, channel)
                    } catch (e: java.io.IOException) {
                        if (e is HttpError && e.status == 401) throw e
                        null
                    }
                }
                Triple(members, others, everyone)
            }.onSuccess { (members, others, everyone) ->
                if (closed) return@onSuccess
                if (everyone != null) channelMentions[channel.id] = everyone
                val options = mentionOptions(query.prefix, members, others, everyone == true)
                if (mentionCache.size > 200) mentionCache.clear()
                if (everyone != null) mentionCache[cacheKey] = options
                mentions = MentionSuggestions(target.key, query, options)
            }.onFailure {
                if (!handleExpired(it)) mentions = null
            }
        }
    }

    private fun mentionOptions(
        prefix: String,
        members: List<Person>,
        others: List<Person>,
        everyone: Boolean,
    ): List<MentionOption> {
        fun person(person: Person, member: Boolean) = MentionOption(
            person.username,
            person.name,
            when {
                person.id == me.id -> "@${person.username} · you"
                member -> "@${person.username}"
                else -> "@${person.username} · not in this channel"
            },
            person.id,
        )
        val special = if (!everyone) emptyList() else listOf(
            MentionOption("here", "@here", "Notifies everyone online in this channel"),
            MentionOption("channel", "@channel", "Notifies everyone in this channel"),
            MentionOption("all", "@all", "Notifies everyone in this channel"),
        ).filter { it.handle.startsWith(prefix) }
        return members.map { person(it, true) } + special + others.map { person(it, false) }
    }

    fun openMedia(post: Post, file: FileInfo) {
        val visual = post.files.filter { it.isVideo || it.isImage }
        val index = visual.indexOf(file)
        if (index >= 0) media = ChatMedia(visual, index, post)
    }

    /** Shows the pictures among a draft's [files] large, starting with [file]. */
    fun openDraftImage(files: List<Attachment>, file: Attachment) {
        val images = files.filter { it.mime.startsWith("image/") }
        val index = images.indexOfFirst { it.uri == file.uri }
        if (index >= 0) media = ChatMedia(images.map {
            LocalImage(it.uri, it.name, animated = it.mime == "image/gif" || it.mime == "image/webp")
        }, index)
    }

    fun openImage(image: WebImage, post: Post? = null) {
        media = ChatMedia(listOf(image), 0, post)
    }

    /** The other person in a direct message, or null for other channels. */
    fun peerId(channel: Channel): String? =
        if (channel.type == "D") channel.slug.split("__").firstOrNull { it != me.id } ?: me.id else null

    fun owns(post: Post): Boolean = !post.system && post.authorId == me.id

    fun reacted(reactions: List<Reaction>): Boolean = reactions.any { it.userId == me.id }

    fun isMe(userId: String): Boolean = userId == me.id

    private var customEmojiJob: Job? = null

    private fun loadCustomEmoji() {
        if (customEmojiJob?.isActive == true) return
        customEmojiJob = scope.launch {
            io { api.customEmoji(session) }
                .onSuccess { list -> emojis = emojis.copy(custom = list.associateBy { it.name }) }
                .onFailure { handleExpired(it) }
        }
    }

    private var toneStore: SharedPreferences? = null

    /** Makes [tone], an index into [toneSuffixes], the skin tone emojis come in, until another is chosen. */
    private fun chooseEmojiTone(tone: Int) {
        emojis = emojis.copy(tone = tone)
        toneStore?.edit()?.putInt("skin_tone", tone)?.apply()
    }

    fun loadEmoji(assets: AssetManager, preferences: SharedPreferences? = null) {
        toneStore = preferences
        preferences?.getInt("skin_tone", 0)?.takeIf { it in toneSuffixes.indices }?.let { emojis = emojis.copy(tone = it) }
        loadCustomEmoji()
        scope.launch {
            io { EmojiTable.load(assets) }.onSuccess { emojis = emojis.copy(table = it) }
            io { api.recentEmoji(session, me) }.onSuccess { usage ->
                recentUsage = usage
                recentEmoji = usage.asReversed().map { it.first }
            }
        }
    }

    init {
        // The pictures kept from the last run, ready before the lists ask for them.
        scope.launch {
            val kept = io { avatarStore.versions() }.getOrDefault(emptyMap())
            api.rememberPictures(kept)
            for ((id, version) in kept) {
                val key = "avatar:$id:$version"
                if (images.get(key) != null) continue
                io { avatarStore.read(id, version)?.let { decodeSmall(it, 192) } }.getOrNull()?.let { images.put(key, it) }
            }
        }
    }

    private val avatarLoads = mutableMapOf<String, Deferred<Bitmap?>>()
    private val missingAvatars = mutableSetOf<String>()

    /**
     * [userId]'s profile picture, or null if they have none, the app hasn't seen them yet, or it didn't load. Each
     * picture loads once at a time, and one that failed isn't tried again until it changes.
     */
    /** [userId]'s picture if it is in memory already, so that it can show in the first frame. */
    fun cachedAvatar(userId: String): Bitmap? {
        val version = api.pictureVersion(userId)?.takeIf { it > 0 } ?: return null
        return images.get("avatar:$userId:$version")
    }

    suspend fun avatar(userId: String): Bitmap? {
        val version = api.pictureVersion(userId)?.takeIf { it > 0 } ?: return null
        val key = "avatar:$userId:$version"
        images.get(key)?.let { return it }
        if (key in missingAvatars) return null
        val load = avatarLoads.getOrPut(key) {
            scope.async {
                io {
                    avatarStore.read(userId, version)?.let { kept -> runCatching { decodeSmall(kept, 192) }.getOrNull() }
                        ?: api.userImage(session, userId, version).let { data ->
                            runCatching { avatarStore.write(userId, version, data) }
                            decodeSmall(data, 192)
                        }
                }
                    .onSuccess { images.put(key, it) }
                    .onFailure { missingAvatars += key }
                    .getOrNull()
                    .also { avatarLoads.remove(key) }
            }
        }
        return load.await()
    }

    private fun decodeSmall(data: ByteArray, size: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
        return BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw java.io.IOException()
    }

    // The files of animated emojis: each place showing one decodes its own animation from them.
    private val animatedEmoji = object : LruCache<String, ByteArray>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    private suspend fun emojiPicture(emoji: CustomEmoji): Drawable? {
        val key = "emoji:${emoji.id}"
        images.get(key)?.let { return it.toDrawable(Resources.getSystem()) }
        return io {
            val data = animatedEmoji.get(key) ?: api.emojiImage(session, emoji)
            decodeAnimation(data)?.let { animation ->
                animatedEmoji.put(key, data)
                return@io animation
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 128) sample *= 2
            val still = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: throw java.io.IOException()
            images.put(key, still)
            still.toDrawable(Resources.getSystem())
        }.getOrNull()
    }

    /** Counts a use of [emoji] the way Mattermost does, so recent emojis match across devices. */
    fun useEmoji(emoji: String) {
        val count = recentUsage.firstOrNull { it.first == emoji }?.second ?: 0
        recentUsage = (recentUsage.filter { it.first != emoji } + (emoji to count + 1)).takeLast(27)
            .sortedBy { it.second }
        recentEmoji = recentUsage.asReversed().map { it.first }
        val usage = recentUsage
        scope.launch { io { api.saveRecentEmoji(session, me, usage) } }
    }

    private val knownPeople = mutableMapOf(me.id to me)

    /** The people with [ids], such as who reacted to a message, from those already looked up or else the server. */
    suspend fun people(ids: Set<String>): Map<String, Person> {
        val missing = ids - knownPeople.keys
        if (missing.isNotEmpty()) io { api.users(session, missing) }.onSuccess { knownPeople += it }
            .onFailure { handleExpired(it) }
        return ids.mapNotNull { knownPeople[it] }.associateBy { it.id }
    }

    fun react(post: Post, emoji: String) {
        val target = onScreen.lastOrNull() ?: return
        val mine = Reaction(me.id, emoji)
        val remove = mine in post.reactions
        if (!remove) useEmoji(emoji)
        scope.launch {
            io { api.react(session, me, post, emoji, remove) }.onSuccess {
                update(target) { current ->
                    fun withReaction(item: Post): Post {
                        if (item.id != post.id) return item
                        val reactions = if (remove) item.reactions - mine else (item.reactions + mine).distinct()
                        return item.copy(reactions = reactions)
                    }
                    current.copy(posts = current.posts.map(::withReaction), root = current.root?.let(::withReaction))
                }
            }.onFailure {
                if (!handleExpired(it)) update(target) { it.copy(error = "Couldn’t update this reaction.") }
            }
        }
    }

    /** The message being edited in [target]'s composer, if any. */
    fun editing(target: ChatTarget): PostEdit? = edits[target.key]

    fun startEdit(target: ChatTarget, post: Post) {
        if (owns(post) && target.key in path.map { it.key }) edits[target.key] = PostEdit(post)
    }

    fun changeEdit(target: ChatTarget, text: String) {
        val edit = edits[target.key] ?: return
        if (!edit.busy) edits[target.key] = edit.copy(text = text, error = null)
    }

    fun cancelEdit(target: ChatTarget) {
        if (edits[target.key]?.busy == false) edits.remove(target.key)
    }

    fun saveEdit(target: ChatTarget) {
        val edit = edits[target.key] ?: return
        if (edit.busy) return
        if (edit.text == edit.post.message) {
            edits.remove(target.key)
            return
        }
        if (edit.text.isBlank() && edit.post.files.isEmpty()) return
        edits[target.key] = edit.copy(busy = true, error = null)
        scope.launch {
            io { api.edit(session, edit.post, edit.text) }.onSuccess { edited ->
                if (closed) return@onSuccess
                edits.remove(target.key)
                replacePost(edit.post.id, edited)
                refresh(target, quiet = true)
            }.onFailure {
                if (!handleExpired(it) && target.key in edits) {
                    edits[target.key] = edit.copy(error = "Couldn’t save this change. Try again.")
                }
            }
        }
    }

    /** The message [target]'s composer is answering, if any. */
    fun quoting(target: ChatTarget): Post? = quotes[target.key]

    /** Starts an answer to [post] in [target]'s composer, which will quote it. */
    fun quote(target: ChatTarget, post: Post) {
        if (closed || post.system || post.ephemeral || target.channel.archived || target.key in edits) return
        if (target.key in path.map { it.key }) quotes[target.key] = post
    }

    fun cancelQuote(target: ChatTarget) {
        quotes.remove(target.key)
    }

    fun startDelete(post: Post) {
        if (owns(post)) deletion = PostDeletion(post)
    }

    fun closeDeletion() {
        if (deletion?.busy == false) deletion = null
    }

    fun confirmDeletion() {
        val pending = deletion ?: return
        if (pending.busy) return
        deletion = pending.copy(busy = true, error = null)
        scope.launch {
            io { api.delete(session, pending.post) }.onSuccess {
                if (closed) return@onSuccess
                deletion = null
                replacePost(pending.post.id, null)
                if (target?.root?.id == pending.post.id) back()
                target?.let { refresh(it, quiet = true) }
            }.onFailure {
                if (!handleExpired(it)) deletion = pending.copy(error = "Couldn’t delete this message. Try again.")
            }
        }
    }

    /** Swaps the post [id] for [replacement] in every open conversation, or removes it if there is none. */
    private fun replacePost(id: String, replacement: Post?) {
        for (active in onScreen) {
            update(active) {
                it.copy(
                    posts = it.posts.mapNotNull { post -> if (post.id == id) replacement else post },
                    root = if (it.root?.id == id) replacement else it.root,
                )
            }
        }
    }

    private var statuses by mutableStateOf(emptyMap<String, String>())

    /** Whether [userId] is online, away, dnd or offline, if it has been asked for with [watchStatuses]. */
    fun statusOf(userId: String): String? =
        settings.account?.status?.takeIf { userId == me.id } ?: statuses[userId]

    /** Keeps the statuses of [ids] current until cancelled. The server doesn't push other people's. */
    fun watchStatuses(ids: Set<String>): Job = scope.launch {
        while (ids.isNotEmpty()) {
            io { api.statuses(session, ids) }.onSuccess { statuses = statuses + it }.onFailure { handleExpired(it) }
            delay(60_000)
        }
    }

    fun openInfo(channel: Channel) {
        if (closed) return
        info = ChannelInfo(channel)
        loadInfo(channel)
    }

    private fun loadInfo(channel: Channel) {
        infoJob?.cancel()
        infoJob = scope.launch {
            // Alongside the rest, which is worth showing without it.
            if (channel.type == "D") launch {
                val peer = peerId(channel) ?: return@launch
                io { api.profile(session, peer).customStatus }.onSuccess { status ->
                    if (info?.channel?.id == channel.id) info = info?.copy(peerStatus = status)
                }
            }
            io { api.members(session, channel) to api.pinned(session, channel) }.onSuccess { (members, pinned) ->
                if (info?.channel?.id == channel.id) info = info?.copy(members = members, pinned = pinned, loading = false)
            }.onFailure {
                if (!handleExpired(it) && info?.channel?.id == channel.id) {
                    info = info?.copy(loading = false, error = "Couldn’t load this channel’s details.")
                }
            }
        }
    }

    fun closeInfo() {
        infoJob?.cancel()
        info = null
    }

    /** Opens [person]'s profile card; the details they keep on the server load while it shows what is known. */
    fun openProfile(person: Person) {
        if (closed) return
        loadProfile(ProfileCard(person))
    }

    /** As [openProfile], for someone the app only knows by [userId], such as a message's author. */
    fun openProfile(userId: String, name: String) {
        val known = knownPeople[userId]
        openProfile(known ?: Person(userId, "", name))
    }

    /** As [openProfile], for the person a `@mention` names. */
    fun openProfile(username: String) {
        if (closed) return
        val known = knownPeople.values.firstOrNull { it.username.equals(username, ignoreCase = true) }
        if (known != null) {
            openProfile(known)
            return
        }
        scope.launch {
            io { api.personByUsername(session, username) }.onSuccess { person ->
                knownPeople[person.id] = person
                openProfile(person)
            }.onFailure {
                if (handleExpired(it)) return@onFailure
                // Not everything that looks like a mention is one: a group, or an email address's end.
                showNotice(if (it is HttpError && it.status == 404) "No one is called @$username." else "Couldn’t open @$username. Try again.")
            }
        }
    }

    private fun loadProfile(card: ProfileCard) {
        profile = card
        profileJob?.cancel()
        profileJob = scope.launch {
            io { api.profile(session, card.person.id) }.onSuccess { loaded ->
                if (profile?.person?.id == card.person.id) {
                    knownPeople[loaded.person.id] = loaded.person
                    profile = profile?.copy(person = loaded.person, profile = loaded, error = null)
                }
            }.onFailure {
                if (!handleExpired(it) && profile?.person?.id == card.person.id) {
                    profile = profile?.copy(error = "Couldn’t load this profile.")
                }
            }
        }
    }

    fun retryProfile() {
        profile?.let { loadProfile(it.copy(error = null)) }
    }

    fun closeProfile() {
        profileJob?.cancel()
        profile = null
    }

    /** Opens a direct message with whoever the profile card shows. */
    fun messageFromProfile() {
        val card = profile ?: return
        if (closed || card.opening || card.person.id == me.id) return
        profile = card.copy(opening = true, error = null)
        scope.launch {
            io { api.direct(session, me, card.person) }.onSuccess { channel ->
                if (closed || profile?.person?.id != card.person.id) return@onSuccess
                onDirectoryChanged()
                closeProfile()
                closeInfo()
                val known = knownChannels().firstOrNull { it.id == channel.id } ?: channel
                val target = ChatTarget(known, teamId = known.teamId.ifBlank { null } ?: inboxTeam)
                heldUnread -= target.key
                show(target, pathTo(target, stacked = true))
            }.onFailure {
                if (!handleExpired(it) && profile?.person?.id == card.person.id) {
                    profile = profile?.copy(opening = false, error = "Couldn’t open this direct message. Try again.")
                }
            }
        }
    }

    /** Shows a pinned message in its conversation. */
    fun openPinned(post: Post) {
        closeInfo()
        if (closed || linkJob?.isActive == true) return
        linkJob = scope.launch { openPostLink(post.id) }
    }

    fun pin(target: ChatTarget, post: Post) {
        if (closed) return
        val pinned = !post.pinned
        scope.launch {
            io { api.pin(session, post, pinned) }.onSuccess {
                update(target) { current ->
                    fun withPin(item: Post) = if (item.id == post.id) item.copy(pinned = pinned) else item
                    current.copy(posts = current.posts.map(::withPin), root = current.root?.let(::withPin))
                }
                notice = if (pinned) "Pinned to the channel" else "Unpinned"
            }.onFailure {
                if (!handleExpired(it)) notice = if (it is HttpError && it.status == 403) {
                    "You can’t change pins in this channel."
                } else "Couldn’t change the pin. Try again."
            }
        }
    }

    /** The open conversations, to reopen with [restorePath] after Android stopped the app. */
    fun savedPath(): String = org.json.JSONArray(path.map { target ->
        org.json.JSONObject().put("channel", target.channel.id).put("root", target.root?.id).put("team", target.teamId)
    }).toString()

    fun restorePath(saved: String) {
        val entries = runCatching { org.json.JSONArray(saved) }.getOrNull() ?: return
        val wanted = List(entries.length()) { entries.getJSONObject(it) }
        if (wanted.isEmpty()) return
        scope.launch {
            io {
                val known = knownChannels().associateBy { it.id }
                wanted.map { entry ->
                    val id = entry.getString("channel")
                    ChatTarget(
                        known[id] ?: api.channel(session, id, me),
                        entry.optString("root").takeIf { it.isNotBlank() && entry.has("root") }?.let { api.post(session, it) },
                        entry.optString("team").takeIf { it.isNotBlank() && entry.has("team") },
                    )
                }
            }.onSuccess { targets ->
                // Leave it if the user already went somewhere.
                if (closed || path.isNotEmpty() || share != null) return@onSuccess
                targets.forEach { timelines[it.key] = timelines[it.key] ?: ChatTimeline(it) }
                path = targets
                refresh(targets.last())
            }.onFailure { handleExpired(it) }
        }
    }

    fun startShare(incoming: IncomingShare) {
        if (closed) return
        share?.let { cancelShare() }
        share = incoming
        path = emptyList()
        media = null
        inboxOpen = false
        closeCatchUp()
        messageSearch = null
        directorySearch = null
        channelBrowse = null
    }

    fun cancelShare() {
        share?.files?.forEach(::deleteShared)
        share = null
    }

    /** Opens [channel] with the shared text and files added to its draft. */
    fun shareTo(channel: Channel, teamId: String?) {
        val incoming = share ?: return
        share = null
        openChannel(channel, teamId)
        val target = target ?: return
        val draft = draft(target)
        if (incoming.text.isNotBlank() && !draft.sending) {
            saveDraft(target, draft.copy(message = listOf(draft.message, incoming.text).filter { it.isNotBlank() }
                .joinToString("\n\n")))
        }
        attach(target, incoming.files)
    }

    private fun deleteShared(uri: Uri) {
        if (uri.authority == "${BuildConfig.APPLICATION_ID}.files") scope.launch { io { content.delete(uri, null, null) } }
    }

    fun openChannelBrowse() {
        val team = inboxTeam ?: return
        if (closed) return
        channelBrowse = ChannelBrowse()
        browseJob?.cancel()
        browseJob = scope.launch {
            io { api.publicChannels(session, team) }.onSuccess { all ->
                val joined = knownChannels().map { it.id }.toSet()
                channelBrowse = channelBrowse?.copy(channels = all.filter { it.id !in joined }, loading = false)
            }.onFailure {
                if (!handleExpired(it)) channelBrowse = channelBrowse?.copy(loading = false, error = "Couldn’t load channels.")
            }
        }
    }

    fun filterChannelBrowse(query: String) {
        channelBrowse = channelBrowse?.copy(query = query)
    }

    fun closeChannelBrowse() {
        browseJob?.cancel()
        channelBrowse = null
    }

    fun joinChannel(channel: Channel) {
        val browse = channelBrowse ?: return
        if (browse.joining != null) return
        channelBrowse = browse.copy(joining = channel.id, error = null)
        val team = inboxTeam
        browseJob = scope.launch {
            io { api.join(session, me, channel) }.onSuccess {
                if (closed) return@onSuccess
                channelBrowse = null
                onDirectoryChanged()
                openChannel(channel, team)
            }.onFailure {
                if (!handleExpired(it)) {
                    channelBrowse = channelBrowse?.copy(joining = null, error = "Couldn’t join ${channel.title}. Try again.")
                }
            }
        }
    }

    /** Leaves [channel], after asking; closes a direct or group message right away. */
    fun leave(channel: Channel, confirmed: Boolean = false) {
        if (closed) return
        if (!channel.isDirect && !confirmed) {
            leaving = channel
            return
        }
        leaving = null
        scope.launch {
            io {
                if (channel.isDirect) api.setConversationShown(session, me, channel, false)
                else api.leave(session, me, channel)
            }.onSuccess {
                if (closed) return@onSuccess
                path = path.filter { it.channel.id != channel.id }
                if (info?.channel?.id == channel.id) closeInfo()
                onDirectoryChanged()
            }.onFailure {
                if (!handleExpired(it)) notice = if (channel.isDirect) "Couldn’t close this conversation. Try again."
                else "Couldn’t leave ${channel.title}. Try again."
            }
        }
    }

    /** Mutes [channel], so that only mentions mark it unread, or unmutes it. */
    fun setMuted(channel: Channel, muted: Boolean) {
        if (closed) return
        updateChannel(channel.id) { it.copy(muted = muted, unread = it.unread && !muted) }
        scope.launch {
            io { api.setMuted(session, me, channel, muted) }
                .onSuccess { if (!muted) onDirectoryChanged() } // whether it has unread messages
                .onFailure {
                    if (handleExpired(it)) return@onFailure
                    updateChannel(channel.id) { current -> current.copy(muted = channel.muted, unread = channel.unread) }
                    notice = if (muted) "Couldn’t mute ${channel.title}. Try again."
                    else "Couldn’t unmute ${channel.title}. Try again."
                }
        }
    }

    /** Pins [channel] to the top of the list as a favourite, or unpins it. */
    fun setFavorite(channel: Channel, favorite: Boolean) {
        if (closed) return
        updateChannel(channel.id) { it.copy(favorite = favorite) }
        scope.launch {
            // The server moves it to or from the favourites category; show where it went.
            io { api.setFavorite(session, me, channel, favorite) }.onSuccess { onDirectoryChanged() }.onFailure {
                if (handleExpired(it)) return@onFailure
                updateChannel(channel.id) { current -> current.copy(favorite = channel.favorite) }
                notice = if (favorite) "Couldn’t add ${channel.title} to favourites. Try again."
                else "Couldn’t remove ${channel.title} from favourites. Try again."
            }
        }
    }

    fun cancelLeave() {
        leaving = null
    }

    fun startSearch() {
        directorySearch = DirectSearch()
    }

    fun closeSearch() {
        searchJob?.cancel()
        directorySearch = null
    }

    fun search(query: String) {
        if (directorySearch?.creating != false) return
        searchJob?.cancel()
        val term = query.trim()
        directorySearch = DirectSearch(query, loading = term.isNotEmpty())
        if (term.isEmpty()) return
        searchJob = scope.launch {
            delay(300)
            io { api.searchUsers(session, term).filterNot { it.id == me.id } }
                .onSuccess { directorySearch = DirectSearch(query, people = it) }
                .onFailure {
                    if (!handleExpired(it)) directorySearch = DirectSearch(query, error = "Couldn’t search for people.")
                }
        }
    }

    fun startDirect(peer: Person) {
        val search = directorySearch ?: return
        if (search.creating) return
        directorySearch = search.copy(creating = true, error = null)
        scope.launch {
            io { api.direct(session, me, peer) }.onSuccess {
                if (closed) return@onSuccess
                onDirectoryChanged()
                if (directorySearch != null) {
                    directorySearch = null
                    openChannel(it)
                }
            }.onFailure {
                if (!handleExpired(it) && directorySearch != null) {
                    directorySearch = search.copy(error = "Couldn’t open this direct message. Try again.")
                }
            }
        }
    }

    fun refresh(target: ChatTarget, quiet: Boolean = false, reconcile: Boolean = !quiet) {
        if (closed || target.key in anchoring) return
        if (timelines[target.key]?.newer != null) {
            // A window around an older post: live updates leave it alone, a full refresh shows the latest.
            if (!quiet) jumpToLatest(target)
            return
        }
        if (!fetches.add(target.key)) {
            fetchAgain.add(target.key)
            if (reconcile) reconcileAgain.add(target.key)
            return
        }
        if (!quiet) update(target) { it.copy(loading = true, error = null) }
        val oldSize = timeline(target).posts.size
        val askUnread = timeline(target).askUnread
        var asked: Result<Long?>? = null
        scope.launch {
            try {
                io {
                    val root = target.root
                    if (root == null) {
                        var page = api.posts(session, target.channel)
                        if (reconcile) {
                            repeat(5) {
                                val cursor = page.older
                                if (cursor != null && page.posts.size < oldSize) {
                                    val older = api.posts(session, target.channel, cursor)
                                    page = TimelinePage((page.posts + older.posts).distinctBy { it.id }, older.older)
                                }
                            }
                        }
                        page
                    } else {
                        // Before the replies, so that nothing has marked them read yet. Fails if not followed.
                        val team = target.teamId
                        if (askUnread && team != null) asked = runCatching { api.unreadThreadSince(session, team, root.id) }
                        api.thread(session, root)
                    }
                }.onSuccess { page ->
                    val answer = asked?.takeIf { it.isSuccess }
                    // Unread again, perhaps from another device: reading it here is to count once more.
                    if (answer?.getOrNull() != null) {
                        seen.remove(target.key)
                        flaggedUnread += target.key
                    }
                    update(target) { current ->
                        if (target.key in anchoring) return@update current
                        if (current.newer != null) return@update current.copy(loading = false)
                        val root = page.posts.firstOrNull { it.id == target.root?.id }
                        val latest = page.posts.filterNot { it.id == root?.id }
                        val boundary = latest.minOfOrNull { it.created }
                        val existingIds = current.posts.mapTo(HashSet()) { it.id }
                        val overlaps = latest.any { it.id in existingIds }
                        val kept = if (!reconcile && target.root == null && page.older != null && boundary != null && overlaps) {
                            current.posts.filter { it.created < boundary }
                        } else emptyList()
                        val next = current.copy(
                            posts = ordered(kept + latest),
                            root = root?.copy(following = root.following || inbox.threads.any { it.root.id == root.id })
                                ?: current.root,
                            older = if (kept.isEmpty()) page.older else current.older,
                            loading = false,
                            error = null,
                            askUnread = current.askUnread && !askUnread,
                            unreadSince = if (answer != null) answer.getOrNull() else current.unreadSince,
                        )
                        next.unreadSince?.let { withUnread(next, it) } ?: next
                    }
                }.onFailure { error ->
                    if (!handleExpired(error) && target.key !in anchoring) update(target) {
                        if (error is HttpError && error.status in listOf(403, 404)) {
                            it.copy(posts = emptyList(), root = null, older = null, loading = false,
                                error = "This conversation is no longer available.")
                        } else it.copy(
                            loading = false,
                            error = if (quiet && it.posts.isNotEmpty()) it.error else
                                "Couldn’t load messages. Try again.",
                        )
                    }
                }
            } finally {
                fetches.remove(target.key)
                if (fetchAgain.remove(target.key)) refresh(target, quiet = true, reconcile = reconcileAgain.remove(target.key))
            }
        }
    }

    fun loadOlder(target: ChatTarget) {
        val current = timeline(target)
        val cursor = current.older ?: return
        if (current.loading || current.loadingOlder || !fetches.add(target.key)) return
        update(target) { it.copy(loadingOlder = true, olderError = false) }
        scope.launch {
            try {
                io { api.posts(session, target.channel, cursor) }.onSuccess { page ->
                    update(target) {
                        if (it.older != cursor) it.copy(loadingOlder = false)
                        else it.copy(posts = ordered(page.posts + it.posts), older = page.older, loadingOlder = false)
                    }
                }.onFailure {
                    if (!handleExpired(it)) update(target) { it.copy(loadingOlder = false, olderError = true) }
                }
            } finally {
                fetches.remove(target.key)
                if (fetchAgain.remove(target.key)) refresh(target, quiet = true, reconcile = reconcileAgain.remove(target.key))
            }
        }
    }

    fun edit(target: ChatTarget, message: String) {
        val draft = draft(target)
        if (!draft.sending) {
            saveDraft(target, draft.copy(message = message, error = null, unknownCommand = false)
                .let { if (draft.error != null) it.copy(pendingId = Draft().pendingId) else it })
        }
    }

    fun attach(target: ChatTarget, uris: List<Uri>) {
        if (uris.isEmpty() || !attachmentsAllowed) return
        scope.launch {
            io { uris.map(::readAttachment) }.onSuccess { files ->
                if (closed) return@onSuccess
                val draft = draft(target)
                if (draft.sending) return@onSuccess
                val combined = (draft.files + files).distinctBy { it.uri }
                saveDraft(target, draft.copy(
                    files = combined.take(5),
                    error = if (combined.size > 5) "You can attach up to five files." else null,
                    pendingId = if (draft.error != null && combined.take(5) != draft.files) Draft().pendingId else draft.pendingId,
                ))
            }.onFailure {
                if (!closed) drafts[target.key] = draft(target).copy(
                    error = when (it) {
                        is FileTooLarge -> "This attachment exceeds the server’s file size limit."
                        is FileUnavailable -> "This attachment is empty or unavailable."
                        else -> "Couldn’t open this attachment."
                    },
                )
            }
        }
    }

    fun removeAttachment(target: ChatTarget, uri: Uri) {
        val draft = draft(target)
        if (!draft.sending) deleteShared(uri)
        if (!draft.sending) saveDraft(target, draft.copy(
            files = draft.files.filterNot { it.uri == uri },
            error = null,
            pendingId = if (draft.error != null) Draft().pendingId else draft.pendingId,
        ))
    }

    private fun saveDraft(target: ChatTarget, draft: Draft) {
        drafts[target.key] = draft
        val revision = ++draftRevision
        draftWrites.remove(target.key)?.cancel()
        draftWrites[target.key] = scope.launch {
            delay(180)
            io { draftStore.write(target.key, draft, revision) }.onFailure {
                if (!closed && drafts[target.key] == draft) {
                    drafts[target.key] = draft.copy(error = "Couldn’t save this draft on the device.")
                }
            }
            draftWrites.remove(target.key)
        }
    }

    private suspend fun persistSend(target: ChatTarget, draft: Draft?) {
        val revision = ++draftRevision
        withContext(Dispatchers.IO) { draftStore.write(target.key, draft, revision) }
    }

    /** How much of [target]'s attachments has been uploaded, from 0 to 1; null when that isn't known. */
    fun uploadProgress(target: ChatTarget): Float? = uploadProgress[target.key]

    fun send(target: ChatTarget, asMessage: Boolean = false, confirmed: Boolean = false) {
        var draft = draft(target)
        if (closed || draft.sending || (draft.message.isBlank() && draft.files.isEmpty())) return
        val pings = if (confirmed || target.channel.type == "D") emptyList() else channelMentions(draft.message)
        if (pings.isNotEmpty() && !(draft.message.startsWith("/") && !asMessage && draft.files.isEmpty())) {
            guardPing(target, draft, pings, asMessage)
            return
        }
        // A leading space sends a message that starts with a slash, as in Mattermost.
        if (!asMessage && draft.files.isEmpty() && draft.message.startsWith("/")) {
            runCommand(target, draft)
            return
        }
        draft = draft.copy(unknownCommand = false)
        // The send button's spinner shows a message going out; a line above the field, which moves the messages up
        // and back down, only for uploads, which take a while.
        val progress = if (draft.files.isEmpty()) null else "Sending…"
        draft = draft.copy(sending = true, progress = progress, error = null)
        drafts[target.key] = draft
        scope.launch {
            try {
                persistSend(target, draft)
                val files = draft.files.toMutableList()
                // The bar fills across all the files still to upload, by size, if every size is known.
                val pending = files.filter { it.uploaded == null }
                val total = pending.sumOf { it.size }.takeIf { pending.all { it.size > 0 } } ?: 0L
                var done = 0L
                if (total > 0) uploadProgress[target.key] = 0f
                for (index in files.indices) {
                    val file = files[index]
                    if (file.uploaded != null) continue
                    draft = draft.copy(progress = "Uploading ${index + 1} of ${files.size}…")
                    drafts[target.key] = draft
                    val before = done
                    val uploaded = withContext(Dispatchers.IO) {
                        api.upload(session, target.channel, file, content) { sent ->
                            if (total > 0) {
                                // Whole percents, so that a large file doesn't redraw the bar for every chunk.
                                val fraction = ((before + sent).coerceAtMost(total) * 100 / total) / 100f
                                if (uploadProgress[target.key] != fraction) uploadProgress[target.key] = fraction
                            }
                        }
                    }
                    if (closed) return@launch
                    done += file.size
                    files[index] = file.copy(uploaded = uploaded)
                    draft = draft.copy(files = files.toList())
                    drafts[target.key] = draft
                    persistSend(target, draft)
                }
                uploadProgress.remove(target.key)
                draft = draft.copy(progress = progress)
                drafts[target.key] = draft
                val quoted = quotes[target.key]
                val posted = withContext(Dispatchers.IO) { api.send(session, target, draft, me, quoted?.let { QuoteLink(it.id, permalink(it)) }) }
                if (closed) return@launch
                // The message comes in as the field empties, in one frame.
                if (timelines[target.key]?.newer != null) {
                    jumpToLatest(target)
                } else {
                    update(target) {
                        it.copy(posts = ordered(it.posts + posted), jumpToLatest = it.jumpToLatest + 1)
                    }
                    refresh(target, quiet = true)
                }
                drafts.remove(target.key)
                quotes.remove(target.key)
                val revision = ++draftRevision
                io { draftStore.write(target.key, null, revision) }
                draft.files.forEach { deleteShared(it.uri) }
                if (target.root != null) reloadInbox()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                uploadProgress.remove(target.key)
                if (closed || handleExpired(e)) return@launch
                val message = when {
                    e is FileTooLarge || e is HttpError && e.status == 413 -> "This message or attachment is too large."
                    e is HttpError && e.status == 403 -> "You don’t have permission to post here."
                    else -> "Couldn’t send. Your draft is still here."
                }
                saveDraft(target, draft.copy(sending = false, progress = null, error = message))
            }
        }
    }

    /**
     * Asks before a message notifies a whole channel of more than a few people, like the web app, unless the server
     * has that turned off. If that can't be found out, the message goes out.
     */
    private fun guardPing(target: ChatTarget, draft: Draft, mentions: List<String>, asMessage: Boolean) {
        // The send button spins while the channel's size is looked up.
        drafts[target.key] = draft.copy(sending = true, error = null)
        scope.launch {
            val guard = io { api.pingGuard(session, target.channel.id) }
            if (closed) return@launch
            drafts[target.key]?.let { drafts[target.key] = it.copy(sending = false) }
            val needed = guard.getOrNull()
            if (needed == null) {
                send(target, asMessage, confirmed = true)
            } else {
                // Without the sender, who isn't told about their own message.
                pingConfirm = PingConfirm(target, mentions, needed.members - 1, needed.timezones, asMessage)
            }
        }
    }

    private fun runCommand(target: ChatTarget, start: Draft) {
        val team = target.teamId ?: inboxTeam
        if (team == null) {
            saveDraft(target, start.copy(error = "Open a team to run commands."))
            return
        }
        val draft = start.copy(sending = true, progress = "Running command…", error = null, unknownCommand = false)
        drafts[target.key] = draft
        scope.launch {
            io { api.command(session, target, team, draft.message.trim()) }.onSuccess { goto ->
                if (closed) return@onSuccess
                drafts.remove(target.key)
                val revision = ++draftRevision
                io { draftStore.write(target.key, null, revision) }
                if (goto != null) goTo(goto)
                else if (timelines[target.key]?.newer == null) refresh(target, quiet = true)
            }.onFailure { e ->
                if (closed || handleExpired(e)) return@onFailure
                val unknown = e is HttpError && e.id == "api.command.execute_command.not_found.app_error"
                val name = draft.message.trim().substringBefore(' ')
                saveDraft(target, draft.copy(
                    sending = false,
                    progress = null,
                    unknownCommand = unknown,
                    error = when {
                        unknown -> "There is no $name command."
                        e is HttpError && e.message != null -> e.message
                        else -> "Couldn’t run the command. Your draft is still here."
                    },
                ))
            }
        }
    }

    /** Opens where a command points: in the app if it can, else in the browser. */
    private fun goTo(url: String) {
        val link = runCatching { java.net.URI(url) }.getOrNull()
        val base = runCatching { java.net.URI(session.server.address.url) }.getOrNull()
        // Behind a proxy the server may name itself without the port the app uses.
        val local = if (link?.host != null && base != null && link.host.equals(base.host, ignoreCase = true)) {
            "${base.scheme}://${base.rawAuthority}${link.rawPath.orEmpty()}" +
                link.rawQuery?.let { "?$it" }.orEmpty()
        } else url
        if (!openLink(local)) browse = url
    }

    /** The conversation in the directory with this id, if there is one. */
    fun channelById(id: String): Channel? = knownChannels().firstOrNull { it.id == id }

    fun startLive() {
        if (closed || liveJob?.isActive == true) return
        liveJob = scope.launch {
            var backoff = 1_000L
            while (isActive) {
                api.live(session).collect { event ->
                    when (event) {
                        LiveEvent.Connected -> {
                            liveConnected = true
                            Calls.refresh()
                            // Some may have been added while nothing was listening.
                            loadCustomEmoji()
                            backoff = 1_000L
                            scheduleSync(directory = true, channel = true, threads = true, reconcile = true)
                        }
                        is LiveEvent.Failure -> {
                            liveConnected = false
                            if (event.status == 401) onUnauthorized()
                        }
                        is LiveEvent.Changed -> scheduleSync(
                            directory = event.workspace,
                            channel = event.channelId == liveTarget?.channel?.id && event.channelId != null,
                            threads = event.channelId != null,
                            reconcile = event.reconcile && event.channelId == liveTarget?.channel?.id,
                        )
                        is LiveEvent.Posted -> onPosted(event)
                        is LiveEvent.Call -> Calls.onLive(event)
                        is LiveEvent.EmojiAdded -> emojis = emojis.copy(custom = emojis.custom + (event.emoji.name to event.emoji))
                        is LiveEvent.Ephemeral -> addEphemeral(event.post)
                        is LiveEvent.PostChanged -> onPostChanged(event)
                        is LiveEvent.DialogOpened -> notice = "This continues in Mattermost on the web or desktop."
                        is LiveEvent.Viewed -> {
                            onRead(event.channelId)
                            updateChannel(event.channelId) { it.copy(unread = false, mentions = 0) }
                        }
                        is LiveEvent.ThreadChanged -> scheduleSync(
                            directory = false,
                            channel = event.rootId != null && liveTarget?.root?.id == event.rootId,
                            threads = true,
                        )
                    }
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30_000L)
            }
        }
    }

    fun stopLive() {
        liveJob?.cancel()
        liveJob = null
        syncJob?.cancel()
        syncJob = null
        liveConnected = false
    }

    fun close() {
        closed = true
        transfers.values.forEach { it.handle.cancel() }
        stopLive()
        searchJob?.cancel()
        messageSearchJob?.cancel()
        mentionJob?.cancel()
        linkJob?.cancel()
        browseJob?.cancel()
        infoJob?.cancel()
        mentionCache.clear()
        commandJob?.cancel()
        commandCache.clear()
        ephemeral.clear()
        drafts.clear()
        timelines.clear()
        catchUp = null
        catchUpLoaded.clear()
        images.evictAll()
        animatedEmoji.evictAll()
    }

    /** Updates the directory for a new post without reloading it; replies show up through thread events. */
    private fun onPosted(event: LiveEvent.Posted) {
        onMessage(event)
        val counts = event.rootId.isBlank() && event.senderId != me.id
        var reopen = false
        val known = updateChannel(event.channelId) { channel ->
            reopen = channel.closed && event.senderId != me.id
            channel.copy(
                lastPost = maxOf(channel.lastPost, event.created),
                unread = channel.unread || counts && !channel.muted,
                mentions = channel.mentions + if (counts && (channel.isDirect || me.id in event.mentions)) 1 else 0,
                closed = channel.closed && !reopen,
            )
        }
        // A new message reopens a closed conversation.
        if ((reopen || !known) && event.channelType in setOf("D", "G") && event.senderId != me.id) scope.launch {
            io { api.setConversationShown(session, me, event.channelType, event.channelId, event.senderId, true) }
        }
        scheduleSync(
            directory = !known && event.channelType in setOf("D", "G"),
            channel = event.channelId == liveTarget?.channel?.id,
            threads = false,
        )
    }

    private fun scheduleSync(directory: Boolean, channel: Boolean, threads: Boolean, reconcile: Boolean = false) {
        dirtyDirectory = dirtyDirectory || directory
        dirtyChannel = dirtyChannel || channel
        dirtyInbox = dirtyInbox || threads
        reconcileChannel = reconcileChannel || reconcile
        if (syncJob?.isActive == true) return
        syncJob = scope.launch {
            delay(300)
            if (dirtyChannel) liveTarget?.let { refresh(it, quiet = true, reconcile = reconcileChannel) }
            if (dirtyInbox) reloadInbox()
            if (dirtyDirectory) onDirectoryChanged()
            dirtyDirectory = false
            dirtyChannel = false
            dirtyInbox = false
            reconcileChannel = false
        }
    }

    fun markVisible(target: ChatTarget, time: Long) {
        if (closed || media != null || this.target?.key != target.key || time <= (seen[target.key] ?: 0L)) return
        if (timeline(target).newer != null || target.key in heldUnread) return
        val root = timeline(target).root
        val team = target.teamId
        if (target.root != null && (team == null || root?.following != true)) return
        if (!reading.add(target.key)) return
        val stamp = if (target.key in flaggedUnread) maxOf(time, System.currentTimeMillis()) else time
        scope.launch {
            io {
                if (team != null && root != null) api.markThreadViewed(session, team, root.id, stamp)
                else api.markViewed(session, target.channel)
            }.onSuccess {
                seen[target.key] = stamp
                flaggedUnread -= target.key
                onRead(target.key)
                if (root != null) reloadInbox()
                else if (!updateChannel(target.channel.id) { it.copy(unread = false, mentions = 0) }) onDirectoryChanged()
            }.onFailure { handleExpired(it) }
            reading.remove(target.key)
            if (!closed && this@ChatController.target?.key == target.key) {
                val latest = timeline(target).posts.firstOrNull()?.created
                if (latest != null && latest > time && (seen[target.key] ?: 0) < latest) visiblyAdvanced++
            }
        }
    }

    /**
     * The start of the thread [target] is on screen, so the user has seen the channel message it hangs off. Takes
     * down a notification that is only about that message, and marks the channel read if nothing else there is
     * unread: the server can't mark a single message.
     */
    fun markRootVisible(target: ChatTarget) {
        val root = target.root ?: return
        val channel = target.channel
        if (closed || media != null || this.target?.key != target.key) return
        if (channel.id in heldUnread || target.key in heldUnread) return
        onSeen(channel.id, root.id)
        if (!reading.add(channel.id)) return
        scope.launch {
            io {
                val (page, lastViewed) = api.unread(session, channel, me)
                val unread = page.posts.filter { it.created > lastViewed && it.authorId != me.id && !it.system }
                val only = page.newer == null && unread.singleOrNull()?.id == root.id
                if (only) api.markViewed(session, channel)
                only
            }.onSuccess { read ->
                if (read) {
                    onRead(channel.id)
                    if (!updateChannel(channel.id) { it.copy(unread = false, mentions = 0) }) onDirectoryChanged()
                }
            }.onFailure { handleExpired(it) }
            reading.remove(channel.id)
        }
    }

    fun reportMediaError(error: Throwable) {
        handleExpired(error)
    }

    private fun handleExpired(error: Throwable): Boolean {
        if (closed) return true
        if (error is HttpError && error.status == 401) {
            onUnauthorized()
            return true
        }
        return false
    }

    private fun update(target: ChatTarget, change: (ChatTimeline) -> ChatTimeline) {
        if (!closed) timelines[target.key]?.let { timelines[target.key] = change(it) }
    }

    private fun ordered(posts: List<Post>): List<Post> =
        posts.distinctBy { it.id }.sortedWith(compareByDescending<Post> { it.created }.thenByDescending { it.id })

    private fun readAttachment(uri: Uri): Attachment {
        val (name, size) = content.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0) to if (cursor.isNull(1)) -1L else cursor.getLong(1)
                } else null
            } ?: (null to -1L)
        val mime = content.getType(uri).orEmpty()
        if (size == 0L) throw FileUnavailable()
        if (size > session.server.maxFileSize) throw FileTooLarge()
        val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        runCatching { content.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        return Attachment(uri, name ?: "attachment.${extension ?: "bin"}",
            mime.ifBlank { "application/octet-stream" }, size)
    }
}

// How long typing pauses before the messages are searched for what has been typed so far.
private const val SEARCH_DEBOUNCE_MS = 400L

internal suspend fun <T> io(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

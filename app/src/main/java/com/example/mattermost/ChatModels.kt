package com.example.mattermost

import android.net.Uri
import java.util.UUID

internal data class Person(val id: String, val username: String, val name: String)

/** A status someone set for themselves, such as "In a meeting" with a calendar emoji. */
internal data class CustomStatus(val emoji: String, val text: String)

/** What the server tells about a person, for their profile card. Whatever they or the server keep private is blank. */
internal data class Profile(
    val person: Person,
    val fullName: String,
    val nickname: String,
    val position: String,
    val email: String,
    /** The zone they are in, such as "Europe/Berlin"; null if they didn't say or it isn't one this phone knows. */
    val timezone: String?,
    /** online, away, dnd or offline; null if the server didn't say, as for bots. */
    val status: String?,
    val customStatus: CustomStatus?,
    val bot: Boolean,
    val deactivated: Boolean,
)

/** The profile card on screen: [person] as far as the app knows them, and [profile] once it is loaded. */
internal data class ProfileCard(
    val person: Person,
    val profile: Profile? = null,
    val error: String? = null,
    val opening: Boolean = false,
)
/** Something the media viewer shows: an attachment or a picture from the web. */
internal sealed interface Viewable {
    val id: String
    val name: String
}

internal data class FileInfo(
    override val id: String,
    override val name: String,
    val mime: String,
    val size: Long,
    val hasPreview: Boolean,
) : Viewable {
    val isImage: Boolean get() = mime.startsWith("image/") && mime != "image/svg+xml"
    val isVideo: Boolean get() = mime.startsWith("video/")
    /** Whether a message shows it as a picture, in its gallery, rather than as a file. */
    val isVisual: Boolean get() = isImage || isVideo && hasPreview
}

internal data class Post(
    val id: String,
    val author: String,
    val authorId: String,
    val message: String,
    val created: Long,
    val edited: Boolean,
    val system: Boolean,
    val replies: Int,
    val files: List<FileInfo>,
    val following: Boolean = false,
    val reactions: List<Reaction> = emptyList(),
    val cards: List<MessageCard> = emptyList(),
    val channelId: String = "",
    val rootId: String = "",
    // Shown only to this user and only until the app restarts, like a slash command's reply.
    val ephemeral: Boolean = false,
    val pinned: Boolean = false,
    // Posted by an integration under a name of its choosing, so the author's picture doesn't belong to it.
    val webhook: Boolean = false,
    // The pictures the message links to or shows, by URL.
    val images: Map<String, WebImage> = emptyMap(),
    val preview: LinkPreview? = null,
    // The message that a link in this one points to, as the server shows it in place of the link.
    val quote: PostQuote? = null,
    // For the post the Calls plugin makes when a call starts, and updates when it ends.
    val call: CallPost? = null,
)

/** What a call's post says: when it started and ended (0 while it runs) and who was in it. */
internal data class CallPost(val startAt: Long, val endAt: Long, val participants: List<String>)

/** Another message, quoted where a message links to it: who wrote it, where and when, and the start of its text. */
internal data class PostQuote(
    val postId: String,
    val author: String,
    val authorId: String,
    /** The conversation's name as a title, like "#web", or blank if the server didn't say. */
    val channel: String,
    val text: String,
    val created: Long,
    val files: Int,
    /** The first picture in it: one of its files, or else one from the web. */
    val image: Viewable? = null,
)

/**
 * A picture from the web that a message shows, with the size the server measured, or 0 if it didn't. The URL can
 * be the server's image proxy.
 */
internal data class WebImage(
    val url: String,
    override val name: String = "Image",
    val width: Int = 0,
    val height: Int = 0,
    val animated: Boolean = false,
) : Viewable {
    override val id: String get() = url
}

/** A picture on this device, such as one attached to a message that hasn't been sent. */
internal data class LocalImage(val uri: Uri, override val name: String, val animated: Boolean = false) : Viewable {
    override val id: String get() = uri.toString()
}

/** The server's preview of the first link in a message: the page's [title] and so on, or just an [image]. */
internal data class LinkPreview(
    val url: String,
    val site: String = "",
    val title: String = "",
    val description: String = "",
    val image: WebImage? = null,
)

internal data class Reaction(val userId: String, val emoji: String)
internal data class MessageCard(
    val title: String,
    val text: String,
    val fields: List<CardField>,
    val actions: List<CardAction> = emptyList(),
    /** The picture the card shows below its text, by URL. */
    val image: String = "",
    /** The colour of the bar beside it: "#rrggbb", or "good", "warning" or "danger". */
    val color: String = "",
    val author: String = "",
    /** Where the title leads, if it is a link. */
    val titleLink: String = "",
    /** Text above the card, outside it. */
    val pretext: String = "",
    val footer: String = "",
    /** A small picture beside the text, by URL. */
    val thumb: String = "",
)

/** A heading and a value on a card; [short] ones can share a row with another. */
internal data class CardField(val title: String, val value: String, val short: Boolean)

/**
 * A button, or a menu of [options] as (label, value), that an integration put on a message. A message only this
 * user sees can only be answered with the action's [cookie], which the server signs.
 */
internal data class CardAction(
    val id: String,
    val name: String,
    val menu: Boolean = false,
    val style: String = "",
    val cookie: String = "",
    val options: List<Pair<String, String>> = emptyList(),
    val disabled: Boolean = false,
)

internal data class TimelinePage(val posts: List<Post>, val older: String? = null, val newer: String? = null)
internal data class ChatTarget(val channel: Channel, val root: Post? = null, val teamId: String? = null) {
    val key: String get() = root?.id ?: channel.id
}

internal data class Attachment(
    val uri: Uri,
    val name: String,
    val mime: String,
    val size: Long,
    val uploaded: FileInfo? = null,
)

internal data class Draft(
    val message: String = "",
    val files: List<Attachment> = emptyList(),
    val pendingId: String = UUID.randomUUID().toString(),
    val sending: Boolean = false,
    val progress: String? = null,
    val error: String? = null,
    // The message was an unknown slash command, so it may be meant as a message.
    val unknownCommand: Boolean = false,
)

internal data class ChatTimeline(
    val target: ChatTarget,
    val posts: List<Post> = emptyList(), // Newest first for the reversed list.
    val root: Post? = target.root,
    val older: String? = null,
    val loading: Boolean = true,
    val loadingOlder: Boolean = false,
    val error: String? = null,
    val olderError: Boolean = false,
    val jumpToLatest: Int = 0,
    // Set while the list shows a window around an older post: the newest loaded post's id, used to page
    // towards the latest messages. Live refreshes leave such a window alone.
    val newer: String? = null,
    val loadingNewer: Boolean = false,
    val newerError: Boolean = false,
    val focus: String? = null,
    val focusRequest: Int = 0,
    // The last [focusRequest] the list scrolled for. It lives here, not in the screen's saved state, which outlives
    // the process while the requests start over: a notification tapped after that would count as already shown.
    val focusShown: Int = 0,
    // The focused post is the first unread one: scroll to it without highlighting it.
    val focusUnread: Boolean = false,
    // The focused post is already loaded here, so the list glides to it instead of jumping.
    val smoothFocus: Boolean = false,
    // The first unread post, which gets a "New messages" line above it.
    val unreadFrom: String? = null,
    // Set while loading a thread that has unread replies after this time, to scroll to the first of them.
    val unreadSince: Long? = null,
    // Set until the load of a thread has asked the server where the user's reading of it left off.
    val askUnread: Boolean = false,
)

internal data class ChannelInfo(
    val channel: Channel,
    val members: List<Person> = emptyList(),
    val pinned: List<Post> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    // What the other person in a direct message has set for themselves.
    val peerStatus: CustomStatus? = null,
)

internal data class SearchResult(val channel: Channel, val post: Post)
internal data class SearchPage(val results: List<SearchResult>, val more: Boolean)

internal data class MessageSearch(
    val query: String = "",
    val submitted: String = "",
    val results: List<SearchResult> = emptyList(),
    val page: Int = 0,
    val more: Boolean = false,
    val loading: Boolean = false,
    val opening: String? = null,
    val error: String? = null,
    // Channels to find alongside messages: public ones the user could join, and ones archived while they were in
    // them. Null until loaded.
    val joinable: List<Channel>? = null,
    val archived: List<Channel> = emptyList(),
    val channelsError: Boolean = false,
    val joining: String? = null,
    val showAllChannels: Boolean = false,
    // Opened from the threads, which Back returns to.
    val fromThreads: Boolean = false,
)

// userId is empty for @here, @channel and @all.
internal data class MentionOption(val handle: String, val label: String, val detail: String, val userId: String = "")
internal data class MentionSuggestions(val key: String, val query: MentionQuery, val options: List<MentionOption>)

/** A slash command, or a part of one, for the message being typed: [complete] is its text without the slash. */
internal data class CommandOption(val complete: String, val label: String, val hint: String, val description: String)
internal data class CommandSuggestions(val key: String, val input: String, val options: List<CommandOption>)

/** Pictures and videos in the viewer, starting at [index]; [post] is the message they belong to, for context. */
internal data class ChatMedia(val items: List<Viewable>, val index: Int, val post: Post? = null)
internal data class FollowedThread(
    val channelId: String,
    val root: Post,
    val lastReplyAt: Long,
    val lastViewedAt: Long,
    val unreadReplies: Int,
    val unreadMentions: Int,
) {
    /** Whether the server counts the thread unread, which a mention does as well as a reply. */
    val unread: Boolean get() = unreadReplies > 0 || unreadMentions > 0
}

/** Something to catch up on: a conversation, or a followed [thread] in it that has unread replies. */
internal data class CatchUpItem(val channel: Channel, val thread: FollowedThread? = null) {
    val key: String get() = thread?.root?.id ?: channel.id
    val mentions: Int get() = thread?.unreadMentions ?: channel.mentions
    val activity: Long get() = thread?.lastReplyAt ?: channel.lastPost
}

/**
 * Going through the unread [items] one at a time, like Slack's Catch up: the one at [index] is on screen, and
 * [read] of those before it were marked read.
 */
internal data class CatchUp(
    val items: List<CatchUpItem>,
    val teamId: String?,
    val index: Int = 0,
    val read: Int = 0,
    /** Unread threads that aren't among [items]: those past the first page, or all if they couldn't be loaded. */
    val otherThreads: Int = 0,
    val loading: Boolean = false,
    /** What the last card was given, which Undo takes back. */
    val last: CatchUpDone? = null,
    /** Set when the card on screen came back by Undo, and from where: it swings in from that side. */
    val returned: CatchUpDone? = null,
) {
    val current: CatchUpItem? get() = items.getOrNull(index)
}

/**
 * A card that was dealt with: marked read, or left unread. [firstUnread] is the post it was unread from, which marking
 * it unread again needs. It is null only when the card showed no posts at all.
 */
internal data class CatchUpDone(val item: CatchUpItem, val read: Boolean, val firstUnread: String? = null)

/**
 * The unread conversations and threads: those with mentions first, then the rest, each by latest activity. A thread
 * whose conversation isn't among [channels] is left out.
 */
internal fun catchUpQueue(channels: List<Channel>, threads: List<FollowedThread> = emptyList()): List<CatchUpItem> {
    val byId = channels.associateBy { it.id }
    val conversations = channels.filter { it.unread || it.mentions > 0 }.map { CatchUpItem(it) }
    val replies = threads.filter { it.unread }
        .mapNotNull { thread -> byId[thread.channelId]?.let { CatchUpItem(it, thread) } }
    return (conversations + replies)
        .sortedWith(compareByDescending<CatchUpItem> { it.mentions > 0 }.thenByDescending { it.activity })
}

/** How many messages by others there are from [unreadFrom] on, among [posts], newest first. */
internal fun newMessages(posts: List<Post>, unreadFrom: String?, me: String): Int =
    posts.take(posts.indexOfFirst { it.id == unreadFrom } + 1).count { it.authorId != me }

internal data class ThreadInbox(
    val threads: List<FollowedThread> = emptyList(),
    val older: String? = null,
    // Threads that are unread, by replies or only by a mention, whether or not [unreadOnly] lists only them.
    val unread: Int = 0,
    // The mentions in them, which the thread list marks in red.
    val mentions: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val unreadOnly: Boolean = false,
)

internal sealed interface LiveEvent {
    data object Connected : LiveEvent
    data class Failure(val status: Int?) : LiveEvent
    data class Changed(val channelId: String?, val workspace: Boolean, val reconcile: Boolean = false) : LiveEvent
    data class ThreadChanged(val rootId: String?) : LiveEvent
    data class Posted(
        val channelId: String,
        val channelType: String,
        val rootId: String,
        val senderId: String,
        val created: Long,
        val mentions: Set<String>,
        // The user, if this is a reply in a thread they follow.
        val followers: Set<String> = emptySet(),
        val id: String = "",
        val message: String = "",
        val system: Boolean = false,
        // The message the Calls plugin posts for a call that starts.
        val call: Boolean = false,
        val webhook: Boolean = false,
        val senderName: String = "",
        val channelName: String = "",
        val teamId: String = "",
    ) : LiveEvent
    data class Viewed(val channelId: String) : LiveEvent
    data class Ephemeral(val post: org.json.JSONObject) : LiveEvent
    /** A post was edited or deleted; [changed] says what to reload unless it is one only this user sees. */
    data class PostChanged(val post: org.json.JSONObject?, val deleted: Boolean, val changed: Changed) : LiveEvent
    /** The Calls plugin's [event], without its prefix, in [channelId]. */
    data class Call(val event: String, val channelId: String, val data: org.json.JSONObject) : LiveEvent
    data class EmojiAdded(val emoji: CustomEmoji) : LiveEvent
    /** An integration opened a form, which the app can't show. */
    data object DialogOpened : LiveEvent
}

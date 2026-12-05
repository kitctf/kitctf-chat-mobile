package com.example.mattermost

import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import java.util.Calendar
import kotlinx.coroutines.launch

@Composable
internal fun SignedInScreen(workspace: Screen.Channels, model: AppViewModel) {
    val chat = model.chat
    if (chat == null) {
        DirectoryScreen(workspace, model, null)
        return
    }

    LifecycleStartEffect(chat) {
        chat.startLive()
        onStopOrDispose { chat.stopLive() }
    }
    LaunchedEffect(workspace.team?.id) { chat.setTeam(workspace.team?.id) }
    val target = chat.target
    val media = chat.media
    val stateHolder = rememberSaveableStateHolder()
    val messageSearch = chat.messageSearch
    BackHandler(enabled = target != null || media != null || chat.directorySearch != null || chat.inboxOpen ||
        messageSearch != null || chat.share != null || chat.info != null) {
        chat.back()
    }
    val context = LocalContext.current
    LaunchedEffect(chat.notice) {
        chat.notice?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            chat.clearNotice()
        }
    }
    val browser = LocalUriHandler.current
    LaunchedEffect(chat.browse) {
        chat.browse?.let {
            runCatching { browser.openUri(it) }
            chat.clearBrowse()
        }
    }
    val openLink = remember(chat) { chat::openLink }
    CompositionLocalProvider(
        LocalLinkHandler provides openLink,
        LocalEmojis provides chat.emojis,
        LocalUsername provides chat.username,
    ) {
        SignedInContent(chat, workspace, model, stateHolder)
        LeaveDialog(chat)
    }
}

@Composable
private fun SignedInContent(
    chat: ChatController,
    workspace: Screen.Channels,
    model: AppViewModel,
    stateHolder: SaveableStateHolder,
) {
    val target = chat.target
    val media = chat.media
    val messageSearch = chat.messageSearch
    val info = chat.info
    when {
        media != null -> MediaViewer(chat, media)
        info != null -> ChannelInfoScreen(chat, info)
        target != null -> stateHolder.SaveableStateProvider(target.key) {
            ConversationScreen(chat, target)
        }
        chat.inboxOpen -> stateHolder.SaveableStateProvider("threads") {
            ThreadInboxScreen(chat, workspace.channels)
        }
        messageSearch != null -> stateHolder.SaveableStateProvider("search") {
            MessageSearchScreen(chat, messageSearch)
        }
        else -> stateHolder.SaveableStateProvider("directory") {
            DirectoryScreen(workspace, model, chat)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationScreen(chat: ChatController, target: ChatTarget) {
    val timeline = chat.timeline(target)
    val posts = chat.posts(target)
    val list = rememberLazyListState()
    val atLatest by remember(list) { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    var lastSeenLatest by rememberSaveable(target.key) { mutableStateOf<String?>(null) }
    var lastJump by rememberSaveable(target.key) { mutableIntStateOf(timeline.jumpToLatest) }
    val latest = posts.firstOrNull()?.id
    val isThread = target.root != null
    var offline by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(target.key) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }

    LaunchedEffect(chat.liveConnected) {
        if (!chat.liveConnected) kotlinx.coroutines.delay(2_000)
        offline = !chat.liveConnected
    }
    LaunchedEffect(atLatest, latest) {
        if (atLatest || lastSeenLatest == null) lastSeenLatest = latest
    }
    LaunchedEffect(timeline.jumpToLatest) {
        if (timeline.jumpToLatest != lastJump) {
            lastJump = timeline.jumpToLatest
            list.scrollToItem(0)
        }
    }
    val windowed = timeline.newer != null
    val leading = if (windowed) 1 else 0 // The "Load newer messages" item comes first in the reversed list.
    var shownFocus by rememberSaveable(target.key) { mutableIntStateOf(0) }
    LaunchedEffect(timeline.focusRequest, timeline.focus, timeline.loading, posts.size) {
        val focus = timeline.focus ?: return@LaunchedEffect
        if (timeline.loading || shownFocus == timeline.focusRequest) return@LaunchedEffect
        val index = posts.indexOfFirst { it.id == focus }.takeIf { it >= 0 }?.plus(leading)
            ?: if (timeline.root?.id == focus) posts.size + leading else return@LaunchedEffect
        shownFocus = timeline.focusRequest
        list.scrollToItem(index)
        // Lift the post from the bottom edge so that the context below it shows too. The first unread post goes
        // near the top, with the messages after it below.
        val lift = if (timeline.focusUnread) 0.75f else 1 / 3f
        list.scrollBy(-list.layoutInfo.viewportSize.height * lift)
    }
    LaunchedEffect(shownFocus) {
        if (shownFocus != 0) {
            kotlinx.coroutines.delay(4_000)
            chat.clearFocus(target, shownFocus)
        }
    }
    // Message actions and the emoji picker live here rather than in the list items, which come and go as they scroll.
    var actionsFor by remember(target.key) { mutableStateOf<Post?>(null) }
    var reactingTo by remember(target.key) { mutableStateOf<Post?>(null) }
    var selecting by remember(target.key) { mutableStateOf<Post?>(null) }
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val showActions = { post: Post ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        focusManager.clearFocus()
        actionsFor = post
    }
    // The current version of a post, whose reactions may have changed since the sheet opened.
    fun current(post: Post): Post? = posts.firstOrNull { it.id == post.id } ?: timeline.root?.takeIf { it.id == post.id }
        ?: post.takeIf { it.ephemeral }

    val latestTime = timeline.posts.firstOrNull()?.created ?: timeline.root?.created ?: 0L
    LaunchedEffect(resumed, atLatest, latestTime, timeline.loading, timeline.root?.following, chat.visiblyAdvanced,
        windowed) {
        if (resumed && atLatest && !windowed && !timeline.loading && timeline.error == null && latestTime != 0L) {
            chat.markVisible(target, latestTime)
        }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                navigationIcon = { TextButton(onClick = chat::back) { Text("Back") } },
                title = {
                    val emojis = LocalEmojis.current
                    val header = remember(target.channel.header, emojis) {
                        emojis.replaceCodes(plainText(target.channel.header)).takeIf { it.isNotBlank() }
                    }
                    Column(if (isThread) Modifier else Modifier.clickable { chat.openInfo(target.channel) }) {
                        Text(if (isThread) "Thread" else target.channel.title,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!isThread && header != null) Text(
                            header,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isThread) Text(
                            target.channel.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (isThread && target.teamId != null && timeline.root != null) {
                        TextButton(onClick = { chat.toggleFollow(target) }, enabled = !chat.followBusy) {
                            Text(if (timeline.root.following) "Unfollow" else "Follow")
                        }
                    }
                    TextButton(onClick = { chat.refresh(target) }, enabled = !timeline.loading) { Text("Refresh") }
                },
            )
        },
        bottomBar = { Composer(chat, target) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (offline) {
                Text(
                    "Live updates reconnecting…",
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (timeline.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            timeline.error?.let {
                ErrorMessage(it, Modifier.padding(horizontal = 16.dp), retry = { chat.refresh(target) })
            }
            val root = timeline.root
            if (posts.isEmpty() && root == null && !timeline.loading && timeline.error == null) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("No messages yet. Send the first one.")
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = list,
                        reverseLayout = true,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp),
                    ) {
                        if (windowed) item(key = "newer") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                if (timeline.loadingNewer) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else TextButton(onClick = { chat.loadNewer(target) }) {
                                    Text(if (timeline.newerError) "Retry loading newer messages" else "Load newer messages")
                                }
                            }
                        }
                        itemsIndexed(posts, key = { _, post -> post.id }) { index, post ->
                            val older = posts.getOrNull(index + 1)
                            // The first loaded reply follows the root, unless older replies are still unloaded.
                            val previousTime = older?.created ?: root?.created?.takeIf { timeline.older == null }
                            val newDay = previousTime == null || !sameDay(previousTime, post.created)
                            // One child per item: a reversed LazyColumn would also reverse the item's own children.
                            Column {
                                if (newDay) DayDivider(post.created)
                                if (post.id == timeline.unreadFrom) NewMessagesDivider()
                                MessageRow(
                                    post = post,
                                    chat = chat,
                                    target = target,
                                    showAuthor = older == null || newDay || older.authorId != post.authorId ||
                                        older.author != post.author || older.system ||
                                        post.created - older.created > 5 * 60_000,
                                    openThread = if (!isThread && !post.system) ({ chat.openThread(target, post) }) else null,
                                    highlighted = post.id == timeline.focus && !timeline.focusUnread,
                                    onLongPress = { showActions(post) },
                                    onAddReaction = { reactingTo = post },
                                )
                            }
                        }
                        if (root != null) item(key = "root-${root.id}") {
                            Column {
                                Text(
                                    "Original message",
                                    Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                MessageRow(root, chat, target, showAuthor = true, highlighted = root.id == timeline.focus,
                                    onLongPress = { showActions(root) }, onAddReaction = { reactingTo = root })
                                HorizontalDivider(Modifier.padding(top = 8.dp))
                                if (posts.isEmpty() && !timeline.loading && timeline.error == null) {
                                    Text("No replies yet.", Modifier.padding(16.dp))
                                }
                            }
                        }
                        if (timeline.older != null) item(key = "older") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                if (timeline.loadingOlder) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else TextButton(onClick = { chat.loadOlder(target) }) {
                                    Text(if (timeline.olderError) "Retry loading older messages" else "Load older messages")
                                }
                            }
                        }
                    }
                    if (windowed) {
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp),
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shadowElevation = 2.dp,
                        ) {
                            TextButton(onClick = { chat.jumpToLatest(target) }) { Text("Jump to latest ↓") }
                        }
                    } else if (latest != lastSeenLatest && latest != null && !atLatest) {
                        val scope = androidx.compose.runtime.rememberCoroutineScope()
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp),
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shadowElevation = 2.dp,
                        ) {
                            TextButton(onClick = {
                                scope.launch { list.animateScrollToItem(0) }
                            }) { Text("New messages ↓") }
                        }
                    }
                }
            }
        }
    }
    chat.postAction?.let { PostActionDialog(it, chat) }
    actionsFor?.let { shown ->
        val post = current(shown)
        if (post == null) actionsFor = null
        else MessageActionSheet(
            post, chat, target,
            canReply = !isThread,
            onDismiss = { actionsFor = null },
            onPickReaction = { reactingTo = post },
            onSelectText = { selecting = post },
        )
    }
    reactingTo?.let { shown ->
        EmojiPicker(chat.recentEmoji, onDismiss = { reactingTo = null }) { emoji ->
            reactingTo = null
            current(shown)?.let { chat.react(it, emoji) }
        }
    }
    selecting?.let { SelectTextDialog(it.message) { selecting = null } }
}

@Composable
private fun DayDivider(time: Long) {
    val label = DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS)
    val day = DateUtils.formatDateTime(LocalContext.current, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f))
        Text(if (label.toString() == "Today" || label.toString() == "Yesterday") label.toString() else day,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.weight(1f))
    }
}

@Composable
private fun NewMessagesDivider() {
    val color = MaterialTheme.colorScheme.error
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f), color = color)
        Text("New messages", style = MaterialTheme.typography.labelSmall, color = color)
        HorizontalDivider(Modifier.weight(1f), color = color)
    }
}

@Composable
private fun MessageRow(
    post: Post,
    chat: ChatController,
    target: ChatTarget,
    showAuthor: Boolean,
    openThread: (() -> Unit)? = null,
    highlighted: Boolean = false,
    onLongPress: () -> Unit = {},
    onAddReaction: () -> Unit = {},
) {
    val highlight by animateColorAsState(
        if (highlighted) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        label = "highlight",
    )
    if (post.system) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(post.message, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    Row(Modifier.fillMaxWidth().background(highlight)
        .messageLongPress(onLongPress)
        .padding(start = 16.dp, end = 16.dp, top = if (showAuthor) 8.dp else 1.dp, bottom = if (highlighted) 4.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier.size(34.dp).then(if (showAuthor) {
                Modifier.background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
            } else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (showAuthor) Text(post.author.take(1).uppercase(), style = MaterialTheme.typography.labelLarge)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (showAuthor) Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(post.author, Modifier.weight(1f, fill = false), fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    DateUtils.formatDateTime(LocalContext.current, post.created, DateUtils.FORMAT_SHOW_TIME),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (post.message.isNotEmpty()) MarkdownMessage(post.message, selectable = false)
            post.cards.forEach { WebhookCard(it) }
            post.files.forEach { file ->
                key(file.id) { AttachmentTile(chat, file) { chat.openMedia(post.files, file) } }
            }
            if (post.edited || post.pinned) Text(
                listOfNotNull("Pinned".takeIf { post.pinned }, "edited".takeIf { post.edited }).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (post.ephemeral) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Only visible to you", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { chat.dismiss(target, post) }) { Text("Dismiss") }
            } else {
                if (post.reactions.isNotEmpty()) MessageReactions(post, chat, onAddReaction)
                if (openThread != null && post.replies > 0) ThreadLink(post.replies, openThread)
            }
        }
    }
}

/** Opens a message's thread, which has [replies] replies. */
@Composable
private fun ThreadLink(replies: Int, open: () -> Unit) {
    Row(
        Modifier.minimumInteractiveComponentSize().clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = "Open thread", onClick = open).padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Thread, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text(if (replies == 1) "1 reply" else "$replies replies", style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun PostActionDialog(action: PostAction, chat: ChatController) {
    AlertDialog(
        onDismissRequest = chat::closePostAction,
        title = { Text(if (action.deleting) "Delete message?" else "Edit message") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (action.deleting) {
                    Text("This removes the message for everyone.")
                } else {
                    OutlinedTextField(
                        value = action.text,
                        onValueChange = chat::editPostAction,
                        label = { Text("Message") },
                        enabled = !action.busy,
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 6,
                    )
                }
                if (action.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                action.error?.let { ErrorMessage(it) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = chat::confirmPostAction,
                enabled = !action.busy && (action.deleting || action.text.isNotBlank() || action.post.files.isNotEmpty()),
            ) { Text(if (action.deleting) "Delete" else "Save") }
        },
        dismissButton = {
            TextButton(onClick = chat::closePostAction, enabled = !action.busy) { Text("Cancel") }
        },
    )
}

@Composable
private fun Composer(chat: ChatController, target: ChatTarget) {
    val draft = chat.draft(target)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        chat.attach(target, it)
    }
    // The field keeps the cursor; the draft stays the source of truth for the text (it changes after sending
    // and when a saved draft is restored).
    var field by remember(target.key) { mutableStateOf(TextFieldValue(draft.message, TextRange(draft.message.length))) }
    val value = if (field.text == draft.message) field else TextFieldValue(draft.message, TextRange(draft.message.length))
    val query = if (draft.sending || !value.selection.collapsed) null else findMention(value.text, value.selection.start)
    LaunchedEffect(target.key, query) { chat.suggestMentions(target, query) }
    val mentions = chat.mentions?.takeIf { it.key == target.key && it.query == query && it.options.isNotEmpty() }
    val emojiQuery = if (draft.sending || !value.selection.collapsed || query != null) null
    else findEmoji(value.text, value.selection.start)
    val emojis = LocalEmojis.current
    val emojiOptions = remember(emojiQuery?.prefix, emojis, chat.recentEmoji) {
        emojiQuery?.let { emojiSuggestions(it.prefix, chat.recentEmoji, emojis) }.orEmpty()
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            draft.files.forEach { file ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        file.name,
                        Modifier.weight(1f).padding(start = 4.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { chat.removeAttachment(target, file.uri) }, enabled = !draft.sending) {
                        Text("Remove")
                    }
                }
            }
            draft.error?.let { ErrorMessage(it, Modifier.padding(bottom = 6.dp)) }
            if (draft.unknownCommand) TextButton(onClick = { chat.send(target, asMessage = true) }) {
                Text("Send as a message")
            }
            draft.progress?.let {
                Text(it, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            mentions?.let { suggestions ->
                MentionList(suggestions.options) { option ->
                    val edit = completeMention(value.text, suggestions.query, option.handle)
                    field = TextFieldValue(edit.text, TextRange(edit.cursor))
                    chat.edit(target, edit.text)
                }
            }
            if (emojiQuery != null && emojiOptions.isNotEmpty()) EmojiList(emojiOptions) { name ->
                val edit = completeEmoji(value.text, emojiQuery, name)
                field = TextFieldValue(edit.text, TextRange(edit.cursor))
                chat.edit(target, edit.text)
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (chat.attachmentsAllowed) TextButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = !draft.sending && draft.files.size < 5,
                ) { Text("Attach") }
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        field = it
                        if (it.text != draft.message) chat.edit(target, it.text)
                    },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(if (target.root == null) "Message" else "Reply") },
                    maxLines = 5,
                    enabled = !draft.sending,
                )
                Button(
                    onClick = { chat.send(target) },
                    enabled = !draft.sending && (draft.message.isNotBlank() || draft.files.isNotEmpty()),
                ) { Text("Send") }
            }
        }
    }
}

private fun sameDay(first: Long, second: Long): Boolean {
    val a = Calendar.getInstance().apply { timeInMillis = first }
    val b = Calendar.getInstance().apply { timeInMillis = second }
    return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}

@Composable
private fun EmojiList(names: List<String>, pick: (String) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        LazyColumn(Modifier.heightIn(max = 220.dp)) {
            items(names, key = { it }) { name ->
                ListItem(
                    modifier = Modifier.clickable { pick(name) },
                    leadingContent = { EmojiGlyph(name, 24.dp) },
                    headlineContent = { Text(":$name:", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

@Composable
private fun MentionList(options: List<MentionOption>, pick: (MentionOption) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        LazyColumn(Modifier.heightIn(max = 220.dp)) {
            items(options, key = { it.handle }) { option ->
                ListItem(
                    modifier = Modifier.clickable { pick(option) },
                    headlineContent = { Text(option.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(option.detail, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                )
            }
        }
    }
}

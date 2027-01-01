package com.example.mattermost

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import android.text.format.DateUtils
import android.widget.Toast
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.flow.first
import androidx.activity.compose.PredictiveBackHandler
import kotlinx.coroutines.CancellationException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.core.animate
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalFocusManager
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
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
    val gesture = remember { BackGesture() }
    PredictiveBackHandler(enabled = target != null || media != null || chat.directorySearch != null || chat.inboxOpen ||
        chat.catchUp != null ||
        messageSearch != null || chat.share != null || chat.info != null) { events ->
        try {
            events.collect { gesture.move(it, chat::screenBelow) }
            // Only a gesture shows the screen below; the button goes straight there.
            gesture.finish()
            chat.back()
            gesture.reset()
        } catch (e: CancellationException) {
            gesture.cancel()
            throw e
        }
    }
    val context = LocalContext.current
    Calls.failure?.let { CallFailureDialog(it) { Calls.failure = null } }
    LaunchedEffect(Calls.notice) {
        Calls.notice?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            Calls.notice = null
        }
    }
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
    val openMention = remember(chat) { { username: String -> chat.openProfile(username) } }
    val channelMentions = remember(chat) { ChannelMentions(chat::channelNamed, chat::openChannelNamed) }
    val avatars = remember(chat) { chat::avatar }
    val cachedAvatars = remember(chat) { chat::cachedAvatar }
    CompositionLocalProvider(
        LocalLinkHandler provides openLink,
        LocalMentionHandler provides openMention,
        LocalChannelMentions provides channelMentions,
        LocalEmojis provides chat.emojis,
        LocalAvatars provides avatars,
        LocalCachedAvatars provides cachedAvatars,
        LocalUsername provides chat.username,
    ) {
        ProvideCallActions { SignedInContent(chat, workspace, model, stateHolder, gesture) }
        LeaveDialog(chat)
        PingDialog(chat)
    }
}

@Composable
private fun SignedInContent(
    chat: ChatController,
    workspace: Screen.Channels,
    model: AppViewModel,
    stateHolder: SaveableStateHolder,
    gesture: BackGesture,
) {
    val media = chat.media
    // The keyboard would stay up over the picture, which the composer's focus keeps open.
    val focus = LocalFocusManager.current
    LaunchedEffect(media != null) { if (media != null) focus.clearFocus() }
    // The viewer lies over the screen it was opened from, which shows through as a picture is dragged away. Out of
    // sight, that screen is left out of what accessibility services read.
    // A strip across the top says that a call is going on; the screens below it must not pad for the status bar again.
    Column(Modifier.fillMaxSize()) {
        CallBar(chat)
        val screen = Modifier.weight(1f).fillMaxWidth()
        val below = if (callBarShowing) screen.consumeWindowInsets(WindowInsets.statusBars) else screen
        Box(if (media != null) below.clearAndSetSemantics {} else below) {
            ScreenStack(chat, workspace, model, stateHolder, gesture)
        }
    }
    CallScreen(chat)
    // Tells the viewer's share and save buttons when the user is on screen.
    rememberMediaActions(chat)
    if (media != null) MediaViewer(chat, media)
    chat.profile?.let { ProfileSheet(it, chat) }
}

/** The screen that is showing, and while Back is dragged, the one it leads to showing from under it. */
@Composable
private fun ScreenStack(
    chat: ChatController,
    workspace: Screen.Channels,
    model: AppViewModel,
    stateHolder: SaveableStateHolder,
    gesture: BackGesture,
) {
    val top = chat.screen
    val below = gesture.below
    Box(Modifier.fillMaxSize()) {
        // Keyed, so that the screen below is the same one, not a new one, once it is the screen showing. It has to
        // be built the same way in both places: built differently, it would start over when the gesture ends, and
        // take the state it had saved only after being made, which is too late (the tab that was showing).
        for (screen in listOfNotNull(below, top)) key(screen.id) {
            val peeking = screen === below
            CompositionLocalProvider(LocalPeeking provides peeking) {
                Box(
                    Modifier.fillMaxSize()
                        .then(if (peeking) gesture.beneath() else gesture.top())
                        .then(if (peeking) Modifier.clearAndSetSemantics { testTag = "screen-below" } else Modifier),
                ) { ScreenFor(screen, chat, workspace, model, stateHolder) }
            }
        }
    }
}

@Composable
private fun ScreenFor(
    screen: ScreenSpec,
    chat: ChatController,
    workspace: Screen.Channels,
    model: AppViewModel,
    stateHolder: SaveableStateHolder,
) {
    when (screen) {
        is ScreenSpec.Info -> ChannelInfoScreen(chat, screen.info)
        is ScreenSpec.Conversation ->
            stateHolder.SaveableStateProvider(screen.id) { ConversationScreen(chat, screen.target) }
        ScreenSpec.Inbox -> stateHolder.SaveableStateProvider(screen.id) { ThreadInboxScreen(chat, workspace.channels) }
        is ScreenSpec.CatchUpCards -> stateHolder.SaveableStateProvider(screen.id) { CatchUpScreen(chat, screen.state) }
        is ScreenSpec.Search -> stateHolder.SaveableStateProvider(screen.id) {
            MessageSearchScreen(chat, screen.state, workspace.channels)
        }
        ScreenSpec.Directory -> stateHolder.SaveableStateProvider(screen.id) { DirectoryScreen(workspace, model, chat) }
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
    // Seen under another screen while Back is dragged: not yet where the user is, so nothing here counts as read.
    val peeking = LocalPeeking.current
    LifecycleResumeEffect(target.key, peeking) {
        resumed = !peeking
        onPauseOrDispose { resumed = false }
    }

    LifecycleStartEffect(target, peeking) {
        if (!peeking) Foreground.conversation = target
        onStopOrDispose { if (!peeking) Foreground.conversation = null }
    }

    LaunchedEffect(chat.liveConnected) {
        if (!chat.liveConnected) kotlinx.coroutines.delay(2_000)
        offline = !chat.liveConnected
    }
    LaunchedEffect(atLatest, latest) {
        if (atLatest || lastSeenLatest == null) lastSeenLatest = latest
    }
    // New messages come into view while the list is scrolled all the way down, like in chat apps. On its own, the
    // list would keep the message at the bottom in place and put new ones below the screen.
    LaunchedEffect(list) {
        var bottom: Any? = null // The message at the bottom while scrolled all the way down.
        snapshotFlow {
            // Not the first laid-out item: that can be one just below the screen.
            val index = list.firstVisibleItemIndex
            list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                ?.let { Triple(index, it.key, list.firstVisibleItemScrollOffset) }
        }.collect { first ->
            val (index, key, offset) = first ?: return@collect
            when {
                index == 0 && offset == 0 -> bottom = key
                bottom == null -> {}
                // The user scrolled: the same message moved up, or others took its place.
                index == 0 && key == bottom || index > 0 && key != bottom -> bottom = null
                // Something new came in below it.
                else -> list.animateScrollToItem(0)
            }
        }
    }
    LaunchedEffect(timeline.jumpToLatest) {
        if (timeline.jumpToLatest != lastJump) {
            lastJump = timeline.jumpToLatest
            list.scrollToItem(0)
        }
    }
    val windowed = timeline.newer != null
    val sheets = remember(target.key) { MessageSheets() }

    val latestTime = timeline.posts.firstOrNull()?.created ?: timeline.root?.created ?: 0L
    val awaitingUnreadFocus = timeline.focusUnread && timeline.focusShown != timeline.focusRequest &&
        timeline.posts.any { it.id == timeline.focus }
    LaunchedEffect(list, resumed, latestTime, timeline.loading, timeline.root?.following, chat.visiblyAdvanced,
        windowed, awaitingUnreadFocus) {
        if (resumed && !windowed && !awaitingUnreadFocus && !timeline.loading && timeline.error == null && latestTime != 0L) {
            // Watched here rather than a key of this effect: the list can leave the bottom and be back before anything
            // recomposes, as when it loads a thread and moves to the first unread reply, which would go unnoticed.
            snapshotFlow { atLatest }.collect { if (it) chat.markVisible(target, latestTime) }
        }
    }

    // Not while the list is still on its way to what it is to focus, which may be far from the thread's start.
    val placingFocus = timeline.focus != null && timeline.focusShown != timeline.focusRequest &&
        (timeline.root?.id == timeline.focus || timeline.posts.any { it.id == timeline.focus })
    LaunchedEffect(list, resumed, timeline.loading, placingFocus) {
        if (target.root != null && resumed && !placingFocus && !timeline.loading && timeline.error == null) {
            // The root is the last item of the reversed list; the first few replies are close enough.
            snapshotFlow {
                val info = list.layoutInfo
                info.visibleItemsInfo.any { it.index >= info.totalItemsCount - 4 }
            }.first { it }
            chat.markRootVisible(target)
        }
    }

    val slot = remember(target.key) { SuggestionSlot() }
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            ConversationTopBar(chat, target, timeline)
        },
        bottomBar = { if (target.channel.archived) ArchivedNote() else Composer(chat, target, slot) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.fillMaxSize()) {
            if (offline) Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // A still icon rather than a spinner: this can show for a long time, and an endless animation
                // redraws the screen every frame.
                Icon(AppIcons.Offline, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Waiting for connection…", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!isThread) CallStrip(target.channel)
            if (timeline.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            timeline.error?.let {
                ErrorMessage(it, Modifier.padding(horizontal = 16.dp), retry = { chat.refresh(target) })
            }
            val root = timeline.root
            if (posts.isEmpty() && root == null && !timeline.loading && timeline.error == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(AppIcons.Thread, "No messages yet", "Send the first one.")
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.chatBackground)) {
                    MessageList(chat, target, list, sheets, Modifier.fillMaxSize(), openThread = { chat.openThread(target, it) })
                    val scope = rememberCoroutineScope()
                    JumpButton(
                        visible = windowed || !atLatest,
                        unseen = !windowed && latest != lastSeenLatest && latest != null,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    ) {
                        if (windowed) chat.jumpToLatest(target) else scope.launch { list.animateScrollToItem(0) }
                    }
                }
            }
        }
        SuggestionOverlay(slot, Modifier.align(Alignment.BottomCenter))
        }
    }
    chat.deletion?.let { DeleteDialog(it, chat) }
    MessageSheetsHost(sheets, chat, target)
}

/**
 * The messages of [target], newest at the bottom: what a conversation and a Catch up card show. Older and newer
 * ones load as they come into view, and the list scrolls to what the timeline asks to focus.
 */
@Composable
internal fun MessageList(
    chat: ChatController,
    target: ChatTarget,
    list: LazyListState,
    sheets: MessageSheets,
    modifier: Modifier,
    // Opens the thread of a message in a channel.
    openThread: (Post) -> Unit,
    // What a tap on a message does instead, where there is no composer, so swiping doesn't quote either.
    onTap: ((Post) -> Unit)? = null,
) {
    val timeline = chat.timeline(target)
    val posts = chat.posts(target)
    val isThread = target.root != null
    val windowed = timeline.newer != null
    val leading = if (windowed) 1 else 0 // The "Load newer messages" item comes first in the reversed list.
    // A window around older messages, like the first unread one, loads newer ones as the list nears its newest
    // loaded message, until it reaches the latest, from where new messages come in live.
    // Not before the list is at what it is to focus: a new list starts at its bottom, and a page arriving before
    // it has scrolled would move it past the first unread message.
    val placing = timeline.focus != null && timeline.focusShown != timeline.focusRequest &&
        posts.any { it.id == timeline.focus }
    LaunchedEffect(list, timeline.newer, timeline.loading, timeline.loadingNewer, timeline.newerError, placing) {
        if (timeline.newer == null || timeline.loading || timeline.loadingNewer || timeline.newerError || placing) return@LaunchedEffect
        snapshotFlow { list.firstVisibleItemIndex <= 5 }.first { it }
        chat.loadNewer(target)
    }
    // Newer messages load in below the ones on screen. While the list is at its bottom edge, it would stay there and
    // skip past them; keep the message that was the newest where it was instead, so that the new ones follow it.
    val newest = posts.firstOrNull()?.id
    val shownNewest = remember(target.key) { arrayOfNulls<String>(1) }
    // A message the user just sent shows at the bottom right away, in the frame it comes in, rather than below the
    // screen until the list scrolls down to it.
    SideEffect {
        val before = shownNewest[0]
        shownNewest[0] = newest
        if (before == null || before == newest) return@SideEffect
        val bottom = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }?.key
        val index = posts.indexOfFirst { it.id == before }
        val atLatest = !windowed && list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
        when {
            bottom == NEWER_ITEM && index >= 0 -> list.requestScrollToItem(index + leading)
            atLatest && posts.firstOrNull()?.let(chat::owns) == true -> list.requestScrollToItem(0)
        }
    }
    LaunchedEffect(timeline.focusRequest, timeline.focus, timeline.loading, posts.size) {
        val focus = timeline.focus ?: return@LaunchedEffect
        if (timeline.loading || timeline.focusShown == timeline.focusRequest) return@LaunchedEffect
        val index = posts.indexOfFirst { it.id == focus }.takeIf { it >= 0 }?.plus(leading)
            ?: if (timeline.root?.id == focus) posts.size + leading else return@LaunchedEffect
        // A list that is new has no height yet to place the message in.
        snapshotFlow { list.layoutInfo.viewportSize.height }.first { it > 0 }
        // Lift the post from the bottom edge so that the context below it shows too. The first unread post goes
        // near the top, with the messages after it below.
        val lift = if (timeline.focusUnread) 0.75f else 1 / 3f
        val offset = (-list.layoutInfo.viewportSize.height * lift).toInt()
        val glide = timeline.smoothFocus && list.layoutInfo.totalItemsCount > 0
        if (glide) {
            // Glide to it. From far away, first jump to just short of it, so that the glide is quick and short.
            val from = list.firstVisibleItemIndex
            val run = 18
            if (index > from + run) list.scrollToItem(index - run) else if (index < from - run) list.scrollToItem(index + run)
            list.animateScrollToItem(index, scrollOffset = offset)
        } else {
            list.scrollToItem(index, scrollOffset = offset)
        }
        // The offset places the post's lower edge, so a long one would start above the screen. Show where it starts
        // instead, with what's above it in its item, like the "New messages" line.
        val info = list.layoutInfo
        val size = info.visibleItemsInfo.firstOrNull { it.index == index }?.size ?: 0
        val room = info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding
        if (size - offset > room) {
            if (glide) list.animateScrollToItem(index, scrollOffset = size - room)
            else list.scrollToItem(index, scrollOffset = size - room)
        }
        chat.focusShown(target, timeline.focusRequest)
    }
    LaunchedEffect(timeline.focusShown) {
        if (timeline.focusShown != 0) {
            kotlinx.coroutines.delay(4_000)
            chat.clearFocus(target, timeline.focusShown)
        }
    }
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime
    val scope = rememberCoroutineScope()
    // A sheet takes the keyboard with it, and closing the sheet doesn't bring it back. The sheet waits until the
    // keyboard is gone: one that opens while it is still there moves once it has left.
    val withoutKeyboard = { open: () -> Unit ->
        focusManager.clearFocus()
        scope.launch {
            withTimeoutOrNull(1_000) { snapshotFlow { keyboard.getBottom(density) }.first { it == 0 } }
            open()
        }
        Unit
    }
    val showActions = { post: Post ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        withoutKeyboard { sheets.actionsFor = post }
    }

    // Load older messages when the list nears its oldest loaded message.
    LaunchedEffect(list, timeline.older, timeline.loading, timeline.loadingOlder, timeline.olderError) {
        if (timeline.older == null || timeline.loading || timeline.loadingOlder || timeline.olderError) return@LaunchedEffect
        snapshotFlow {
            val info = list.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 6
        }.first { it }
        chat.loadOlder(target)
    }

    val root = timeline.root
    LazyColumn(
        state = list,
        reverseLayout = true,
        modifier = modifier.touchStopsScroll(list),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        if (windowed) item(key = NEWER_ITEM) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (timeline.loadingNewer) LinearProgressIndicator(Modifier.fillMaxWidth())
                else TextButton(onClick = { chat.loadNewer(target) }) {
                    Text(if (timeline.newerError) "Retry loading newer messages" else "Load newer messages")
                }
            }
        }
        itemsIndexed(posts, key = { _, post -> post.id }) { index, post ->
            val older = posts.getOrNull(index + 1)
            val newer = posts.getOrNull(index - 1)
            // The first loaded reply follows the root, unless older replies are still unloaded.
            val previousTime = older?.created ?: root?.created?.takeIf { timeline.older == null }
            val newDay = previousTime == null || !sameDay(previousTime, post.created)
            // Runs of messages by one person, which share a bubble outline. What hangs below a
            // message, or the line above the first unread one, ends a run.
            val endsRun = newer == null || startsRun(post, newer, !sameDay(post.created, newer.created)) ||
                newer.id == timeline.unreadFrom || post.reactions.isNotEmpty() ||
                !isThread && post.replies > 0 || post.ephemeral
            // One child per item: a reversed LazyColumn would also reverse the item's own children.
            Column {
                if (newDay) DayDivider(post.created)
                if (post.id == timeline.unreadFrom) NewMessagesDivider()
                MessageRow(
                    post = post,
                    chat = chat,
                    target = target,
                    showAuthor = startsRun(older, post, newDay),
                    firstInRun = startsRun(older, post, newDay) || post.id == timeline.unreadFrom ||
                        older?.let { it.reactions.isNotEmpty() || !isThread && it.replies > 0 || it.ephemeral } == true,
                    lastInRun = endsRun,
                    openThread = if (!isThread && !post.system && !post.ephemeral) ({ openThread(post) }) else null,
                    onTap = if (onTap != null) ({ onTap(post) })
                    else if (!isThread && !post.system && !post.ephemeral) ({ openThread(post) }) else null,
                    tapLabel = if (onTap != null) "Open" else "Open thread",
                    onQuote = if (onTap != null || post.ephemeral || target.channel.archived) null else ({ chat.quote(target, post) }),
                    highlighted = post.id == timeline.focus && !timeline.focusUnread,
                    onLongPress = { showActions(post) },
                    onAddReaction = { withoutKeyboard { sheets.reactingTo = post } },
                    onShowReactions = { withoutKeyboard { sheets.reactionsOf = post to it } },
                )
            }
        }
        if (root != null) item(key = "root-${root.id}") {
            Column {
                DayDivider(root.created)
                MessageRow(root, chat, target, showAuthor = true, highlighted = root.id == timeline.focus,
                    onTap = onTap?.let { tap -> { tap(root) } }, tapLabel = "Open",
                    onQuote = if (onTap != null || target.channel.archived) null else ({ chat.quote(target, root) }),
                    onLongPress = { showActions(root) }, onAddReaction = { withoutKeyboard { sheets.reactingTo = root } },
                    onShowReactions = { withoutKeyboard { sheets.reactionsOf = root to it } })
                val replies = maxOf(root.replies, posts.count { !it.ephemeral && !it.system })
                LabelledDivider(when (replies) {
                    0 -> "No replies yet"
                    1 -> "1 reply"
                    else -> "$replies replies"
                }, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Older messages load as this comes into view, see above.
        if (timeline.older != null) item(key = "older") {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                if (timeline.olderError) TextButton(onClick = { chat.loadOlder(target) }) {
                    Text("Retry loading older messages")
                } else CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
            }
        }
    }
}

/** The message whose actions, emoji picker or reactions are showing. */
internal class MessageSheets {
    var actionsFor by mutableStateOf<Post?>(null)
    var reactingTo by mutableStateOf<Post?>(null)
    // A message and the emoji whose reactions show first.
    var reactionsOf by mutableStateOf<Pair<Post, String>?>(null)
}

/** The sheets that open from a message. They live outside the list, whose items come and go as they scroll. */
@Composable
internal fun MessageSheetsHost(sheets: MessageSheets, chat: ChatController, target: ChatTarget, inConversation: Boolean = true) {
    // The current version of a post, whose reactions may have changed since the sheet opened.
    fun current(post: Post): Post? = chat.posts(target).firstOrNull { it.id == post.id }
        ?: chat.timeline(target).root?.takeIf { it.id == post.id } ?: post.takeIf { it.ephemeral }
    sheets.actionsFor?.let { shown ->
        val post = current(shown)
        if (post == null) sheets.actionsFor = null
        else MessageActionSheet(
            post, chat, target,
            onDismiss = { sheets.actionsFor = null },
            onPickReaction = { sheets.reactingTo = post },
            inConversation = inConversation,
        )
    }
    sheets.reactingTo?.let { shown ->
        EmojiPicker(chat.recentEmoji, onDismiss = { sheets.reactingTo = null }) { emoji ->
            sheets.reactingTo = null
            current(shown)?.let { chat.react(it, emoji) }
        }
    }
    sheets.reactionsOf?.let { (shown, emoji) ->
        val post = current(shown)?.takeIf { it.reactions.isNotEmpty() }
        if (post == null) sheets.reactionsOf = null
        else ReactionsSheet(post, emoji, chat) { sheets.reactionsOf = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationTopBar(chat: ChatController, target: ChatTarget, timeline: ChatTimeline) {
    val isThread = target.root != null
    val channel = target.channel
    LifecycleStartEffect(chat, channel.id, isThread) {
        val watch = chat.watchStatuses(setOfNotNull(chat.peerId(channel).takeUnless { isThread }))
        onStopOrDispose { watch.cancel() }
    }
    TopAppBar(
        expandedHeight = 56.dp,
        navigationIcon = { BackButton(chat::back, unreadBehind = chat.unreadElsewhere) },
        title = {
            val emojis = LocalEmojis.current
            val header = remember(channel.header, emojis) {
                emojis.replaceCodes(plainText(channel.header)).takeIf { it.isNotBlank() }
            }
            Row(
                if (isThread) Modifier else Modifier.clip(MaterialTheme.shapes.small)
                    .clickable(onClickLabel = "Channel info") { chat.openInfo(channel) },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isThread) ConversationIconWithStatus(chat, channel, 34.dp, 13.dp, MaterialTheme.colorScheme.surface)
                Column {
                    Text(if (isThread) "Thread" else channel.name, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = if (isThread) channel.title else header
                    if (subtitle != null) Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        actions = {
            DownloadsAction(chat)
            val calls = LocalCallActions.current
            // With a call running the strip under the bar is the way in; there is only ever one.
            if (!isThread && Calls.canCall(channel) && Calls.ongoing(channel.id) == null && Calls.active == null) {
                IconButton(onClick = { calls.start(channel) }) { Icon(AppIcons.Call, "Start a call") }
            }
            val root = timeline.root
            if (isThread && target.teamId != null && root != null) FilterChip(
                selected = root.following,
                onClick = { chat.toggleFollow(target) },
                enabled = !chat.followBusy,
                label = { Text(if (root.following) "Following" else "Follow") },
                leadingIcon = if (root.following) ({ Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }) else null,
                colors = selectedChipColors(),
                border = selectedChipBorder(root.following),
            )
            var menu by remember { mutableStateOf(false) }
            // A thread has nothing to put in it.
            if (!isThread) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (channel.isDirect) "Conversation info" else "Channel info") },
                        leadingIcon = { Icon(Icons.Filled.Info, null) },
                        onClick = {
                            menu = false
                            chat.openInfo(channel)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (channel.isDirect) "Close conversation" else "Leave channel") },
                        leadingIcon = { Icon(AppIcons.Logout, null) },
                        onClick = {
                            menu = false
                            chat.leave(channel)
                        },
                    )
                }
            }
        },
    )
}

/** Jumps to the latest message; [unseen] marks that new ones arrived while scrolled back. */
@Composable
private fun JumpButton(visible: Boolean, unseen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    AnimatedVisibility(visible, modifier, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
        BadgedBox(badge = { if (unseen) Badge(containerColor = MaterialTheme.colorScheme.primary) }) {
            SmallFloatingActionButton(
                onClick = onClick,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Icon(AppIcons.ArrowDown, if (unseen) "New messages, jump to latest" else "Jump to latest")
            }
        }
    }
}

@Composable
private fun NewMessagesDivider() {
    LabelledDivider("New messages", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary)
}

@Composable
internal fun LabelledDivider(label: String, line: Color, text: Color) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f), color = line)
        Text(label, style = MaterialTheme.typography.labelMedium, color = text)
        HorizontalDivider(Modifier.weight(1f), color = line)
    }
}

private const val NEWER_ITEM = "newer"

/** Whether [post] starts a new run of messages after [older]: another author, another day, or after a while. */
private fun startsRun(older: Post?, post: Post, newDay: Boolean): Boolean =
    older == null || newDay || older.authorId != post.authorId || older.author != post.author || older.system ||
        post.system || post.created - older.created > 5 * 60_000

@Composable
private fun MessageRow(
    post: Post,
    chat: ChatController,
    target: ChatTarget,
    showAuthor: Boolean,
    // Where the message sits in a run by its author, which rounds the bubble's corners on the author's side.
    firstInRun: Boolean = true,
    lastInRun: Boolean = true,
    // Opens the message's thread, which a tap on its row does.
    openThread: (() -> Unit)? = null,
    // What a tap on the row does, and what screen readers call it.
    onTap: (() -> Unit)? = openThread,
    tapLabel: String = "Open thread",
    // Starts an answer that quotes the message, which a swipe to the right does.
    onQuote: (() -> Unit)? = null,
    highlighted: Boolean = false,
    onLongPress: () -> Unit = {},
    onAddReaction: () -> Unit = {},
    onShowReactions: (emoji: String) -> Unit = {},
) {
    val highlight by animateColorAsState(
        if (highlighted) MaterialTheme.colorScheme.selectedTint else Color.Transparent,
        label = "highlight",
    )
    post.call?.let { call ->
        // The card is a message like the others: it has a thread, reactions and actions.
        val claim = remember { LongPressClaim() }
        SwipeToQuote(onQuote, Modifier.fillMaxWidth().background(highlight).messageLongPress(onLongPress, claim)
            .opensOnTap(onTap, tapLabel)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                CallPostCard(post, call, target.channel)
                if (post.reactions.isNotEmpty()) CompositionLocalProvider(LocalLongPressClaim provides claim) {
                    MessageReactions(post, chat, MaterialTheme.colorScheme.bubble, onAddReaction, onShowReactions)
                }
                if (openThread != null && post.replies > 0) ThreadLink(post.replies, openThread)
            }
        }
        return
    }
    if (post.system) {
        val emojis = LocalEmojis.current
        val text = remember(post.message, emojis) { emojis.replaceCodes(plainText(post.message)) }
        Box(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(
                text,
                Modifier.background(MaterialTheme.colorScheme.bubble.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    // Like chat apps: the user's own messages on the right, everyone else's on the left. A direct message has only
    // the two people in it, so it needs neither names nor pictures.
    val mine = !post.webhook && chat.owns(post)
    val oneToOne = target.channel.type == "D"
    val claim = remember { LongPressClaim() }
    SwipeToQuote(
        onQuote,
        Modifier.fillMaxWidth().background(highlight).messageLongPress(onLongPress, claim).opensOnTap(onTap, tapLabel),
    ) {
    Row(Modifier.fillMaxWidth()
        .padding(
            start = if (mine) 56.dp else 12.dp,
            end = if (mine) 12.dp else 40.dp,
            top = if (showAuthor) 4.dp else 1.dp,
            bottom = 1.dp,
        ),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        if (!mine && !oneToOne) {
            if (showAuthor) Avatar(
                post.author, post.authorId, 28.dp, picture = !post.webhook,
                modifier = if (post.webhook || post.system) Modifier else Modifier.opensProfile(chat, post.authorId, post.author),
            )
            else Spacer(Modifier.width(28.dp))
            Spacer(Modifier.width(6.dp))
        }
        Column(
            Modifier.weight(1f, fill = false),
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // A run of messages reads as one group, like in chat apps: on the author's side, only its first message
            // has a round top corner and only its last a round bottom one.
            val round = 16.dp
            val tight = 4.dp
            val top = if (firstInRun) round else tight
            val bottom = if (lastInRun) round else tight
            val bubbleColor = if (mine) MaterialTheme.colorScheme.ownBubble else MaterialTheme.colorScheme.bubble
            val reactions = !post.ephemeral && post.reactions.isNotEmpty()
            HangingBelow(alignEnd = mine, hanging = if (!reactions) null else {
                {
                    CompositionLocalProvider(LocalLongPressClaim provides claim) {
                        MessageReactions(post, chat, bubbleColor, onAddReaction, onShowReactions)
                    }
                }
            }) {
                Surface(
                    modifier = Modifier.testTag("message-bubble-${post.id}"),
                    shape = if (mine) RoundedCornerShape(round, top, bottom, round)
                    else RoundedCornerShape(top, round, round, bottom),
                    color = bubbleColor,
                ) {
                    Column(
                        // Room for the reactions that reach into the bubble.
                        Modifier.padding(start = 9.dp, end = 9.dp, top = 4.dp, bottom = if (reactions) 3.dp + ReactionOverlap else 3.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        if (showAuthor && !mine && !oneToOne) Text(
                            post.author,
                            modifier = if (post.webhook || post.system) Modifier
                            else Modifier.opensProfile(chat, post.authorId, post.author),
                            style = MaterialTheme.typography.labelMedium,
                            color = personColor(post.authorId),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // A link to a message shows as a quote above what was written. An answer ends in such a link,
                        // which the quote stands in for.
                        val text = remember(post.message, post.quote) { textBesideQuote(post.message, post.quote) }
                        // The time can only share the last line of the text if nothing comes after it.
                        val endsInText = post.preview == null && post.cards.isEmpty() && post.files.isEmpty()
                        val lastLine = remember(text, endsInText) { LastLine().takeIf { endsInText } }
                        BesideOrBelow(footer = { MessageFooter(post) }, lastLine) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                post.quote?.let { QuoteCard(chat, it) }
                                if (text.isNotEmpty()) {
                                    val showImage = remember(post.images) {
                                        @Composable { url: String, alt: String ->
                                            val image = (post.images[url] ?: WebImage(url)).copy(name = alt)
                                            WebImageTile(chat, image) { chat.openImage(image, post) }
                                        }
                                    }
                                    CompositionLocalProvider(LocalMessageImage provides showImage) {
                                        MarkdownMessage(text, selectable = false, lastLine = lastLine, largeEmoji = true)
                                    }
                                }
                                post.preview?.let { LinkPreviewCard(chat, it) { image -> chat.openImage(image, post) } }
                                post.cards.forEach { card ->
                                    WebhookCard(card, busy = chat.actionRunning == post.id, showImage = { url, thumb ->
                                        val image = post.images[url] ?: WebImage(url)
                                        if (thumb) WebThumbnail(chat, image) { chat.openImage(image, post) }
                                        else WebImageTile(chat, image) { chat.openImage(image, post) }
                                    }) { action, option ->
                                        chat.runAction(post, action, option)
                                    }
                                }
                                val (visual, other) = post.files.partition { it.isVisual }
                                if (visual.isNotEmpty()) MediaGallery(chat, visual) { chat.openMedia(post, it) }
                                other.forEach { file ->
                                    key(file.id) { AttachmentTile(chat, file, post) { chat.openMedia(post, file) } }
                                }
                            }
                        }
                    }
                }
            }
            if (post.ephemeral) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Only visible to you", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { chat.dismiss(target, post) }) { Text("Dismiss") }
            } else if (openThread != null && post.replies > 0) ThreadLink(post.replies, openThread)
        }
    }
    }
}

/**
 * A tap anywhere on a message's row opens the thread, as a swipe anywhere on it quotes. What can be tapped inside, like
 * links and pictures, takes its own.
 */
@Composable
private fun Modifier.opensOnTap(onTap: (() -> Unit)?, label: String): Modifier = if (onTap == null) this else clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    onClickLabel = label,
    onClick = onTap,
)

/**
 * Lets the message be pulled aside to the right, which quotes it in an answer, like chat apps. A reply icon shows
 * behind it and the phone ticks once letting go will quote; the message then springs back. The pull is read only
 * while drawing, so it doesn't recompose the message.
 */
@Composable
private fun SwipeToQuote(onQuote: (() -> Unit)?, modifier: Modifier, content: @Composable () -> Unit) {
    if (onQuote == null) {
        Box(modifier) { content() }
        return
    }
    val commit = with(LocalDensity.current) { 64.dp.toPx() }
    var offset by remember { mutableFloatStateOf(0f) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val quote by rememberUpdatedState(onQuote)
    // The swipe has no alternative for screen readers, which get an action instead.
    Box(modifier.semantics { customActions = listOf(CustomAccessibilityAction("Quote") { quote(); true }) }.pointerInput(commit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // Only a pull to the right; the other way is left for others to use.
            val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over -> if (over > 0f) change.consume() }
                ?: return@awaitEachGesture
            var armed = false
            val finished = horizontalDrag(first.id) { change ->
                offset = (offset + change.positionChange().x).coerceIn(0f, commit * 1.6f)
                change.consume()
                val past = offset >= commit
                if (past != armed) {
                    armed = past
                    if (past) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                }
            }
            if (finished && armed) quote()
            val from = offset
            scope.launch { animate(from, 0f) { value, _ -> offset = value } }
        }
    }) {
        // Outside the row's measurement: a short message is lower than the icon and must not grow to hold it.
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterStart) {
            Box(
                Modifier.padding(start = 16.dp).requiredSize(32.dp)
                    .graphicsLayer {
                        val progress = (offset / commit).coerceIn(0f, 1f)
                        alpha = progress
                        scaleX = 0.6f + 0.4f * progress
                        scaleY = scaleX
                    }
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(AppIcons.Reply, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Box(Modifier.graphicsLayer { translationX = offset }) { content() }
    }
}

/**
 * Hangs [hanging] off the bottom edge of [bubble], reaching [ReactionOverlap] into it, a little in from its start (its
 * end if [alignEnd]). It may stick out past a narrow bubble.
 */
@Composable
private fun HangingBelow(alignEnd: Boolean, hanging: (@Composable () -> Unit)?, bubble: @Composable () -> Unit) {
    if (hanging == null) return bubble()
    val inset = with(LocalDensity.current) { 8.dp.roundToPx() }
    val overlap = with(LocalDensity.current) { ReactionOverlap.roundToPx() }
    Layout(contents = listOf(bubble, hanging)) { (bubbleMeasurables, hangingMeasurables), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val top = bubbleMeasurables.first().measure(loose)
        val below = hangingMeasurables.first().measure(loose.copy(maxWidth = (loose.maxWidth - inset).coerceAtLeast(0)))
        val width = maxOf(top.width, inset + below.width).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = maxOf(top.height, top.height - overlap + below.height)
        layout(width, height) {
            top.place(if (alignEnd) width - top.width else 0, 0)
            below.place(if (alignEnd) width - inset - below.width else inset, top.height - overlap)
        }
    }
}

/**
 * Places [footer] at the bottom right of [content], like chat apps: beside a short message, at the end of the last
 * line of a longer one if there is room after it, and otherwise on a line of its own below it.
 */
@Composable
private fun BesideOrBelow(footer: @Composable () -> Unit, lastLine: LastLine?, content: @Composable () -> Unit) {
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    Layout(contents = listOf(content, footer)) { (contentMeasurables, footerMeasurables), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val main = contentMeasurables.first().measure(loose)
        val end = footerMeasurables.first().measure(loose)
        // Read after measuring the content, which is when its text reports where its last line ends.
        val lineEnd = lastLine?.end ?: -1
        val beside = main.width + gap + end.width <= constraints.maxWidth
        val onLastLine = !beside && lineEnd >= 0 && lineEnd + gap + end.width <= constraints.maxWidth
        val width = when {
            beside -> main.width + gap + end.width
            onLastLine -> maxOf(main.width, lineEnd + gap + end.width)
            else -> maxOf(main.width, end.width)
        }.coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = if (beside || onLastLine) maxOf(main.height, end.height) else main.height + end.height
        layout(width, height) {
            main.place(0, 0)
            end.place(width - end.width, height - end.height)
        }
    }
}

/** The bottom line of a message's bubble: whether it's pinned or edited, and when it was sent. */
@Composable
private fun MessageFooter(post: Post) {
    Row(
        Modifier.padding(top = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        if (post.pinned) Icon(AppIcons.Pin, "Pinned", Modifier.size(12.dp), tint = color)
        if (post.edited) Text("edited ·", style = MaterialTheme.typography.labelSmall, color = color)
        Text(
            DateUtils.formatDateTime(LocalContext.current, post.created, DateUtils.FORMAT_SHOW_TIME),
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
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
private fun DeleteDialog(deletion: PostDeletion, chat: ChatController) {
    AlertDialog(
        onDismissRequest = chat::closeDeletion,
        title = { Text("Delete message?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This removes the message for everyone.")
                if (deletion.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                deletion.error?.let { ErrorMessage(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = chat::confirmDeletion, enabled = !deletion.busy) { Text("Delete") }
        },
        dismissButton = {
            TextButton(onClick = chat::closeDeletion, enabled = !deletion.busy) { Text("Cancel") }
        },
    )
}

/** Where the composer would be, in a channel that has been archived: it can still be read, but nothing can be added. */
@Composable
private fun ArchivedNote() {
    Surface(color = MaterialTheme.colorScheme.chatBackground) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Info, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("This channel is archived. You can read it, but not post in it.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Composer(chat: ChatController, target: ChatTarget, slot: SuggestionSlot) {
    val draft = chat.draft(target)
    // A message being edited takes the field, and the send button saves it; the draft waits untouched until it's done.
    val editing = chat.editing(target)
    val text = editing?.text ?: draft.message
    val locked = draft.sending || editing?.busy == true
    val setText: (String) -> Unit = { if (editing != null) chat.changeEdit(target, it) else chat.edit(target, it) }
    // The pickers live here rather than in the attach sheet, which closes while they're open.
    val context = LocalContext.current
    var attaching by remember { mutableStateOf(false) }
    var pickingEmoji by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        chat.attach(target, it)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) {
        chat.attach(target, it)
    }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val uri = photo?.let(Uri::parse)
        photo = null
        if (uri != null) {
            if (taken) chat.attach(target, listOf(uri)) else context.contentResolver.delete(uri, null, null)
        }
    }
    if (attaching) AttachSheet(
        limit = 5 - draft.files.size,
        onDismiss = { attaching = false },
        onAttach = {
            attaching = false
            chat.attach(target, it)
        },
        onGallery = {
            attaching = false
            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        },
        onCamera = {
            attaching = false
            val uri = Shares.newPhoto(context)
            photo = uri.toString()
            runCatching { camera.launch(uri) }.onFailure {
                photo = null
                context.contentResolver.delete(uri, null, null)
                Toast.makeText(context, "No camera app found.", Toast.LENGTH_SHORT).show()
            }
        },
        onFiles = {
            attaching = false
            picker.launch(arrayOf("*/*"))
        },
    )
    // The field keeps the cursor; the draft stays the source of truth for the text (it changes after sending
    // and when a saved draft is restored).
    var field by remember(target.key) { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val value = if (field.text == text) field else TextFieldValue(text, TextRange(text.length))
    var input by remember { mutableStateOf<MessageEditText?>(null) }
    LaunchedEffect(editing?.post?.id) {
        if (editing != null) input?.type()
    }
    // The sheet takes the keyboard with it and waits until it is gone, as for the sheets over the messages.
    val openEmojiPicker = {
        focusManager.clearFocus()
        scope.launch {
            withTimeoutOrNull(1_000) { snapshotFlow { keyboard.getBottom(density) }.first { it == 0 } }
            pickingEmoji = true
        }
        Unit
    }
    val insertEmoji = { name: String ->
        chat.useEmoji(name)
        val edit = insertEmoji(value.text, value.selection.min, value.selection.max, name)
        field = TextFieldValue(edit.text, TextRange(edit.cursor))
        setText(edit.text)
    }
    if (pickingEmoji) EmojiPicker(chat.recentEmoji, onDismiss = { pickingEmoji = false }) { name ->
        pickingEmoji = false
        insertEmoji(name)
        input?.type()
    }
    // The panel that takes the keyboard's place. It keeps the field's cursor, and stays up while emojis are picked.
    val panel = rememberEmojiPanel()
    val toggleEmojiPanel = {
        if (panel.phase == PanelPhase.Hidden) {
            input?.requestFocus()
            panel.phase = PanelPhase.Opening
            input?.hideKeyboard()
        } else {
            panel.phase = PanelPhase.ToKeyboard
            input?.type()
        }
        Unit
    }
    BackHandler(enabled = panel.shown) { panel.phase = PanelPhase.Hidden }
    // The message being answered, which the answer will quote; an edit has no use for one.
    val quoted = if (editing == null) chat.quoting(target) else null
    LaunchedEffect(quoted?.id) {
        if (quoted != null) input?.type()
    }
    val commandInput = if (locked || editing != null || !value.selection.collapsed) null
    else commandInput(value.text, value.selection.start)
    LaunchedEffect(target.key, commandInput) { chat.suggestCommands(target, commandInput) }
    val commands = chat.commands?.takeIf { it.key == target.key && it.input == commandInput && it.options.isNotEmpty() }
    val query = if (locked || !value.selection.collapsed) null else findMention(value.text, value.selection.start)
    LaunchedEffect(target.key, query) { chat.suggestMentions(target, query) }
    // The list of the last key stays until the one for this key arrives, instead of being gone for a moment.
    val mentions = chat.mentions?.takeIf { it.key == target.key && query != null && it.options.isNotEmpty() }
        ?.takeIf { commands == null }
    val channelQuery = if (locked || !value.selection.collapsed || query != null || commands != null) null
    else findChannelMention(value.text, value.selection.start)
    LaunchedEffect(target.key, channelQuery?.prefix) { chat.lookUpChannels(channelQuery?.prefix) }
    val ownChannels = remember(channelQuery?.prefix) { channelQuery?.let { chat.suggestChannels(it.prefix) }.orEmpty() }
    // Those the user isn't in come after, once the server has answered for what is typed now.
    val otherChannels = chat.channelLookup?.takeIf { channelQuery != null && it.first == channelQuery.prefix }?.second
        ?.filter { other -> ownChannels.none { it.id == other.id } }.orEmpty()
    val channelOptions = ownChannels + otherChannels
    val emojiQuery = if (locked || !value.selection.collapsed || query != null || commands != null || channelQuery != null) null
    else findEmoji(value.text, value.selection.start)
    val emojis = LocalEmojis.current
    val emojiOptions = remember(emojiQuery?.prefix, emojis, chat.recentEmoji) {
        emojiQuery?.let { emojiSuggestions(it.prefix, chat.recentEmoji, emojis) }.orEmpty()
    }
    // On the chat background, so that the field sits with the messages it adds to.
    Surface(color = MaterialTheme.colorScheme.chatBackground) {
        Column {
        // The panel brings the room under the field that the navigation bar would, as the keyboard does.
        Column(Modifier.fillMaxWidth().then(if (panel.shown) Modifier else Modifier.navigationBarsPadding())
            .padding(horizontal = 8.dp, vertical = 6.dp)) {
            if (editing != null) EditBar(editing, onCancel = { chat.cancelEdit(target) })
            quoted?.let { QuoteBar(it, onCancel = { chat.cancelQuote(target) }) }
            if (editing == null && draft.files.isNotEmpty()) FlowRow(
                Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                draft.files.forEach { file ->
                    key(file.uri) {
                        DraftFile(file, enabled = !draft.sending, onOpen = { chat.openDraftImage(draft.files, file) }) {
                            chat.removeAttachment(target, file.uri)
                        }
                    }
                }
            }
            editing?.error?.let { ErrorMessage(it, Modifier.padding(bottom = 6.dp)) }
            if (editing == null) draft.error?.let { ErrorMessage(it, Modifier.padding(bottom = 6.dp)) }
            if (editing == null && draft.unknownCommand) TextButton(onClick = { chat.send(target, asMessage = true) }) {
                Text("Send as a message")
            }
            draft.progress?.takeIf { editing == null }?.let {
                Text(it, Modifier.padding(start = 4.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val uploaded = chat.uploadProgress(target)
                if (uploaded == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 6.dp))
                else {
                    val shown by animateFloatAsState(uploaded, label = "upload")
                    LinearProgressIndicator({ shown }, Modifier.fillMaxWidth().padding(bottom = 6.dp))
                }
            }
            val suggestions: (@Composable () -> Unit)? =
                if (commands != null || mentions != null || channelQuery != null && channelOptions.isNotEmpty() ||
                    emojiQuery != null && emojiOptions.isNotEmpty()) ({
                    commands?.let { suggestions ->
                        CommandList(suggestions.options) { option ->
                            val completed = "/${option.complete} "
                            field = TextFieldValue(completed, TextRange(completed.length))
                            setText(completed)
                        }
                    }
                    mentions?.let { suggestions ->
                        MentionList(suggestions.options) { option ->
                            val edit = completeMention(value.text, query ?: suggestions.query, option.handle)
                            field = TextFieldValue(edit.text, TextRange(edit.cursor))
                            setText(edit.text)
                        }
                    }
                    if (channelQuery != null && channelOptions.isNotEmpty()) ChannelList(channelOptions, notJoined = otherChannels.map { it.id }.toSet()) { channel ->
                        val edit = completeChannelMention(value.text, channelQuery, channel.slug)
                        field = TextFieldValue(edit.text, TextRange(edit.cursor))
                        setText(edit.text)
                    }
                    if (emojiQuery != null && emojiOptions.isNotEmpty()) EmojiList(emojiOptions) { name ->
                        val edit = completeEmoji(value.text, emojiQuery, name)
                        field = TextFieldValue(edit.text, TextRange(edit.cursor))
                        setText(edit.text)
                    }
                }) else null
            SideEffect { slot.content = suggestions }
            DisposableEffect(slot) { onDispose { slot.content = null } }
            val canSend = !locked && (text.isNotBlank() || (if (editing != null) editing.post.files else draft.files).isNotEmpty())
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(Modifier.weight(1f), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.bubble) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        // On the left, inside the field, where messengers have it.
                        FieldButton(onClick = toggleEmojiPanel, enabled = !locked) {
                            val keyboardNext = panel.phase == PanelPhase.Opening || panel.phase == PanelPhase.Open
                            Icon(if (keyboardNext) AppIcons.Keyboard else AppIcons.Emoji,
                                if (keyboardNext) "Show the keyboard" else "Add an emoji",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        // A new field for another conversation, without the last one's text to undo.
                        key(target.key) {
                            MessageField(
                                value = value,
                                onValueChange = {
                                    field = it
                                    if (it.text != text) setText(it.text)
                                },
                                placeholder = if (target.root == null) "Message ${target.channel.title}" else "Reply",
                                // Typing waits until the message is sent.
                                locked = locked,
                                onView = { input = it },
                                onContent = { uris ->
                                    if (editing != null || !chat.attachmentsAllowed) {
                                        chat.showNotice(if (editing != null) "Files can't be added while editing" else "Files can't be attached here")
                                    } else chat.background {
                                        val copies = io { Shares.copyAll(context.applicationContext, uris) }.getOrDefault(emptyList())
                                        if (copies.isEmpty()) chat.showNotice("Couldn’t paste this") else chat.attach(target, copies)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                startPadding = 0.dp,
                            )
                        }
                        if (chat.attachmentsAllowed && editing == null) FieldButton(
                            onClick = { attaching = true },
                            enabled = !draft.sending && draft.files.size < 5,
                        ) { Icon(AppIcons.Attach, "Attach files", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                FilledIconButton(
                    onClick = { if (editing != null) chat.saveEdit(target) else chat.send(target) },
                    enabled = canSend,
                    // As tall as the field while it holds one line, and level with its last line as it grows.
                    modifier = Modifier.size(48.dp),
                    // Both colours, not just the disabled ones: left out, the arrow takes the text colour around
                    // it rather than the one that goes on red.
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.bubble,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    ),
                ) {
                    if (locked) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else if (editing != null) Icon(Icons.Filled.Check, "Save")
                    else Icon(Icons.AutoMirrored.Filled.Send, "Send")
                }
            }
        }
        if (panel.shown) {
            // What was recent when the panel came up, so that the grid doesn't move as emojis are picked.
            val recent = remember { chat.recentEmoji }
            EmojiPanel(panel, recent, onPick = insertEmoji, onSearch = openEmojiPicker)
        }
        }
    }
}

/**
 * A button inside the message field, a little narrower than the usual 48dp so that the text can sit close to it, and
 * as tall as a line of the field.
 */
@Composable
private fun FieldButton(onClick: () -> Unit, enabled: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(width = 44.dp, height = 48.dp), content = content)
    }
}

/** Above the field while it answers [post]: whom, and the start of what they wrote, with a way to drop the quote. */
@Composable
private fun QuoteBar(post: Post, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Reply, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text("Replying to ${post.author}", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val snippet = remember(post.id, post.message) {
                plainText(post.message).replace(Regex("\\s+"), " ").trim()
                    .ifEmpty { if (post.files.isNotEmpty()) "Attachment" else "" }
            }
            if (snippet.isNotEmpty()) Text(snippet, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onCancel) {
            Icon(Icons.Filled.Close, "Cancel reply", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Above the field while it holds a message being edited: what is being edited, and a way out. */
@Composable
private fun EditBar(edit: PostEdit, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(rememberVectorPainter(Icons.Filled.Edit), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text("Editing message", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            val original = edit.post.message.lines().joinToString(" ").trim()
            if (original.isNotEmpty()) Text(original, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onCancel, enabled = !edit.busy) {
            Icon(Icons.Filled.Close, "Cancel editing", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EmojiList(names: List<String>, pick: (String) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.bubble,
    ) {
        LazyColumn(Modifier.heightIn(max = 220.dp)) {
            items(names, key = { it }) { name ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { pick(name) },
                    leadingContent = { EmojiGlyph(name, 24.dp) },
                    headlineContent = { Text(":$name:", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

@Composable
private fun CommandList(options: List<CommandOption>, pick: (CommandOption) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.bubble,
    ) {
        LazyColumn(Modifier.heightIn(max = 260.dp)) {
            items(options, key = { it.complete }) { option ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { pick(option) },
                    headlineContent = {
                        Text(
                            buildAnnotatedString {
                                append("/${option.label}")
                                if (option.hint.isNotBlank()) withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                    append("  ${option.hint}")
                                }
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = if (option.description.isBlank()) null else ({
                        Text(option.description, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }),
                )
            }
        }
    }
}

/**
 * The suggestions for what is being typed, handed from the composer, which knows them, to the layout above it, which
 * shows them over the messages. They sit there, rather than between the messages and the field, so that they
 * growing and shrinking with every key neither moves the messages nor lags behind the field.
 */
private class SuggestionSlot {
    var content: (@Composable () -> Unit)? by mutableStateOf(null)
}

@Composable
private fun SuggestionOverlay(slot: SuggestionSlot, modifier: Modifier) {
    slot.content?.let { content -> Box(modifier.fillMaxWidth().padding(horizontal = 8.dp)) { content() } }
}

/** The channels that can complete a `~channel` being typed. */
@Composable
private fun ChannelList(options: List<Channel>, notJoined: Set<String>, pick: (Channel) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.bubble,
    ) {
        LazyColumn(Modifier.heightIn(max = 220.dp)) {
            items(options, key = { it.id }) { channel ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { ConversationIcon(channel, null, 36.dp) },
                    modifier = Modifier.clickable { pick(channel) },
                    headlineContent = { Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text("~${channel.slug}" + if (channel.id in notJoined) " · not joined" else "", maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    },
                )
            }
        }
    }
}

@Composable
private fun MentionList(options: List<MentionOption>, pick: (MentionOption) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.bubble,
    ) {
        LazyColumn(Modifier.heightIn(max = 220.dp)) {
            items(options, key = { it.handle }) { option ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        if (option.userId.isEmpty()) Box(
                            Modifier.size(36.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { Icon(AppIcons.Mention, null, Modifier.size(20.dp)) }
                        else Avatar(option.label, option.userId, 36.dp)
                    },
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

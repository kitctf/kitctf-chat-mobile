package com.example.mattermost

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.RadioButton
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.text.format.DateFormat
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import sh.calvin.reorderable.rememberReorderableLazyListState
import sh.calvin.reorderable.ReorderableItem
import androidx.compose.animation.core.animateDpAsState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect

/** The conversations, with the settings over them while those are open. */
@Composable
internal fun DirectoryScreen(state: Screen.Channels, model: AppViewModel, chat: ChatController?) {
    // The user's own sheet, and the screen opened from it, if any. The sheet counts as open under that screen, so that
    // Back from there returns to it.
    var page by rememberSaveable { mutableStateOf<DirectoryPage?>(null) }
    var youOpen by rememberSaveable { mutableStateOf(false) }
    // The user's status, which other devices and the server change too.
    LifecycleResumeEffect(chat) {
        chat?.settings?.load()
        onPauseOrDispose {}
    }
    model.pushStatus?.let { status ->
        AlertDialog(
            onDismissRequest = model::dismissPushStatus,
            title = { Text("Notifications") },
            text = { Text(status) },
            confirmButton = { TextButton(onClick = model::dismissPushStatus) { Text("OK") } },
        )
    }
    // The list stays where it was, and is left out of what accessibility services read while the settings cover it.
    Box(Modifier.fillMaxSize()) {
        Box(if (page != null) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) {
            DirectoryList(state, model, chat, onOpenYou = { youOpen = true })
        }
        val close = { page = null }
        when (page) {
            DirectoryPage.Settings -> SettingsScreen(model, chat, state.username, close)
            DirectoryPage.Status -> if (chat != null) CustomStatusScreen(chat, close)
            DirectoryPage.Profile -> if (chat != null) ProfileEditScreen(chat, close)
            DirectoryPage.Notifications -> if (chat != null) NotifyPreferencesScreen(chat, close)
            null -> {}
        }
    }
    if (youOpen && page == null) {
        val go = { to: DirectoryPage -> page = to }
        YouSheet(
            chat, state,
            onDismiss = { youOpen = false },
            onTeam = { team ->
                youOpen = false
                model.selectTeam(team)
            },
            onSetStatus = { go(DirectoryPage.Status) },
            onEditProfile = { go(DirectoryPage.Profile) },
            onNotifications = { go(DirectoryPage.Notifications) },
            onSettings = { go(DirectoryPage.Settings) },
            onSignOut = {
                youOpen = false
                model.signOut()
            },
        )
    }
}

private enum class DirectoryPage { Settings, Status, Profile, Notifications }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DirectoryList(
    state: Screen.Channels,
    model: AppViewModel,
    chat: ChatController?,
    onOpenYou: () -> Unit,
) {
    var newOpen by remember { mutableStateOf(false) }
    // Channels and direct messages in tabs of their own, in the categories of the user's sidebar. Without a team
    // there are only direct messages.
    val tabbed = state.team != null
    var tab by rememberSaveable { mutableIntStateOf(CHANNEL_TAB) }
    val sections = remember(state.channels, state.categories, model.reversed) { sidebar(state.channels, state.categories, model.reversed) }
    val tabs = remember(sections) { listOf(inTab(sections, direct = false), inTab(sections, direct = true)) }
    val lists = listOf(rememberLazyListState(), rememberLazyListState())
    // For the dots on the pictures in direct messages.
    val peers = remember(chat, state.channels) {
        state.channels.filter { it.type == "D" }.mapNotNull { chat?.peerId(it) }.toSet()
    }
    LifecycleStartEffect(chat, peers) {
        val watch = chat?.watchStatuses(peers)
        onStopOrDispose { watch?.cancel() }
    }
    // Rearranging the sidebar: drag the handles to reorder, also into other categories.
    var reordering by rememberSaveable { mutableStateOf(false) }
    // The tabs are pages that can also be swiped between; the tab bar and the pager follow each other.
    val pager = rememberPagerState(initialPage = tab) { 2 }
    // The pager is off screen while rearranging, and catches up afterwards.
    LaunchedEffect(tab, reordering) { if (!reordering && pager.currentPage != tab) pager.animateScrollToPage(tab) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { tab = it } }
    // The name of a new category while it is being typed, null when none is.
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    val organizable = chat != null && chat.share == null && state.team != null && state.categories.isNotEmpty()
    if (reordering && !organizable) reordering = false
    BackHandler(enabled = reordering) { reordering = false }
    val haptics = LocalHapticFeedback.current
    // How a category sorts: by name or by latest message, either way round, or in the user's own order, which starts
    // as it shows now. The server keeps what it sorts by; the direction is only kept on this device.
    val sortBy = { category: Category ->
        if (!organizable) null else { sorting: String, backwards: Boolean ->
            model.setReversed(category.id, backwards)
            if (sorting != sortingOf(category)) {
                val shown = sections.firstOrNull { it.category?.id == category.id }?.channels?.map { it.id }.orEmpty()
                val ids = if (sorting == "manual") shown + category.channelIds.filter { it !in shown } else category.channelIds
                model.saveCategories(listOf(category.copy(sorting = sorting, channelIds = ids)))
            }
        }
    }
    val directTab = tabbed && tab == DIRECT_TAB
    val list = lists[if (tabbed) tab else CHANNEL_TAB]
    // The lines as the user has dragged them. They start over only when the server's arrangement changes, not for
    // an unread count, so that a drag isn't undone by a message coming in.
    val original = remember(reordering, directTab, state.categories, state.channels.map { it.id }) {
        if (reordering) reorderEntries(sections, directTab) else emptyList()
    }
    var arranged by remember(original) { mutableStateOf(original) }
    val reorderState = rememberReorderableLazyListState(list) { from, to ->
        val lines = arranged.toMutableList()
        val moved = lines.indexOfFirst { it.key == from.key }
        val target = lines.indexOfFirst { it.key == to.key }
        if (moved >= 0 && target >= 0) {
            lines.add(target, lines.removeAt(moved))
            // Above the first heading a conversation would belong to no category.
            if (lines.first() is SidebarEntry.Heading) arranged = lines
        }
    }
    Scaffold(
        topBar = { Column {
            TopAppBar(
                expandedHeight = 56.dp,
                title = {
                    // The user and their team, which open the sheet with everything that is about them and the app.
                    if (reordering) Text("Rearrange", maxLines = 1) else Row(
                        Modifier.clip(MaterialTheme.shapes.small)
                            .clickable(onClickLabel = "Open your status and settings", onClick = onOpenYou),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(state.username, chat?.settings?.userId ?: state.username, 36.dp,
                            Modifier.padding(end = 12.dp), picture = chat != null)
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(state.team?.name ?: "Mattermost", maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false))
                                if (state.teams.size > 1) Icon(Icons.Filled.ArrowDropDown, null)
                            }
                            if (state.username.isNotBlank()) AccountLine(state.username, chat?.settings?.account)
                        }
                    }
                },
                actions = {
                    if (reordering) {
                        IconButton(onClick = { naming = "" }) { Icon(Icons.Filled.Add, "New category") }
                        TextButton(onClick = { reordering = false }) { Text("Done") }
                        return@TopAppBar
                    }
                    if (chat != null) DownloadsAction(chat)
                    if (chat != null && state.team != null) IconButton(onClick = chat::openInbox) {
                        val unread = chat.inbox.unread
                        // Red when one of them mentions the user, as in the list.
                        val mentioned = chat.inbox.mentions > 0
                        BadgedBox(badge = {
                            if (unread > 0) Badge(
                                containerColor = if (mentioned) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                contentColor = if (mentioned) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                            ) { Text(unread.toString()) }
                        }) {
                            Icon(AppIcons.Thread, if (unread > 0) "Threads, $unread unread" else "Threads")
                        }
                    }
                },
            )
            if (tabbed) ConversationTabs(tabs, if (reordering) tab else pager.currentPage) { tab = it }
            // Out of the list, so that it stays in sight however far the list is scrolled.
            chat?.share?.let { share -> ShareBanner(share, chat) }
        } },
        floatingActionButton = {
            if (chat != null && chat.share == null && !reordering) Box {
                // Without a team there are no channels to browse, so the button starts a direct message at once.
                val browse = state.team != null
                FloatingActionButton(
                    onClick = { if (browse) newOpen = true else chat.startSearch() },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) { Icon(AppIcons.NewMessage, if (browse) "New" else "New direct message") }
                DropdownMenu(expanded = newOpen, onDismissRequest = { newOpen = false }) {
                    MenuItem("New direct message", AppIcons.NewMessage) {
                        newOpen = false
                        chat.startSearch()
                    }
                    MenuItem("Browse channels", AppIcons.Channel) {
                        newOpen = false
                        chat.openChannelBrowse()
                    }
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.busy,
            onRefresh = { if (!reordering) model.refresh() },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            // Each tab is a page that can be swiped to, but the list being rearranged is one page of its own.
            val content: @Composable (Int) -> Unit = { page ->
                val pageShown = if (tabbed) tabs[page] else sections
                val pageList = lists[if (tabbed) page else CHANNEL_TAB]
                LazyColumn(Modifier.fillMaxSize().touchStopsScroll(pageList), pageList,
                    contentPadding = PaddingValues(bottom = 88.dp)) {
                    if (reordering) {
                        item(key = "rearrange-hint") { RearrangeHint() }
                        val byId = state.channels.associateBy { it.id }
                        items(arranged, key = { it.key }) { entry ->
                            ReorderableItem(reorderState, key = entry.key) { dragging ->
                                when (entry) {
                                    is SidebarEntry.Heading -> CategoryHeading(entry.category, Modifier, toggle = null, backwards = entry.category.id in model.reversed, onSort = sortBy(entry.category))
                                    is SidebarEntry.Row -> {
                                        val started = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                                        val stopped = {
                                            model.saveCategories(
                                                rearrangedCategories(state.categories, state.channels, original, arranged, directTab),
                                            )
                                        }
                                        // The handle drags at once; the rest of the row after a press and hold, so that a swipe still scrolls.
                                        RearrangeRow(
                                            byId[entry.channel.id] ?: entry.channel, chat, dragging,
                                            Modifier.longPressDraggableHandle(onDragStarted = { started() }, onDragStopped = { stopped() }),
                                            Modifier.draggableHandle(onDragStarted = { started() }, onDragStopped = { stopped() }),
                                        )
                                    }
                                }
                            }
                        }
                        return@LazyColumn
                    }
                    if (chat != null && state.team != null && chat.share == null) item(key = "search") {
                        Surface(
                            onClick = chat::openMessageSearch,
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Search channels and messages", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    val unread = state.channels.count { it.unread || it.mentions > 0 }
                    val threads = chat?.inbox?.unread ?: 0
                    if (chat != null && chat.share == null && unread + threads > 0) item(key = "catch-up") {
                        CatchUpBanner(unread, threads, Modifier.animateItem()) { chat.openCatchUp(state.channels, state.team?.id) }
                    }
                    state.error?.let {
                        item { ErrorMessage(it, Modifier.padding(16.dp), model::refresh) }
                    }
                    if (!state.busy && state.error == null && tabbed && page == DIRECT_TAB && pageShown.isEmpty()) {
                        item {
                            EmptyState(
                                AppIcons.NewMessage,
                                "No direct messages yet",
                                action = if (chat != null && chat.share == null) "New message" to chat::startSearch else null,
                            )
                        }
                    } else if (!state.busy && state.error == null && pageShown.isEmpty()) {
                        item {
                            EmptyState(
                                AppIcons.Channel,
                                if (state.team == null) "No teams yet" else "No joined channels",
                                "Channel access comes from your KITCTF groups.",
                                action = if (chat != null && state.team != null) "Browse channels" to chat::openChannelBrowse else null,
                            )
                        }
                    }
                    // A tab with a single category needs no heading for it.
                    val headings = pageShown.size > 1
                    for (section in pageShown) {
                        val category = section.category
                        if (headings && category != null) item(key = "category:${category.id}") {
                            CategoryHeading(category, Modifier.animateItem(), toggle = { model.setCollapsed(category, !category.collapsed) },
                                backwards = category.id in model.reversed, onSort = sortBy(category))
                        }
                        // A collapsed category still shows what's unread in it, like in the web app.
                        val rows = if (headings && category?.collapsed == true) section.channels.filter { it.unread || it.mentions > 0 }
                        else section.channels
                        items(rows, key = { it.id }) { channel ->
                            // Favourites and muting belong to a team's sidebar, which the list without a team doesn't have.
                            val organize = chat != null && chat.share == null && state.team != null
                            DirectoryRow(channel, chat, Modifier.animateItem(),
                                organize = organize,
                                reorder = if (organizable) ({ reordering = true }) else null,
                                leave = chat?.takeIf { it.share == null }?.let { { it.leave(channel) } }) {
                                if (chat?.share != null) chat.shareTo(channel, state.team?.id)
                                else chat?.openChannel(channel, state.team?.id)
                            }
                        }
                    }
                }
            }
            if (tabbed && !reordering) HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { content(it) }
            else content(if (tabbed) tab else CHANNEL_TAB)
        }
    }

    naming?.let { name ->
        NewCategoryDialog(
            name,
            onChange = { naming = it },
            onDismiss = { naming = null },
            onCreate = {
                naming = null
                model.createCategory(it)
            },
        )
    }
    chat?.directorySearch?.let { DirectSearchDialog(it, chat) }
    chat?.channelBrowse?.let { ChannelBrowseDialog(it, chat) }
}

private const val CHANNEL_TAB = 0
private const val DIRECT_TAB = 1

/**
 * The sections of the channels tab or of the direct messages tab: the direct messages category goes in the one,
 * all others in the other, so that favourites and the user's own categories may hold direct messages too.
 */
private fun inTab(sections: List<SidebarSection>, direct: Boolean): List<SidebarSection> = sections.mapNotNull { section ->
    val channels = section.category?.let { if (it.isDirect == direct) section.channels else emptyList() }
        ?: section.channels.filter { it.isDirect == direct }
    if (channels.isEmpty()) null else section.copy(channels = channels)
}

/** How a category sorts its conversations, with the label for it: the server's default is A–Z, or recent for direct messages. */
private fun sortingOf(category: Category): String = category.sorting.ifEmpty { if (category.isDirect) "recent" else "alpha" }

private fun sortingLabel(sorting: String, backwards: Boolean = false): String = when (sorting) {
    "recent" -> if (backwards) "Oldest first" else "Most recent"
    "manual" -> "My order"
    else -> if (backwards) "Z–A" else "A–Z"
}

/**
 * A category's name, which collapses or expands it. With [onSort], a long press, or while rearranging the button at its
 * end, picks how the category sorts its conversations.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryHeading(
    category: Category,
    modifier: Modifier,
    toggle: (() -> Unit)?,
    backwards: Boolean = false,
    onSort: ((String, Boolean) -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val sorting = sortingOf(category)
    // The direction means nothing for the user's own order.
    val reversed = backwards && sorting != "manual"
    Box(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (toggle == null) Modifier else Modifier.combinedClickable(
                    onClickLabel = if (category.collapsed) "Expand" else "Collapse",
                    onClick = toggle,
                    onLongClickLabel = if (onSort != null) "Sort conversations" else null,
                    onLongClick = if (onSort != null) ({ menu = true }) else null,
                ))
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // While rearranging, categories stay open, so there is nothing to toggle.
            if (toggle != null) Icon(
                Icons.Filled.ArrowDropDown,
                null,
                Modifier.size(20.dp).rotate(if (category.collapsed) -90f else 0f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                category.name.uppercase(),
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (toggle == null && onSort != null) {
                Row(
                    Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Sort conversations") { menu = true }
                        .padding(start = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(sortingLabel(sorting, reversed), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (onSort != null) Box(Modifier.align(Alignment.TopEnd)) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                // The server keeps the direct messages category in its own order.
                val choices = listOf("alpha" to false, "alpha" to true, "recent" to false, "recent" to true, "manual" to false)
                for ((choice, back) in choices.filter { it.first != "manual" || !category.isDirect }) {
                    DropdownMenuItem(
                        text = { Text(sortingLabel(choice, back)) },
                        trailingIcon = { if (choice == sorting && back == reversed) Icon(Icons.Filled.Check, "Current") },
                        onClick = {
                            menu = false
                            if (choice != sorting || back != reversed) onSort(choice, back)
                        },
                    )
                }
            }
        }
    }
}

/** Tabs for channels and direct messages, each with how many of its conversations are unread. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationTabs(tabs: List<List<SidebarSection>>, selected: Int, select: (Int) -> Unit) {
    val unread = remember(tabs) {
        tabs.map { sections -> sections.sumOf { section -> section.channels.count { it.unread || it.mentions > 0 } } }
    }
    PrimaryTabRow(selectedTabIndex = selected, containerColor = MaterialTheme.colorScheme.surface) {
        for ((index, label) in listOf("Channels", "Direct messages").withIndex()) {
            Tab(
                selected = selected == index,
                onClick = { select(index) },
                text = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, maxLines = 1)
                        if (unread[index] > 0) Badge(containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary) { Text(unread[index].toString()) }
                    }
                },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The user's name under the team's, followed by their status if there is something to say about it. */
@Composable
private fun AccountLine(username: String, account: Account?) {
    val status = ownStatusLine(account)
    val plain = MaterialTheme.colorScheme.onSurfaceVariant
    ProvideTextStyle(MaterialTheme.typography.bodySmall) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("@$username", color = plain)
            if (status == null) return@Row
            Text(" · ", color = plain)
            status.emoji?.let {
                EmojiGlyph(it, with(LocalDensity.current) { 14.sp.toDp() })
                if (status.text.isNotBlank()) Spacer(Modifier.width(4.dp))
            }
            Text(status.text, color = if (status.quiet) MaterialTheme.colorScheme.primary else plain,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MenuItem(label: String, icon: Painter, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DirectoryRow(
    channel: Channel,
    chat: ChatController?,
    modifier: Modifier,
    organize: Boolean,
    reorder: (() -> Unit)?,
    leave: (() -> Unit)?,
    open: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // Town Square can't be left.
    val canLeave = leave != null && (channel.isDirect || channel.slug != "town-square")
    // Where the row was last touched, so that the menu opens there rather than below the row's left edge.
    var touch by remember { mutableStateOf(Offset.Zero) }
    Box(modifier) {
        DirectoryItem(channel, chat, Modifier
            .pointerInput(Unit) {
                awaitEachGesture { touch = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position }
            }
            .combinedClickable(
                onClick = open,
                onLongClick = if (organize || canLeave) ({ menu = true }) else null,
            ).testTag("channel-row-${channel.id}"))
        // The menu hangs from a point, which puts it under the finger, and slides over to fit at the screen's edges.
        Box(Modifier.offset { IntOffset(touch.x.roundToInt(), touch.y.roundToInt()) }) {
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                fun pick(action: () -> Unit) = { menu = false; action() }
                if (chat != null && organize) {
                    DropdownMenuItem(
                        text = { Text(if (channel.favorite) "Remove from favourites" else "Add to favourites") },
                        leadingIcon = { Icon(if (channel.favorite) AppIcons.Favorite else AppIcons.AddFavorite, null) },
                        onClick = pick { chat.setFavorite(channel, !channel.favorite) },
                    )
                    if (reorder != null) DropdownMenuItem(
                        text = { Text("Rearrange…") },
                        leadingIcon = { Icon(AppIcons.MoveTo, null) },
                        onClick = pick(reorder),
                    )
                    DropdownMenuItem(
                        text = { Text(if (channel.muted) "Unmute" else "Mute") },
                        leadingIcon = { Icon(if (channel.muted) AppIcons.Unmute else AppIcons.Muted, null) },
                        onClick = pick { chat.setMuted(channel, !channel.muted) },
                    )
                }
                if (canLeave) DropdownMenuItem(
                    text = { Text(if (channel.isDirect) "Close conversation" else "Leave channel") },
                    leadingIcon = { Icon(AppIcons.Logout, null) },
                    onClick = pick { leave?.invoke() },
                )
            }
        }
    }
}

/** Opens Catch up, which goes through the [unread] conversations and unread [threads] one at a time. */
@Composable
private fun CatchUpBanner(unread: Int, threads: Int, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.MarkUnread, null)
            Column(Modifier.weight(1f)) {
                Text("Catch up", style = MaterialTheme.typography.titleSmall)
                val summary = listOfNotNull(
                    unread.takeIf { it > 0 }?.let { if (it == 1) "1 unread conversation" else "$it unread conversations" },
                    threads.takeIf { it > 0 }?.let { if (it == 1) "1 unread thread" else "$it unread threads" },
                ).joinToString(" · ")
                Text(summary, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

/** A conversation in the list, on one line: its picture and name, when it was last active, and what's unread. */
@Composable
private fun DirectoryItem(channel: Channel, chat: ChatController?, modifier: Modifier) {
    val strong = channel.unread || channel.mentions > 0
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ConversationIconWithStatus(chat, channel, 36.dp, 14.dp, MaterialTheme.colorScheme.background)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(
                channel.name,
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (channel.muted) Icon(AppIcons.Muted, "Muted", Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (channel.favorite) Icon(AppIcons.Favorite, "Favourite", Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (channel.lastPost > 0) Text(
            activityLabel(channel.lastPost, is24Hour = DateFormat.is24HourFormat(LocalContext.current)),
            style = MaterialTheme.typography.labelMedium,
            color = if (strong && !channel.muted) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (Calls.ongoing(channel.id) != null) Icon(AppIcons.Call, "A call is running", Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.callAccent)
        UnreadBadge(channel.mentions, channel.unread, channel.muted)
    }
}

@Composable
private fun ShareBanner(share: IncomingShare, chat: ChatController) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, top = 4.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Choose a conversation to share to", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = chat::cancelShare) { Icon(Icons.Filled.Close, "Cancel sharing") }
            }
            val parts = listOfNotNull(
                share.text.takeIf { it.isNotBlank() }?.let { "Text: ${it.lineSequence().first().take(80)}" },
                share.files.size.takeIf { it > 0 }?.let { if (it == 1) "1 file" else "$it files" },
            )
            Text(parts.joinToString(" · "), Modifier.padding(end = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ChannelBrowseDialog(state: ChannelBrowse, chat: ChatController) {
    AlertDialog(
        onDismissRequest = { if (state.joining == null) chat.closeChannelBrowse() },
        title = { Text("Browse channels") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = chat::filterChannelBrowse,
                    label = { Text("Find a channel") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    enabled = state.joining == null,
                )
                if (state.loading || state.joining != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { ErrorMessage(it) }
                if (!state.loading && state.error == null && state.matches.isEmpty()) {
                    Text(if (state.channels.isEmpty()) "You’re in every public channel." else "No matching channels.")
                }
                LazyColumn {
                    items(state.matches, key = { it.id }) { channel ->
                        ListItem(
                            modifier = Modifier.clickable(enabled = state.joining == null) { chat.joinChannel(channel) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = { ConversationIcon(channel, null, 36.dp) },
                            headlineContent = { Text(channel.name) },
                            supportingContent = channel.purpose.takeIf { it.isNotBlank() }?.let {
                                { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = chat::closeChannelBrowse, enabled = state.joining == null) { Text("Cancel") }
        },
    )
}

@Composable
private fun DirectSearchDialog(state: DirectSearch, chat: ChatController) {
    AlertDialog(
        onDismissRequest = { if (!state.creating) chat.closeSearch() },
        title = { Text("New direct message") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = chat::search,
                    label = { Text("Find a person") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    enabled = !state.creating,
                )
                if (state.loading || state.creating) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { ErrorMessage(it) }
                if (state.query.isNotBlank() && state.people.isEmpty() && !state.loading && state.error == null) {
                    Text("No matching people.")
                }
                LazyColumn {
                    items(state.people, key = { it.id }) { person ->
                        ListItem(
                            modifier = Modifier.clickable(enabled = !state.creating) { chat.startDirect(person) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = { Avatar(person.name, person.id, 36.dp) },
                            headlineContent = { Text(person.name) },
                            supportingContent = { Text("@${person.username}") },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = chat::closeSearch, enabled = !state.creating) { Text("Cancel") } },
    )
}

/** Asks for the name of a new category of the user's own, which starts out empty. */
@Composable
private fun NewCategoryDialog(name: String, onChange: (String) -> Unit, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New category") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { onChange(it.take(MAX_CATEGORY_NAME)) },
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onCreate(name.trim()) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(onClick = { onCreate(name.trim()) }, enabled = name.isNotBlank()) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** What the list says while rearranging. */
@Composable
private fun RearrangeHint() {
    Text(
        "Drag the handles to reorder, or to move a conversation to another category. A category you change keeps your " +
            "own order from then on, here and in the web app.",
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * A conversation while rearranging: the usual row, lifted while it is dragged. [modifier] drags it from anywhere on the
 * row and [handle] from the handle at its end.
 */
@Composable
private fun RearrangeRow(channel: Channel, chat: ChatController?, dragging: Boolean, modifier: Modifier, handle: Modifier) {
    val lift by animateDpAsState(if (dragging) 6.dp else 0.dp, label = "lift")
    Surface(
        modifier = modifier,
        shadowElevation = lift,
        color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DirectoryItem(channel, chat, Modifier.weight(1f))
            Box(handle.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(AppIcons.DragHandle, "Drag to rearrange ${channel.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Mattermost's limit on a category's name. */
private const val MAX_CATEGORY_NAME = 22

package com.example.mattermost

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThreadInboxScreen(chat: ChatController, channels: List<Channel>) {
    val inbox = chat.inbox
    val byId = remember(channels) { channels.associateBy { it.id } }
    val threads = inbox.threads.mapNotNull { thread -> byId[thread.channelId]?.let { it to thread } }
    var confirming by remember { mutableStateOf(false) }
    // Set by pulling down, so that the pull's own spinner shows for that load and not for loading older threads.
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(inbox.loading) { if (!inbox.loading) pulled = false }
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { BackButton(chat::back) },
            title = { Text("Threads", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            actions = {
                IconButton(onClick = chat::openRecentMentions) { Icon(AppIcons.Mention, "Recent mentions") }
                IconButton(onClick = { confirming = true }, enabled = inbox.unread > 0) {
                    Icon(AppIcons.MarkAllRead, "Mark all as read")
                }
            },
        )
    }) { padding ->
        PullToRefreshBox(
            isRefreshing = pulled && inbox.loading,
            onRefresh = {
                pulled = true
                chat.reloadInbox()
            },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !inbox.unreadOnly,
                        onClick = { chat.showUnreadThreads(false) },
                        label = { Text("All") },
                        colors = selectedChipColors(),
                        border = selectedChipBorder(!inbox.unreadOnly),
                    )
                    FilterChip(
                        selected = inbox.unreadOnly,
                        onClick = { chat.showUnreadThreads(true) },
                        label = { Text(if (inbox.unread > 0) "Unread ${inbox.unread}" else "Unread") },
                        colors = selectedChipColors(),
                        border = selectedChipBorder(inbox.unreadOnly),
                    )
                }
                if (inbox.loading && !pulled) LinearProgressIndicator(Modifier.fillMaxWidth())
                inbox.error?.let { ErrorMessage(it, Modifier.padding(12.dp)) { chat.reloadInbox() } }
                if (threads.isEmpty() && !inbox.loading && inbox.error == null && inbox.older == null) {
                    if (inbox.unreadOnly) EmptyState(AppIcons.MarkAllRead, "No unread threads", "You’re all caught up.")
                    else EmptyState(AppIcons.Thread, "No followed threads", "Threads you start, reply to or follow show up here.")
                }

                val list = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().touchStopsScroll(list), list) {
                    items(threads, key = { it.second.root.id }) { (channel, thread) ->
                        ThreadRow(channel, thread) { chat.openInboxThread(channel, thread) }
                    }
                    if (inbox.older != null) item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { chat.reloadInbox(older = true) }, enabled = !inbox.loading) {
                                Text("Load older threads")
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text("Mark all threads as read?") },
        text = { Text(if (inbox.unread == 1) "1 thread has unread replies." else "${inbox.unread} threads have unread replies.") },
        confirmButton = {
            TextButton(onClick = {
                confirming = false
                chat.markAllThreadsRead()
            }) { Text("Mark as read") }
        },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ThreadRow(channel: Channel, thread: FollowedThread, open: () -> Unit) {
    val unread = thread.unreadReplies > 0 || thread.unreadMentions > 0
    val emojis = LocalEmojis.current
    val root = thread.root
    val preview = remember(root.message, emojis) { emojis.replaceCodes(plainText(root.message)) }
    ListItem(
        modifier = Modifier.clickable(onClick = open),
        leadingContent = { Avatar(root.author, root.authorId, 40.dp, picture = !root.webhook) },
        overlineContent = { Text(channel.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        headlineContent = {
            Text(
                preview.ifBlank { root.files.firstOrNull()?.name ?: "Message" },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
            )
        },
        supportingContent = {
            val replies = if (root.replies == 1) "1 reply" else "${root.replies} replies"
            Text("${root.author} · $replies", maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    activityLabel(maxOf(thread.lastReplyAt, root.created),
                        is24Hour = DateFormat.is24HourFormat(LocalContext.current)),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (unread) Row {
                    Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                        Text(if (thread.unreadMentions > 0) "@${thread.unreadMentions}" else "${thread.unreadReplies}")
                    }
                }
            }
        },
    )
}

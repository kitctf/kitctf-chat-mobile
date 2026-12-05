package com.example.mattermost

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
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
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { BackButton(chat::back) },
            title = { Text("Threads", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            actions = {
                IconButton(onClick = { chat.reloadInbox() }, enabled = !inbox.loading) {
                    Icon(Icons.Filled.Refresh, "Refresh")
                }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (inbox.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            inbox.error?.let { ErrorMessage(it, Modifier.padding(12.dp)) { chat.reloadInbox() } }
            if (threads.isEmpty() && !inbox.loading && inbox.error == null && inbox.older == null) {
                EmptyState(AppIcons.Thread, "No followed threads", "Threads you start, reply to or follow show up here.")
            }

            LazyColumn {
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

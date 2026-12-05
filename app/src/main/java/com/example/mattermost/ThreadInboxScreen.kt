package com.example.mattermost

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
            navigationIcon = { TextButton(onClick = chat::back) { Text("Back") } },
            title = { Text("Followed threads", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            actions = { TextButton(onClick = { chat.reloadInbox() }, enabled = !inbox.loading) { Text("Refresh") } },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (inbox.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            inbox.error?.let { ErrorMessage(it, Modifier.padding(12.dp)) { chat.reloadInbox() } }
            if (threads.isEmpty() && !inbox.loading && inbox.error == null && inbox.older == null) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("No followed threads yet", style = MaterialTheme.typography.titleMedium)
                    Text("Open a thread and tap Follow to see replies here.")
                }
            }

            LazyColumn {
                items(threads, key = { it.second.root.id }) { (channel, thread) ->
                    val unread = thread.unreadReplies > 0 || thread.unreadMentions > 0
                    ListItem(
                        modifier = Modifier.clickable { chat.openInboxThread(channel, thread) },
                        overlineContent = { Text(channel.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        headlineContent = {
                            Text(
                                thread.root.message.ifBlank { thread.root.files.firstOrNull()?.name ?: "Message" },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        supportingContent = {
                            val date = maxOf(thread.lastReplyAt, thread.root.created)
                            val elapsed = DateUtils.getRelativeTimeSpanString(
                                date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                            )
                            Text("${thread.root.author} · $elapsed")
                        },
                        trailingContent = if (unread) ({
                            Badge(containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary) { Text(if (thread.unreadMentions > 0) "@${thread.unreadMentions}" else "${thread.unreadReplies}") }
                        }) else null,
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                }
                if (inbox.older != null) item {
                    TextButton(onClick = { chat.reloadInbox(older = true) }, enabled = !inbox.loading) {
                        Text("Load older threads")
                    }
                }
            }
        }
    }
}

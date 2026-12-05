package com.example.mattermost

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelInfoScreen(chat: ChatController, info: ChannelInfo) {
    val channel = info.channel
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { TextButton(onClick = chat::back) { Text("Back") } },
            title = { Text(channel.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (info.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            info.error?.let { item { ErrorMessage(it, Modifier.padding(16.dp)) { chat.openInfo(channel) } } }
            if (channel.purpose.isNotBlank()) item(key = "purpose") {
                Section("Purpose") { Text(channel.purpose) }
            }
            if (channel.header.isNotBlank()) item(key = "header") {
                Section("Header") { MarkdownMessage(channel.header) }
            }
            if (!info.loading && info.error == null) {
                item(key = "pinned-label") { Label(if (info.pinned.isEmpty()) "No pinned messages" else "Pinned messages") }
                items(info.pinned, key = { "pin-${it.id}" }) { post -> PinnedRow(post) { chat.openPinned(post) } }
                item(key = "members-label") { Label("Members (${info.members.size})") }
                items(info.members, key = { "member-${it.id}" }) { person ->
                    ListItem(
                        headlineContent = { Text(person.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("@${person.username}") },
                    )
                }
            }
            if (channel.slug != "town-square") item(key = "leave") {
                HorizontalDivider(Modifier.padding(top = 8.dp))
                TextButton(onClick = { chat.leave(channel) }, modifier = Modifier.padding(8.dp)) {
                    Text(if (channel.isDirect) "Close conversation" else "Leave channel",
                        color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun Section(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        content()
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun PinnedRow(post: Post, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(post.author, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                DateUtils.formatDateTime(LocalContext.current, post.created,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val emojis = LocalEmojis.current
        val preview = remember(post.message, emojis) { emojis.replaceCodes(plainText(post.message)) }
        Text(preview.ifBlank { post.files.joinToString { it.name } }, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** Asks before leaving a channel: KITCTF's sign-in may add it back. */
@Composable
internal fun LeaveDialog(chat: ChatController) {
    val channel = chat.leaving ?: return
    AlertDialog(
        onDismissRequest = chat::cancelLeave,
        title = { Text("Leave ${channel.title}?") },
        text = {
            Text(
                if (channel.isPrivate) "You need to be added again to come back. If your KITCTF groups include " +
                    "this channel, that happens the next time you sign in."
                else "If your KITCTF groups include this channel, you’ll be added back the next time you sign in.",
            )
        },
        confirmButton = { TextButton(onClick = { chat.leave(channel, confirmed = true) }) { Text("Leave") } },
        dismissButton = { TextButton(onClick = chat::cancelLeave) { Text("Cancel") } },
    )
}

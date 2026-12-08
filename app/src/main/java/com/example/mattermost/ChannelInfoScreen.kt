package com.example.mattermost

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelInfoScreen(chat: ChatController, info: ChannelInfo) {
    val channel = info.channel
    var choosingNotifications by rememberSaveable(channel.id) { mutableStateOf(false) }
    if (choosingNotifications) {
        ChannelNotifyScreen(chat, channel) { choosingNotifications = false }
        return
    }
    LifecycleStartEffect(chat, channel.id) {
        val watch = chat.watchStatuses(setOfNotNull(chat.peerId(channel)))
        onStopOrDispose { watch.cancel() }
    }
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { BackButton(chat::back) },
            title = { Text(if (channel.isDirect) "Conversation info" else "Channel info") },
        )
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (info.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            item(key = "summary") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ConversationIconWithStatus(chat, channel, 72.dp, 22.dp, MaterialTheme.colorScheme.background, 0.dp)
                    Text(channel.name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center)
                    info.peerStatus?.let { CustomStatusLine(it) }
                    Text(
                        when {
                            channel.type == "D" -> "Direct message"
                            channel.type == "G" -> "Group message"
                            channel.isPrivate -> "Private channel"
                            else -> "Public channel"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (channel.purpose.isNotBlank()) Text(channel.purpose, Modifier.padding(top = 4.dp),
                        textAlign = TextAlign.Center)
                }
            }
            item(key = "notifications") {
                ListItem(
                    modifier = Modifier.clickable { choosingNotifications = true },
                    leadingContent = { Icon(AppIcons.Notifications, null) },
                    headlineContent = { Text("Notifications") },
                    supportingContent = {
                        val muted = chat.settings.channel?.takeIf { it.first == channel.id }?.second?.muted ?: channel.muted
                        Text(if (muted) "Muted" else "Mute, mentions and threads")
                    },
                )
            }
            info.error?.let { item { ErrorMessage(it, Modifier.padding(16.dp)) { chat.openInfo(channel) } } }
            if (channel.header.isNotBlank()) item(key = "header") {
                SectionHeader("Header")
                Box(Modifier.padding(horizontal = 16.dp)) { MarkdownMessage(channel.header) }
            }
            if (!info.loading && info.error == null) {
                item(key = "pinned-label") {
                    SectionHeader(if (info.pinned.isEmpty()) "No pinned messages" else "Pinned messages (${info.pinned.size})")
                }
                items(info.pinned, key = { "pin-${it.id}" }) { post -> PinnedRow(post) { chat.openPinned(post) } }
                item(key = "members-label") { SectionHeader("Members (${info.members.size})") }
                items(info.members, key = { "member-${it.id}" }) { person ->
                    ListItem(
                        modifier = Modifier.clickable(onClickLabel = "Show profile of ${person.name}") { chat.openProfile(person) },
                        leadingContent = { Avatar(person.name, person.id, 40.dp) },
                        headlineContent = { Text(person.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("@${person.username}") },
                    )
                }
            }
            if (channel.slug != "town-square") item(key = "leave") {
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                ListItem(
                    modifier = Modifier.clickable { chat.leave(channel) },
                    leadingContent = { Icon(AppIcons.Logout, null, tint = MaterialTheme.colorScheme.error) },
                    headlineContent = {
                        Text(if (channel.isDirect) "Close conversation" else "Leave channel",
                            color = MaterialTheme.colorScheme.error)
                    },
                )
            }
        }
    }
}

@Composable
private fun PinnedRow(post: Post, open: () -> Unit) {
    val emojis = LocalEmojis.current
    val preview = remember(post.message, emojis) { emojis.replaceCodes(plainText(post.message)) }
    ListItem(
        modifier = Modifier.clickable(onClick = open),
        leadingContent = { Avatar(post.author, post.authorId, 40.dp, picture = !post.webhook) },
        overlineContent = {
            Text(
                post.author + " · " + DateUtils.formatDateTime(LocalContext.current, post.created,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        headlineContent = {
            Text(preview.ifBlank { post.files.joinToString { it.name } }, maxLines = 3, overflow = TextOverflow.Ellipsis)
        },
    )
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

/**
 * The web app's warning before a message notifies a whole channel: who it reaches, in how many time zones, to guard
 * against pinging by accident.
 */
@Composable
internal fun PingDialog(chat: ChatController) {
    val ping = chat.pingConfirm ?: return
    val here = ping.mentions.all { it == "here" }
    val reach = buildAnnotatedString {
        append("By using ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(if (here) "@here" else "@all") }
        if (!here) {
            append(" or ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("@channel") }
        }
        append(" you are about to send notifications to ")
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(if (here) "at least ${ping.people} other people" else "${ping.people} people")
        }
        if (ping.timezones > 0) {
            append(" in ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append("${ping.timezones} ${if (ping.timezones == 1) "timezone" else "timezones"}")
            }
        }
        append(". Are you sure you want to do this?")
    }
    AlertDialog(
        onDismissRequest = chat::cancelPing,
        title = { Text("Confirm sending notifications to entire channel") },
        text = { Text(reach) },
        confirmButton = { TextButton(onClick = chat::confirmPing) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = chat::cancelPing) { Text("Cancel") } },
    )
}

package com.example.mattermost

import androidx.compose.foundation.lazy.rememberLazyListState
import android.text.format.DateUtils
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign

/**
 * Catch up, like Slack's: the unread conversations one card at a time, with what's new in each. Swiping a card
 * right, or the button, marks it read; swiping it left keeps it unread.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CatchUpScreen(chat: ChatController, state: CatchUp) {
    val channel = state.current
    val total = state.channels.size
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { BackButton(chat::back) },
            title = {
                Column {
                    Text("Catch up", maxLines = 1)
                    if (channel != null) Text("${state.index + 1} of $total", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (total > 0) LinearProgressIndicator(
                progress = { state.index / total.toFloat() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                drawStopIndicator = {},
            )
            if (channel == null) {
                val threads = chat.inbox.unread
                EmptyState(
                    AppIcons.MarkAllRead,
                    "All caught up",
                    when {
                        total == 0 -> "Nothing unread."
                        state.read == total -> "You read all $total."
                        else -> "You read ${state.read} of $total; the rest stay unread."
                    } + when (threads) {
                        0 -> ""
                        1 -> " 1 thread has unread replies."
                        else -> " $threads threads have unread replies."
                    },
                    action = if (threads > 0 && state.teamId != null) "Open threads" to chat::catchUpThreads
                    else "Done" to chat::back,
                )
            } else {
                key(channel.id) {
                    SwipeCard(
                        onRead = chat::catchUpRead,
                        onSkip = chat::catchUpSkip,
                        modifier = Modifier.weight(1f),
                    ) { CatchUpCard(chat, channel) }
                }
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(onClick = chat::catchUpSkip, modifier = Modifier.weight(1f)) { Text("Keep unread") }
                    Button(onClick = chat::catchUpRead, modifier = Modifier.weight(1f)) { Text("Mark read") }
                }
            }
        }
    }
}

/** A card that follows the finger sideways and, let go far enough or thrown, flies off to that side. */
@Composable
private fun SwipeCard(onRead: () -> Unit, onSkip: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(1) }
    val flung = with(LocalDensity.current) { 1_000.dp.toPx() }
    Box(modifier.fillMaxWidth().onSizeChanged { width = it.width.coerceAtLeast(1) }) {
        // What letting go would do, uncovered as the card moves aside.
        val reading = offset > 0
        if (offset != 0f) Row(
            Modifier.fillMaxSize().padding(horizontal = 32.dp),
            horizontalArrangement = if (reading) Arrangement.Start else Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (reading) AppIcons.MarkAllRead else AppIcons.MarkUnread, null, Modifier.size(32.dp),
                    tint = if (reading) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (reading) "Mark read" else "Keep unread", style = MaterialTheme.typography.labelLarge)
            }
        }
        Box(Modifier.fillMaxSize()
            .draggable(
                rememberDraggableState { offset += it },
                Orientation.Horizontal,
                onDragStopped = { velocity ->
                    val thrown = abs(offset) > width * 0.3f || (abs(velocity) > flung && sign(velocity) == sign(offset))
                    if (thrown) {
                        val right = offset > 0
                        animate(offset, sign(offset) * width * 1.5f, velocity) { value, _ -> offset = value }
                        if (right) onRead() else onSkip()
                    } else animate(offset, 0f, velocity) { value, _ -> offset = value }
                },
            )
            .graphicsLayer {
                translationX = offset
                rotationZ = offset / width * 8f
            }) {
            content()
        }
    }
}

@Composable
private fun CatchUpCard(chat: ChatController, channel: Channel) {
    val page = chat.catchUpPage(channel)
    ElevatedCard(Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ConversationIcon(channel, chat.peerId(channel), 40.dp)
            Column(Modifier.weight(1f)) {
                Text(channel.name, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                val count = if (page.loading || page.error) null else page.posts.size
                val summary = listOfNotNull(
                    count?.let { if (it == 1 && !page.more) "1 new message" else "$it${if (page.more) "+" else ""} new messages" },
                    channel.mentions.takeIf { it > 0 && !channel.isDirect }?.let { if (it == 1) "1 mention" else "$it mentions" },
                ).joinToString(" · ")
                if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = chat::catchUpOpen) { Text("Open") }
        }
        HorizontalDivider()
        when {
            page.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            page.error -> ErrorMessage("Couldn’t load the new messages.", Modifier.padding(16.dp)) {
                chat.retryCatchUp(channel)
            }
            page.posts.isEmpty() -> Text(
                "No new messages to show. Open the conversation to see what changed.",
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> {
                val list = rememberLazyListState()
                LazyColumn(Modifier.touchStopsScroll(list), list, contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(page.posts, key = { it.id }) { CatchUpPost(it) }
                    if (page.more) item {
                        TextButton(onClick = chat::catchUpOpen, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text("Open to read the rest")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatchUpPost(post: Post) {
    val context = LocalContext.current
    val time = remember(post.created) { DateUtils.formatDateTime(context, post.created, DateUtils.FORMAT_SHOW_TIME) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Avatar(post.author, post.authorId, 32.dp, picture = !post.webhook && !post.system)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(post.author, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (post.system) {
                val emojis = LocalEmojis.current
                Text(remember(post.message, emojis) { emojis.replaceCodes(plainText(post.message)) },
                    style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (post.message.isNotBlank()) MarkdownMessage(post.message, selectable = false)
            post.files.forEach { file ->
                Text("📎 ${file.name}", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (post.replies > 0) Text(if (post.replies == 1) "1 reply" else "${post.replies} replies",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

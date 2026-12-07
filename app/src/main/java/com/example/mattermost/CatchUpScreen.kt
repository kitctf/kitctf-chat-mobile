package com.example.mattermost

import androidx.compose.foundation.lazy.rememberLazyListState
import android.text.format.DateUtils
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * Catch up, like Slack's: the unread conversations and threads one card at a time, with what's new in each. Swiping a card
 * right, or the button, marks it read; swiping it left keeps it unread. The card washes over in the colour of what
 * letting go does. Tapping a message, or Open, opens the conversation or thread, at that message for a tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CatchUpScreen(chat: ChatController, state: CatchUp) {
    val item = state.current
    val total = state.items.size
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { BackButton(chat::back) },
            title = {
                Column {
                    Text("Catch up", maxLines = 1)
                    if (item != null) Text("${total - state.index} left", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (item == null) {
                val threads = state.otherThreads
                EmptyState(
                    AppIcons.MarkAllRead,
                    "All caught up",
                    when {
                        total == 0 -> if (threads == 0) "Nothing unread." else ""
                        state.read == total -> "You read all $total."
                        else -> "You read ${state.read} of $total; the rest stay unread."
                    } + when (threads) {
                        0 -> ""
                        1 -> " 1 more thread has unread replies."
                        else -> " $threads more threads have unread replies."
                    },
                    action = if (threads > 0 && state.teamId != null) "Open threads" to chat::catchUpThreads
                    else "Done" to chat::back,
                )
            } else {
                key(item.key) {
                    val swipe = remember { CatchUpSwipe() }
                    val scope = rememberCoroutineScope()
                    val throwSpeed = with(LocalDensity.current) { 1_000.dp.toPx() }
                    val haptics = LocalHapticFeedback.current
                    LaunchedEffect(swipe) {
                        snapshotFlow { abs(swipe.progress) >= 1f }.distinctUntilChanged().drop(1).collect { armed ->
                            if (armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        }
                    }
                    SwipeCard(
                        swipe = swipe,
                        throwSpeed = throwSpeed,
                        onRead = chat::catchUpRead,
                        onSkip = chat::catchUpSkip,
                        modifier = Modifier.weight(1f),
                    ) { CatchUpCard(chat, item, swipe) }
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { scope.launch { swipe.leave(false, 0f, chat::catchUpRead, chat::catchUpSkip) } },
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        ) {
                            Icon(AppIcons.MarkUnread, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Keep unread")
                        }
                        Button(
                            onClick = { scope.launch { swipe.leave(true, 0f, chat::catchUpRead, chat::catchUpSkip) } },
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.caughtUp,
                                contentColor = MaterialTheme.colorScheme.onCaughtUp,
                            ),
                        ) {
                            Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Mark as read")
                        }
                    }
                }
            }
        }
    }
}

/** Where a Catch up card is on its way out: [progress] is -1 to 1 as it nears the point where letting go commits. */
private class CatchUpSwipe {
    var offset by mutableFloatStateOf(0f)
    var width by mutableIntStateOf(1)
    var leaving = false
        private set

    val progress: Float get() = (offset / (width * COMMIT)).coerceIn(-1f, 1f)

    suspend fun release(velocity: Float, throwSpeed: Float, onRead: () -> Unit, onSkip: () -> Unit) {
        if (leaving) return
        val thrown = abs(offset) > width * COMMIT || (abs(velocity) > throwSpeed && sign(velocity) == sign(offset))
        if (thrown) leave(offset > 0, velocity, onRead, onSkip)
        else animate(offset, 0f, velocity) { value, _ -> offset = value }
    }

    /** Flies the card off to the right (read) or left (keep unread), then says so. */
    suspend fun leave(right: Boolean, velocity: Float, onRead: () -> Unit, onSkip: () -> Unit) {
        if (leaving) return
        leaving = true
        animate(offset, (if (right) 1f else -1f) * width * 1.5f, velocity) { value, _ -> offset = value }
        if (right) onRead() else onSkip()
    }

    private companion object {
        const val COMMIT = 0.3f
    }
}

/** A card that follows the finger sideways and, let go far enough or thrown, flies off to that side. */
@Composable
private fun SwipeCard(
    swipe: CatchUpSwipe,
    throwSpeed: Float,
    onRead: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxWidth().onSizeChanged { swipe.width = it.width.coerceAtLeast(1) }) {
        Box(Modifier.fillMaxSize()
            .draggable(
                rememberDraggableState { if (!swipe.leaving) swipe.offset += it },
                Orientation.Horizontal,
                onDragStopped = { velocity -> swipe.release(velocity, throwSpeed, onRead, onSkip) },
            )
            .graphicsLayer {
                translationX = swipe.offset
                rotationZ = swipe.offset / swipe.width * 8f
            }) {
            content()
        }
    }
}

/**
 * Over the card: a wash of colour that deepens as it is dragged, and what letting go would do, which pops once it
 * will. It sits in the corner the card leaves last, so it stays readable for as long as possible. Read only while drawing, so dragging doesn't recompose the card.
 */
@Composable
private fun SwipeCue(swipe: CatchUpSwipe, modifier: Modifier = Modifier) {
    val read = MaterialTheme.colorScheme.caughtUp
    val keep = MaterialTheme.colorScheme.keptUnread
    Box(modifier.drawBehind {
        val progress = swipe.progress
        if (progress != 0f) drawRect(if (progress > 0) read else keep, alpha = abs(progress) * 0.82f)
    }) {
        SwipeLabel(swipe, right = true, Modifier.align(Alignment.TopStart))
        SwipeLabel(swipe, right = false, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun SwipeLabel(swipe: CatchUpSwipe, right: Boolean, modifier: Modifier) {
    val armed by remember { derivedStateOf { (if (right) swipe.progress else -swipe.progress) >= 1f } }
    val pop by animateFloatAsState(if (armed) 1.1f else 1f, label = "pop")
    val color = if (right) MaterialTheme.colorScheme.onCaughtUp else MaterialTheme.colorScheme.onKeptUnread
    Column(
        modifier.padding(24.dp).graphicsLayer {
            alpha = ((if (right) swipe.progress else -swipe.progress) * 1.4f).coerceIn(0f, 1f)
            scaleX = pop
            scaleY = pop
            transformOrigin = TransformOrigin(if (right) 0f else 1f, 0f)
        },
        horizontalAlignment = if (right) Alignment.Start else Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(44.dp).border(2.dp, color, CircleShape), contentAlignment = Alignment.Center) {
            if (right) Icon(Icons.Filled.Check, null, Modifier.size(26.dp), tint = color)
            else Icon(AppIcons.MarkUnread, null, Modifier.size(24.dp), tint = color)
        }
        Text(if (right) "Mark as read" else "Keep unread", style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun CatchUpCard(chat: ChatController, item: CatchUpItem, swipe: CatchUpSwipe) {
    val channel = item.channel
    val thread = item.thread
    val page = chat.catchUpPage(item)
    val noun = if (thread == null) "message" else "reply"
    val nouns = if (thread == null) "messages" else "replies"
    ElevatedCard(Modifier.fillMaxSize().padding(16.dp)) { Box(Modifier.fillMaxSize()) {
        Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ConversationIcon(channel, chat.peerId(channel), 40.dp)
            Column(Modifier.weight(1f)) {
                Text(if (thread == null) channel.name else "Thread in ${channel.title}",
                    style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                val count = if (page.loading || page.error) null else page.posts.size
                val summary = listOfNotNull(
                    count?.let { if (it == 1 && !page.more) "1 new $noun" else "$it${if (page.more) "+" else ""} new $nouns" },
                    item.mentions.takeIf { it > 0 && !channel.isDirect }?.let { if (it == 1) "1 mention" else "$it mentions" },
                ).joinToString(" · ")
                if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = chat::catchUpOpen) { Text("Open") }
        }
        HorizontalDivider()
        when {
            page.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            page.error -> ErrorMessage("Couldn’t load the new $nouns.", Modifier.padding(16.dp)) {
                chat.retryCatchUp(item)
            }
            page.posts.isEmpty() -> Text(
                "No new $nouns to show. Open the ${if (thread == null) "conversation" else "thread"} to see what changed.",
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> {
                val list = rememberLazyListState()
                LazyColumn(Modifier.touchStopsScroll(list), list, contentPadding = PaddingValues(vertical = 8.dp)) {
                    // A thread's replies make sense under the message they answer.
                    val root = thread?.root
                    if (root != null) {
                        item(key = "day-${root.id}") { DayDivider(root.created) }
                        item(key = root.id) { CatchUpPost(root.copy(replies = 0), onClick = { chat.catchUpOpenAt(root) }) }
                        item(key = "new-replies") {
                            LabelledDivider("New replies", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary)
                        }
                    }
                    page.posts.forEachIndexed { i, post ->
                        val previous = if (i == 0) root else page.posts[i - 1]
                        if (previous == null || !sameDay(previous.created, post.created)) {
                            item(key = "day-${post.id}") { DayDivider(post.created) }
                        }
                        item(key = post.id) {
                            CatchUpPost(if (root == null) post else post.copy(replies = 0), onClick = { chat.catchUpOpenAt(post) })
                        }
                    }
                    if (page.more) item {
                        TextButton(onClick = chat::catchUpOpen, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text("Open to read the rest")
                        }
                    }
                }
            }
        }
        }
        SwipeCue(swipe, Modifier.matchParentSize())
    } }
}

@Composable
private fun CatchUpPost(post: Post, onClick: () -> Unit) {
    val context = LocalContext.current
    val time = remember(post.created) { DateUtils.formatDateTime(context, post.created, DateUtils.FORMAT_SHOW_TIME) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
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

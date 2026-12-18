package com.example.mattermost

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * Catch up, like Slack's: the unread conversations and threads one card at a time, with its messages, scrolled to what's new. Swiping a card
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
            actions = {
                // Takes back what was done to the last card, also after the last one.
                if (state.last != null) TextButton(onClick = chat::catchUpUndo) { Text("Undo") }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (item == null) {
                val threads = state.otherThreads
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CaughtUp(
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
                    )
                }
                // Done sits where "Mark as read" was, so leaving takes no moving of the thumb.
                CatchUpButtons {
                    if (threads > 0 && state.teamId != null) SecondaryButton(AppIcons.Thread, "Open threads", chat::catchUpThreads)
                    PrimaryButton("Done", chat::back)
                }
            } else {
                key(item.key) {
                    // A card that was brought back swings in from the side it left by.
                    val side = state.returned?.takeIf { it.item.key == item.key }?.let { if (it.read) 1 else -1 } ?: 0
                    val swipe = remember { CatchUpSwipe(side) }
                    val scope = rememberCoroutineScope()
                    val throwSpeed = with(LocalDensity.current) { 1_000.dp.toPx() }
                    val haptics = LocalHapticFeedback.current
                    LaunchedEffect(swipe) {
                        snapshotFlow { swipe.width }.first { it > 1 }
                        if (side != 0) swipe.swingIn(side) else swipe.arrive()
                    }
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
                    CatchUpButtons {
                        SecondaryButton(AppIcons.MarkUnread, "Keep unread") {
                            scope.launch { swipe.leave(false, 0f, 0f, chat::catchUpRead, chat::catchUpSkip) }
                        }
                        PrimaryButton("Mark as read") {
                            scope.launch { swipe.leave(true, 0f, 0f, chat::catchUpRead, chat::catchUpSkip) }
                        }
                    }
                }
            }
        }
    }
}

/** The buttons along the bottom, sharing the width. */
@Composable
private fun CatchUpButtons(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun RowScope.SecondaryButton(icon: Painter, text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.weight(1f).height(48.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

@Composable
private fun RowScope.PrimaryButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.weight(1f).height(48.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.caughtUp,
            contentColor = MaterialTheme.colorScheme.onCaughtUp,
        ),
    ) {
        Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

/**
 * Where a Catch up card is on its way out: [progress] is -1 to 1 as it nears the point where letting go commits. A
 * card brought back by Undo starts out on [side] (1 for the right, -1 for the left) and swings in.
 */
private class CatchUpSwipe(side: Int = 0) {
    // Out of sight until the width is known and the swing starts.
    var offset by mutableFloatStateOf(side * 100_000f)
    var offsetY by mutableFloatStateOf(0f)
    var width by mutableIntStateOf(1)

    /** 0 to 1 as a new card comes up, from a little smaller; never out of sight, which would show as a gap. */
    var arrival by mutableFloatStateOf(if (side == 0) 0f else 1f)
    var leaving = false
        private set

    val progress: Float get() = (offset / (width * COMMIT)).coerceIn(-1f, 1f)

    /** The card goes where the finger does, up and down as well as sideways. */
    fun drag(by: Offset) {
        if (leaving) return
        offset += by.x
        offsetY += by.y
    }

    /** Let go with [velocity] (pixels per second): far enough sideways, or thrown that way, and it flies off. */
    suspend fun release(velocity: Velocity, throwSpeed: Float, onRead: () -> Unit, onSkip: () -> Unit) {
        if (leaving) return
        val thrown = abs(offset) > width * COMMIT || (abs(velocity.x) > throwSpeed && sign(velocity.x) == sign(offset))
        if (thrown) leave(offset > 0, velocity.x, velocity.y, onRead, onSkip)
        // Not far enough: back it goes, with a little swing.
        else coroutineScope {
            val spring = spring<Float>(dampingRatio = 0.6f, stiffness = 400f)
            launch { animate(offsetY, 0f, velocity.y, spring) { value, _ -> offsetY = value } }
            animate(offset, 0f, velocity.x, spring) { value, _ -> offset = value }
        }
    }

    /**
     * Flies the card off to the right (read) or left (keep unread), carrying on from how it was let go, then says
     * so. That is as soon as it is out of sight, not once it has come to rest out there, so that the next card isn't
     * waited for.
     */
    suspend fun leave(right: Boolean, velocityX: Float, velocityY: Float, onRead: () -> Unit, onSkip: () -> Unit) {
        if (leaving) return
        leaving = true
        var said = false
        fun say() {
            if (said) return
            said = true
            if (right) onRead() else onSkip()
        }
        coroutineScope {
            // Up or down as far as it was going, and no further.
            launch {
                animate(offsetY, offsetY + velocityY * 0.3f, velocityY, spring(dampingRatio = 1f, stiffness = 120f)) { value, _ ->
                    offsetY = value
                }
            }
            animate(offset, (if (right) 1f else -1f) * width * 1.6f, velocityX, spring(dampingRatio = 0.9f, stiffness = 180f)) { value, _ ->
                offset = value
                // The card tips as it goes, so its top corner is the last to leave.
                if (abs(value) > width * 1.3f) say()
            }
        }
        say()
    }

    /** The card comes back from [side], swinging past where it belongs and settling, its colour wearing off. */
    suspend fun swingIn(side: Int) {
        // From just out of sight, and already on its way, so that it isn't sitting at the edge.
        offset = side * width * 1.25f
        offsetY = 0f
        animate(offset, 0f, -side * width * 2.5f, spring(dampingRatio = 0.7f, stiffness = 200f)) { value, _ -> offset = value }
    }

    /** A new card comes up, a little bouncy. */
    suspend fun arrive() {
        animate(0f, 1f, 0f, spring(dampingRatio = 0.6f, stiffness = 300f)) { value, _ -> arrival = value }
    }

    private companion object {
        const val COMMIT = 0.3f
    }
}

/**
 * A card that follows the finger, in any direction, and, let go far enough to one side or thrown that way, flies
 * off to it. Only a drag that starts sideways takes hold of it; one that starts up or down scrolls the messages.
 */
@Composable
private fun SwipeCard(
    swipe: CatchUpSwipe,
    throwSpeed: Float,
    onRead: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxWidth().onSizeChanged { swipe.width = it.width.coerceAtLeast(1) }) {
        Box(Modifier.fillMaxSize()
            // Before the layer below moves the card, so that the finger is measured against where it started.
            .pointerInput(swipe) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    val taken = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                        // The messages take vertical drags first and leave these alone.
                        change.consume()
                        swipe.drag(overSlop)
                    } ?: return@awaitEachGesture
                    tracker.addPosition(taken.uptimeMillis, taken.position)
                    val finished = drag(taken.id) { change ->
                        swipe.drag(change.positionChange())
                        tracker.addPosition(change.uptimeMillis, change.position)
                        change.consume()
                    }
                    val velocity = if (finished) tracker.calculateVelocity() else Velocity.Zero
                    scope.launch { swipe.release(velocity, throwSpeed, onRead, onSkip) }
                }
            }
            .graphicsLayer {
                translationX = swipe.offset
                translationY = swipe.offsetY
                // Tips about its bottom, as if held there.
                transformOrigin = TransformOrigin(0.5f, 1f)
                rotationZ = swipe.offset / swipe.width * 12f
                val scale = 0.94f + 0.06f * swipe.arrival
                scaleX = scale
                scaleY = scale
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
        // Below the card's header, not over its icon.
        modifier.padding(start = 24.dp, end = 24.dp, top = 92.dp, bottom = 24.dp).graphicsLayer {
            alpha = ((if (right) swipe.progress else -swipe.progress) * 1.4f).coerceIn(0f, 1f)
            scaleX = pop
            scaleY = pop
            transformOrigin = TransformOrigin(if (right) 0f else 1f, 0f)
        },
        horizontalAlignment = if (right) Alignment.Start else Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // A ring that fills as the card nears the point where letting go commits, and is whole there.
        Box(Modifier.size(44.dp).drawBehind {
            val width = 3.dp.toPx()
            val inset = width / 2f
            val box = Size(size.width - width, size.height - width)
            val filled = (if (right) swipe.progress else -swipe.progress).coerceIn(0f, 1f)
            drawArc(color.copy(alpha = 0.3f), 0f, 360f, false, Offset(inset, inset), box, style = Stroke(width))
            drawArc(color, -90f, 360f * filled, false, Offset(inset, inset), box, style = Stroke(width, cap = StrokeCap.Round))
        }, contentAlignment = Alignment.Center) {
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
    val target = chat.catchUpTarget(item)
    val timeline = chat.timeline(target)
    val sheets = remember { MessageSheets() }
    ElevatedCard(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp)) { Box(Modifier.fillMaxSize()) {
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
                val noun = if (thread == null) "message" else "reply"
                val nouns = if (thread == null) "messages" else "replies"
                val count = if (timeline.loading) 0 else chat.catchUpNew(item)
                val more = timeline.newer != null
                val summary = listOfNotNull(
                    count.takeIf { it > 0 }?.let { if (it == 1 && !more) "1 new $noun" else "$it${if (more) "+" else ""} new $nouns" },
                    item.mentions.takeIf { it > 0 && !channel.isDirect }?.let { if (it == 1) "1 mention" else "$it mentions" },
                ).joinToString(" · ")
                if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = chat::catchUpOpen) { Text("Open") }
        }
        HorizontalDivider()
        Column(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.chatBackground)) {
            timeline.error?.let {
                ErrorMessage(it, Modifier.padding(16.dp)) { chat.loadCatchUp(item) }
            }
            // The list only comes once there is something to place it by.
            if (timeline.loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else MessageList(
                chat, target, rememberLazyListState(), sheets, Modifier.fillMaxSize(),
                openThread = { chat.catchUpOpenThread(target, it) },
                onTap = chat::catchUpOpenAt,
            )
        }
        }
        SwipeCue(swipe, Modifier.matchParentSize())
    } }
    MessageSheetsHost(sheets, chat, target, inConversation = false)
}

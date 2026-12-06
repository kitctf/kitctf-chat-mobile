package com.example.mattermost

import androidx.compose.runtime.staticCompositionLocalOf
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val defaultQuickReactions = listOf("+1", "heart", "joy", "eyes", "tada", "white_check_mark")

/** The reactions offered with one tap: the most recently used ones, then common ones. */
internal fun quickReactions(recent: List<String>, count: Int = 6): List<String> =
    (recent + defaultQuickReactions).distinct().take(count)

/** Where a part of a message, such as a reaction, keeps long presses for itself; see [claimLongPress]. */
internal class LongPressClaim {
    var claimed = false
}

internal val LocalLongPressClaim = staticCompositionLocalOf<LongPressClaim?> { null }

/** Keeps long presses on this part of a message from opening the message's actions. */
internal fun Modifier.claimLongPress(claim: LongPressClaim?): Modifier = if (claim == null) this else pointerInput(claim) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        claim.claimed = true
    }
}

/**
 * Calls [onLongPress] when the message is held down. Unlike `combinedClickable`, the release that ends a long
 * press doesn't reach the message's content, so holding a link or an attachment doesn't also open it. Parts that
 * have long presses of their own mark them with [claimLongPress] and [claim].
 */
internal fun Modifier.messageLongPress(onLongPress: () -> Unit, claim: LongPressClaim? = null): Modifier = this
    .semantics(mergeDescendants = true) { onLongClick("Message actions") { onLongPress(); true } }
    .pointerInput(onLongPress, claim) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // The touch that stopped the list scrolling; see touchStopsScroll.
            if (down.isConsumed) return@awaitEachGesture
            // Before the parts of the message see the press; one of them may claim it.
            claim?.claimed = false
            val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                    // Lifted or moved (a scroll) before the timeout: not a long press.
                    if (change == null || !change.pressed ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                false
            } ?: true
            if (!held || claim?.claimed == true) return@awaitEachGesture
            onLongPress()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }

/** What can be done with a message, opened by long-pressing it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageActionSheet(
    post: Post,
    chat: ChatController,
    target: ChatTarget,
    canReply: Boolean,
    onDismiss: () -> Unit,
    onPickReaction: () -> Unit,
    onSelectText: () -> Unit,
) {
    val context = LocalContext.current
    val emojis = LocalEmojis.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun act(action: () -> Unit) {
        action()
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }
    fun copy(label: String, text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
        // Android 13 and later confirm copies themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
    val preview = remember(post.message, emojis) { emojis.replaceCodes(plainText(post.message)) }
    val date = DateUtils.formatDateTime(context, post.created,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(bottom = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(post.author, post.authorId, 36.dp, picture = !post.webhook)
                Column(Modifier.weight(1f)) {
                    Text(post.author, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (preview.isNotBlank()) Text(
                preview,
                Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!post.ephemeral) Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                for (name in quickReactions(chat.recentEmoji)) {
                    val mine = chat.reacted(post.reactions.filter { it.emoji == name })
                    ReactionButton(":$name:", mine, onClick = { act { chat.react(post, name) } }) {
                        ProvideTextStyle(MaterialTheme.typography.titleLarge) { EmojiGlyph(name, 26.dp) }
                    }
                }
                ReactionButton("More reactions", false, onClick = { act(onPickReaction) }) {
                    Icon(AppIcons.AddReaction, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else Box(Modifier.padding(top = 8.dp))
            HorizontalDivider(Modifier.padding(bottom = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)

            if (canReply && !post.ephemeral) Action(AppIcons.Thread, "Reply in thread") {
                act { chat.openThread(target, post) }
            }
            if (!post.ephemeral && !post.system && !target.channel.archived) Action(AppIcons.Reply, "Quote") {
                act { chat.quote(target, post) }
            }
            if (!post.ephemeral && chat.canMarkUnread(target, post)) Action(AppIcons.MarkUnread, "Mark as unread") {
                act { chat.markUnread(target, post) }
            }
            if (!post.ephemeral) Action(AppIcons.Pin, if (post.pinned) "Unpin from channel" else "Pin to channel") {
                act { chat.pin(target, post) }
            }
            if (post.message.isNotBlank()) {
                Action(AppIcons.Copy, "Copy text") { act { copy("Message", post.message) } }
                Action(AppIcons.SelectText, "Select text") { act(onSelectText) }
            }
            if (!post.ephemeral) Action(AppIcons.Link, "Copy link") { act { copy("Message link", chat.permalink(post)) } }
            if (!post.ephemeral && chat.owns(post)) {
                Action(rememberVectorPainter(Icons.Filled.Edit), "Edit") { act { chat.startEdit(target, post) } }
                Action(rememberVectorPainter(Icons.Filled.Delete), "Delete", MaterialTheme.colorScheme.error) {
                    act { chat.startDelete(post) }
                }
            }
            if (post.ephemeral) Action(rememberVectorPainter(Icons.Filled.Close), "Dismiss") {
                act { chat.dismiss(target, post) }
            }
        }
    }
}

@Composable
private fun ReactionButton(label: String, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.selectedTint else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Action(icon: Painter, label: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    val tint = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color
    ListItem(
        headlineContent = { Text(label, color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color) },
        leadingContent = { Icon(icon, null, tint = tint) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.heightIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 8.dp),
    )
}

/** A message's text, rendered, where any part of it can be selected and copied. */
@Composable
internal fun SelectTextDialog(message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select text") },
        textContentColor = MaterialTheme.colorScheme.onSurface,
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { MarkdownMessage(message) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

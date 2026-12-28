package com.example.mattermost

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Lets a touch that stops [state] scrolling do only that, as in Android's own lists: the items under the finger
 * don't take it as a tap or a long press. The list sees touches before its items do, and they ignore a used one.
 */
internal fun Modifier.touchStopsScroll(state: ScrollableState): Modifier = pointerInput(state) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (state.isScrollInProgress) down.consume()
    }
}

/** Icons that aren't in Material's core set; see `res/drawable/ic_*.xml`. */
internal object AppIcons {
    val Attach: Painter @Composable get() = painterResource(R.drawable.ic_attach_file)
    val Thread: Painter @Composable get() = painterResource(R.drawable.ic_forum)
    val Reply: Painter @Composable get() = painterResource(R.drawable.ic_reply)
    val Copy: Painter @Composable get() = painterResource(R.drawable.ic_content_copy)
    val Link: Painter @Composable get() = painterResource(R.drawable.ic_link)
    val Info: Painter @Composable get() = painterResource(R.drawable.ic_info)
    val Pin: Painter @Composable get() = painterResource(R.drawable.ic_push_pin)
    val MarkUnread: Painter @Composable get() = painterResource(R.drawable.ic_mark_chat_unread)
    val AddReaction: Painter @Composable get() = painterResource(R.drawable.ic_add_reaction)
    val Mention: Painter @Composable get() = painterResource(R.drawable.ic_alternate_email)
    val Channel: Painter @Composable get() = painterResource(R.drawable.ic_tag)
    val Download: Painter @Composable get() = painterResource(R.drawable.ic_download)
    val Folder: Painter @Composable get() = painterResource(R.drawable.ic_folder_open)
    val Logout: Painter @Composable get() = painterResource(R.drawable.ic_logout)
    val Notifications: Painter @Composable get() = painterResource(R.drawable.ic_notifications)
    val Group: Painter @Composable get() = painterResource(R.drawable.ic_group)
    val NewMessage: Painter @Composable get() = painterResource(R.drawable.ic_edit_square)
    val ArrowDown: Painter @Composable get() = painterResource(R.drawable.ic_arrow_downward)
    val File: Painter @Composable get() = painterResource(R.drawable.ic_draft)
    val Emoji: Painter @Composable get() = painterResource(R.drawable.ic_mood)
    val Keyboard: Painter @Composable get() = painterResource(R.drawable.ic_keyboard)
    val Offline: Painter @Composable get() = painterResource(R.drawable.ic_cloud_off)
    val Favorite: Painter @Composable get() = painterResource(R.drawable.ic_star_filled)
    val AddFavorite: Painter @Composable get() = painterResource(R.drawable.ic_star)
    val Muted: Painter @Composable get() = painterResource(R.drawable.ic_notifications_off)
    val Unmute: Painter @Composable get() = painterResource(R.drawable.ic_notifications)
    val Gallery: Painter @Composable get() = painterResource(R.drawable.ic_image)
    val Camera: Painter @Composable get() = painterResource(R.drawable.ic_photo_camera)
    val Play: Painter @Composable get() = painterResource(R.drawable.ic_play_arrow)
    val MoveTo: Painter @Composable get() = painterResource(R.drawable.ic_drive_file_move)
    val DragHandle: Painter @Composable get() = painterResource(R.drawable.ic_drag_handle)
    val MarkAllRead: Painter @Composable get() = painterResource(R.drawable.ic_done_all)
    val Call: Painter @Composable get() = painterResource(R.drawable.ic_call)
    val CallEnd: Painter @Composable get() = painterResource(R.drawable.ic_call_end)
    val Close: Painter @Composable get() = painterResource(R.drawable.ic_close)
    val Mic: Painter @Composable get() = painterResource(R.drawable.ic_mic)
    val MicOff: Painter @Composable get() = painterResource(R.drawable.ic_mic_off)
    val Speaker: Painter @Composable get() = painterResource(R.drawable.ic_volume_up)
    val Headset: Painter @Composable get() = painterResource(R.drawable.ic_headset)
    val Hand: Painter @Composable get() = painterResource(R.drawable.ic_pan_tool)
    val Collapse: Painter @Composable get() = painterResource(R.drawable.ic_expand_more)
}

@Composable
internal fun BackButton(onClick: () -> Unit, tint: Color = Color.Unspecified, unreadBehind: Boolean = false) {
    IconButton(onClick = onClick) {
        val arrow = @Composable {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, if (unreadBehind) "Back, more unread" else "Back",
                tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint)
        }
        // A dot on the arrow tells there's more to read where Back leads.
        if (unreadBehind) BadgedBox(badge = { Badge(containerColor = MaterialTheme.colorScheme.primary) }) { arrow() }
        else arrow()
    }
}

private val lightAvatars = listOf(0xFFF4C7C3, 0xFFF9D9B4, 0xFFF3E5AB, 0xFFC8E6C9, 0xFFB2DFDB, 0xFFBBDEFB, 0xFFD1C4E9, 0xFFF8BBD0)
private val darkAvatars = listOf(0xFF7A2E2A, 0xFF7A4E1E, 0xFF6B5A12, 0xFF2E5E33, 0xFF1F5C57, 0xFF23507A, 0xFF4B3B78, 0xFF7A2A4B)

/** Loads a user's profile picture by id; null keeps their initial. */
internal val LocalAvatars = staticCompositionLocalOf<suspend (String) -> Bitmap?> { { null } }

/** A user's profile picture if it is in memory already, so that it shows in the first frame rather than after it. */
internal val LocalCachedAvatars = staticCompositionLocalOf<(String) -> Bitmap?> { { null } }

/**
 * A person's picture: their profile picture if they set one, otherwise their initial on a colour that stays the
 * same for them. [key] is their user id; [picture] false always shows the initial. A picture that has to be loaded
 * fades in over the initial; one that is in memory is there from the start.
 */
@Composable
internal fun Avatar(name: String, key: String, size: Dp = 36.dp, modifier: Modifier = Modifier, picture: Boolean = true) {
    val load = LocalAvatars.current
    val cached = LocalCachedAvatars.current
    var image by remember(key, picture) { mutableStateOf<Bitmap?>(if (picture) cached(key) else null) }
    if (picture) LaunchedEffect(key, load) { image = load(key) ?: image }
    val dark = isSystemInDarkTheme()
    val tones = if (dark) darkAvatars else lightAvatars
    val color = Color(tones[Math.floorMod(key.hashCode(), tones.size)])
    Crossfade(image, modifier.size(size), animationSpec = tween(150), label = "avatar") { loaded ->
        if (loaded != null) {
            Image(loaded.asImageBitmap(), null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        } else {
            // The initial only repeats the name beside it, so screen readers skip it.
            Box(
                Modifier.fillMaxSize().background(color, CircleShape).clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?",
                    color = if (dark) Color(0xFFF2EDED) else Color(0xFF2B2A2A),
                    fontSize = (size.value * 0.42f).sp,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

/** A conversation's picture: the other person's for a direct message, a group or channel icon otherwise. */
@Composable
internal fun ConversationIcon(channel: Channel, peerId: String?, size: Dp = 40.dp) {
    val background = MaterialTheme.colorScheme.surfaceContainerHighest
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    when (channel.type) {
        "D" -> Avatar(channel.name, peerId ?: channel.id, size)
        "G" -> Box(Modifier.size(size).background(background, CircleShape), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Group, null, Modifier.size(size * 0.5f), tint = tint)
        }
        else -> Box(
            Modifier.size(size).background(background, RoundedCornerShape(size * 0.3f)),
            contentAlignment = Alignment.Center,
        ) {
            if (channel.isPrivate) Icon(Icons.Filled.Lock, "Private", Modifier.size(size * 0.45f), tint = tint)
            else Icon(AppIcons.Channel, null, Modifier.size(size * 0.5f), tint = tint)
        }
    }
}

/** The background of something the user picked, like their own reactions: a light tint of the accent colour. */
internal val ColorScheme.selectedTint: Color get() = primary.copy(alpha = 0.16f)

private val ColorScheme.isDark: Boolean get() = surface.luminance() < 0.5f

/** Behind a conversation's messages, setting off their bubbles. */
internal val ColorScheme.chatBackground: Color get() = if (isDark) surface else surfaceContainer

/** Other people's messages, and things that sit on the chat background like day labels and the message field. */
internal val ColorScheme.bubble: Color get() = if (isDark) surfaceContainerHigh else surfaceContainerLowest

/** The user's own messages: a quiet tint of the accent colour. */
internal val ColorScheme.ownBubble: Color get() = if (isDark) Color(0xFF47282A) else Color(0xFFFBE3E0)

/** Something set into a message, like a code block or a file: a shade that works on any bubble. */
/** Links in messages: the primary red, which on the dark scheme's bubbles needs to be paler to be read. */
internal val ColorScheme.link: Color get() = if (isDark) Color(0xFFFF8A85) else primary

/** What marking something read looks like in Catch up: a green that isn't the accent red, which would read as a warning. */
internal val ColorScheme.caughtUp: Color get() = if (isDark) Color(0xFF3E9E78) else Color(0xFF2E7D5B)

internal val ColorScheme.onCaughtUp: Color get() = Color.White

// Calls: a green that says "live" and "mic in use", as Android's own privacy chip does. The accent red is also
// what Leave looks like, so it can't mean both. White on `callLive` and `onCallLiveContainer` on its container both
// pass AA in the two schemes.
internal val ColorScheme.callLive: Color get() = if (isDark) Color(0xFF1F5C44) else Color(0xFF2E7D5B)

internal val ColorScheme.onCallLive: Color get() = Color.White

internal val ColorScheme.callLiveContainer: Color get() = if (isDark) Color(0xFF173A2C) else Color(0xFFD7F0E3)

internal val ColorScheme.onCallLiveContainer: Color get() = if (isDark) Color(0xFFBDEBD3) else Color(0xFF0F3A28)

/** Hanging up: one red in both schemes, since the dark scheme's error is a pale pink that looks like a disabled button. */
internal val ColorScheme.hangUp: Color get() = Color(0xFFC62828)

/** The green as an icon, a dot or a ring on a plain surface, where `callLive` would be too dark on the dark scheme. */
internal val ColorScheme.callAccent: Color get() = if (isDark) Color(0xFF4CC38A) else Color(0xFF2E7D5B)

/** What leaving something unread looks like in Catch up: a calm blue, so it doesn't read as an error or as done. */
internal val ColorScheme.keptUnread: Color get() = if (isDark) Color(0xFF4A7FC1) else Color(0xFF3566A8)

internal val ColorScheme.onKeptUnread: Color get() = Color.White

internal val ColorScheme.inset: Color get() = onSurface.copy(alpha = if (isDark) 0.08f else 0.05f)

private val lightNames = listOf(0xFFB3261E, 0xFF9A4F00, 0xFF7A6300, 0xFF2E7D32, 0xFF00796B, 0xFF1565C0, 0xFF5E35B1, 0xFFAD1457)
private val darkNames = listOf(0xFFFFB4A9, 0xFFFFB870, 0xFFE9C349, 0xFF8BD48F, 0xFF7DD3C7, 0xFF9CCBFF, 0xFFCBB8FF, 0xFFFFB0CD)

/** The colour of a person's name above their messages, matching the colour of their initial's avatar. */
@Composable
internal fun personColor(key: String): Color {
    val tones = if (isSystemInDarkTheme()) darkNames else lightNames
    return Color(tones[Math.floorMod(key.hashCode(), tones.size)])
}

@Composable
internal fun selectedChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.selectedTint,
    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
    selectedLeadingIconColor = MaterialTheme.colorScheme.primary,
)

@Composable
internal fun selectedChipBorder(selected: Boolean) = FilterChipDefaults.filterChipBorder(
    enabled = true,
    selected = selected,
    borderColor = MaterialTheme.colorScheme.outlineVariant,
    selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
    selectedBorderWidth = 1.dp,
)

/** A channel's unread state: the number of mentions, a dot for other unread messages, or nothing. */
@Composable
internal fun UnreadBadge(mentions: Int, unread: Boolean, muted: Boolean = false) {
    when {
        mentions > 0 -> Badge(containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary) { Text(mentions.toString()) }
        unread -> Box(Modifier.size(8.dp).background(
            if (muted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary, CircleShape))
    }
}

@Composable
internal fun EmptyState(
    icon: Painter,
    title: String,
    body: String? = null,
    modifier: Modifier = Modifier,
    action: Pair<String, () -> Unit>? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body != null) Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium)
        if (action != null) FilledTonalButton(onClick = action.second, modifier = Modifier.padding(top = 8.dp)) {
            Text(action.first)
        }
    }
}

@Composable
internal fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
internal fun ErrorMessage(message: String, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
            Text(message, Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium)
            if (retry != null) TextButton(onClick = retry) { Text("Retry") }
        }
    }
}

/** The pill that names the day above messages sent at [time]. */
@Composable
internal fun DayDivider(time: Long) {
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.bubble) {
            Text(
                dayLabel(time),
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

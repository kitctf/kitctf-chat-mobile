package com.example.mattermost

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.TimeZone
import androidx.compose.ui.unit.Dp

/** Makes a person's picture or name open their profile card; [onClickLabel] says what it does to screen readers. */
internal fun Modifier.opensProfile(chat: ChatController, userId: String, name: String): Modifier =
    clip(CircleShape).clickable(onClickLabel = "Show profile of $name") { chat.openProfile(userId, name) }

/**
 * A person's profile card, like the one in the official apps: their picture and status, then what they have told the
 * server about themselves, and a button to message them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileSheet(card: ProfileCard, chat: ChatController) {
    val profile = card.profile
    val person = profile?.person ?: card.person
    val mine = chat.isMe(person.id)
    val fullName = profile?.fullName.orEmpty()
    // What the server calls them in messages: nickname, else full name, else username.
    val title = fullName.ifBlank { person.name }
    ModalBottomSheet(
        onDismissRequest = chat::closeProfile,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                Avatar(title, person.id, 96.dp)
                profile?.status?.let {
                    StatusDot(it, MaterialTheme.colorScheme.surfaceContainerLow, 26.dp, Modifier.align(Alignment.BottomEnd))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                title,
                Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (person.username.isNotEmpty()) Text(
                "@${person.username}" + if (mine) " (you)" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (profile != null) {
                val tags = listOfNotNull("Bot".takeIf { profile.bot }, "Deactivated".takeIf { profile.deactivated })
                if (tags.isNotEmpty()) Text(
                    tags.joinToString(" · "),
                    Modifier.padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
                profile.customStatus?.let { status ->
                    Row(
                        Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (status.emoji.isNotBlank()) EmojiGlyph(status.emoji, 20.dp)
                        if (status.text.isNotBlank()) Text(status.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Details(profile, title)
            } else if (card.error == null) {
                CircularProgressIndicator(Modifier.padding(vertical = 24.dp).size(28.dp), strokeWidth = 3.dp)
            }
            card.error?.let { ErrorMessage(it, Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                retry = if (profile == null) chat::retryProfile else null) }
            if (!mine && profile?.deactivated != true) Button(
                onClick = chat::messageFromProfile,
                enabled = !card.opening && person.username.isNotEmpty(),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
            ) {
                if (card.opening) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Text("Send message")
            }
        }
    }
}

@Composable
private fun Details(profile: Profile, title: String) {
    val rows = listOfNotNull(
        "Position".takeIf { profile.position.isNotBlank() }?.let { it to profile.position },
        "Nickname".takeIf { profile.nickname.isNotBlank() && profile.nickname != title }?.let { it to profile.nickname },
    )
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        rows.forEach { (label, value) -> DetailRow(label, value) }
        if (profile.email.isNotBlank()) {
            val browser = LocalUriHandler.current
            DetailRow("Email", profile.email, Modifier.clickable { runCatching { browser.openUri("mailto:${profile.email}") } })
        }
        profile.timezone?.let { LocalTime(it) }
    }
}

/** Their clock, kept current, and how it differs from the phone's. */
@Composable
private fun LocalTime(zoneId: String) {
    val zone = remember(zoneId) { TimeZone.getTimeZone(zoneId) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000 + 50)
        }
    }
    val context = LocalContext.current
    val time = clockTime(now, zone, DateFormat.is24HourFormat(context))
    DetailRow("Local time", "$time · ${offsetLabel(now, zone)}")
}

@Composable
private fun DetailRow(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun statusName(status: String): String = when (status) {
    "online" -> "Online"
    "away" -> "Away"
    "dnd" -> "Do not disturb"
    else -> "Offline"
}

private fun statusColor(status: String): Color = when (status) {
    "online" -> Color(0xFF3DB887)
    "away" -> Color(0xFFF5AB00)
    "dnd" -> Color(0xFFD24B4E)
    else -> Color(0xFF8D9096)
}

/** A picture's corner badge, set off from the picture by a ring in the [background]'s colour. */
@Composable
internal fun StatusDot(status: String, background: Color, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(background, CircleShape).padding(size * 0.15f)
        .clip(CircleShape).background(statusColor(status))
        .semantics { contentDescription = statusName(status) })
}

/** [channel]'s picture, with a [dot] for how the other person is doing if it is a direct message. */
@Composable
internal fun ConversationIconWithStatus(
    chat: ChatController?,
    channel: Channel,
    size: Dp,
    dot: Dp,
    background: Color,
    overhang: Dp = 2.dp,
) {
    val peer = chat?.peerId(channel)
    Box {
        ConversationIcon(channel, peer, size)
        peer?.let { chat.statusOf(it) }?.let {
            StatusDot(it, background, dot, Modifier.align(Alignment.BottomEnd).offset(overhang, overhang))
        }
    }
}

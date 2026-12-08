package com.example.mattermost

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val STATUS_LENGTH = 100

private val SUGGESTIONS = listOf(
    Triple("triangular_flag_on_post", "Playing a CTF", StatusDuration.Today),
    Triple("calendar", "In a meeting", StatusDuration.Hour),
    Triple("hamburger", "Out for lunch", StatusDuration.HalfHour),
    Triple("sneezing_face", "Out sick", StatusDuration.Today),
    Triple("palm_tree", "On vacation", StatusDuration.Week),
)

/** Writes a custom status, or picks one used before or suggested, which sets it at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomStatusScreen(chat: ChatController, onClose: () -> Unit) {
    val settings = chat.settings
    val account = settings.account
    val current = account?.customAt(System.currentTimeMillis())
    var emoji by rememberSaveable { mutableStateOf(current?.emoji.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(current?.text.orEmpty()) }
    var duration by rememberSaveable { mutableStateOf(StatusDuration.Today) }
    var picking by rememberSaveable { mutableStateOf(false) }
    fun apply(emoji: String, text: String, duration: StatusDuration) {
        settings.setCustomStatus(emoji, text, duration)
        onClose()
    }
    SettingsPage("Set a status", onClose, bottom = {
        Button(
            onClick = { apply(emoji, text, duration) },
            enabled = account != null && (text.isNotBlank() || emoji.isNotBlank()),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).height(52.dp),
        ) { Text("Save", style = MaterialTheme.typography.titleMedium) }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton(onClick = { picking = true },
                modifier = Modifier.semantics { contentDescription = "Choose an emoji" }) {
                EmojiGlyph(emoji.ifBlank { "slightly_smiling_face" }, 22.dp)
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(STATUS_LENGTH) },
                modifier = Modifier.weight(1f),
                placeholder = { Text("What’s your status?") },
                singleLine = true,
            )
        }
        Heading("Clear after")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (choice in StatusDuration.entries) {
                FilterChip(selected = duration == choice, onClick = { duration = choice }, label = { Text(choice.label) },
                    colors = chipColors())
            }
        }
        val recent = account?.recent.orEmpty()
        if (recent.isNotEmpty()) SettingsGroup("Recent") {
            for (status in recent) {
                // Again for as long as the last time; a date picked elsewhere is not one to repeat.
                val again = StatusDuration.entries.firstOrNull { it.key == status.duration } ?: StatusDuration.Today
                StatusRow(status.emoji, status.text, again) { apply(status.emoji, status.text, again) }
            }
        }
        SettingsGroup("Suggestions") {
            for ((glyph, name, length) in SUGGESTIONS.filter { suggestion -> recent.none { it.text == suggestion.second } }) {
                StatusRow(glyph, name, length) { apply(glyph, name, length) }
            }
        }
    }
    if (picking) EmojiPicker(chat.recentEmoji, onDismiss = { picking = false }) {
        emoji = it
        picking = false
    }
}

@Composable
private fun StatusRow(emoji: String, text: String, duration: StatusDuration, choose: () -> Unit) {
    ListItem(
        headlineContent = { Text(text.ifBlank { ":$emoji:" }) },
        supportingContent = { Text(if (duration == StatusDuration.Never) "Doesn’t clear" else "For ${duration.label.lowercase()}") },
        leadingContent = { EmojiGlyph(emoji, 22.dp) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = choose),
    )
}

/** What of their profile the user can change here; the rest comes with the KITCTF sign-in. */
@Composable
internal fun ProfileEditScreen(chat: ChatController, onClose: () -> Unit) {
    val settings = chat.settings
    LaunchedEffect(settings) { settings.load() }
    val account = settings.account
    // Null until edited, so that what loads late still shows.
    var nickname by rememberSaveable { mutableStateOf<String?>(null) }
    var position by rememberSaveable { mutableStateOf<String?>(null) }
    SettingsPage("Edit profile", onClose, bottom = {
        Button(
            onClick = {
                if (account != null) settings.saveProfile(nickname ?: account.nickname, position ?: account.position)
                onClose()
            },
            enabled = account != null,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).height(52.dp),
        ) { Text("Save", style = MaterialTheme.typography.titleMedium) }
    }) {
        if (account == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@SettingsPage
        }
        OutlinedTextField(
            value = nickname ?: account.nickname,
            onValueChange = { nickname = it.take(64) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Nickname") },
            supportingText = {
                Text(if (account.nicknameShown) "People see this instead of your full name" else "Shown on your profile")
            },
            singleLine = true,
        )
        OutlinedTextField(
            value = position ?: account.position,
            onValueChange = { position = it.take(128) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Position") },
            supportingText = { Text("Such as what you work on") },
            singleLine = true,
        )
        SettingsGroup("From your KITCTF account") {
            Column {
                Fact("Name", account.fullName)
                Fact("Username", "@${account.username}")
                Fact("Email", account.email)
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    if (value.isBlank()) return
    ListItem(
        overlineContent = { Text(label) },
        headlineContent = { Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

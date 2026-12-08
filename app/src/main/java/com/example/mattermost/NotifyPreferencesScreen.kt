package com.example.mattermost

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

private val THREAD_CHOICES = listOf("all" to "All replies", "mention" to "Only when I’m mentioned")

/** What the user is notified of in general. Changes save as they are made. */
@Composable
internal fun NotifyPreferencesScreen(chat: ChatController, onClose: () -> Unit) {
    val settings = chat.settings
    LaunchedEffect(settings) { settings.loadPreferences() }
    SettingsPage("Notifications", onClose) {
        val error = settings.error
        val own = settings.preferences
        if (error != null) ErrorMessage(error, Modifier.padding(vertical = 8.dp), settings::loadPreferences)
        else if (own == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (own == null) return@SettingsPage

        Heading("Send to my phone")
        Segments(listOf("all" to "Everything", "mention" to "Mentions & DMs", "none" to "Nothing"), own.push) {
            settings.change(own.with("push", it))
        }
        Hint(when (own.push) {
            "all" -> "Every message in your channels and conversations."
            "none" -> "Your phone stays quiet."
            else -> "Direct and group messages, @${own.username} and what counts as a mention below."
        })

        Heading("Also counts as a mention")
        MentionChips(chat, own)
        // Mattermost has no setting for direct messages alone, so say what comes closest.
        if (own.push == "mention") Hint(
            if (own.channelMentions) "Want only direct messages? Turn off @channel here and mute busy channels."
            else "A message that names you, with @ or one of these words, still notifies you in any channel."
        )

        if (own.push != "none") SettingsGroup("Delivery") {
            if (own.push == "mention") MenuRow("Replies in threads I follow", THREAD_CHOICES,
                if (own.threadReplies) "all" else "mention") { settings.change(own.with("push_threads", it)) }
            MenuRow("Send when I’m", listOf("online" to "Online, away or offline", "away" to "Away or offline",
                "offline" to "Offline"), own.pushStatus) { settings.change(own.with("push_status", it)) }
        }
        if (own.push != "none") Hint("While this app is open, it notifies you of other conversations in any case.")
        if (own.emailOffered) SettingsGroup("Email") {
            SwitchRow("Email notifications", "Mentions and direct messages while you’re away", own.email) {
                settings.change(own.with("email", it.toString()))
            }
        }
        Hint("These apply to all your devices. A single channel can differ: see its channel info.")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MentionChips(chat: ChatController, own: NotifyPreferences) {
    val settings = chat.settings
    var adding by rememberSaveable { mutableStateOf(false) }
    val words = own.keywords.split(", ").filter { it.isNotEmpty() }
    fun keywords(list: List<String>) = settings.change(own.withMentionKeys(list.joinToString(","), own.bareUsernameMentions))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Toggle("@channel @all @here", own.channelMentions) { settings.change(own.with("channel", it.toString())) }
        // The server takes the first name only as written.
        if (own.firstName.isNotBlank()) Toggle(own.firstName, own.firstNameMentions) {
            settings.change(own.with("first_name", it.toString()))
        }
        Toggle(own.username, own.bareUsernameMentions) { settings.change(own.withMentionKeys(own.keywords, it)) }
        for (word in words) InputChip(
            selected = true,
            onClick = { keywords(words - word) },
            label = { Text(word) },
            colors = InputChipDefaults.inputChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
            trailingIcon = { Icon(Icons.Filled.Close, "Remove $word", Modifier.size(18.dp)) },
        )
        AssistChip(
            onClick = { adding = true },
            label = { Text("Add word") },
            leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) },
        )
    }
    if (adding) NewWord { typed ->
        adding = false
        val current = settings.preferences ?: return@NewWord
        if (typed.isNotBlank()) settings.change(
            current.withMentionKeys(current.keywords + "," + typed, current.bareUsernameMentions))
    }
}

/** Added when the user is done typing, or leaves the screen. */
@Composable
private fun NewWord(done: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    var added by remember { mutableStateOf(false) }
    val add by rememberUpdatedState {
        if (!added) {
            added = true
            done(text)
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    DisposableEffect(Unit) { onDispose { if (text.isNotBlank()) add() } }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        label = { Text("Word that notifies me") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { add() }),
    )
}

@Composable
private fun Toggle(label: String, on: Boolean, change: (Boolean) -> Unit) {
    FilterChip(
        selected = on,
        onClick = { change(!on) },
        label = { Text(label) },
        colors = chipColors(),
        leadingIcon = if (on) ({ Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }) else null,
    )
}

/** What the user is notified of in one channel. */
@Composable
internal fun ChannelNotifyScreen(chat: ChatController, channel: Channel, onClose: () -> Unit) {
    val settings = chat.settings
    LaunchedEffect(channel.id) { settings.loadChannel(channel) }
    SettingsPage("Notifications", onClose) {
        val error = settings.error
        val set = settings.channel?.takeIf { it.first == channel.id }?.second
        if (error != null) ErrorMessage(error, Modifier.padding(vertical = 8.dp)) { settings.loadChannel(channel) }
        else if (set == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (set == null) return@SettingsPage

        val usual = when (set.user.push) {
            "all" -> "everything"
            "none" -> "nothing"
            else -> "mentions"
        }
        SettingsGroup(channel.title) {
            SwitchRow("Mute", "Quiet, except for threads you follow. Only mentions mark it unread.", set.muted) {
                settings.changeChannel(channel, "mark_unread" to if (it) "mention" else "all")
            }
            MenuRow("Send to my phone", listOf("default" to "As usual ($usual)", "all" to "Everything",
                "mention" to "Mentions", "none" to "Nothing"), set.push) {
                if (it == "default") settings.changeChannel(channel, "push" to it, "push_threads" to it)
                else settings.changeChannel(channel, "push" to it)
            }
            if (set.push == "mention") MenuRow("Replies in threads I follow", THREAD_CHOICES,
                if (set.threadReplies) "all" else "mention") { settings.changeChannel(channel, "push_threads" to it) }
        }
        if (!channel.isDirect) SettingsGroup("In this channel") {
            SwitchRow("Ignore @channel, @all and @here", null, set.ignoresChannelMentions) {
                settings.changeChannel(channel, "ignore_channel_mentions" to if (it) "on" else "off")
            }
            SwitchRow("Follow all new threads", null, set.followsAllThreads) {
                settings.changeChannel(channel, "channel_auto_follow_threads" to if (it) "on" else "off")
            }
        }
    }
}

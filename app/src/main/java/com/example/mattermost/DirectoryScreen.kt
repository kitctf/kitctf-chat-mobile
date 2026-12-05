package com.example.mattermost

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DirectoryScreen(state: Screen.Channels, model: AppViewModel, chat: ChatController?) {
    var menuOpen by remember { mutableStateOf(false) }
    var teamOpen by remember { mutableStateOf(false) }
    val sections = listOf(
        "Channels" to state.channels.filterNot { it.isDirect },
        "Direct messages" to state.channels.filter { it.isDirect },
    )
    Scaffold(topBar = {
        TopAppBar(
            title = {
                Box {
                    Column(modifier = Modifier.then(
                        if (state.teams.size > 1 && !state.busy) Modifier.clickable { teamOpen = true } else Modifier,
                    )) {
                        val teamLabel = state.team?.name ?: "Mattermost"
                        Text(
                            if (state.teams.size > 1) "$teamLabel ▾" else teamLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.username.isNotBlank()) Text(
                            "@${state.username}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(expanded = teamOpen, onDismissRequest = { teamOpen = false }) {
                        state.teams.forEach { team ->
                            DropdownMenuItem(text = { Text(team.name) }, onClick = {
                                teamOpen = false
                                model.selectTeam(team)
                            })
                        }
                    }
                }
            },
            actions = {
                if (chat != null && state.team != null) {
                    TextButton(onClick = chat::openInbox) {
                        Text(if (chat.inbox.unread > 0) "Threads (${chat.inbox.unread})" else "Threads")
                    }
                }
                if (chat != null) TextButton(onClick = chat::startSearch) { Text("New DM") }
                Box {
                    TextButton(onClick = { menuOpen = true }, enabled = !state.busy) { Text("Options") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (chat != null && state.team != null) DropdownMenuItem(text = { Text("Browse channels") }, onClick = {
                            menuOpen = false
                            chat.openChannelBrowse()
                        })
                        DropdownMenuItem(text = { Text("Refresh") }, onClick = {
                            menuOpen = false
                            model.refresh()
                        })
                        DropdownMenuItem(text = { Text("Sign out") }, onClick = {
                            menuOpen = false
                            model.signOut()
                        })
                    }
                }
            },
        )
    }) { padding ->
        PullToRefreshBox(
            isRefreshing = state.busy,
            onRefresh = model::refresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                chat?.share?.let { share -> item(key = "share") { ShareBanner(share, chat) } }
                if (chat != null && state.team != null && chat.share == null) item(key = "search") {
                    Surface(
                        onClick = chat::openMessageSearch,
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            "Search messages",
                            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                state.error?.let {
                    item { ErrorMessage(it, Modifier.padding(16.dp), model::refresh) }
                }
                if (!state.busy && state.error == null && state.channels.isEmpty()) {
                    item {
                        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val title = if (state.team == null) "No teams yet" else "No joined channels"
                            Text(title, style = MaterialTheme.typography.titleMedium)
                            Text("Channel access comes from your KITCTF groups.")
                        }
                    }
                }
                sections.forEach { (label, channels) ->
                    if (channels.isNotEmpty()) item {
                        Text(
                            label,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    items(channels, key = { it.id }) { channel ->
                        DirectoryRow(channel, leave = chat?.takeIf { it.share == null }?.let { { it.leave(channel) } }) {
                            if (chat?.share != null) chat.shareTo(channel, state.team?.id)
                            else chat?.openChannel(channel, state.team?.id)
                        }
                    }
                }
            }
        }
    }

    chat?.directorySearch?.let { DirectSearchDialog(it, chat) }
    chat?.channelBrowse?.let { ChannelBrowseDialog(it, chat) }
    chat?.leaving?.let { channel ->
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
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DirectoryRow(channel: Channel, leave: (() -> Unit)?, open: () -> Unit) {
    val strong = channel.unread || channel.mentions > 0
    var menu by remember { mutableStateOf(false) }
    // Town Square can't be left.
    val canLeave = leave != null && (channel.isDirect || channel.slug != "town-square")
    Box {
        DirectoryItem(channel, strong, Modifier.combinedClickable(
            onClick = open,
            onLongClick = if (canLeave) ({ menu = true }) else null,
        ))
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(if (channel.isDirect) "Close conversation" else "Leave channel") },
                onClick = {
                    menu = false
                    leave?.invoke()
                },
            )
        }
    }
}

@Composable
private fun DirectoryItem(channel: Channel, strong: Boolean, modifier: Modifier) {
    ListItem(
        modifier = modifier,
        headlineContent = {
            Text(
                channel.name,
                fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = if (channel.isPrivate) ({ Text("Private channel") }) else null,
        trailingContent = when {
            channel.mentions > 0 -> ({ Badge { Text(channel.mentions.toString()) } })
            channel.unread -> ({ Badge() })
            else -> null
        },
        leadingContent = {
            val marker = when {
                channel.isPrivate -> "◆"
                channel.isDirect -> channel.name.take(1).uppercase()
                else -> "#"
            }
            Box(
                modifier = Modifier.size(36.dp).background(
                    MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp),
                ),
                contentAlignment = Alignment.Center,
            ) {
                Text(marker, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        },
    )
}

@Composable
private fun ShareBanner(share: IncomingShare, chat: ChatController) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
            Text("Choose a conversation to share to", style = MaterialTheme.typography.titleSmall)
            val parts = listOfNotNull(
                share.text.takeIf { it.isNotBlank() }?.let { "Text: ${it.lineSequence().first().take(80)}" },
                share.files.size.takeIf { it > 0 }?.let { if (it == 1) "1 file" else "$it files" },
            )
            Text(parts.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = chat::cancelShare, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
        }
    }
}

@Composable
private fun ChannelBrowseDialog(state: ChannelBrowse, chat: ChatController) {
    AlertDialog(
        onDismissRequest = { if (state.joining == null) chat.closeChannelBrowse() },
        title = { Text("Browse channels") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = chat::filterChannelBrowse,
                    label = { Text("Find a channel") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    enabled = state.joining == null,
                )
                if (state.loading || state.joining != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { ErrorMessage(it) }
                if (!state.loading && state.error == null && state.matches.isEmpty()) {
                    Text(if (state.channels.isEmpty()) "You’re in every public channel." else "No matching channels.")
                }
                LazyColumn {
                    items(state.matches, key = { it.id }) { channel ->
                        ListItem(
                            modifier = Modifier.clickable(enabled = state.joining == null) { chat.joinChannel(channel) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(channel.title) },
                            supportingContent = channel.purpose.takeIf { it.isNotBlank() }?.let {
                                { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = chat::closeChannelBrowse, enabled = state.joining == null) { Text("Cancel") }
        },
    )
}

@Composable
private fun DirectSearchDialog(state: DirectSearch, chat: ChatController) {
    AlertDialog(
        onDismissRequest = { if (!state.creating) chat.closeSearch() },
        title = { Text("New direct message") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = chat::search,
                    label = { Text("Find a person") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    enabled = !state.creating,
                )
                if (state.loading || state.creating) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { ErrorMessage(it) }
                if (state.query.isNotBlank() && state.people.isEmpty() && !state.loading && state.error == null) {
                    Text("No matching people.")
                }
                LazyColumn {
                    items(state.people, key = { it.id }) { person ->
                        ListItem(
                            modifier = Modifier.clickable(enabled = !state.creating) { chat.startDirect(person) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(person.name) },
                            supportingContent = { Text("@${person.username}") },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = chat::closeSearch, enabled = !state.creating) { Text("Cancel") } },
    )
}

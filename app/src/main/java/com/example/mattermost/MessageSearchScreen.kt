package com.example.mattermost

import androidx.compose.foundation.lazy.rememberLazyListState
import android.text.format.DateFormat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import java.util.Locale
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Channel matches shown before "Show all": enough to find a channel, few enough to leave room for messages.
private const val CHANNELS_SHOWN = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageSearchScreen(chat: ChatController, search: MessageSearch, channels: List<Channel>) {
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    val terms = remember(search.submitted) { searchTerms(search.submitted) }
    val submit = {
        focus.clearFocus()
        chat.submitMessageSearch()
    }
    LaunchedEffect(Unit) { if (search.submitted.isEmpty()) field.requestFocus() }

    val mentions = search.submitted == "@${chat.username}"
    // Channels are matched at every key, but only for plain words: operators like from: are for messages.
    val findChannels = !mentions && !hasSearchOperators(search.query) && channelQuery(search.query).isNotEmpty()
    val hits = remember(search.query, channels, search.joinable, search.archived, findChannels) {
        if (findChannels) channelHits(search.query, channels, search.joinable.orEmpty(), search.archived) else emptyList()
    }
    val recent = remember(channels) { recentChannels(channels) }
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(chat::back) },
                title = {
                    if (mentions) Text("Recent mentions", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else TextField(
                        value = search.query,
                        onValueChange = chat::editMessageSearch,
                        modifier = Modifier.fillMaxWidth().focusRequester(field),
                        placeholder = { Text("Search channels and messages", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (search.query.isNotBlank()) submit() }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                    )
                },
                actions = {
                    if (!mentions && search.query.isNotEmpty()) IconButton(onClick = {
                        chat.editMessageSearch("")
                        field.requestFocus()
                    }) { Icon(Icons.Filled.Close, "Clear") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // While a new search loads over earlier results, and while the first one does; not while "load more" does.
            if (search.loading && !search.more) LinearProgressIndicator(Modifier.fillMaxWidth())
            search.error?.let { ErrorMessage(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            val list = rememberLazyListState()
            val noMessages = search.submitted.isNotEmpty() && search.results.isEmpty() && !search.loading && search.error == null
            LazyColumn(Modifier.weight(1f).touchStopsScroll(list), list) {
                if (search.query.isBlank() && !mentions) {
                    if (recent.isNotEmpty()) {
                        item(key = "recent-heading") { SectionHeading("Recent") }
                        items(recent, key = { "recent-${it.id}" }) { channel ->
                            ChannelRow(chat, ChannelHit(channel, ChannelState.Member), "", search.joining) {
                                chat.openChannel(channel)
                            }
                        }
                    }
                    item(key = "hint") {
                        Text(
                            "Search messages in your channels and direct messages. Narrow it down with from:username, " +
                                "in:channel, on:, before: or after: with a date (YYYY-MM-DD), \"exact phrases\" and " +
                                "word* for prefixes.",
                            Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (hits.isNotEmpty()) {
                    item(key = "channels-heading") { SectionHeading("Channels") }
                    val shown = if (search.showAllChannels) hits else hits.take(CHANNELS_SHOWN)
                    items(shown, key = { "channel-${it.channel.id}" }) { hit ->
                        ChannelRow(chat, hit, channelQuery(search.query), search.joining) {
                            if (hit.state == ChannelState.Joinable) chat.joinSearchChannel(hit.channel)
                            else chat.openChannel(hit.channel)
                        }
                    }
                    if (shown.size < hits.size) item(key = "channels-more") {
                        TextButton(onClick = chat::showAllSearchChannels, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text("Show all ${hits.size} channels")
                        }
                    }
                }
                if (findChannels && search.channelsError) item(key = "channels-error") {
                    Text(
                        "Couldn’t load the channels you can join.",
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hits.isNotEmpty() && (search.results.isNotEmpty() || noMessages)) {
                    item(key = "messages-heading") { SectionHeading("Messages") }
                }
                items(search.results, key = { it.post.id }) { result ->
                    SearchResultRow(result, terms, opening = search.opening == result.post.id,
                        enabled = search.opening == null) { chat.openSearchResult(result) }
                }
                if (noMessages) item(key = "no-results") {
                    if (hits.isEmpty()) EmptyState(
                        rememberVectorPainter(Icons.Filled.Search),
                        if (mentions) "No mentions yet" else "No results",
                        if (mentions) null else "No channels or messages match “${search.submitted}”.",
                    ) else Text(
                        "No messages match “${search.submitted}”.",
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (search.more) item(key = "more") {
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        if (search.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else TextButton(onClick = { chat.submitMessageSearch(more = true) }) { Text("Load more results") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Text(
        title,
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** A channel, or direct message, found by search: it opens, or for one the user isn't in, joins and opens. */
@Composable
private fun ChannelRow(chat: ChatController, hit: ChannelHit, query: String, joining: String?, onClick: () -> Unit) {
    val channel = hit.channel
    val highlight = MaterialTheme.colorScheme.primary
    val name = remember(channel.name, query, highlight) {
        buildAnnotatedString {
            append(channel.name)
            val at = if (query.isEmpty()) -1 else channel.name.lowercase(Locale.ROOT).indexOf(query.lowercase(Locale.ROOT))
            if (at >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = highlight), at, at + query.length)
        }
    }
    val about = channel.purpose.ifBlank { channel.header }.replace(Regex("\\s+"), " ").trim()
    ListItem(
        modifier = Modifier.clickable(enabled = joining == null, onClick = onClick),
        leadingContent = { ConversationIcon(channel, chat.peerId(channel), 40.dp) },
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = when {
            hit.state == ChannelState.Archived -> ({
                Text(if (about.isEmpty()) "Archived" else "Archived · $about", maxLines = 1, overflow = TextOverflow.Ellipsis)
            })
            about.isNotEmpty() -> ({ Text(about, maxLines = 1, overflow = TextOverflow.Ellipsis) })
            else -> null
        },
        trailingContent = when (hit.state) {
            ChannelState.Member -> ({ UnreadBadge(channel.mentions, channel.unread, channel.muted) })
            ChannelState.Joinable -> ({
                if (joining == channel.id) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                else FilledTonalButton(onClick = onClick, enabled = joining == null) { Text("Join") }
            })
            ChannelState.Archived -> null
        },
    )
}

@Composable
private fun SearchResultRow(
    result: SearchResult,
    terms: List<String>,
    opening: Boolean,
    enabled: Boolean,
    open: () -> Unit,
) {
    val post = result.post
    val highlight = MaterialTheme.colorScheme.primary
    val emojis = LocalEmojis.current
    val text = remember(post.message, terms, highlight, emojis) {
        val plain = emojis.replaceCodes(plainText(post.message))
        val (snippet, ranges) = searchSnippet(plain.ifBlank { post.files.firstOrNull()?.name ?: "Message" }, terms)
        buildAnnotatedString {
            append(snippet)
            ranges.forEach { addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = highlight), it.first, it.last + 1) }
        }
    }
    Column {
        ListItem(
            modifier = Modifier.clickable(enabled = enabled, onClick = open),
            leadingContent = { Avatar(post.author, post.authorId, 40.dp, picture = !post.webhook) },
            overlineContent = {
                val place = if (post.rootId.isNotBlank()) "${result.channel.title} · reply in thread" else result.channel.title
                Text(place, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            headlineContent = { Text(text, maxLines = 3, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(post.author, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingContent = {
                Text(
                    activityLabel(post.created, is24Hour = DateFormat.is24HourFormat(LocalContext.current)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        if (opening) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    }
}

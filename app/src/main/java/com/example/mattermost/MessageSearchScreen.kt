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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageSearchScreen(chat: ChatController, search: MessageSearch) {
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    val terms = remember(search.submitted) { searchTerms(search.submitted) }
    val submit = {
        focus.clearFocus()
        chat.submitMessageSearch()
    }
    LaunchedEffect(Unit) { if (search.submitted.isEmpty()) field.requestFocus() }

    val mentions = search.submitted == "@${chat.username}"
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
                        placeholder = { Text("Search messages", maxLines = 1) },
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
            if (search.loading && search.results.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            search.error?.let { ErrorMessage(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            when {
                search.submitted.isEmpty() -> EmptyState(
                    rememberVectorPainter(Icons.Filled.Search),
                    "Search your channels and direct messages",
                    "Narrow it down with from:username, in:channel, on:, before: or after: with a date " +
                        "(YYYY-MM-DD), \"exact phrases\" and word* for prefixes.",
                )
                search.results.isEmpty() && !search.loading && search.error == null -> EmptyState(
                    rememberVectorPainter(Icons.Filled.Search),
                    if (mentions) "No mentions yet" else "No results",
                    if (mentions) null else "No messages match “${search.submitted}”.",
                )
                else -> {
                    val list = rememberLazyListState()
                    LazyColumn(Modifier.weight(1f).touchStopsScroll(list), list) {
                        items(search.results, key = { it.post.id }) { result ->
                            SearchResultRow(result, terms, opening = search.opening == result.post.id,
                                enabled = search.opening == null) { chat.openSearchResult(result) }
                        }
                        if (search.more || (search.loading && search.results.isNotEmpty())) item(key = "more") {
                            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                if (search.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else TextButton(onClick = { chat.submitMessageSearch(more = true) }) { Text("Load more results") }
                            }
                        }
                    }
                }
            }
        }
    }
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

package com.example.mattermost

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                navigationIcon = { TextButton(onClick = chat::back) { Text("Back") } },
                title = {
                    val mentions = search.submitted == "@${chat.username}"
                    Text(if (mentions) "Recent mentions" else "Search messages", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = search.query,
                    onValueChange = chat::editMessageSearch,
                    modifier = Modifier.weight(1f).focusRequester(field),
                    placeholder = { Text("Words, from:user, in:channel") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                )
                TextButton(onClick = submit, enabled = search.query.isNotBlank() && !search.loading) { Text("Search") }
            }
            if (search.loading && search.results.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            search.error?.let { ErrorMessage(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            when {
                search.submitted.isEmpty() -> Column(
                    Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Search this team’s channels you belong to and your direct messages.")
                    Text(
                        "Use from:username, in:channel, on:, before: or after: with a date (YYYY-MM-DD), " +
                            "\"exact phrases\" and word* for prefixes.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                search.results.isEmpty() && !search.loading && search.error == null -> Text(
                    "No messages match “${search.submitted}”.",
                    Modifier.padding(24.dp),
                )
                else -> LazyColumn(Modifier.weight(1f)) {
                    items(search.results, key = { it.post.id }) { result ->
                        SearchResultRow(result, terms, opening = search.opening == result.post.id,
                            enabled = search.opening == null) { chat.openSearchResult(result) }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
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
    val text = remember(post.message, terms, highlight) {
        val (snippet, ranges) = searchSnippet(post.message.ifBlank { post.files.firstOrNull()?.name ?: "Message" }, terms)
        buildAnnotatedString {
            append(snippet)
            ranges.forEach { addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = highlight), it.first, it.last + 1) }
        }
    }
    Column {
        ListItem(
            modifier = Modifier.clickable(enabled = enabled, onClick = open),
            overlineContent = {
                val place = if (post.rootId.isNotBlank()) "${result.channel.title} · reply in thread" else result.channel.title
                Text(place, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            headlineContent = { Text(text, maxLines = 3, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                val elapsed = DateUtils.getRelativeTimeSpanString(
                    post.created, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                )
                Text("${post.author} · $elapsed", maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
        )
        if (opening) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    }
}

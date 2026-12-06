package com.example.mattermost

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Who reacted to [post], like in the web app: everyone with their emojis, or the people behind one emoji, starting
 * with [emoji].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReactionsSheet(post: Post, emoji: String, chat: ChatController, onDismiss: () -> Unit) {
    val groups = remember(post.reactions) { post.reactions.groupBy { it.emoji } }
    // null shows everyone.
    var selected by rememberSaveable { mutableStateOf<String?>(emoji) }
    val shown = selected?.takeIf { it in groups }
    val ids = remember(post.reactions) { post.reactions.map { it.userId }.toSet() }
    var people by remember { mutableStateOf<Map<String, Person>?>(null) }
    LaunchedEffect(ids) { people = chat.people(ids) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        // Keeps its size from one emoji to the next: it opens half-way, and dragging it or scrolling the list brings up
        // the rest.
        val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
        Column(Modifier.fillMaxWidth().sheetHeight(statusBar)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "all") {
                    FilterChip(
                        selected = shown == null,
                        onClick = { selected = null },
                        label = { Text("All ${post.reactions.size}") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primaryContainer),
                    )
                }
                items(groups.keys.toList(), key = { it }) { name ->
                    val count = groups[name].orEmpty().size
                    FilterChip(
                        selected = shown == name,
                        onClick = { selected = name },
                        label = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                EmojiGlyph(name, 18.dp)
                                Text(count.toString())
                            }
                        },
                        modifier = Modifier.semantics { contentDescription = ":$name:, $count" },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primaryContainer),
                    )
                }
            }
            val known = people
            if (known == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            else {
                // Each person once, with what they reacted with; the user first.
                val rows = post.reactions.filter { shown == null || it.emoji == shown }
                    .groupBy { it.userId }
                    .toList()
                    .sortedWith(compareBy<Pair<String, List<Reaction>>> { !chat.isMe(it.first) }
                        .thenBy { known[it.first]?.name?.lowercase() ?: "\uFFFF" })
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(rows, key = { it.first }) { (id, reactions) ->
                        val person = known[id]
                        val name = when {
                            chat.isMe(id) -> "You"
                            person != null -> person.name
                            else -> "Unknown user"
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .then(if (person == null) Modifier else Modifier.clickable(onClickLabel = "Show profile of ${person.name}") {
                                    chat.openProfile(person)
                                })
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(person?.name ?: "?", id, 36.dp, picture = person != null)
                            Column(Modifier.weight(1f)) {
                                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (person != null && person.name != person.username) Text(
                                    "@${person.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (shown == null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                reactions.forEach { EmojiGlyph(it.emoji, 20.dp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** As tall as the screen up to the status bar, [statusBar] pixels high, so that a sheet keeps its size. */
internal fun Modifier.sheetHeight(statusBar: Int): Modifier = layout { measurable, constraints ->
    val height = (constraints.maxHeight - statusBar).coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

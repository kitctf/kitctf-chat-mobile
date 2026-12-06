package com.example.mattermost

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * A button for a top bar that shows while files are downloading, wherever the user has gone since starting them: a
 * ring of how far the downloads have got, around a download arrow. It opens the list of what is running, to cancel
 * from. It is nothing at all when no download is running.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadsAction(chat: ChatController) {
    val running = chat.transfers.values.toList()
    if (running.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    // The ring is only as certain as the least certain download: without a size for one of them, it just turns.
    val percents = running.map { it.percent }
    val fraction = if (percents.all { it != null }) percents.sumOf { it ?: 0 } / 100f / percents.size else null
    IconButton(onClick = { open = true }) {
        Box(
            Modifier.size(28.dp).semantics {
                contentDescription = if (running.size == 1) "1 download running" else "${running.size} downloads running"
            },
            contentAlignment = Alignment.Center,
        ) {
            if (fraction == null) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
            else CircularProgressIndicator({ fraction }, Modifier.size(28.dp), strokeWidth = 2.dp)
            Icon(AppIcons.Download, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (open) ModalBottomSheet(
        onDismissRequest = { open = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        val context = LocalContext.current
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                "Downloads",
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            LazyColumn {
                items(chat.transfers.entries.toList(), key = { it.key }) { (id, transfer) ->
                    val size = Formatter.formatShortFileSize(context, transfer.file.size)
                    val channel = transfer.channel
                    val percent = transfer.percent
                    ListItem(
                        modifier = Modifier.then(
                            if (transfer.postId == null) Modifier
                            else Modifier.clickable(onClickLabel = "Show the message") {
                                open = false
                                chat.showTransferMessage(transfer)
                            },
                        ),
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = channel?.let { { ConversationIcon(it, chat.peerId(it), 40.dp) } },
                        overlineContent = channel?.let {
                            { Text("in ${it.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        },
                        headlineContent = { Text(transfer.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Column(Modifier.padding(top = 6.dp)) {
                                if (percent == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth())
                                Text(
                                    percent?.let { "$it% of $size" } ?: "Starting… $size",
                                    Modifier.padding(top = 4.dp),
                                )
                            }
                        },
                        trailingContent = {
                            IconButton(onClick = { chat.cancelTransfer(id) }) {
                                Icon(Icons.Filled.Close, "Cancel download of ${transfer.file.name}")
                            }
                        },
                    )
                }
            }
        }
    }
}

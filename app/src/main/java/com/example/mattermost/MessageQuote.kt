package com.example.mattermost

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private val singleLink = Regex("""\s*https?://\S+\s*""")

/** Whether [message] is nothing but a link, which a quote of the message it points to can stand in for. */
internal fun isOnlyLink(message: String): Boolean = singleLink.matches(message)

private val trailingLink = Regex("""\s*(https?://\S+)\s*$""")

/**
 * [message] without the link to [quote] at its end, or null if it doesn't end in one. A reply puts the link there,
 * and the quote card, shown above what was written, stands in for it.
 */
internal fun withoutTrailingQuoteLink(message: String, quote: PostQuote): String? {
    val match = trailingLink.find(message) ?: return null
    if (!match.groupValues[1].contains("/pl/${quote.postId}")) return null
    return message.substring(0, match.range.first).trimEnd()
}

/** What is sent for a reply: what was written, then the link to the message it answers, on a line of its own. */
internal fun withQuoteLink(message: String, link: String?): String =
    if (link == null) message else listOf(message.trim(), link).filter { it.isNotEmpty() }.joinToString("\n\n")

/**
 * A message that another one links to, shown in place of the link: a bar in the accent colour, then who wrote it and
 * where, and the start of what they wrote. A tap shows the message in its conversation.
 */
@Composable
internal fun QuoteCard(chat: ChatController, quote: PostQuote) {
    val context = LocalContext.current
    val text = plainText(quote.text)
    val time = if (quote.created > 0) activityLabel(quote.created, is24Hour = DateFormat.is24HourFormat(context)) else ""
    Surface(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = "Show the message") { chat.openMessage(quote.postId) },
        color = MaterialTheme.colorScheme.inset,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (quote.authorId.isNotBlank()) Avatar(quote.author, quote.authorId, 20.dp)
                    val muted = MaterialTheme.colorScheme.onSurfaceVariant
                    val where = listOfNotNull(quote.channel.takeIf { it.isNotBlank() }?.let { "in $it" }, time.takeIf { it.isNotBlank() })
                    Text(
                        buildAnnotatedString {
                            if (quote.author.isNotBlank()) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface)) { append(quote.author) }
                            if (where.isNotEmpty()) {
                                if (quote.author.isNotBlank()) append(" · ")
                                append(where.joinToString(" · "))
                            }
                        },
                        Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.labelMedium,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (quote.files > 0) Text(
                    if (quote.files == 1) "1 attachment" else "${quote.files} attachments",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

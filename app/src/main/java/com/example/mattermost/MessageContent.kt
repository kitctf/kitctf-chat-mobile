package com.example.mattermost

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import kotlin.math.ceil
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as TextNode
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser

private val markdown = Parser.builder().build()
private const val CUSTOM_EMOJI = "emoji:"
private val shortcode = Regex(":([a-z0-9_+-]+):")
private val bareLink = Regex("""https?://[^\s<>]+""")

/** The signed-in user's username, to highlight mentions of them. */
internal val LocalUsername = staticCompositionLocalOf { "" }

/** Shows the profile of the person a `@mention` names, given their username. */
internal val LocalMentionHandler = staticCompositionLocalOf<(String) -> Unit> { {} }

/**
 * The channels a `~channel` mention can name: [find] gives the channel's name for a mention of it, or null if the
 * user's channels have none called that, and [open] opens it. Others stay plain text, like `~100ms`.
 */
internal class ChannelMentions(val find: (String) -> String?, val open: (String) -> Unit)

internal val LocalChannelMentions = staticCompositionLocalOf<ChannelMentions?> { null }

private val channelMention = Regex("""(?<![\w~])~([a-z0-9][a-z0-9_-]*)""")

private val mention = Regex("""(?<![\w@.])@([a-z0-9][a-z0-9._-]*[a-z0-9]|[a-z0-9])""", RegexOption.IGNORE_CASE)
private val everyone = setOf("channel", "all", "here")

/** Opens a link inside the app and returns true, or returns false to open it in the browser. */
internal val LocalLinkHandler = staticCompositionLocalOf<(String) -> Boolean> { { false } }

/** Sends links to [LocalLinkHandler] first and to the browser otherwise. */
private class Links(val inApp: (String) -> Boolean, val browser: UriHandler) {
    fun open(url: String) {
        if (!inApp(url)) runCatching { browser.openUri(url) }
    }
}

/** Where the last line of a message's text ends, to put the time beside it; -1 if the message doesn't end in text. */
internal class LastLine {
    var end = -1
}

/** Message text: a little smaller and tighter than body text, to fit more of a conversation on the screen. */
internal val messageTextStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 19.sp)

@Composable
internal fun MarkdownMessage(
    message: String,
    selectable: Boolean = true,
    lastLine: LastLine? = null,
    // Show a message that is only emojis with them large, as a conversation does.
    largeEmoji: Boolean = false,
) {
    val emojis = LocalEmojis.current
    if (largeEmoji && remember(message, emojis) { isOnlyEmoji(message) { it in emojis.custom || emojis.glyph(it) != null } }) {
        val nodes = remember(message) { listOf<Node>(TextNode(message.trim())) }
        InlineText(nodes, messageTextStyle.copy(fontSize = 36.sp, lineHeight = 44.sp), lastLine)
        return
    }
    val document = remember(message) { markdown.parse(message) }
    // Selection takes over long presses, which the timeline needs for its message actions.
    if (selectable) SelectionContainer { Blocks(document, lastLine) } else Blocks(document, lastLine)
}

@Composable
private fun Blocks(node: Node, lastLine: LastLine? = null) {
    if (lastLine != null && node.lastChild !is Paragraph) lastLine.end = -1
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (block in node.children()) {
            when (block) {
                is Paragraph -> ParagraphBlock(block, lastLine.takeIf { block === node.lastChild })
                is Heading -> InlineText(remember(block) { block.children().toList() }, MaterialTheme.typography.titleMedium)
                is FencedCodeBlock -> CodeBlock(block.literal, block.info.orEmpty())
                is IndentedCodeBlock -> CodeBlock(block.literal, "")
                is ThematicBreak -> HorizontalDivider()
                is HtmlBlock -> Text(block.literal, style = MaterialTheme.typography.bodyMedium)
                is BlockQuote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)))
                    Column(Modifier.padding(start = 10.dp)) {
                        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                            Blocks(block)
                        }
                    }
                }
                is BulletList, is OrderedList -> ListBlock(block)
                else -> Blocks(block)
            }
        }
    }
}

/** A bulleted or numbered list: markers in the message's text style, in a column as wide as the longest one. */
@Composable
private fun ListBlock(list: Node) {
    val ordered = list as? OrderedList
    val start = ordered?.markerStartNumber ?: 1
    val items = list.children().toList()
    // Nested lists use other bullets, as a browser does.
    val depth = generateSequence(list.parent) { it.parent }.count { it is BulletList || it is OrderedList }
    val bullet = listOf("•", "◦", "▪")[depth % 3]
    val style = messageTextStyle
    val digits = (start + items.size - 1).toString().length
    // A digit is about 0.58 em wide and the full stop about 0.3 em.
    val markerWidth = with(LocalDensity.current) {
        if (ordered != null) (style.fontSize.value * (0.58f * digits + 0.35f)).sp.toDp() else 10.dp
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((index, item) in items.withIndex()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (ordered != null) "${start + index}." else bullet,
                    Modifier.width(markerWidth),
                    style = style,
                    textAlign = if (ordered != null) TextAlign.End else TextAlign.Center,
                )
                Column(Modifier.weight(1f)) { Blocks(item) }
            }
        }
    }
}

/**
 * Shows a Markdown image as a picture, given its URL and alternative text. Without one, as where a message has no
 * room for pictures, images show as their text.
 */
internal val LocalMessageImage = staticCompositionLocalOf<(@Composable (url: String, alt: String) -> Unit)?> { null }

/** A paragraph's text, with its images as pictures between the lines of text around them. */
@Composable
private fun ParagraphBlock(paragraph: Paragraph, lastLine: LastLine?) {
    val showImage = LocalMessageImage.current
    val parts = remember(paragraph, showImage != null) {
        if (showImage == null) listOf(TextRun(paragraph.children().toList())) else imagesApart(paragraph)
    }
    if (lastLine != null && parts.lastOrNull() !is TextRun) lastLine.end = -1
    for (part in parts) when (part) {
        is Image -> showImage?.invoke(part.destination, plainText(part).ifBlank { "Image" })
        is TextRun -> InlineText(part.nodes, messageTextStyle, lastLine.takeIf { part === parts.last() })
    }
}

private class TextRun(val nodes: List<Node>)

/** The paragraph's images, and runs of the text between them without the line breaks around them. */
private fun imagesApart(paragraph: Paragraph): List<Any> {
    val parts = mutableListOf<Any>()
    var run = mutableListOf<Node>()
    fun endRun() {
        val blank = { node: Node -> node is SoftLineBreak || node is HardLineBreak || node is TextNode && node.literal.isBlank() }
        val text = run.dropWhile(blank).dropLastWhile(blank).toMutableList()
        // The spaces that went between the text and a picture.
        (text.firstOrNull() as? TextNode)?.let { text[0] = TextNode(it.literal.trimStart()) }
        (text.lastOrNull() as? TextNode)?.let { text[text.lastIndex] = TextNode(it.literal.trimEnd()) }
        if (text.isNotEmpty()) parts += TextRun(text)
        run = mutableListOf()
    }
    for (child in paragraph.children()) {
        if (child is Image) {
            endRun()
            parts += child
        } else run += child
    }
    endRun()
    return parts
}

@Composable
private fun CodeBlock(code: String, language: String) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.inset,
        shape = MaterialTheme.shapes.small,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(language.substringBefore(' ').ifBlank { "Code" }, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("Code", code))
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Icon(AppIcons.Copy, "Copy code", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                code.removeSuffix("\n"),
                Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyMedium,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun InlineText(nodes: List<Node>, style: TextStyle, lastLine: LastLine? = null) {
    val color = MaterialTheme.colorScheme.link
    val links = Links(LocalLinkHandler.current, LocalUriHandler.current)
    val emojis = LocalEmojis.current
    val username = LocalUsername.current
    val openMention = LocalMentionHandler.current
    val channels = LocalChannelMentions.current
    // Mentions of the user or the channel get a soft tint of the link colour behind them.
    val highlight = color.copy(alpha = 0.16f)
    val codeBackground = MaterialTheme.colorScheme.inset
    val (text, custom) = remember(nodes, color, links.inApp, links.browser, emojis.table, emojis.custom, username, openMention, channels, highlight,
        codeBackground) {
        val custom = mutableSetOf<CustomEmoji>()
        val mentionStyle = Mentions(username.lowercase(), SpanStyle(color = color, fontWeight = FontWeight.Medium),
            SpanStyle(color = color, fontWeight = FontWeight.Medium, background = highlight), openMention, channels)
        buildAnnotatedString { Inline(color, codeBackground, links, emojis, custom, mentionStyle).append(this, nodes) } to custom
    }
    val inline = remember(custom) {
        custom.associate { emoji ->
            CUSTOM_EMOJI + emoji.name to InlineTextContent(
                Placeholder(1.3.em, 1.3.em, PlaceholderVerticalAlign.TextCenter),
            ) { CustomEmojiImage(emoji, modifier = Modifier.fillMaxSize()) }
        }
    }
    Text(text, style = style, inlineContent = inline, onTextLayout = { layout ->
        if (lastLine != null) lastLine.end = ceil(layout.getLineRight(layout.lineCount - 1)).toInt()
    })
}

/**
 * How to show `@mentions`: mentions of [username] or the whole channel stand out, and one of a person opens their
 * profile through [open].
 */
private class Mentions(
    val username: String,
    val other: SpanStyle,
    val own: SpanStyle,
    val open: (String) -> Unit,
    val channels: ChannelMentions? = null,
)

/** Builds a paragraph's text; collects the custom emojis it shows in [custom]. */
private class Inline(
    val color: Color,
    val codeBackground: Color,
    val links: Links,
    val emojis: Emojis,
    val custom: MutableSet<CustomEmoji>,
    val mentions: Mentions,
) {
    fun append(builder: AnnotatedString.Builder, nodes: List<Node>) {
        builder.appendInline(nodes.asSequence(), scanUrls = true)
    }

    private fun AnnotatedString.Builder.appendText(literal: String) {
        var last = 0
        for (match in shortcode.findAll(literal)) {
            append(literal.substring(last, match.range.first))
            val name = match.groupValues[1]
            val glyph = emojis.glyph(name)
            val emoji = emojis.custom[name]
            when {
                glyph != null -> append(glyph)
                emoji != null -> {
                    custom += emoji
                    appendInlineContent(CUSTOM_EMOJI + name, match.value)
                }
                else -> append(match.value)
            }
            last = match.range.last + 1
        }
        append(literal.substring(last))
    }

    private fun AnnotatedString.Builder.appendInline(nodes: Sequence<Node>, scanUrls: Boolean) {
        for (child in nodes) {
            when (child) {
                is TextNode -> {
                    // The same characters as appendText adds: custom emojis keep their :name: as alternative text.
                    val text = shortcode.replace(child.literal) { emojis.glyph(it.groupValues[1]) ?: it.value }
                    if (!scanUrls) {
                        appendText(child.literal)
                        continue
                    }
                    val start = length
                    appendText(child.literal)
                    for (match in mention.findAll(text)) {
                        val handle = match.groupValues[1].lowercase()
                        val own = handle == mentions.username || handle in everyone
                        val style = if (own) mentions.own else mentions.other
                        val from = start + match.range.first
                        val to = start + match.range.last + 1
                        if (handle in everyone) addStyle(style, from, to)
                        else addLink(LinkAnnotation.Clickable(
                            "@$handle", TextLinkStyles(style = style), LinkInteractionListener { mentions.open(handle) },
                        ), from, to)
                    }
                    val urls = bareLink.findAll(text).toList()
                    val channels = mentions.channels
                    if (channels != null) for (match in channelMention.findAll(text)) {
                        if (urls.any { match.range.first in it.range }) continue
                        // A name may end in punctuation that isn't part of it, as in "~pwn-".
                        var name = match.groupValues[1]
                        var channel = channels.find(name)
                        while (channel == null && name.length > 1 && name.last() in "-_") {
                            name = name.dropLast(1)
                            channel = channels.find(name)
                        }
                        if (channel == null) continue
                        val from = start + match.range.first
                        addLink(LinkAnnotation.Clickable(
                            "~$name", TextLinkStyles(style = mentions.other), LinkInteractionListener { channels.open(channel) },
                        ), from, from + 1 + name.length)
                    }
                    for (match in urls) {
                        val url = match.value.trimEnd('.', ',', ')', ']', '!', '?')
                        addWebLink(url, start + match.range.first, start + match.range.first + url.length, color, links)
                    }
                }
                is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) {
                    append(child.literal)
                }
                is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(child.children(), scanUrls) }
                is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(child.children(), scanUrls) }
                is Link -> {
                    val start = length
                    appendInline(child.children(), scanUrls = false)
                    addWebLink(child.destination, start, length, color, links)
                }
                is SoftLineBreak, is HardLineBreak -> append('\n')
                is HtmlInline -> append(child.literal)
                else -> appendInline(child.children(), scanUrls)
            }
        }
    }
}

private fun AnnotatedString.Builder.addWebLink(url: String, start: Int, end: Int, color: Color, links: Links) {
    val uri = Uri.parse(url)
    if (start >= end || uri.scheme?.lowercase() !in setOf("https", "http") || uri.host.isNullOrBlank()) return
    addLink(LinkAnnotation.Url(url, TextLinkStyles(style = SpanStyle(
        color = color, textDecoration = TextDecoration.Underline,
    )), LinkInteractionListener { links.open(url) }), start, end)
}

/** The text of a Markdown message on one line, without its markup, for previews like a channel header. */
internal fun plainText(message: String): String = plainText(markdown.parse(message))

private fun plainText(root: Node): String {
    val text = StringBuilder()
    fun walk(node: Node) {
        for (child in node.children()) when (child) {
            is TextNode -> text.append(child.literal)
            is Code -> text.append(child.literal)
            // Code blocks hold their text themselves, and a message may be nothing else.
            is FencedCodeBlock, is IndentedCodeBlock -> {
                if (text.isNotEmpty()) text.append(' ')
                text.append(if (child is FencedCodeBlock) child.literal else (child as IndentedCodeBlock).literal)
            }
            is SoftLineBreak, is HardLineBreak -> text.append(' ')
            is Paragraph, is Heading -> {
                if (text.isNotEmpty()) text.append(' ')
                walk(child)
            }
            else -> walk(child)
        }
    }
    walk(root)
    return text.toString().replace(Regex("\\s+"), " ").trim()
}

private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }

/**
 * An integration's card on a message, with its buttons and menus. [onAction] answers one, with the option picked
 * from a menu; while [busy], they wait for the last answer.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun WebhookCard(
    card: MessageCard,
    busy: Boolean = false,
    showImage: @Composable (url: String, thumb: Boolean) -> Unit = { _, _ -> },
    onAction: ((CardAction, String?) -> Unit)? = null,
) {
    val links = Links(LocalLinkHandler.current, LocalUriHandler.current)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (card.pretext.isNotBlank()) MarkdownMessage(card.pretext, selectable = false)
        val body = card.title.isNotBlank() || card.text.isNotBlank() || card.fields.isNotEmpty() ||
            card.image.isNotBlank() || card.author.isNotBlank() || card.footer.isNotBlank()
        if (body) Surface(
            color = MaterialTheme.colorScheme.inset,
            shape = MaterialTheme.shapes.medium,
        ) {
            // The bar is drawn behind the content, as sizing it to the content would measure what it holds twice.
            val accent = cardColor(card.color) ?: MaterialTheme.colorScheme.primary
            Column(
                Modifier.fillMaxWidth()
                    .drawBehind { drawRect(accent, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) }
                    .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (card.author.isNotBlank()) Text(
                            card.author,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (card.title.isNotBlank()) {
                            val link = card.titleLink.takeIf { it.isNotBlank() }
                            Text(
                                card.title,
                                if (link == null) Modifier else Modifier.clickable { links.open(link) },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (link == null) Color.Unspecified else MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (card.text.isNotBlank()) MarkdownMessage(card.text, selectable = false)
                    }
                    if (card.thumb.isNotBlank()) Box(Modifier.width(64.dp)) { showImage(card.thumb, true) }
                }
                for (row in cardRows(card.fields)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (field in row) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (field.title.isNotBlank()) Text(field.title, style = MaterialTheme.typography.labelLarge)
                        if (field.value.isNotBlank()) MarkdownMessage(field.value, selectable = false)
                    }
                }
                if (card.image.isNotBlank()) showImage(card.image, false)
                if (card.footer.isNotBlank()) Text(
                    card.footer,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (card.actions.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (action in card.actions) {
                val enabled = onAction != null && !busy && !action.disabled
                if (action.menu) ActionMenu(action, enabled) { onAction?.invoke(action, it) }
                else ActionButton(action, enabled) { onAction?.invoke(action, null) }
            }
        }
    }
}

/** A button styled like the integration asked: "good" and "success" for the main action, "danger" in red. */
@Composable
private fun ActionButton(action: CardAction, enabled: Boolean, onClick: () -> Unit) {
    val label = @Composable { Text(action.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    when (action.style) {
        "good", "success" -> Button(onClick = onClick, enabled = enabled) { label() }
        "primary" -> FilledTonalButton(onClick = onClick, enabled = enabled) { label() }
        "danger" -> OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = if (enabled) 1f else 0.38f)),
        ) { label() }
        else -> OutlinedButton(onClick = onClick, enabled = enabled) { label() }
    }
}

@Composable
private fun ActionMenu(action: CardAction, enabled: Boolean, pick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled && action.options.isNotEmpty()) {
            Text(action.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((label, value) in action.options) DropdownMenuItem(text = { Text(label) }, onClick = {
                open = false
                pick(value)
            })
        }
    }
}

/** How far reaction pills reach up into the bubble they hang off. */
internal val ReactionOverlap = 9.dp

/**
 * A message's reactions as small pills, which hang off the bottom edge of its bubble like in Threema. Each has a ring
 * in the chat's background colour, so it looks cut out of the bubble. Tapping one toggles the user's own reaction.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun MessageReactions(post: Post, chat: ChatController, bubble: Color, onAdd: () -> Unit, onShow: (String) -> Unit) {
    val groups = post.reactions.groupBy { it.emoji }
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((name, reactions) in groups) {
            val mine = chat.reacted(reactions)
            val people = if (reactions.size == 1) "1 person" else "${reactions.size} people"
            ReactionPill(
                color = if (mine) MaterialTheme.colorScheme.primaryContainer else bubble,
                description = ":$name:, $people",
                selected = mine,
                onClickLabel = if (mine) "Remove reaction" else "React with :$name:",
                onClick = { chat.react(post, name) },
                onLongClick = { onShow(name) },
            ) {
                EmojiGlyph(name, 16.dp)
                if (reactions.size > 1) Text(
                    reactions.size.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        ReactionPill(color = bubble, description = "Add reaction", selected = null, onClickLabel = null, onClick = onAdd,
            onLongClick = null) {
            Icon(AppIcons.AddReaction, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ReactionPill(
    color: Color,
    description: String,
    selected: Boolean?,
    onClickLabel: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    val shape = androidx.compose.foundation.shape.CircleShape
    Row(
        Modifier
            .border(2.dp, MaterialTheme.colorScheme.chatBackground, shape)
            .padding(2.dp)
            .clip(shape)
            .claimLongPress(LocalLongPressClaim.current.takeIf { onLongClick != null })
            .background(color)
            // The user's own reactions get an outline, since the fill alone looks much like their own bubbles.
            .then(if (selected == true) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .combinedClickable(
                onClickLabel = onClickLabel,
                onLongClickLabel = if (onLongClick != null) "See who reacted" else null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .clearAndSetSemantics {
                contentDescription = description
                role = androidx.compose.ui.semantics.Role.Button
                if (selected != null) this.selected = selected
            }
            .height(22.dp)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** How many emojis a message can have and still show them large. */
private const val LARGE_EMOJI_LIMIT = 8

/** Whether [code] draws a picture on its own: not a modifier, joiner or flag half, which only join one. */
private fun isPictograph(code: Int): Boolean = when (code) {
    in 0x1F3FB..0x1F3FF, in 0x1F1E6..0x1F1FF -> false
    in 0x1F300..0x1FAFF, in 0x1F004..0x1F251, in 0x2600..0x27BF, in 0x2B05..0x2B07, in 0x2B1B..0x2B1C,
    0x2B50, 0x2B55, in 0x231A..0x231B, in 0x23E9..0x23F3, in 0x23F8..0x23FA, 0x2934, 0x2935,
    in 0x2194..0x21AA, in 0x25AA..0x25FE, 0x203C, 0x2049, 0x2139, 0x24C2, 0x3030, 0x303D, 0x3297, 0x3299 -> true
    else -> false
}

/**
 * Whether [message] is only emojis, at most [LARGE_EMOJI_LIMIT] of them, with spaces between: such a message shows
 * its emojis large. [known] tells whether a `:shortcode:` is an emoji the server has.
 */
internal fun isOnlyEmoji(message: String, known: (String) -> Boolean): Boolean {
    var count = 0
    var index = 0
    var joined = false
    var halfFlag = false
    while (index < message.length) {
        val shortcode = shortcode.matchAt(message, index)
        if (shortcode != null && known(shortcode.groupValues[1])) {
            count++
            index = shortcode.range.last + 1
            joined = false
            continue
        }
        val code = message.codePointAt(index)
        index += Character.charCount(code)
        when {
            Character.isWhitespace(code) -> joined = false
            code == 0x200D -> joined = true
            code == 0xFE0F || code == 0x20E3 || code in 0x1F3FB..0x1F3FF -> {}
            code in 0x1F1E6..0x1F1FF -> {
                halfFlag = !halfFlag
                if (!halfFlag) count++
            }
            isPictograph(code) -> {
                if (!joined) count++
                joined = false
            }
            else -> return false
        }
    }
    return count in 1..LARGE_EMOJI_LIMIT && !halfFlag
}

/** A card's [fields] in rows: short ones go two to a row, the others alone. */
internal fun cardRows(fields: List<CardField>): List<List<CardField>> {
    val rows = mutableListOf<MutableList<CardField>>()
    for (field in fields) {
        val last = rows.lastOrNull()
        if (field.short && last != null && last.size < 2 && last.all { it.short }) last += field else rows += mutableListOf(field)
    }
    return rows
}

/** The colour an integration gave its card, or null if it gave none or one that isn't a colour. */
internal fun cardColor(value: String): Color? = when (val name = value.trim().lowercase()) {
    "good" -> Color(0xFF2E9E50)
    "warning" -> Color(0xFFE0A100)
    "danger" -> Color(0xFFD24B4E)
    else -> if (name.startsWith("#")) hexColor(name.drop(1)) else null
}

private fun hexColor(hex: String): Color? {
    // "f80" means "ff8800".
    val full = if (hex.length == 3) hex.map { "$it$it" }.joinToString("") else hex
    val value = full.takeIf { it.length == 6 }?.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or value)
}

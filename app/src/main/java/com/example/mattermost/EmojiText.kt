package com.example.mattermost

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.unit.em

private val shortcodes = Regex(":([a-z0-9_+-]+):")

/**
 * [text], with the shortcodes of emojis shown as what they are: the symbol for one that every phone has, the picture
 * for one the server's users added. For places that show a message as a single line of plain text.
 */
@Composable
internal fun EmojiText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = TextStyle.Default,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val emojis = LocalEmojis.current
    val (shown, custom) = remember(text, emojis.table, emojis.custom) {
        val custom = mutableSetOf<CustomEmoji>()
        val built: AnnotatedString = buildAnnotatedString {
            var last = 0
            for (match in shortcodes.findAll(text)) {
                append(text.substring(last, match.range.first))
                val name = match.groupValues[1]
                val glyph = emojis.glyph(name)
                val image = emojis.custom[name]
                when {
                    glyph != null -> append(glyph)
                    image != null -> {
                        custom += image
                        appendInlineContent(EMOJI_ID + name, match.value)
                    }
                    else -> append(match.value)
                }
                last = match.range.last + 1
            }
            append(text.substring(last))
        }
        built to custom
    }
    val inline = remember(custom) {
        custom.associate { emoji ->
            EMOJI_ID + emoji.name to InlineTextContent(
                Placeholder(1.3.em, 1.3.em, PlaceholderVerticalAlign.TextCenter),
            ) { CustomEmojiImage(emoji, modifier = Modifier.fillMaxSize()) }
        }
    }
    Text(shown, modifier, color = color, style = style, maxLines = maxLines, overflow = overflow, inlineContent = inline)
}

private const val EMOJI_ID = "emoji:"

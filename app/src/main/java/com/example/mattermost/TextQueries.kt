package com.example.mattermost

import java.util.Locale

/** The `@name` being typed: [start] is the index of `@`, [end] the end of the word under the cursor. */
internal data class MentionQuery(val start: Int, val end: Int, val prefix: String)

internal data class TextEdit(val text: String, val cursor: Int)

private fun Char.isHandleChar() = isLetterOrDigit() || this == '.' || this == '_' || this == '-'

/** Returns the mention typed directly before [cursor], or null if the cursor isn't inside one. */
internal fun findMention(text: String, cursor: Int): MentionQuery? {
    if (cursor !in 0..text.length) return null
    var at = cursor
    while (at > 0 && text[at - 1].isHandleChar()) at--
    if (at == 0 || text[at - 1] != '@') return null
    val start = at - 1
    // An `@` inside a word (an email address, say) isn't a mention.
    if (start > 0 && !text[start - 1].isWhitespace() && text[start - 1] !in "([{\"'") return null
    if (cursor - at > 64) return null
    var end = cursor
    while (end < text.length && text[end].isHandleChar()) end++
    return MentionQuery(start, end, text.substring(at, cursor).lowercase(Locale.ROOT))
}

/** Replaces [query] in [text] with `@handle ` and returns the new text with the cursor after it. */
internal fun completeMention(text: String, query: MentionQuery, handle: String): TextEdit {
    val inserted = "@$handle "
    val rest = text.substring(query.end).let { if (it.startsWith(" ")) it.substring(1) else it }
    return TextEdit(text.substring(0, query.start) + inserted + rest, query.start + inserted.length)
}

/** The `~channel` being typed: [start] is the index of `~`, [end] the end of the name under the cursor. */
internal data class ChannelQuery(val start: Int, val end: Int, val prefix: String)

private fun Char.isChannelNameChar() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this == '_' || this == '-'

/** Returns the channel name typed directly before [cursor], with the `~` that starts it, or null if there is none. */
internal fun findChannelMention(text: String, cursor: Int): ChannelQuery? {
    if (cursor !in 0..text.length) return null
    var at = cursor
    while (at > 0 && text[at - 1].isChannelNameChar()) at--
    if (at == 0 || text[at - 1] != '~' || cursor - at > 64) return null
    val start = at - 1
    // A `~` inside a word or a path (`~/dir`, `a~b`) isn't a channel.
    if (start > 0 && !text[start - 1].isWhitespace() && text[start - 1] !in "([{\"'") return null
    var end = cursor
    while (end < text.length && text[end].isChannelNameChar()) end++
    return ChannelQuery(start, end, text.substring(at, cursor).lowercase(Locale.ROOT))
}

/** Replaces [query] in [text] with `~name ` and returns the new text with the cursor after it. */
internal fun completeChannelMention(text: String, query: ChannelQuery, name: String): TextEdit {
    val inserted = "~$name "
    val rest = text.substring(query.end).let { if (it.startsWith(" ")) it.substring(1) else it }
    return TextEdit(text.substring(0, query.start) + inserted + rest, query.start + inserted.length)
}

/** The `:name` being typed: [start] is the index of `:`, [end] the end of the name under the cursor. */
internal data class EmojiQuery(val start: Int, val end: Int, val prefix: String)

private fun Char.isEmojiChar() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this in "_+-"

/** Returns the emoji name typed directly before [cursor], once it has two characters, like Mattermost. */
internal fun findEmoji(text: String, cursor: Int): EmojiQuery? {
    if (cursor !in 0..text.length) return null
    var at = cursor
    while (at > 0 && text[at - 1].isEmojiChar()) at--
    if (at == 0 || text[at - 1] != ':' || cursor - at < 2 || cursor - at > 64) return null
    val start = at - 1
    // A colon inside a word (a time, a URL) doesn't start an emoji.
    if (start > 0 && !text[start - 1].isWhitespace() && text[start - 1] !in "([{\"'") return null
    var end = cursor
    while (end < text.length && text[end].isEmojiChar()) end++
    if (end < text.length && text[end] == ':') end++
    return EmojiQuery(start, end, text.substring(at, cursor).lowercase(Locale.ROOT))
}

/** Replaces [query] in [text] with `:name: ` and returns the new text with the cursor after it. */
internal fun completeEmoji(text: String, query: EmojiQuery, name: String): TextEdit {
    val inserted = ":$name: "
    val rest = text.substring(query.end).let { if (it.startsWith(" ")) it.substring(1) else it }
    return TextEdit(text.substring(0, query.start) + inserted + rest, query.start + inserted.length)
}

/** [text] with `:name: ` in place of the selection from [start] to [end], and the cursor after it. */
internal fun insertEmoji(text: String, start: Int, end: Int, name: String): TextEdit {
    val before = text.substring(0, start)
    val inserted = (if (before.isEmpty() || before.last().isWhitespace()) "" else " ") + ":$name: "
    val rest = text.substring(end).let { if (it.startsWith(" ")) it.substring(1) else it }
    return TextEdit(before + inserted + rest, before.length + inserted.length)
}

private val searchModifiers = listOf("from:", "in:", "on:", "before:", "after:", "-")

/** The words of a Mattermost search query that match message text, without modifiers like `from:`. */
internal fun searchTerms(query: String): List<String> {
    val terms = mutableListOf<String>()
    val pattern = Regex("\"([^\"]*)\"|(\\S+)")
    for (match in pattern.findAll(query)) {
        val phrase = match.groups[1]?.value
        val word = match.groups[2]?.value
        val term = when {
            phrase != null -> phrase.trim()
            word == null || searchModifiers.any { word.lowercase(Locale.ROOT).startsWith(it) } -> ""
            else -> word.trimEnd('*').trim('"').trimStart('#', '@')
        }
        if (term.isNotBlank()) terms += term
    }
    return terms.distinct()
}

/** A one-line excerpt of [message] around the first match of [terms], with the match ranges in it. */
internal fun searchSnippet(message: String, terms: List<String>, context: Int = 60): Pair<String, List<IntRange>> {
    val flat = message.replace(Regex("\\s+"), " ").trim()
    val lower = flat.lowercase(Locale.ROOT)
    val needles = terms.map { it.lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
    val first = needles.mapNotNull { needle -> lower.indexOf(needle).takeIf { it >= 0 } }.minOrNull() ?: 0
    val from = if (first > context) first - context / 2 else 0
    val prefix = if (from > 0) "…" else ""
    val text = prefix + flat.substring(from)
    val shift = prefix.length - from
    val ranges = needles.flatMap { needle ->
        generateSequence(lower.indexOf(needle, from).takeIf { it >= 0 }) { previous ->
            lower.indexOf(needle, previous + needle.length).takeIf { it >= 0 }
        }.map { (it + shift) until (it + shift + needle.length) }.toList()
    }.sortedBy { it.first }
    val merged = mutableListOf<IntRange>()
    for (range in ranges) {
        val last = merged.lastOrNull()
        if (last != null && range.first <= last.last + 1) {
            merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
        } else merged += range
    }
    return text to merged
}

private val postIdPattern = Regex("[a-z0-9]{26}")

private fun java.net.URI.effectivePort(): Int =
    if (port != -1) port else if (scheme.equals("http", ignoreCase = true)) 80 else 443

/** A link to something on the signed-in server that the app can open itself. */
internal sealed interface ServerLink {
    data class Post(val id: String) : ServerLink
    data class Channel(val team: String, val name: String) : ServerLink
    data class Direct(val team: String, val username: String) : ServerLink
}

private val slugPattern = Regex("[a-z0-9_-]+")
private val usernamePattern = Regex("[a-z0-9._-]+")

/**
 * What [url] points to on [server]: a permalink (`<team>/pl/<post id>`, also `_redirect/pl/<post id>`),
 * a channel (`<team>/channels/<name>`) or a direct message (`<team>/messages/@<username>`). Null for any
 * other link.
 */
internal fun parseServerLink(url: String, server: String): ServerLink? {
    val link = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    val base = runCatching { java.net.URI(server) }.getOrNull() ?: return null
    val scheme = link.scheme?.lowercase(Locale.ROOT)
    if (scheme != "http" && scheme != "https") return null
    if (!link.host.equals(base.host, ignoreCase = true) || link.effectivePort() != base.effectivePort()) return null
    val prefix = base.rawPath.orEmpty().trimEnd('/') + "/"
    val path = link.rawPath.orEmpty()
    if (!path.startsWith(prefix)) return null
    val parts = path.removePrefix(prefix).trimEnd('/').split('/')
    if (parts.size != 3 || !slugPattern.matches(parts[0])) return null
    val (team, kind, value) = parts
    return when (kind) {
        "pl" -> value.takeIf { postIdPattern.matches(it) }?.let { ServerLink.Post(it) }
        "channels" -> value.lowercase(Locale.ROOT).takeIf { slugPattern.matches(it) && team != "_redirect" }
            ?.let { ServerLink.Channel(team, it) }
        "messages" -> value.removePrefix("@").lowercase(Locale.ROOT)
            .takeIf { value.startsWith("@") && usernamePattern.matches(it) && team != "_redirect" }
            ?.let { ServerLink.Direct(team, it) }
        else -> null
    }
}

/**
 * The slash command being typed in [text] with the cursor at [cursor], for suggesting commands: the whole text,
 * while it is one line that starts with a slash and the cursor is at its end.
 */
internal fun commandInput(text: String, cursor: Int): String? =
    text.takeIf { it.startsWith("/") && cursor == it.length && '\n' !in it }


private val codeSpans = Regex("```.*?```|`[^`\\n]*`", RegexOption.DOT_MATCHES_ALL)
private val specialMention = Regex("(?:^|(?<=\\W))@(all|channel|here)(?![.\\-_]*\\w)", RegexOption.IGNORE_CASE)

/**
 * The `@all`, `@channel` and `@here` in [message] that notify a whole channel, in the order they first appear and
 * in lower case, like the web app finds them: not those in code.
 */
internal fun channelMentions(message: String): List<String> =
    specialMention.findAll(codeSpans.replace(message, " ")).map { it.groupValues[1].lowercase(Locale.ROOT) }.distinct().toList()

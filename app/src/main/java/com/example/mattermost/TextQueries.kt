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

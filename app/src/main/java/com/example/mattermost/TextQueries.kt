package com.example.mattermost

import java.util.Locale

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

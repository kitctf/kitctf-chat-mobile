package com.example.mattermost

import java.util.Locale

/** How a channel found by search relates to the user: they are in it, could join it, or it was archived. */
internal enum class ChannelState { Member, Joinable, Archived }

internal data class ChannelHit(val channel: Channel, val state: ChannelState)

/** What a search for channels is looking for: [query] without the `#`, `~` or `@` people put in front. */
internal fun channelQuery(query: String): String = query.trim().trimStart('#', '~', '@').trim()

/** Whether [query] holds Mattermost search operators, which only mean something to the message search. */
internal fun hasSearchOperators(query: String): Boolean =
    query.contains('"') || query.split(Regex("\\s+")).any { word ->
        val lower = word.lowercase(Locale.ROOT)
        listOf("from:", "in:", "on:", "before:", "after:").any { lower.startsWith(it) } || (lower.startsWith("-") && lower.length > 1)
    }

/**
 * Whether [query] is worth searching messages for while it is still being typed: long enough to mean something, and
 * not stopped half-way through an operator like `from:` or a quoted phrase, which the server would reject.
 */
internal fun worthSearchingWhileTyping(query: String): Boolean {
    val trimmed = query.trim()
    if (trimmed.length < 2 || trimmed.count { it == '"' } % 2 == 1) return false
    return !trimmed.split(Regex("\\s+")).last().endsWith(":")
}

/** How well [query] matches [name]: 0 at the start, 1 at the start of a later word, 2 inside a word, null for no match. */
private fun matchRank(query: String, name: String): Int? {
    val needle = query.lowercase(Locale.ROOT)
    val hay = name.lowercase(Locale.ROOT)
    if (hay.startsWith(needle)) return 0
    if (Regex("[\\s_\\-.]").let { separator -> hay.split(separator).drop(1).any { it.startsWith(needle) } }) return 1
    return if (hay.contains(needle)) 2 else null
}

private fun Channel.rank(query: String): Int? {
    val byName = matchRank(query, name)
    // A direct message's URL name is two user ids, which tell the user nothing.
    val bySlug = if (isDirect) null else matchRank(query, slug)
    return listOfNotNull(byName, bySlug).minOrNull()
}

/**
 * The channels for [query]: those the user is in first, with the busiest and most recent ahead, then ones they
 * could join, then archived ones, which can only be read. Within each, a name that starts with the query comes
 * before one that only contains it. Direct messages the user closed are left out unless they have news.
 */
internal fun channelHits(
    query: String,
    member: List<Channel>,
    joinable: List<Channel>,
    archived: List<Channel>,
): List<ChannelHit> {
    val needle = channelQuery(query)
    if (needle.isEmpty()) return emptyList()
    val ranked = { channels: List<Channel>, state: ChannelState ->
        channels.mapNotNull { channel -> channel.rank(needle)?.let { channel to it } }
            .sortedWith(
                compareBy<Pair<Channel, Int>> { it.second }
                    .thenByDescending { it.first.mentions }
                    .thenByDescending { it.first.unread }
                    .thenByDescending { it.first.lastPost }
                    .thenBy { it.first.name.lowercase(Locale.ROOT) },
            )
            .map { ChannelHit(it.first, state) }
    }
    val open = member.filter { !it.closed || it.unread || it.mentions > 0 }
    val memberIds = open.map { it.id }.toSet()
    return ranked(open, ChannelState.Member) +
        ranked(joinable.filter { it.id !in memberIds }, ChannelState.Joinable) +
        ranked(archived.filter { it.id !in memberIds }, ChannelState.Archived)
}

/** What to offer before anything is typed: the conversations with news, then the most recently active. */
internal fun recentChannels(channels: List<Channel>, limit: Int = 8): List<Channel> =
    channels.filter { !it.closed || it.unread || it.mentions > 0 }
        .sortedWith(
            compareByDescending<Channel> { it.mentions > 0 }
                .thenByDescending { it.unread }
                .thenByDescending { it.lastPost },
        )
        .take(limit)

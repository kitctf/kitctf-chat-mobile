package com.example.mattermost

/** A line of the sidebar while the user rearranges it: a category's heading, or one of its conversations. */
internal sealed interface SidebarEntry {
    val key: String

    data class Heading(val category: Category) : SidebarEntry {
        override val key: String get() = "category:${category.id}"
    }

    data class Row(val channel: Channel) : SidebarEntry {
        override val key: String get() = channel.id
    }
}

/**
 * The lines of one tab as the user rearranges them: every category the tab's conversations may be in, empty ones too,
 * each with its conversations in the order it shows them now. The direct messages tab has no channels category, and
 * the channels tab no direct messages category, since those only hold their own kind.
 */
internal fun reorderEntries(sections: List<SidebarSection>, direct: Boolean): List<SidebarEntry> =
    sections.flatMap { section ->
        val category = section.category ?: return@flatMap emptyList<SidebarEntry>()
        val own = when (category.type) {
            CHANNELS -> !direct
            DIRECT_MESSAGES -> direct
            else -> true
        }
        if (!own) emptyList()
        else listOf<SidebarEntry>(SidebarEntry.Heading(category)) +
            section.channels.filter { it.isDirect == direct }.map { SidebarEntry.Row(it) }
    }

private fun members(entries: List<SidebarEntry>): Map<String, List<String>> {
    val result = LinkedHashMap<String, MutableList<String>>()
    var current: MutableList<String>? = null
    for (entry in entries) when (entry) {
        is SidebarEntry.Heading -> current = result.getOrPut(entry.category.id) { mutableListOf() }
        is SidebarEntry.Row -> current?.add(entry.channel.id)
    }
    return result
}

/**
 * The categories that [after] changes compared to [before], with their conversations in the new order and set to the
 * user's own order, except the direct messages category, which the server always sorts itself. A category keeps the
 * conversations of the tab's other kind it already had.
 */
internal fun rearrangedCategories(
    categories: List<Category>,
    channels: List<Channel>,
    before: List<SidebarEntry>,
    after: List<SidebarEntry>,
    direct: Boolean,
): List<Category> {
    val old = members(before)
    val new = members(after)
    val kind = channels.associate { it.id to it.isDirect }
    return categories.mapNotNull { category ->
        val ids = new[category.id] ?: return@mapNotNull null
        if (ids == old[category.id]) return@mapNotNull null
        // The server keeps the direct messages category in its own order, so a different order there is no change.
        if (category.type == DIRECT_MESSAGES && ids.toSet() == old[category.id]?.toSet()) return@mapNotNull null
        val others = category.channelIds.filter { kind[it]?.let { isDirect -> isDirect != direct } ?: true }
        category.copy(
            channelIds = ids + others.filter { it !in ids },
            sorting = if (category.type == DIRECT_MESSAGES) category.sorting else "manual",
        )
    }
}

/** Whether [channel] is in a favourites category among [categories]. */
internal fun favoured(categories: List<Category>): Set<String> =
    categories.filter { it.type == FAVORITES }.flatMap { it.channelIds }.toSet()

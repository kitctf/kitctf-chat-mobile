package com.example.mattermost

/**
 * The user's own notification settings, which the server keeps and every Mattermost app shares. [props] is the whole
 * map, as the server replaces it as a whole.
 */
internal data class NotifyPreferences(
    val userId: String,
    val username: String,
    val firstName: String,
    val props: Map<String, String>,
    // Whether the server sends email notifications at all.
    val emailOffered: Boolean = false,
) {
    /** What phones are notified of: "all", "mention" or "none". */
    val push: String get() = props["push"].orEmpty().ifBlank { "mention" }
    val threadReplies: Boolean get() = props["push_threads"].orEmpty().ifBlank { "all" } == "all"
    /** The status up to which the server sends pushes: "online", "away" or "offline". */
    val pushStatus: String get() = props["push_status"].orEmpty().ifBlank { "away" }
    val channelMentions: Boolean get() = props["channel"] != "false"
    val firstNameMentions: Boolean get() = props["first_name"] == "true"
    val email: Boolean get() = props["email"] != "false"

    private val mentionKeys: List<String> get() = words(props["mention_keys"].orEmpty())
    /** Whether the username counts as a mention without the @ too. */
    val bareUsernameMentions: Boolean get() = username in mentionKeys
    val keywords: String get() = mentionKeys.filter { it != username && it != "@$username" }.joinToString(", ")

    fun with(key: String, value: String): NotifyPreferences = copy(props = props + (key to value))

    fun withMentionKeys(keywords: String, bareUsername: Boolean): NotifyPreferences = with("mention_keys",
        (listOfNotNull(username.takeIf { bareUsername }) + words(keywords).filter { it != username }).distinct()
            .joinToString(","))

    private fun words(list: String) = list.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}

/** What the user set for one channel, where "default" and blank mean that their own setting applies. */
internal data class ChannelNotifyPreferences(val user: NotifyPreferences, val props: Map<String, String>) {
    val muted: Boolean get() = props["mark_unread"] == "mention"
    val push: String get() = props["push"].orEmpty().ifBlank { "default" }
    val threadReplies: Boolean get() = props["push_threads"] != "mention"
    val ignoresChannelMentions: Boolean get() = when (props["ignore_channel_mentions"]) {
        "on" -> true
        "off" -> false
        else -> !user.channelMentions
    }
    val followsAllThreads: Boolean get() = props["channel_auto_follow_threads"] == "on"
}

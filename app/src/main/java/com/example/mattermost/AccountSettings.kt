package com.example.mattermost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The user's status, profile and notification settings, while their screens show them. Changes show right away and
 * save one at a time, so that the server ends up with the last choice; one that fails loads again.
 */
internal class AccountSettings(
    private val api: MattermostApi,
    private val session: Session,
    private val me: Person,
    private val scope: CoroutineScope,
    // Deals with a session that has ended; true if that is what the error says.
    private val expired: (Throwable) -> Boolean,
    private val notice: (String) -> Unit,
    private val channelMuted: (channelId: String, muted: Boolean) -> Unit,
    private val directoryChanged: () -> Unit,
) {
    var account: Account? by mutableStateOf(null)
        private set
    var preferences: NotifyPreferences? by mutableStateOf(null)
        private set
    // The settings of one channel, by its id.
    var channel: Pair<String, ChannelNotifyPreferences>? by mutableStateOf(null)
        private set
    var error: String? by mutableStateOf(null)
        private set
    private val saving = Mutex()
    // Counts the changes made, so that what was asked for before one doesn't show over it.
    private var changes = 0

    val userId: String get() = me.id

    /** Quietly: the channel list asks for this too, and works without it. */
    fun load() {
        val asked = changes
        scope.launch {
            saving.withLock { io { api.account(session) } }
                .onSuccess { if (changes == asked) account = it }
                .onFailure { expired(it) }
        }
    }

    fun setStatus(status: String, dndUntil: Long = 0) {
        val current = account ?: return
        account = current.copy(status = status, dndUntil = dndUntil)
        save("Couldn’t change your status. Try again.", ::load) { api.setStatus(session, me.id, status, dndUntil) }
    }

    fun setCustomStatus(emoji: String, text: String, duration: StatusDuration) {
        val current = account ?: return
        val status = OwnStatus(emoji.ifBlank { "speech_balloon" }, text.trim(),
            duration.expires(System.currentTimeMillis()), duration.key)
        account = current.copy(custom = status,
            recent = listOf(status) + current.recent.filter { it.text != status.text }.take(4))
        save("Couldn’t set your status. Try again.", ::load) { api.setCustomStatus(session, status) }
    }

    fun clearCustomStatus() {
        val current = account ?: return
        account = current.copy(custom = null)
        save("Couldn’t clear your status. Try again.", ::load) { api.clearCustomStatus(session) }
    }

    fun saveProfile(nickname: String, position: String) {
        val current = account ?: return
        if (nickname.trim() == current.nickname && position.trim() == current.position) return
        account = current.copy(nickname = nickname.trim(), position = position.trim())
        save("Couldn’t save your profile. Try again.", ::load, done = directoryChanged) {
            api.saveProfile(session, me.id, nickname.trim(), position.trim())
        }
    }

    fun loadPreferences() {
        error = null
        val asked = changes
        scope.launch {
            saving.withLock { io { api.notifyPreferences(session) } }
                .onSuccess { if (changes == asked) preferences = it }
                .onFailure { if (!expired(it)) error = "Couldn’t load your notification settings." }
        }
    }

    fun change(changed: NotifyPreferences) {
        if (changed == preferences) return
        preferences = changed
        save("Couldn’t save your notification settings. Try again.", ::loadPreferences) {
            api.saveNotifyPreferences(session, preferences ?: changed)
        }
    }

    fun loadChannel(target: Channel) {
        error = null
        if (channel?.first != target.id) channel = null
        val asked = changes
        scope.launch {
            saving.withLock {
                io { ChannelNotifyPreferences(api.notifyPreferences(session), api.channelNotify(session, target.id)) }
            }.onSuccess { if (changes == asked) channel = target.id to it }
                .onFailure { if (!expired(it)) error = "Couldn’t load this channel’s notification settings." }
        }
    }

    fun changeChannel(target: Channel, vararg changes: Pair<String, String>) {
        val (id, current) = channel ?: return
        if (id != target.id) return
        val changed = current.copy(props = current.props + changes)
        channel = id to changed
        if (changed.muted != current.muted) channelMuted(id, changed.muted)
        save("Couldn’t save this channel’s notification settings. Try again.", {
            loadChannel(target)
            directoryChanged()
        }, done = { if (current.muted && !changed.muted) directoryChanged() }) { // whether it has unread messages
            api.setChannelNotify(session, me, target, changes.toMap())
        }
    }

    private fun save(failure: String, reload: () -> Unit, done: () -> Unit = {}, request: () -> Unit) {
        changes++
        scope.launch {
            saving.withLock { io { request() } }
                .onSuccess { done() }
                .onFailure {
                    if (expired(it)) return@onFailure
                    notice(failure)
                    reload()
                }
        }
    }
}

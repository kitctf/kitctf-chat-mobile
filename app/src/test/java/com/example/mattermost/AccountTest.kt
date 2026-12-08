package com.example.mattermost

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountTest {
    private val berlin = TimeZone.getTimeZone("Europe/Berlin")

    // Tuesday, 8 December 2026, 15:00 in Berlin.
    private val now = parseIsoTime("2026-12-08T14:00:00Z")

    private fun end(duration: StatusDuration) = isoTime(duration.expires(now, berlin))

    @Test
    fun statusDurationsEndWhenTheySay() {
        assertEquals(0L, StatusDuration.Never.expires(now, berlin))
        assertEquals("2026-12-08T14:30:00Z", end(StatusDuration.HalfHour))
        assertEquals("2026-12-08T18:00:00Z", end(StatusDuration.FourHours))
        assertEquals("2026-12-08T22:59:59Z", end(StatusDuration.Today))
        assertEquals("2026-12-13T22:59:59Z", end(StatusDuration.Week))
        val sunday = parseIsoTime("2026-12-13T10:00:00Z")
        assertEquals("2026-12-13T22:59:59Z", isoTime(StatusDuration.Week.expires(sunday, berlin)))
        assertEquals("2026-12-09T08:00:00Z", isoTime(tomorrowMorning(now, berlin)))
    }

    @Test
    fun noEndIsZero() {
        assertEquals(0L, parseIsoTime("0001-01-01T00:00:00Z"))
        assertEquals(0L, parseIsoTime(""))
    }

    private val preferences = NotifyPreferences("id", "ada", "Ada", mapOf("mention_keys" to "ada,@ada, pwn ,heap"))

    @Test
    fun mentionKeysSplitIntoUsernameAndKeywords() {
        assertTrue(preferences.bareUsernameMentions)
        assertEquals("pwn, heap", preferences.keywords)
        val changed = preferences.withMentionKeys("pwn, heap, rop, pwn", bareUsername = false)
        assertEquals("pwn,heap,rop", changed.props["mention_keys"])
        assertFalse(changed.bareUsernameMentions)
    }

    @Test
    fun unsetNotificationSettingsReadAsTheServersDefaults() {
        val unset = NotifyPreferences("id", "ada", "", emptyMap())
        assertEquals("mention", unset.push)
        assertTrue(unset.threadReplies)
        assertTrue(unset.channelMentions)
        assertFalse(unset.firstNameMentions)
        assertFalse(ChannelNotifyPreferences(unset, emptyMap()).ignoresChannelMentions)
        assertTrue(ChannelNotifyPreferences(unset.with("channel", "false"), emptyMap()).ignoresChannelMentions)
    }
}

package com.example.mattermost

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A status the user set for themselves; [expires] is when it clears itself, or 0 if it stays. */
internal data class OwnStatus(val emoji: String, val text: String, val expires: Long = 0, val duration: String = "")

/** The signed-in user: what they can change about themselves, and what their KITCTF account says. */
internal data class Account(
    val id: String,
    val username: String,
    val fullName: String,
    val email: String,
    val nickname: String,
    val position: String,
    /** online, away, dnd or offline. */
    val status: String,
    /** When Do not disturb ends, or 0 if it stays or isn't on. */
    val dndUntil: Long,
    val custom: OwnStatus?,
    val recent: List<OwnStatus>,
    // What the server is set up to do with a nickname and a custom status.
    val nicknameShown: Boolean,
    val customOffered: Boolean,
) {
    fun doNotDisturb(now: Long) = status == "dnd" && (dndUntil == 0L || dndUntil > now)
    fun customAt(now: Long) = custom?.takeIf { it.expires == 0L || it.expires > now }
}

/** How long a custom status stays, by the server's names for it. */
internal enum class StatusDuration(val key: String, val label: String) {
    Never("", "Don’t clear"),
    HalfHour("thirty_minutes", "30 min"),
    Hour("one_hour", "1 hour"),
    FourHours("four_hours", "4 hours"),
    Today("today", "Today"),
    Week("this_week", "This week");

    /** When a status set at [now] ends, or 0 if it doesn't. */
    fun expires(now: Long, zone: TimeZone = TimeZone.getDefault()): Long = when (this) {
        Never -> 0
        HalfHour -> now + 30 * MINUTE
        Hour -> now + 60 * MINUTE
        FourHours -> now + 240 * MINUTE
        Today -> endOfDay(now, zone, daysAhead = 0)
        // Weeks end on Sunday.
        Week -> endOfDay(now, zone, daysAhead = (8 - day(now, zone).get(Calendar.DAY_OF_WEEK)) % 7)
    }
}

private const val MINUTE = 60_000L

private fun day(now: Long, zone: TimeZone) = Calendar.getInstance(zone, Locale.ROOT).apply { timeInMillis = now }

private fun endOfDay(now: Long, zone: TimeZone, daysAhead: Int): Long = day(now, zone).apply {
    add(Calendar.DAY_OF_MONTH, daysAhead)
    set(Calendar.HOUR_OF_DAY, 23)
    set(Calendar.MINUTE, 59)
    set(Calendar.SECOND, 59)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Nine in the morning of the day after [now]. */
internal fun tomorrowMorning(now: Long, zone: TimeZone = TimeZone.getDefault()): Long = day(now, zone).apply {
    add(Calendar.DAY_OF_MONTH, 1)
    set(Calendar.HOUR_OF_DAY, 9)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun isoFormat() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
    timeZone = TimeZone.getTimeZone("UTC")
}

internal fun isoTime(time: Long): String = isoFormat().format(Date(time)) + "Z"

/** The time of an ISO date in UTC as Mattermost writes them, or 0 for none or its "year 1". */
internal fun parseIsoTime(text: String): Long =
    if (text.length < 19 || text.startsWith("0001")) 0
    else runCatching { isoFormat().parse(text.take(19))?.time }.getOrNull() ?: 0

/** "18:00" for later today, else with the weekday in front. */
internal fun untilLabel(time: Long, now: Long, clock24: Boolean, zone: TimeZone = TimeZone.getDefault()): String {
    val sameDay = day(time, zone).get(Calendar.DAY_OF_YEAR) == day(now, zone).get(Calendar.DAY_OF_YEAR)
    val clock = clockTime(time, zone, clock24)
    return if (sameDay) clock
    else SimpleDateFormat("EEE", Locale.getDefault()).apply { timeZone = zone }.format(Date(time)) + " " + clock
}

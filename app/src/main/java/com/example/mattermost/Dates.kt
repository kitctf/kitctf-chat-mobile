package com.example.mattermost

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun calendar(time: Long, zone: TimeZone): Calendar = Calendar.getInstance(zone).apply { timeInMillis = time }

/** The number of calendar days from [from] to [to] in [zone]: 0 on the same day, 1 if [to] is the next day. */
internal fun daysBetween(from: Long, to: Long, zone: TimeZone = TimeZone.getDefault()): Int {
    fun dayNumber(time: Long): Long {
        val day = calendar(time, zone)
        // Noon in UTC on the same date, so that daylight saving changes don't shift the count.
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH), 12, 0)
        }
        return utc.timeInMillis / 86_400_000L
    }
    return (dayNumber(to) - dayNumber(from)).toInt()
}

internal fun sameDay(first: Long, second: Long, zone: TimeZone = TimeZone.getDefault()): Boolean =
    daysBetween(first, second, zone) == 0

/** The label for the day divider above messages sent at [time]: "Today", "Monday" or "March 3, 2025". */
internal fun dayLabel(
    time: Long,
    now: Long = System.currentTimeMillis(),
    zone: TimeZone = TimeZone.getDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    val days = daysBetween(time, now, zone)
    fun format(pattern: String) = SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date(time))
    return when {
        days == 0 -> "Today"
        days == 1 -> "Yesterday"
        days in 2..6 -> format("EEEE")
        calendar(time, zone).get(Calendar.YEAR) == calendar(now, zone).get(Calendar.YEAR) -> format("EEEE, MMMM d")
        else -> format("MMMM d, yyyy")
    }
}

/** When a conversation was last active, for the channel list: "16:39" today, then "Yesterday", "Mon", "Dec 5". */
internal fun activityLabel(
    time: Long,
    now: Long = System.currentTimeMillis(),
    is24Hour: Boolean = true,
    zone: TimeZone = TimeZone.getDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    val days = daysBetween(time, now, zone)
    fun format(pattern: String) = SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date(time))
    return when {
        days <= 0 -> format(if (is24Hour) "HH:mm" else "h:mm a")
        days == 1 -> "Yesterday"
        days in 2..6 -> format("EEE")
        calendar(time, zone).get(Calendar.YEAR) == calendar(now, zone).get(Calendar.YEAR) -> format("MMM d")
        else -> format("MMM d, yyyy")
    }
}

/** The time at [time] in [zone], as the phone shows times: "16:39" or "4:39 PM". */
internal fun clockTime(time: Long, zone: TimeZone, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    SimpleDateFormat(if (is24Hour) "HH:mm" else "h:mm a", locale).apply { timeZone = zone }.format(Date(time))

/** How far [zone]'s clocks are from [own]'s at [time]: "Same time as you", "2 h ahead of you", "5 h 30 min behind you". */
internal fun offsetLabel(time: Long, zone: TimeZone, own: TimeZone = TimeZone.getDefault()): String {
    val minutes = (zone.getOffset(time) - own.getOffset(time)) / 60_000
    if (minutes == 0) return "Same time as you"
    val size = kotlin.math.abs(minutes)
    val amount = listOfNotNull(
        (size / 60).takeIf { it > 0 }?.let { "$it h" },
        (size % 60).takeIf { it > 0 }?.let { "$it min" },
    ).joinToString(" ")
    return "$amount ${if (minutes > 0) "ahead of" else "behind"} you"
}

package com.example.mattermost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class DatesTest {
    private val berlin = TimeZone.getTimeZone("Europe/Berlin")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        Calendar.getInstance(berlin).apply {
            clear()
            set(year, month - 1, day, hour, minute)
        }.timeInMillis

    private fun label(time: Long, now: Long) = dayLabel(time, now, berlin, Locale.US)

    @Test
    fun labelsRecentDaysByName() {
        val now = at(2026, 12, 5, 9)
        assertEquals("Today", label(at(2026, 12, 5, 0, 1), now))
        assertEquals("Yesterday", label(at(2026, 12, 4, 23, 59), now))
        assertEquals("Monday", label(at(2026, 11, 30), now))
        assertEquals("Sunday", label(at(2026, 11, 29), now))
        assertEquals("Saturday, November 28", label(at(2026, 11, 28), now))
        assertEquals("December 31, 2025", label(at(2025, 12, 31), now))
    }

    @Test
    fun countsCalendarDaysAcrossDaylightSavingChanges() {
        // Clocks go back on October 25, 2026 in Berlin.
        assertEquals(1, daysBetween(at(2026, 10, 24, 23, 30), at(2026, 10, 25, 23, 30), berlin))
        assertEquals(2, daysBetween(at(2026, 3, 28, 0, 30), at(2026, 3, 30, 0, 30), berlin))
        assertTrue(sameDay(at(2026, 12, 5, 0, 0), at(2026, 12, 5, 23, 59), berlin))
        assertFalse(sameDay(at(2026, 12, 5, 23, 59), at(2026, 12, 6, 0, 0), berlin))
    }

    @Test
    fun labelsActivityByTimeThenDay() {
        val now = at(2026, 12, 5, 18)
        fun activity(time: Long, is24Hour: Boolean = true) = activityLabel(time, now, is24Hour, berlin, Locale.US)
        assertEquals("16:39", activity(at(2026, 12, 5, 16, 39)))
        assertEquals("4:39 PM", activity(at(2026, 12, 5, 16, 39), is24Hour = false))
        assertEquals("Yesterday", activity(at(2026, 12, 4, 8)))
        assertEquals("Mon", activity(at(2026, 11, 30)))
        assertEquals("Nov 28", activity(at(2026, 11, 28)))
        assertEquals("Dec 31, 2025", activity(at(2025, 12, 31)))
    }
}

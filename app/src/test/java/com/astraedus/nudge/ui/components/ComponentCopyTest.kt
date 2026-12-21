package com.astraedus.nudge.ui.components

import com.astraedus.nudge.R
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The English of the shared components' resources, pinned where the wording matters: the Google
 * Play prominent-disclosure text must never drift, and the day names and compact durations are
 * built from several resources that must read as before.
 */
class ComponentCopyTest {

    @Test
    fun `the accessibility disclosure keeps its Play policy wording`() {
        assertEquals(
            "Nudge uses Android's Accessibility Service to detect which app is currently open on your screen.",
            EnglishStrings.strings["component_a11y_disclosure_detect"]
        )
        assertEquals(
            "This lets Nudge show breathing exercises, delays, or blocks when you open apps you've chosen to limit.",
            EnglishStrings.strings["component_a11y_disclosure_purpose"]
        )
        assertEquals(
            "Nudge only reads the name of the app in the foreground. It does not read your messages, " +
                "keystrokes, passwords, or screen content.",
            EnglishStrings.strings["component_a11y_disclosure_reads"]
        )
        assertEquals(
            "All data stays on your device. Nudge has no internet permission and cannot send data anywhere.",
            EnglishStrings.strings["component_a11y_disclosure_local"]
        )
        assertEquals("How Nudge Works", EnglishStrings.strings["component_a11y_disclosure_title"])
    }

    @Test
    fun `the week reads Monday to Sunday with one-letter chips`() {
        val days = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
        assertEquals(
            listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"),
            days.map { EnglishStrings.strings["component_day_$it"] }
        )
        assertEquals(
            listOf("M", "T", "W", "T", "F", "S", "S"),
            days.map { EnglishStrings.strings["component_day_${it}_chip"] }
        )
    }

    @Test
    fun `compact durations and custom-time copy read as before`() {
        assertEquals("15m", EnglishStrings.string(R.string.duration_compact_minutes, 15))
        assertEquals("1h", EnglishStrings.string(R.string.duration_compact_hours, 1))
        assertEquals("1h 30m", EnglishStrings.string(R.string.duration_compact_hours_minutes, 1, 30))
        assertEquals("5s", EnglishStrings.string(R.string.duration_compact_seconds, 5))
        assertEquals("1 h", EnglishStrings.string(R.string.component_when_hours_chip, 1))
        assertEquals("15 min", EnglishStrings.string(R.string.duration_min, 15))
        assertEquals("Value (minutes)", EnglishStrings.string(R.string.component_custom_time_value_label, "minutes"))
        assertEquals(
            "Enter a number between 5 and 240",
            EnglishStrings.string(R.string.component_custom_time_range_error, 5, 240)
        )
        assertEquals(
            "Enter 1-1440 minutes, or leave blank for off",
            EnglishStrings.string(R.string.component_minutes_invalid, 1440)
        )
        assertEquals(
            "New day starts at 4:00 AM",
            EnglishStrings.string(R.string.component_when_new_day_starts_at_time, "4:00 AM")
        )
    }
}

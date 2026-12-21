package com.astraedus.nudge.domain.autokick

import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UseReminderTest {

    private fun duration(minutes: Int) = EnglishStrings.resolve(UseReminder.formatDuration(minutes))

    @Test
    fun `the title names the app and the configured minutes`() {
        assertEquals(
            "You've been on Instagram for 20 min",
            EnglishStrings.resolve(UseReminder("Instagram", 20).title)
        )
    }

    @Test
    fun `the body is the gentle question`() {
        assertEquals(
            "Just a heads-up. Still what you came here for?",
            EnglishStrings.resolve(UseReminder("YouTube", 5).body)
        )
    }

    @Test
    fun `durations of an hour or more read as hours`() {
        assertEquals("1 min", duration(1))
        assertEquals("59 min", duration(59))
        assertEquals("1 hr", duration(60))
        assertEquals("1 hr 30 min", duration(90))
        assertEquals("2 hr", duration(120))
        assertEquals("24 hr", duration(1440))
    }

    @Test
    fun `a nonsense duration never renders zero`() {
        assertEquals("1 min", duration(0))
        assertEquals("1 min", duration(-3))
    }

    @Test
    fun `the title carries the hours form too`() {
        assertEquals(
            "You've been on TikTok for 1 hr 30 min",
            EnglishStrings.resolve(UseReminder("TikTok", 90).title)
        )
    }

    @Test
    fun `the copy never scolds`() {
        // Nudge's voice (NudgeMessages): a fact the user asked for, then one open question.
        val banned = listOf("wasted", "too long", "again", "addict", "should", "!")
        for (minutes in listOf(1, 20, 60, 90, 1440)) {
            val reminder = UseReminder("TikTok", minutes)
            val text = (EnglishStrings.resolve(reminder.title) + " " + EnglishStrings.resolve(reminder.body))
                .lowercase()
            for (word in banned) assertFalse("'$word' in: $text", word in text)
        }
    }
}

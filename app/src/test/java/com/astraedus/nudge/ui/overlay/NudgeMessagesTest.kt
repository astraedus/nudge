package com.astraedus.nudge.ui.overlay

import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NudgeMessagesTest {

    private val defaults = listOf("Default A", "Default B")

    @Test
    fun `message lists are non-empty`() {
        assertFalse(NudgeMessages.delayTitleIds.isEmpty())
        assertFalse(NudgeMessages.delaySubtitleIds.isEmpty())
        assertFalse(NudgeMessages.hardBlockMessageIds.isEmpty())
    }

    @Test
    fun `every default message resolves to its English`() {
        assertEquals(
            listOf(
                "Take a moment to think...",
                "Pause and reflect",
                "Is this intentional?",
                "Before you scroll...",
                "A moment of awareness"
            ),
            NudgeMessages.delayTitleIds.map { EnglishStrings.string(it) }
        )
        assertEquals(
            listOf(
                "Do you really need to open this app right now?",
                "What were you about to do instead?",
                "Will this bring you closer to your goals?",
                "You chose to add friction here for a reason.",
                "This is your future self thanking you."
            ),
            NudgeMessages.delaySubtitleIds.map { EnglishStrings.string(it) }
        )
        assertEquals(
            listOf(
                "You've blocked access to this app",
                "This app is off-limits right now",
                "Your future self will thank you",
                "Time to do something else",
                "You set this boundary for a reason"
            ),
            NudgeMessages.hardBlockMessageIds.map { EnglishStrings.string(it) }
        )
        NudgeMessages.allMessageIds.forEach { assertTrue(EnglishStrings.string(it).isNotBlank()) }
    }

    @Test
    fun `getRandomId returns a valid message id`() {
        repeat(20) {
            assertTrue(NudgeMessages.getRandomId() in NudgeMessages.allMessageIds)
        }
    }

    @Test
    fun `resolvePool falls back to defaults when custom is null`() {
        assertEquals(defaults, NudgeMessages.resolvePool(null, defaults))
    }

    @Test
    fun `resolvePool falls back to defaults when custom is empty string`() {
        assertEquals(defaults, NudgeMessages.resolvePool("", defaults))
    }

    @Test
    fun `resolvePool falls back to defaults when custom is blank`() {
        assertEquals(defaults, NudgeMessages.resolvePool("   ", defaults))
    }

    @Test
    fun `resolvePool falls back to defaults when custom is only newlines and whitespace`() {
        assertEquals(defaults, NudgeMessages.resolvePool("\n  \n\t\n", defaults))
    }

    @Test
    fun `resolvePool parses multiline custom text into trimmed lines`() {
        val custom = "First message\nSecond message\nThird message"
        assertEquals(
            listOf("First message", "Second message", "Third message"),
            NudgeMessages.resolvePool(custom, defaults)
        )
    }

    @Test
    fun `resolvePool handles a single line`() {
        assertEquals(listOf("Only one"), NudgeMessages.resolvePool("Only one", defaults))
    }

    @Test
    fun `resolvePool trims surrounding whitespace on each line`() {
        val custom = "  leading\ntrailing  \n  both  "
        assertEquals(
            listOf("leading", "trailing", "both"),
            NudgeMessages.resolvePool(custom, defaults)
        )
    }

    @Test
    fun `resolvePool drops blank lines mixed among real ones`() {
        val custom = "First\n\n   \nSecond\n\t\nThird\n"
        assertEquals(
            listOf("First", "Second", "Third"),
            NudgeMessages.resolvePool(custom, defaults)
        )
    }
}

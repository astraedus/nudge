package com.astraedus.nudge.ui.screens.settings

import com.astraedus.nudge.NudgeIdentity
import com.astraedus.nudge.R
import com.astraedus.nudge.testing.EnglishStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Layer L1 (pure JVM). #114: the Grayscale guide printed `com.astraedus.nudge` (the class
 * namespace) as the package, so `adb shell pm grant` failed on every device. The expected value is
 * derived from the real applicationId, never typed.
 */
class GrayscaleAdbCommandTest {

    @Test
    fun `command grants to the real applicationId`() {
        assertEquals(
            "adb shell pm grant ${NudgeIdentity.APPLICATION_ID} android.permission.WRITE_SECURE_SETTINGS",
            grayscaleAdbCommand(NudgeIdentity.APPLICATION_ID)
        )
    }

    @Test
    fun `command never names the class namespace as the package`() {
        val words = grayscaleAdbCommand(NudgeIdentity.APPLICATION_ID).split(' ')
        assertTrue(NudgeIdentity.APPLICATION_ID in words)
        assertFalse(NudgeIdentity.CLASS_NAMESPACE in words)
    }

    /** The guide's steps quote Android's own Settings labels; the escaping must keep the quotes. */
    @Test
    fun `the setup steps keep their quotes, arrows and apostrophes`() {
        assertEquals(
            "Go to Settings > About Phone > tap \"Build number\" 7 times to enable Developer Options",
            EnglishStrings.string(R.string.settings_grayscale_wireless_step_1)
        )
        assertEquals(
            "Install ADB on your computer (search \"install adb\" for your OS)",
            EnglishStrings.string(R.string.settings_grayscale_computer_step_1)
        )
        assertEquals(
            "That's it! One-time setup. Grayscale will work automatically after this.",
            EnglishStrings.string(R.string.settings_grayscale_done)
        )
        assertEquals("3.", EnglishStrings.string(R.string.settings_grayscale_step_number, 3))
    }
}

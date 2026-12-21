package com.astraedus.nudge.ui.screens.onboarding

import com.astraedus.nudge.R
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L4 (data gate) for the first-run setup pages' words, now that they live in `res/values/strings.xml`.
 *
 * Two things depend on them being exactly these words:
 * - Google Play reviews this screen as the permission disclosure (`docs/play-store.md`; the app
 *   has been rejected on it before). The English below is what was reviewed and approved; a
 *   rewording is a policy change, never a refactor side effect.
 * - The setup walks (`scripts/emulator-smoke.sh`, `.maestro/nudge-setup.yaml`) find the pages
 *   by text: they wait for "Permissions" and "You're all set" and tap "Get Started".
 */
class OnboardingCopyTest {

    private fun en(id: Int): String = EnglishStrings.string(id)

    private val dash = Char(0x2014)

    @Test
    fun `the permission disclosures read exactly as Play reviewed them`() {
        assertEquals(
            "Nudge needs these permissions to work. No data is ever sent anywhere $dash the app has no internet permission.",
            en(R.string.onboarding_permissions_intro)
        )
        assertEquals("Accessibility Service", en(R.string.onboarding_permission_accessibility_title))
        assertEquals(
            "Detects which app is in the foreground so Nudge can trigger your block rules. Also identifies " +
                "in-app screens (like YouTube Shorts or Instagram Reels) by checking navigation elements. " +
                "Does not read your messages, keystrokes, or screen content.",
            en(R.string.onboarding_permission_accessibility_body)
        )
        assertEquals("Display Over Other Apps", en(R.string.onboarding_permission_overlay_title))
        assertEquals(
            "Shows the delay countdown or breathing exercise overlay on top of blocked apps $dash this is how " +
                "Nudge presents the pause before opening. Granting it also helps Nudge restart its own " +
                "protection if Android stops it in the background. Either way, opening Nudge yourself always " +
                "brings blocking back if it's stopped.",
            en(R.string.onboarding_permission_overlay_body)
        )
        assertEquals("Usage Stats Access", en(R.string.onboarding_permission_usage_title))
        assertEquals(
            "Tracks how long you use each app per day to enforce daily time budgets. Usage data is stored " +
                "locally on your device only.",
            en(R.string.onboarding_permission_usage_body)
        )
        assertEquals("Grant Permission", en(R.string.onboarding_grant_permission))
    }

    @Test
    fun `the welcome and ready pages keep their words`() {
        assertEquals("Nudge", en(R.string.app_name_short))
        assertEquals("Mindful app usage through gentle friction", en(R.string.onboarding_welcome_tagline))
        assertEquals(
            "Take back control of your screen time with breathing exercises, delays, and daily limits.",
            en(R.string.onboarding_welcome_body)
        )
        assertEquals("Add apps to start building healthier habits", en(R.string.onboarding_ready_body))
    }

    @Test
    fun `the setup walks find the setup pages by their English`() {
        val waits = listOf(en(R.string.onboarding_permissions_title), en(R.string.onboarding_ready_title))
        val tap = en(R.string.onboarding_get_started)
        assertEquals(listOf("Permissions", "You're all set"), waits)
        assertEquals("Get Started", tap)
        listOf("scripts/emulator-smoke.sh", ".maestro/nudge-setup.yaml").forEach { path ->
            val script = SourceScan.rootFile(path).readText()
            (waits + tap).forEach { text ->
                assertTrue("$path finds a setup page by \"$text\"; rename both or neither", script.contains("\"$text\""))
            }
        }
    }
}

package com.astraedus.nudge.data.preferences

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level guard for how an imported backup's settings are WRITTEN.
 *
 * `NudgePreferences` is not JVM-testable (Android `Context`, a DataStore delegate), and the two
 * invariants that matter here are not values a unit test could inspect — they are the SHAPE of the
 * write:
 *
 * 1. **All-or-nothing.** Every carried key goes inside ONE `dataStore.edit { }` block, which
 *    DataStore commits as a single transaction. Split across two `edit` calls, a restore could land
 *    `strictModeEnabled = false` without the challenge length that came with it — a protection
 *    state the user's backup never described. This is the same discipline the history restore has
 *    (one `insertAll`, pinned by `UsageRepositoryInsertEventsTest`).
 * 2. **A null field is SKIPPED, never written.** Absent is the format's word for "this file does not
 *    carry that setting", so the importing device must keep its own value. Writing a null through as
 *    a default would silently blank settings a partial or older backup simply said nothing about.
 *
 * Following the precedent of `BlockOverlayWalkAwayContractTest` and `ContentFilterAssetTest`: where
 * behaviour cannot be exercised, test the thing that actually goes wrong.
 */
class ImportedSettingsWriteContractTest {

    private val source: String by lazy {
        SourceScan.kotlinFile("com/astraedus/nudge/data/preferences/NudgePreferences.kt").readText()
    }

    /** The body of `applyImportedSettings`, from its signature to the end of the file. */
    private val applyBody: String by lazy {
        val start = source.indexOf("suspend fun applyImportedSettings(")
        assertTrue("applyImportedSettings must exist", start >= 0)
        source.substring(start)
    }

    @Test
    fun `imported settings are written in a single transaction`() {
        assertEquals(
            "every carried key must be written inside ONE dataStore.edit block",
            1,
            Regex("""dataStore\.edit""").findAll(applyBody).count()
        )
    }

    /**
     * The eighteen settings a backup carries. Each must be written through a null-guard, so a file
     * that does not carry it leaves this device's value alone.
     */
    @Test
    fun `every carried setting is written only when the file actually carries it`() {
        val carried = listOf(
            "contentFilterEnabled" to "CONTENT_FILTER_ENABLED",
            "contentFilterMode" to "CONTENT_FILTER_MODE",
            "contentFilterStrictKeywords" to "CONTENT_FILTER_STRICT_KEYWORDS",
            "contentFilterAllowlist" to "CONTENT_FILTER_ALLOWLIST",
            "contentFilterBlocklist" to "CONTENT_FILTER_BLOCKLIST",
            "strictModeEnabled" to "STRICT_MODE_ENABLED",
            "strictModeChallengeLength" to "STRICT_MODE_CHALLENGE_LENGTH",
            "emergencyPassEnabled" to "EMERGENCY_PASS_ENABLED",
            "bounceCheckInEnabled" to "BOUNCE_CHECK_IN_ENABLED",
            "cameraOnBlockScreens" to "CAMERA_ON_BLOCK_SCREENS",
            "askBeforeOpening" to "ASK_BEFORE_OPENING",
            "phoneNudgeEnabled" to "PHONE_NUDGE_ENABLED",
            "phoneNudgeThresholdMinutes" to "PHONE_NUDGE_THRESHOLD_MINUTES",
            "phoneNudgePauseSeconds" to "PHONE_NUDGE_PAUSE_SECONDS",
            "dayStartMinute" to "DAY_START_MINUTE",
            "customDelayTitles" to "CUSTOM_DELAY_TITLES",
            "customDelaySubtitles" to "CUSTOM_DELAY_SUBTITLES",
            "customHardBlockMessages" to "CUSTOM_HARD_BLOCK_MESSAGES"
        )

        carried.forEach { (field, key) ->
            assertTrue(
                "$field must be written under a null guard, not unconditionally",
                applyBody.contains("settings.$field?.let")
            )
            assertTrue("$field must write Keys.$key", applyBody.contains("Keys.$key"))
        }
    }

    /**
     * Device-local state must never be written by an import. These four describe THIS phone, not the
     * user's configuration: restoring onboarding would skip the accessibility-permission
     * walkthrough on a device that has granted nothing, and restoring the emergency-pass ledger
     * would either hand out a fresh daily pass or spend one that was never used.
     *
     * `GLOBAL_ENABLED` is on this list too, deliberately: a fresh install already defaults to
     * enabled, so carrying `true` restores nothing while carrying `false` silently switches the
     * whole blocker off. The only behaviour it could add is a file that disables protection.
     */
    @Test
    fun `device-local state is never written by an import`() {
        listOf(
            "ONBOARDING_COMPLETE",
            "EMERGENCY_PASS_USAGE",
            "PIP_ESCAPE_PROMPTED",
            "DEBUG_LOGGING_ENABLED",
            "GLOBAL_ENABLED",
            // Nuke Mode: an import is the one write path that bypasses every screen, so it must
            // never be able to end Nuke, swap its key or change its list (docs/architecture/nuke-mode.md).
            "NUKE_ACTIVE",
            "NUKE_PACKAGES",
            "NUKE_KEY_HASH",
            "NUKE_KEY_KIND",
            "NUKE_INTRO_SEEN",
            // Profiles (#183) and the timer (#184) are this phone's too: a timer restored from a
            // file would be a timer this phone never started, and profiles are presets of THIS
            // phone's apps.
            "NUKE_PROFILES",
            "NUKE_TIMER_DURATION_MS",
            "NUKE_TIMER_CONSUMED_MS",
            "NUKE_TIMER_BOOT_COUNT",
            "NUKE_TIMER_SEGMENT_START_MS",
            "NUKE_TIMER_CHOICE_MINUTES",
            // Which "What's new" notes THIS install has seen. Restored, it would hide the note on
            // a phone that never showed it, or bring it back on one that did.
            "WHATS_NEW_SEEN_VERSION"
        ).forEach { key ->
            assertTrue(
                "$key must not be restorable from a backup file",
                !applyBody.contains("Keys.$key")
            )
        }
    }

    /**
     * The export side of the same list: what a file carries and what an import writes must stay the
     * same set, or a setting silently becomes one-way.
     */
    @Test
    fun `the exported settings are exactly the ones an import can write`() {
        val exportStart = source.indexOf("suspend fun exportableSettings()")
        assertTrue("exportableSettings must exist", exportStart >= 0)
        val exportBody = source.substring(exportStart, source.indexOf("suspend fun applyImportedSettings("))

        listOf(
            "contentFilterEnabled",
            "contentFilterMode",
            "contentFilterStrictKeywords",
            "contentFilterAllowlist",
            "contentFilterBlocklist",
            "strictModeEnabled",
            "strictModeChallengeLength",
            "emergencyPassEnabled",
            "bounceCheckInEnabled",
            "cameraOnBlockScreens",
            "askBeforeOpening",
            "phoneNudgeEnabled",
            "phoneNudgeThresholdMinutes",
            "phoneNudgePauseSeconds",
            "dayStartMinute",
            "customDelayTitles",
            "customDelaySubtitles",
            "customHardBlockMessages"
        ).forEach { field ->
            assertTrue("$field must be exported as well as importable", exportBody.contains("$field ="))
        }
        listOf("isGlobalEnabled", "isOnboardingComplete", "isDebugLoggingEnabled", "emergencyPassUsage")
            .forEach { flow ->
                assertTrue(
                    "$flow is device-local and must not be exported",
                    !exportBody.contains("$flow.first()")
                )
            }
    }
}

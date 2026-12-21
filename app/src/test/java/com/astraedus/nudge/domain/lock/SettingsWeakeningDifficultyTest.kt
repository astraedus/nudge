package com.astraedus.nudge.domain.lock

import com.astraedus.nudge.data.export.ExportedSettings
import com.astraedus.nudge.domain.lock.StrictModeChallenge.LENGTH_EASY
import com.astraedus.nudge.domain.lock.StrictModeChallenge.LENGTH_HARD
import com.astraedus.nudge.domain.lock.StrictModeChallenge.LENGTH_MEDIUM
import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [#242](https://github.com/astraedus/nudge/issues/242): under Strict Mode the Settings chips let a
 * user drop the difficulty from Hard (48) to Easy (12) with no code, while a backup import making
 * the same change was already challenged. Two paths in one app disagreed about one action, so the
 * import gate protected nothing.
 *
 * Three layers, so the fix cannot pass while the screen stays unwired:
 *  1. the pure policy, every pair of difficulties both ways, Strict Mode on and off;
 *  2. parity with the import policy for every pair (the two can not drift apart again);
 *  3. a source contract on `SettingsScreen`: the only write of the difficulty is behind the policy.
 */
class SettingsWeakeningDifficultyTest {

    private val lengths = listOf(LENGTH_EASY, LENGTH_MEDIUM, LENGTH_HARD)

    @Test
    fun `lowering the difficulty under strict mode requires the unlock`() {
        assertTrue(SettingsWeakening.requiresDifficultyUnlock(LENGTH_HARD, LENGTH_EASY, strictModeEnabled = true))
        assertTrue(SettingsWeakening.requiresDifficultyUnlock(LENGTH_HARD, LENGTH_MEDIUM, strictModeEnabled = true))
        assertTrue(SettingsWeakening.requiresDifficultyUnlock(LENGTH_MEDIUM, LENGTH_EASY, strictModeEnabled = true))
    }

    @Test
    fun `raising the difficulty or picking the same one is free`() {
        assertFalse(SettingsWeakening.requiresDifficultyUnlock(LENGTH_EASY, LENGTH_HARD, strictModeEnabled = true))
        assertFalse(SettingsWeakening.requiresDifficultyUnlock(LENGTH_MEDIUM, LENGTH_HARD, strictModeEnabled = true))
        lengths.forEach { l ->
            assertFalse("re-selecting $l changes nothing", SettingsWeakening.requiresDifficultyUnlock(l, l, strictModeEnabled = true))
        }
    }

    @Test
    fun `with strict mode off nothing is gated in either direction`() {
        lengths.forEach { from ->
            lengths.forEach { to ->
                assertFalse("$from -> $to", SettingsWeakening.requiresDifficultyUnlock(from, to, strictModeEnabled = false))
            }
        }
    }

    @Test
    fun `the settings screen and the backup import agree on every difficulty change`() {
        lengths.forEach { from ->
            lengths.forEach { to ->
                val imported = ImportedSettingsWeakening.isWeakening(
                    current = ExportedSettings(strictModeChallengeLength = from),
                    incoming = ExportedSettings(strictModeChallengeLength = to)
                )
                assertEquals(
                    "$from -> $to: the Settings chips and the import must judge the same change the same way",
                    imported,
                    SettingsWeakening.requiresDifficultyUnlock(from, to, strictModeEnabled = true)
                )
            }
        }
    }

    @Test
    fun `the settings screen writes the difficulty only behind the strict mode policy`() {
        val source = SourceScan.kotlinFile("com/astraedus/nudge/ui/screens/settings/SettingsScreen.kt").readText()
        assertEquals(
            "SettingsScreen must write the difficulty in exactly one place (applyDifficulty), not per chip",
            1,
            Regex("""setStrictModeChallengeLength\(""").findAll(source).count()
        )
        val start = source.indexOf("fun applyDifficulty(")
        assertTrue("applyDifficulty must exist", start >= 0)
        val body = source.substring(start, source.indexOf("\n    }\n", start))
        assertTrue(
            "applyDifficulty must ask SettingsWeakening.requiresDifficultyUnlock before writing",
            body.contains("SettingsWeakening.requiresDifficultyUnlock(strictModeLength, length, strictModeEnabled)")
        )
        assertTrue("applyDifficulty must write through the challenge path", body.contains("requestUnlock("))
        assertEquals(
            "each of the three difficulty chips must go through applyDifficulty",
            3,
            Regex("""onSelect = \{ applyDifficulty\(it\) \}""").findAll(source).count()
        )
    }
}

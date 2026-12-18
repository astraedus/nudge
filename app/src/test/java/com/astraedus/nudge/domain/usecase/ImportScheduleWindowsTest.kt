package com.astraedus.nudge.domain.usecase

import com.astraedus.nudge.data.db.entity.BlockRule
import com.astraedus.nudge.data.export.RuleExporter
import com.astraedus.nudge.domain.packages.EssentialPackages
import com.astraedus.nudge.testing.FakeInstalledAppsRepository
import com.astraedus.nudge.testing.FakeNudgePreferences
import com.astraedus.nudge.testing.FakeRuleDatabase
import com.astraedus.nudge.testing.FakeUsageRepository
import com.astraedus.nudge.testing.aBlockRule
import com.astraedus.nudge.testing.anAppGroup
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * L4. A rule's extra days-and-times windows (#187) through a whole backup: the real [RuleExporter],
 * [ImportRulesUseCase] and repository over the shared [FakeRuleDatabase]. Imports store windows only
 * where an editor shows them (group and All apps rules on days-and-times), through the editor's
 * validation and cap; duplicates compare every window; the Strict gate is unchanged because an
 * import only ever adds rules.
 */
class ImportScheduleWindowsTest {

    private val db = FakeRuleDatabase()

    private fun useCase() = ImportRulesUseCase(
        db.repository,
        FakeUsageRepository(),
        FakeNudgePreferences(),
        RuleExporter(),
        FakeInstalledAppsRepository(),
        mockk<EssentialPackages> {
            coEvery { current() } returns emptySet()
            coEvery { browsers() } returns emptySet()
        }
    )

    private suspend fun import(json: String): ImportOutcome {
        val useCase = useCase()
        return useCase.execute(useCase.preview(json).result)
    }

    private fun file(vararg entries: String, extended: Boolean = false): String {
        val key = if (extended) "extendedRules" else "rules"
        return """{"version": 1, "groups": [{"name": "Social", "members": ["com.insta"]}],
            "$key": [${entries.joinToString(",")}]}"""
    }

    private val twoWindows = """"extraScheduleWindows": [{"scheduleDays": "6,7", "scheduleStartMinute": 600, "scheduleEndMinute": 720}]"""

    private fun groupEntry(schedule: String, extras: String = twoWindows) =
        """{"groupName": "Social", "mode": "HARD_BLOCK", $schedule, $extras}"""

    private val daysAndTimes = """"scheduleDays": "1,2,3,4,5", "scheduleStartMinute": 540, "scheduleEndMinute": 960"""

    @Test
    fun `a group rule and an All apps rule keep their extra windows`() = runTest {
        import(file(groupEntry(daysAndTimes)))
        import(file("""{"allApps": true, "mode": "HARD_BLOCK", $daysAndTimes, $twoWindows}""", extended = true))

        assertEquals(listOf("6,7|600|720", "6,7|600|720"), db.rules.map { it.extraScheduleWindows })
    }

    @Test
    fun `windows are dropped where no editor shows them, and the rule still imports`() = runTest {
        val outcome = import(
            file(
                """{"packageName": "com.yt", "mode": "DELAY", $daysAndTimes, $twoWindows}""",
                groupEntry(""""scheduleDays": "6"""", extras = twoWindows)
            )
        )
        assertEquals(2, outcome.importedCount)
        // A first-unlock rule rides in extendedRules; its "When" is the unlock, not a time.
        val firstUnlock = import(
            file(groupEntry(""""scheduleStartMinute": 540, "scheduleEndMinute": 600, "firstUnlockMinutes": 30"""), extended = true)
        )
        assertEquals(1, firstUnlock.importedCount)
        assertEquals(30, db.rules.last().firstUnlockMinutes)
        assertEquals(listOf<String?>(null, null, null), db.rules.map { it.extraScheduleWindows })
    }

    @Test
    fun `imported windows go through the editor's cap`() = runTest {
        val five = (0 until 5).joinToString(",") { """{"scheduleStartMinute": ${it * 60}, "scheduleEndMinute": ${it * 60 + 30}}""" }
        import(file(groupEntry(daysAndTimes, extras = """"extraScheduleWindows": [$five]""")))
        assertEquals("|0|30;|60|90;|120|150", db.rules.single().extraScheduleWindows)
    }

    @Test
    fun `a rule is a duplicate only when every window matches`() = runTest {
        val social = 7L
        db.seedGroup(anAppGroup("Social", id = social), "com.insta")
        db.seedRule(sameRule(social).copy(id = 1, extraScheduleWindows = "6,7|600|720"))

        assertEquals(1, import(file(groupEntry(daysAndTimes))).duplicateCount)
        val differentWindow = import(file(groupEntry(daysAndTimes, extras = twoWindows.replace("720", "780"))))
        assertEquals(1, differentWindow.importedCount)
        val oneWindow = import(file(groupEntry(daysAndTimes, extras = """"x": 0""")))
        assertEquals(1, oneWindow.importedCount)
        assertEquals(3, db.rules.size)
    }

    @Test
    fun `importing a rule with extra windows is never a Strict Mode weakening`() = runTest {
        val useCase = useCase()
        val preview = useCase.preview(file(groupEntry(daysAndTimes)))
        assertNull(preview.result.error)
        assertFalse(useCase.weakensProtection(preview.result))
    }

    private fun sameRule(groupId: Long): BlockRule = aBlockRule(
        groupId = groupId, mode = "HARD_BLOCK",
        scheduleDays = "1,2,3,4,5", scheduleStartMinute = 540, scheduleEndMinute = 960
    )
}

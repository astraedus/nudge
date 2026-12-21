package com.astraedus.nudge.ui.components.rule

import com.astraedus.nudge.R
import com.astraedus.nudge.data.db.entity.BlockRule
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.ScheduleWindow
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.aBlockRule
import com.astraedus.nudge.ui.screens.groups.GroupRuleForm
import com.astraedus.nudge.ui.screens.groups.toRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one summary format (spec 3.2), moved here from Active Rules with the helper.
 *
 * Contract change in groups PR 3: a schedule used to read as the bare word "Scheduled"; it now reads
 * as WHEN ("Mon–Fri 9:00–17:00"), and a rule that is active all the time adds nothing. The
 * schedule cases below were updated to that, not dropped.
 *
 * Second contract change, same PR (orchestrator review): a rule's schedule follows ITS mode with a
 * plain space ("Hard Block Sat, Sun"), and " · " only separates rules and limits. Joined by " · ",
 * Firefox's two rules read "Delay 30s · Hard Block · Sat, Sun": two modes and a schedule that
 * belongs to neither, as far as a reader could tell.
 */
class BuildSummaryTextTest {

    /** A rule on one app; each case copies in just the field it is about. */
    private val appRule = aBlockRule(packageName = "com.test")

    // The summary functions return a UiText; these read it as the English a person sees, so every
    // expectation below is still the exact wording.
    private fun summary(rules: List<BlockRule>) = EnglishStrings.resolve(RuleSummary.buildSummaryText(rules))

    private fun coveredBy(names: List<String>) = RuleSummary.coveredByText(names)?.let { EnglishStrings.resolve(it) }

    private fun groupTitle(name: String, count: Int) = EnglishStrings.resolve(RuleSummary.groupTitle(name, count))

    private fun groupSummary(rule: BlockRule?) = EnglishStrings.resolve(RuleSummary.groupSummaryText(rule))

    private fun schedule(rule: BlockRule) = RuleSummary.scheduleText(rule)?.let { EnglishStrings.resolve(it) }

    @Test
    fun `simple hard block`() {
        val result = summary(listOf(appRule.copy(mode = "HARD_BLOCK")))
        assertEquals("Hard Block", result)
    }

    @Test
    fun `delay with daily limit`() {
        val result = summary(
            listOf(appRule.copy(mode = "DELAY", delaySeconds = 15, dailyLimitMinutes = 30))
        )
        assertEquals("Delay 15s · 30min limit", result)
    }

    @Test
    fun `breathing with schedule`() {
        val result = summary(
            listOf(appRule.copy(mode = "BREATHING", delaySeconds = 30, scheduleDays = "1,2,3,4,5"))
        )
        assertEquals("Breathing 30s Mon–Fri", result)
    }

    @Test
    fun `default rule with feature override`() {
        val rules = listOf(
            appRule.copy(mode = "DELAY", delaySeconds = 15),
            appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "REELS")
        )
        val result = summary(rules)
        assertEquals("Delay 15s · Reels: Hard Block", result)
    }

    @Test
    fun `multiple feature overrides`() {
        val rules = listOf(
            appRule.copy(mode = "DELAY", delaySeconds = 10),
            appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "REELS"),
            appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "SHORTS")
        )
        val result = summary(rules)
        assertEquals("Delay 10s · Reels: Hard Block · Shorts: Hard Block", result)
    }

    @Test
    fun `feature-only rule with no default`() {
        val result = summary(
            listOf(appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "REELS"))
        )
        assertEquals("Reels: Hard Block", result)
    }

    @Test
    fun `daily limit and schedule together`() {
        val result = summary(
            listOf(appRule.copy(mode = "DELAY", delaySeconds = 15, dailyLimitMinutes = 60, scheduleDays = "1,2,3"))
        )
        assertEquals("Delay 15s Mon–Wed · 60min limit", result)
    }

    @Test
    fun `comma-separated features in single rule`() {
        val result = summary(
            listOf(appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "REELS,EXPLORE"))
        )
        assertEquals("Reels/Explore: Hard Block", result)
    }

    @Test
    fun `every feature reads by its short name from the resources, a key this build does not know as before`() {
        // Feature names are translated copy, read from InAppFeature.shortLabelRes. TIKTOK_FEED used
        // to read as its raw key in title case ("Tiktok_feed"); it now reads "Feed", the name the
        // TikTok rule editor shows. An unknown key keeps the old title-case fallback.
        assertEquals("Feed: Hard Block", summary(listOf(appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "TIKTOK_FEED"))))
        assertEquals("Shorts: Delay 15s", summary(listOf(appRule.copy(mode = "DELAY", delaySeconds = 15, inAppFeatures = "SHORTS"))))
        assertEquals("Stories: Hard Block", summary(listOf(appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "STORIES"))))
    }

    @Test
    fun `list separators come from resources, so a translation can change them`() {
        // Structure, not English: the days, the features and the window groups are joined by the
        // two-item list resources, never by a ", " or "; " written in code.
        val days = RuleSummary.scheduleText(days = listOf(6, 7), startMinute = null, endMinute = null) as UiText.Res
        assertEquals(R.string.common_list_pair, days.id)

        val featureSummary = RuleSummary.buildSummaryText(listOf(appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "REELS,EXPLORE")))
        val featureRule = (featureSummary as UiText.Joined).parts.single() as UiText.Res
        assertEquals(R.string.rule_summary_feature_mode, featureRule.id)
        assertEquals(R.string.rule_summary_features_pair, (featureRule.args[0] as UiText.Res).id)

        val windows = RuleSummary.windowsText(
            listOf(ScheduleWindow(listOf(1, 2, 3, 4, 5), 540, 960), ScheduleWindow(listOf(6, 7), 600, 720))
        ) as UiText.Res
        assertEquals(R.string.rule_summary_window_groups_pair, windows.id)
        assertEquals("Mon–Fri 9:00–16:00; Sat, Sun 10:00–12:00", EnglishStrings.resolve(windows))
    }

    @Test
    fun `a start minute with no end is no window, as in the engine, so nothing is added`() {
        // ScheduleEvaluator only applies a time window when BOTH ends are set; this rule is active
        // all the time, and "All the time" is left out of a summary.
        val result = summary(
            listOf(appRule.copy(mode = "DELAY", delaySeconds = 15, scheduleStartMinute = 540))
        )
        assertEquals("Delay 15s", result)
    }

    @Test
    fun `days and a time window read as both`() {
        val result = summary(
            listOf(
                appRule.copy(
                    mode = "HARD_BLOCK",
                    scheduleDays = "1,2,3,4,5",
                    scheduleStartMinute = 540,
                    scheduleEndMinute = 1020
                )
            )
        )
        assertEquals("Hard Block Mon–Fri 9:00–17:00", result)
    }

    @Test
    fun `an app's always-on rule comes before its scheduled rule, then its features`() {
        val rules = listOf(
            appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "REELS"),
            appRule.copy(mode = "HARD_BLOCK", scheduleDays = "6,7"),
            appRule.copy(mode = "DELAY", delaySeconds = 15, dailyLimitMinutes = 30)
        )
        assertEquals(
            "Delay 15s · 30min limit · Hard Block Sat, Sun · Reels: Hard Block",
            summary(rules)
        )
    }

    @Test
    fun `two rules - each schedule stays with its own mode`() {
        // Firefox in the heavy fixture: Delay 30s all the time, and a Hard Block at weekends.
        val rules = listOf(
            appRule.copy(mode = "HARD_BLOCK", scheduleDays = "6,7"),
            appRule.copy(mode = "DELAY", delaySeconds = 30)
        )
        assertEquals("Delay 30s · Hard Block Sat, Sun", summary(rules))
    }

    @Test
    fun `a schedule never stands alone between separators`() {
        val samples = listOf(
            listOf(appRule.copy(mode = "HARD_BLOCK", scheduleDays = "6,7"), appRule.copy(mode = "DELAY", delaySeconds = 30)),
            listOf(appRule.copy(mode = "NONE", dailyLimitMinutes = 30, scheduleDays = "6,7")),
            listOf(appRule.copy(mode = "DELAY", dailyLimitMinutes = 60, scheduleDays = "1,2,3,4,5", scheduleStartMinute = 540, scheduleEndMinute = 1020)),
            listOf(appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "REELS", scheduleDays = "6,7"))
        )
        for (rules in samples) {
            val pieces = summary(rules).split(" · ")
            val schedules = rules.mapNotNull { schedule(it) }.toSet()
            assertTrue("a piece is only a schedule in $pieces", pieces.none { it in schedules })
        }
    }

    @Test
    fun `a scheduled limit reads as the limit, then when`() {
        assertEquals(
            "30min limit Sat, Sun",
            summary(listOf(appRule.copy(mode = "NONE", dailyLimitMinutes = 30, scheduleDays = "6,7")))
        )
    }

    @Test
    fun `a scheduled feature rule keeps its schedule`() {
        assertEquals(
            "Reels: Hard Block Sat, Sun",
            summary(listOf(appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "REELS", scheduleDays = "6,7")))
        )
    }

    @Test
    fun `covered by - one group, two groups, then a count`() {
        assertEquals(null, coveredBy(emptyList()))
        assertEquals("In Social", coveredBy(listOf("Social")))
        assertEquals("In Social, Work", coveredBy(listOf("Social", "Work")))
        assertEquals("In 3 groups", coveredBy(listOf("Reading", "Social", "Work")))
    }

    @Test
    fun `a rule that only caps the day reads as its limit, not as Not blocked`() {
        assertEquals(
            "30min limit",
            summary(listOf(appRule.copy(mode = "NONE", dailyLimitMinutes = 30)))
        )
        // The app opens freely and only Reels is blocked: both halves are true, so both are said.
        assertEquals(
            "Not blocked · Reels: Hard Block",
            summary(
                listOf(appRule.copy(mode = "NONE"), appRule.copy(mode = "HARD_BLOCK", inAppFeatures = "REELS"))
            )
        )
        assertEquals("Not blocked", summary(listOf(appRule.copy(mode = "NONE"))))
    }

    @Test
    fun `every mode has words`() {
        assertEquals("Hold 10s", summary(listOf(appRule.copy(mode = "HOLD", delaySeconds = 10))))
        assertEquals("Breathing 30s", summary(listOf(appRule.copy(mode = "BREATHING", delaySeconds = 30))))
    }

    // --- Group rows on Manage Apps (spec PR 2) ---

    @Test
    fun `group title counts its apps, singular for one`() {
        assertEquals("Social · 9 apps", groupTitle("Social", 9))
        assertEquals("Work · 1 app", groupTitle("Work", 1))
        assertEquals("Empty · 0 apps", groupTitle("Empty", 0))
    }

    @Test
    fun `a group with no rule of its own reads Not blocked`() {
        assertEquals("Not blocked", groupSummary(null))
    }

    @Test
    fun `a group rule saved by the editor reads in the same words as an app rule`() {
        val saved = GroupRuleForm(
            mode = BlockMode.DELAY,
            waitSeconds = 15,
            dailyLimitEnabled = true,
            dailyLimitMinutes = 30,
            scheduled = true
        ).toRule(null).copy(groupId = 4L)

        assertEquals(
            "Delay 15s Mon–Fri 9:00–17:00 · 30min limit",
            groupSummary(saved)
        )
    }

    @Test
    fun `a hard-blocking group summarises as Hard Block`() {
        val saved = aBlockRule(groupId = 4L, mode = "HARD_BLOCK")
        assertEquals("Hard Block", groupSummary(saved))
    }
}

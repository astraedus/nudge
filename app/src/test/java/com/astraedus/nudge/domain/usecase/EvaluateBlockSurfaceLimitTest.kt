package com.astraedus.nudge.domain.usecase

import com.astraedus.nudge.data.db.entity.BlockRule
import com.astraedus.nudge.data.repository.ContentFilter
import com.astraedus.nudge.data.repository.RuleSnapshot
import com.astraedus.nudge.data.repository.RuleSnapshots
import com.astraedus.nudge.domain.apps.InAppFeature
import com.astraedus.nudge.domain.engine.BlockEngine
import com.astraedus.nudge.domain.engine.CoverageFacts
import com.astraedus.nudge.domain.engine.FirstUnlockState
import com.astraedus.nudge.domain.engine.RuleEvaluator
import com.astraedus.nudge.domain.engine.ScheduleEvaluator
import com.astraedus.nudge.domain.model.ActiveRule
import com.astraedus.nudge.domain.model.BlockDecision
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.nuke.NukeEnforcement
import com.astraedus.nudge.domain.packages.FakeEssentialPackages
import com.astraedus.nudge.domain.packages.FakePackageFacts
import com.astraedus.nudge.domain.trust.TrustAccess
import com.astraedus.nudge.domain.usage.DailyBudget
import com.astraedus.nudge.domain.usage.SurfaceKey
import com.astraedus.nudge.service.InAppDetector
import com.astraedus.nudge.testing.FakeNudgePreferences
import com.astraedus.nudge.testing.FakeScreenTime
import com.astraedus.nudge.testing.FakeSurfaceTime
import com.astraedus.nudge.testing.FakeUsageRepository
import com.astraedus.nudge.testing.aBlockRule
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L3, through the real [EvaluateBlockUseCase] and [BlockEngine]: a daily limit counts only the time
 * on what its rule targets, and once spent blocks only that (#190).
 *
 * The report: a 20-minute limit on Instagram with "Block the whole app" off and Reels turned on.
 * The limit counted the whole app's time from UsageStats, so time on the Home feed used up the Reels
 * budget, and once it ran out the clock hard-blocked the WHOLE app. A website limit counted the
 * browser's (or the app's) time, never the site's.
 *
 * Each case below states what main (before #190) answered, through [mainsAnswer]: the same rules,
 * the same engine, every limit fed the app's whole foreground time, which is exactly what main's
 * `EvaluateBlockUseCase.dailyUsageMs` passed. Those assertions are the counterfactual: they fail if
 * the old read is put back, because the old read gives the opposite answer.
 */
class EvaluateBlockSurfaceLimitTest {

    private val ig = "com.instagram.android"
    private val chrome = "com.android.chrome"
    private val reels = InAppFeature.REELS.key
    private val explore = InAppFeature.EXPLORE.key
    private val minute = 60_000L

    /** Two hours in Instagram today, almost all of it on the Home feed. */
    private val screenTime = FakeScreenTime().apply {
        todayMs[ig] = 120 * minute
        todayMs[chrome] = 120 * minute
    }
    private val surfaces = FakeSurfaceTime()

    /**
     * The report's rules as the app config screen saves them: the app-level row (whole app off =
     * mode NONE) carries the limit; Reels is its own row with its own mode.
     */
    private val igLimitRow = aBlockRule(id = 1, packageName = ig, mode = BlockMode.NONE.name, dailyLimitMinutes = 20)
    private val igReelsRow = aBlockRule(
        id = 2,
        packageName = ig,
        mode = BlockMode.DELAY.name,
        delaySeconds = 15,
        inAppFeatures = reels
    )

    /** Chrome's own rule: websites only, one site, a one-minute limit. */
    private val chromeSites = aBlockRule(
        id = 3,
        packageName = chrome,
        mode = BlockMode.NONE.name,
        webBlockMode = BlockMode.DELAY.name,
        webDomains = "example.com",
        dailyLimitMinutes = 1
    )

    private fun useCase(vararg rules: BlockRule): EvaluateBlockUseCase {
        val snapshot = RuleSnapshot.of(enabledRules = rules.toList(), groups = emptyList(), members = emptyList())
        return EvaluateBlockUseCase(
            ruleSnapshots = object : RuleSnapshots {
                override suspend fun current() = snapshot
                override suspend fun enabledRules() = snapshot.enabledRules
            },
            usageRepository = FakeUsageRepository(screenTime = screenTime),
            surfaceTime = surfaces,
            blockEngine = BlockEngine(ScheduleEvaluator(FirstUnlockState.NONE)),
            ruleEvaluator = RuleEvaluator(),
            scheduleEvaluator = ScheduleEvaluator(FirstUnlockState.NONE),
            preferences = FakeNudgePreferences(),
            contentFilter = mockk<ContentFilter>(),
            nukeEnforcement = NukeEnforcement.NEVER,
            essentialPackages = FakeEssentialPackages().apply { browsers = setOf(chrome) },
            packageFacts = FakePackageFacts(),
            trustAccess = TrustAccess.NONE
        )
    }

    /**
     * Main's answer for the same rules: every limit spent against [packageName]'s whole foreground
     * time (`dailyUsageMs = usageRepository.getDailyForegroundTimeMs(packageName)` on main), and no
     * rule narrowed to what it targets (main's [RuleEvaluator] had no scope to give).
     */
    private fun mainsAnswer(packageName: String, rules: List<BlockRule>, detectedFeature: String?): BlockDecision {
        val snapshot = RuleSnapshot.of(enabledRules = rules, groups = emptyList(), members = emptyList())
        val active = RuleEvaluator().resolveRulesForPackage(
            packageName,
            snapshot.ruleData,
            snapshot.membership,
            CoverageFacts(essential = false, launchable = false, category = null, browser = false)
        )
        return mainsEngineAnswer(packageName, active, detectedFeature)
    }

    private fun mainsEngineAnswer(packageName: String, active: List<ActiveRule>, detectedFeature: String? = null) =
        BlockEngine(ScheduleEvaluator(FirstUnlockState.NONE)).evaluate(
            packageName = packageName,
            activeRules = active,
            dailyUsageMs = screenTime.todayMs[packageName] ?: 0L,
            detectedFeature = detectedFeature
        )

    private fun BlockDecision.isHardBlock() = this is BlockDecision.Block && mode == BlockMode.HARD_BLOCK

    private fun BlockDecision.hardBlock(): BlockDecision.Block {
        assertTrue("expected a hard block, got $this", isHardBlock())
        return this as BlockDecision.Block
    }

    // ── Features: the report ──────────────────────────────────────────────

    @Test
    fun `a limit with Reels on counts only Reels time, so two hours on Home leave Reels its own budget`() = runTest {
        surfaces.setFeature(reels, ig, 5 * minute)
        val useCase = useCase(igLimitRow, igReelsRow)

        assertEquals(BlockDecision.Allow, useCase.invoke(ig))
        val onReels = useCase.invoke(ig, detectedFeature = reels)
        assertEquals(BlockMode.DELAY, (onReels as BlockDecision.Block).mode)
        assertEquals(15 * minute, onReels.dailyTimeRemainingMs)
        assertTrue("the readout says the limit is Reels'", onReels.dailyLimitSurfaceOnly)

        // Main: the two hours on Home spent the limit, so Reels AND Home were hard-blocked.
        assertTrue(mainsAnswer(ig, listOf(igLimitRow, igReelsRow), reels).isHardBlock())
        assertTrue(mainsAnswer(ig, listOf(igLimitRow, igReelsRow), null).isHardBlock())
    }

    @Test
    fun `spent on Reels, Reels is blocked and the rest of the app stays open`() = runTest {
        surfaces.setFeature(reels, ig, 25 * minute)
        screenTime.todayMs[ig] = 30 * minute
        val useCase = useCase(igLimitRow, igReelsRow)

        val onReels = useCase.invoke(ig, detectedFeature = reels).hardBlock()
        assertEquals("the block is on Reels, not the app", reels, onReels.feature)
        assertTrue(onReels.dailyLimitSurfaceOnly)
        assertEquals(BlockDecision.Allow, useCase.invoke(ig))
        assertEquals("a feature the limit does not count", BlockDecision.Allow, useCase.invoke(ig, detectedFeature = explore))

        // Main blocked the whole app, with no feature on the block.
        val mains = mainsAnswer(ig, listOf(igLimitRow, igReelsRow), null)
        assertTrue(mains.isHardBlock())
        assertNull((mains as BlockDecision.Block).feature)
    }

    @Test
    fun `a rule on Reels with its own limit counts and blocks only Reels`() = runTest {
        val reelsWithLimit = igReelsRow.copy(dailyLimitMinutes = 20)
        val useCase = useCase(reelsWithLimit)

        surfaces.setFeature(reels, ig, 19 * minute)
        assertEquals(BlockMode.DELAY, (useCase.invoke(ig, detectedFeature = reels) as BlockDecision.Block).mode)
        // Main: two hours of app time spent the Reels limit before Reels was ever opened.
        assertTrue(mainsAnswer(ig, listOf(reelsWithLimit), reels).isHardBlock())

        surfaces.setFeature(reels, ig, 21 * minute)
        assertEquals(reels, useCase.invoke(ig, detectedFeature = reels).hardBlock().feature)
        assertEquals(BlockDecision.Allow, useCase.invoke(ig))
    }

    @Test
    fun `Reels time in one app does not spend a limit on the same feature key in another`() = runTest {
        // The package is part of the key (SurfaceKey): a stray row for another app must not count.
        surfaces.set(SurfaceKey.feature(reels, "com.other.app"), 60 * minute)
        surfaces.setFeature(reels, ig, 1 * minute)
        val onReels = useCase(igLimitRow, igReelsRow).invoke(ig, detectedFeature = reels)
        assertEquals(19 * minute, (onReels as BlockDecision.Block).dailyTimeRemainingMs)
    }

    // ── The whole app: unchanged ──────────────────────────────────────────

    @Test
    fun `a whole-app limit still counts the whole app and blocks the whole app`() = runTest {
        val wholeApp = igLimitRow
        val useCase = useCase(wholeApp)

        screenTime.todayMs[ig] = 25 * minute
        val block = useCase.invoke(ig).hardBlock()
        assertNull(block.feature)
        assertTrue("not a surface limit", !block.dailyLimitSurfaceOnly)
        assertEquals("the same answer main gave", mainsAnswer(ig, listOf(wholeApp), null), block)
        assertTrue("no surface was read for it", surfaces.reads.isEmpty())

        screenTime.todayMs[ig] = 5 * minute
        surfaces.setFeature(reels, ig, 60 * minute)
        assertEquals(BlockDecision.Allow, useCase.invoke(ig))
    }

    @Test
    fun `the whole app blocked with Reels on below it still counts the whole app`() = runTest {
        // Case 3 needs the app left open: with "Block the whole app" on, the limit is the app's.
        val wholeOn = igLimitRow.copy(mode = BlockMode.DELAY.name)
        screenTime.todayMs[ig] = 25 * minute
        assertTrue(useCase(wholeOn, igReelsRow).invoke(ig).isHardBlock())
    }

    // ── Websites ──────────────────────────────────────────────────────────

    @Test
    fun `a spent limit on a browser's site blocks that site and allows another site`() = runTest {
        val igSite = aBlockRule(
            id = 4,
            packageName = ig,
            mode = BlockMode.NONE.name,
            webBlockMode = BlockMode.DELAY.name,
            webDomains = "instagram.com",
            dailyLimitMinutes = 20
        )
        screenTime.todayMs[ig] = 5 * minute
        surfaces.setWeb("example.com", 2 * minute)
        surfaces.setWeb("instagram.com", 1 * minute)
        val useCase = useCase(chromeSites, igSite)

        val spent = useCase.evaluateSpentBudget(chrome, browser = true, urlBarText = "https://www.example.com/a")
        spent.decision.hardBlock()
        assertEquals("example.com", spent.webDomain)
        assertTrue((spent.decision as BlockDecision.Block).dailyLimitSurfaceOnly)

        val other = useCase.evaluateSpentBudget(chrome, browser = true, urlBarText = "instagram.com/p/1")
        assertTrue("another rule's site, under its own limit: $other", !other.decision.isHardBlock())
        assertEquals(BlockDecision.Allow, useCase.evaluateSpentBudget(chrome, true, "en.wikipedia.org").decision)
    }

    @Test
    fun `a browser site's limit counts the site's time, not the browser's`() = runTest {
        // Two hours in Chrome, none of it on example.com.
        val result = useCase(chromeSites).evaluateWebDomain("example.com")
        assertEquals(BlockMode.DELAY, (result.decision as BlockDecision.Block).mode)

        // Main: the site's limit was spent by the browser's whole time.
        val mainsRule = ActiveRule(mode = BlockMode.DELAY, delaySeconds = 15, dailyLimitMinutes = 1, enabled = true)
        assertTrue(mainsEngineAnswer(chrome, listOf(mainsRule)).isHardBlock())
    }

    @Test
    fun `an app rule's websites add their time to the app's own limit`() = runTest {
        val igWithSite = igLimitRow.copy(webDomains = "instagram.com", webBlockMode = BlockMode.DELAY.name)
        screenTime.todayMs[ig] = 15 * minute
        surfaces.setWeb("instagram.com", 10 * minute)
        val useCase = useCase(igWithSite)

        // One budget for both: 15 + 10 is past 20, in the app and on the site.
        useCase.invoke(ig).hardBlock()
        useCase.evaluateWebDomain("www.instagram.com").decision.hardBlock()
        // Main never counted the site, so 15 minutes left the app open.
        assertEquals(BlockDecision.Allow, mainsAnswer(ig, listOf(igWithSite), null))

        surfaces.setWeb("instagram.com", 0L)
        assertEquals(BlockDecision.Allow, useCase.invoke(ig))
    }

    // ── What the readout and the clock read ───────────────────────────────

    @Test
    fun `the budget on screen is the Reels budget on Reels and none on Home`() = runTest {
        surfaces.setFeature(reels, ig, 5 * minute)
        val useCase = useCase(igLimitRow, igReelsRow)

        assertNull(useCase.budgetOnScreen(ig, browser = false, detectedFeature = null, urlBarText = null))
        assertEquals(
            DailyBudget(limitMinutes = 20, remainingMs = 15 * minute, surfaceOnly = true),
            useCase.budgetOnScreen(ig, browser = false, detectedFeature = reels, urlBarText = null)
        )
    }

    @Test
    fun `the budget on screen in a browser is the site's, and none on a site no limit lists`() = runTest {
        surfaces.setWeb("example.com", 30_000L)
        val useCase = useCase(chromeSites)

        assertEquals(
            DailyBudget(limitMinutes = 1, remainingMs = 30_000L, surfaceOnly = true),
            useCase.budgetOnScreen(chrome, browser = true, detectedFeature = null, urlBarText = "example.com")
        )
        assertNull(useCase.budgetOnScreen(chrome, browser = true, detectedFeature = null, urlBarText = "en.wikipedia.org"))
        assertNull(useCase.budgetOnScreen(chrome, browser = true, detectedFeature = null, urlBarText = null))
    }

    @Test
    fun `the budget on screen for a whole-app limit is the app's, as before`() = runTest {
        screenTime.todayMs[ig] = 5 * minute
        val budget = useCase(igLimitRow).budgetOnScreen(ig, browser = false, detectedFeature = null, urlBarText = null)
        assertEquals(DailyBudget(limitMinutes = 20, remainingMs = 15 * minute, surfaceOnly = false), budget)
    }
}

package com.astraedus.nudge.domain.usecase

import com.astraedus.nudge.data.repository.ContentFilter
import com.astraedus.nudge.domain.engine.BlockEngine
import com.astraedus.nudge.domain.engine.FirstUnlockState
import com.astraedus.nudge.domain.engine.RuleEvaluator
import com.astraedus.nudge.domain.engine.ScheduleEvaluator
import com.astraedus.nudge.domain.model.BlockDecision
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.nuke.NukeEnforcement
import com.astraedus.nudge.domain.packages.FakeEssentialPackages
import com.astraedus.nudge.domain.packages.FakePackageFacts
import com.astraedus.nudge.domain.trust.TimeWindow
import com.astraedus.nudge.domain.trust.TrustAccess
import com.astraedus.nudge.domain.trust.TrustGrant
import com.astraedus.nudge.testing.FakeNudgePreferences
import com.astraedus.nudge.testing.FakeRuleDatabase
import com.astraedus.nudge.testing.FakeScreenTime
import com.astraedus.nudge.testing.FakeSpan
import com.astraedus.nudge.testing.FakeSurfaceTime
import com.astraedus.nudge.testing.FakeUsageRepository
import com.astraedus.nudge.testing.aBlockRule
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L1 through the REAL use case: a timed session (#261) opens its own apps and only those, keeps
 * their Reels block unless asked, never lifts Nuke, and its time stays out of the daily limit.
 */
class EvaluateBlockTrustTest {

    private val twitter = "com.twitter.android"
    private val instagram = "com.instagram.android"
    private val db = FakeRuleDatabase()
    private val screenTime = FakeScreenTime()
    private var grants = mapOf<String, TrustGrant>()
    private var windows = listOf<TimeWindow>()

    private val access = object : TrustAccess {
        override suspend fun grantFor(packageName: String) = grants[packageName]
        override suspend fun windowsToday(packageName: String) = windows
    }

    private val contentFilter = mockk<ContentFilter> {
        coEvery { isBlocked(any(), any(), any()) } returns false
    }

    private fun useCase(nuked: Set<String> = emptySet()) = EvaluateBlockUseCase(
        blockRuleRepository = db.repository,
        usageRepository = FakeUsageRepository(screenTime = screenTime),
        surfaceTime = FakeSurfaceTime(),
        blockEngine = BlockEngine(ScheduleEvaluator(FirstUnlockState.NONE)),
        ruleEvaluator = RuleEvaluator(),
        scheduleEvaluator = ScheduleEvaluator(FirstUnlockState.NONE),
        preferences = FakeNudgePreferences(),
        contentFilter = contentFilter,
        nukeEnforcement = NukeEnforcement { it in nuked },
        essentialPackages = FakeEssentialPackages(),
        packageFacts = FakePackageFacts(),
        trustAccess = access
    )

    private fun BlockDecision.modeOrNull() = (this as? BlockDecision.Block)?.mode

    @Test
    fun `the session's app opens, every other app keeps its rule`() = runTest {
        db.seedRule(aBlockRule(packageName = twitter, mode = BlockMode.HARD_BLOCK.name))
        db.seedRule(aBlockRule(packageName = instagram, mode = BlockMode.HARD_BLOCK.name))
        grants = mapOf(twitter to TrustGrant(openFeatures = false))
        assertEquals(BlockDecision.Allow, useCase().invoke(twitter))
        assertEquals(BlockMode.HARD_BLOCK, useCase().invoke(instagram).modeOrNull())

        grants = emptyMap()
        assertEquals("time's up", BlockMode.HARD_BLOCK, useCase().invoke(twitter).modeOrNull())
    }

    @Test
    fun `Nuke wins over a session`() = runTest {
        grants = mapOf(twitter to TrustGrant(openFeatures = true))
        assertEquals(BlockEngine.NUKE_DECISION, useCase(nuked = setOf(twitter)).invoke(twitter))
    }

    @Test
    fun `Reels stays blocked unless the session opens it too`() = runTest {
        db.seedRule(aBlockRule(packageName = instagram, mode = BlockMode.DELAY.name))
        db.seedRule(aBlockRule(packageName = instagram, mode = BlockMode.HARD_BLOCK.name, inAppFeatures = "REELS"))
        assertEquals(setOf("REELS"), useCase().blockedFeaturesIn(instagram))

        grants = mapOf(instagram to TrustGrant(openFeatures = false))
        assertEquals(BlockDecision.Allow, useCase().invoke(instagram))
        assertEquals(BlockMode.HARD_BLOCK, useCase().invoke(instagram, detectedFeature = "REELS").modeOrNull())

        grants = mapOf(instagram to TrustGrant(openFeatures = true))
        assertEquals(BlockDecision.Allow, useCase().invoke(instagram, detectedFeature = "REELS"))
    }

    @Test
    fun `the app's own website opens with it, a website list on another app does not`() = runTest {
        db.seedRule(aBlockRule(packageName = twitter, mode = BlockMode.HARD_BLOCK.name, webDomains = "x.com"))
        db.seedRule(aBlockRule(packageName = instagram, mode = BlockMode.HARD_BLOCK.name, webDomains = "instagram.com"))
        grants = mapOf(twitter to TrustGrant(openFeatures = false))
        assertEquals(BlockDecision.Allow, useCase().evaluateWebDomain("x.com/home").decision)
        assertEquals(BlockMode.HARD_BLOCK, useCase().evaluateWebDomain("instagram.com").decision.modeOrNull())
    }

    @Test
    fun `time in a session does not use up the daily limit, time outside it does`() = runTest {
        db.seedRule(aBlockRule(packageName = twitter, mode = BlockMode.NONE.name, dailyLimitMinutes = 30))
        val minute = 60_000L
        // 10 minutes before the session, 60 inside it, and the session is over.
        screenTime.spans += FakeSpan(twitter, 0, 10 * minute)
        screenTime.spans += FakeSpan(twitter, 20 * minute, 80 * minute)
        windows = listOf(TimeWindow(20 * minute, 80 * minute))
        assertEquals(BlockDecision.Allow, useCase().invoke(twitter))

        // The same day without the session is over the limit: the counterfactual.
        screenTime.todayMs[twitter] = 70 * minute
        windows = emptyList()
        assertTrue(useCase().invoke(twitter) is BlockDecision.Block)

        // 25 more minutes after the session does spend it.
        windows = listOf(TimeWindow(20 * minute, 80 * minute))
        screenTime.spans += FakeSpan(twitter, 85 * minute, 110 * minute)
        assertTrue(useCase().invoke(twitter) is BlockDecision.Block)
    }
}

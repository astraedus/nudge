package com.astraedus.nudge.ui.screens.config

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.model.FeatureMode
import com.astraedus.nudge.domain.usage.LimitScope
import com.astraedus.nudge.domain.usage.SurfaceKey
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.aBlockRuleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L1: the Daily Time Limit info text says what the limit actually counts and blocks (#190). The
 * old text promised "time in the app only" while the limit was spent by the whole app, and said
 * website time "does not yet count".
 *
 * The invariant runs over every combination the editor can save (browser or not, websites on or
 * off, whole app blocked or not, a feature turned on, left inheriting, or none) and checks the
 * text against [LimitScope.of] on the rules that save writes, so the text and the enforcement
 * cannot drift apart.
 */
class DailyLimitInfoTest {

    private val pkg = "com.instagram.android"

    private fun state(
        isBrowser: Boolean,
        webOn: Boolean,
        mode: BlockMode,
        reels: FeatureMode?
    ) = UnifiedAppConfigState(
        packageName = pkg,
        isBrowser = isBrowser,
        dailyLimitEnabled = true,
        dailyLimitMinutes = 20,
        webDomainEnabled = webOn,
        webDomains = if (webOn) "instagram.com" else "",
        defaultMode = mode,
        featureOverrides = reels?.let { mapOf("REELS" to FeatureOverride(mode = it)) } ?: emptyMap()
    )

    /** What the save writes for [s], as the engine reads it: the app row and one row per feature turned on. */
    private fun scopeSaved(s: UnifiedAppConfigState): LimitScope {
        val app = aBlockRuleData(
            id = 1,
            packageName = pkg,
            mode = s.defaultMode,
            dailyLimitMinutes = s.dailyLimitMinutes,
            webDomains = s.webDomains.takeIf { s.webDomainEnabled }
        )
        val features = s.featureOverrides.mapNotNull { (key, override) ->
            override.mode.toBlockMode()?.let { mode ->
                aBlockRuleData(id = 2, packageName = pkg, mode = mode, inAppFeatures = listOf(key))
            }
        }
        return LimitScope.of(app, pkg, listOf(app) + features) { it == pkg && s.isBrowser }!!
    }

    @Test
    fun `the text says what the saved limit counts, for every combination the editor saves`() {
        val site = SurfaceKey.web("instagram.com")
        for (isBrowser in listOf(false, true)) for (webOn in listOf(false, true))
            for (mode in listOf(BlockMode.NONE, BlockMode.DELAY))
                for (reels in listOf(null, FeatureMode.INHERIT, FeatureMode.DELAY)) {
                    val s = state(isBrowser, webOn, mode, reels)
                    val text = EnglishStrings.resolve(s.dailyLimitInfo)
                    val scope = scopeSaved(s)
                    val case = "browser=$isBrowser web=$webOn mode=$mode reels=$reels: $text"

                    assertEquals(case, scope.countsApp, text.contains("all your time in the app"))
                    assertEquals(case, !scope.features.isEmpty(), text.contains("features turned on below"))
                    assertEquals(case, site in scope.surfaces, text.contains("websites below"))
                    assertFalse(case, text.contains("does not yet count"))
                }
    }

    @Test
    fun `the report's setup reads as a Reels-only limit`() {
        val text = EnglishStrings.resolve(state(isBrowser = false, webOn = false, mode = BlockMode.NONE, reels = FeatureMode.DELAY).dailyLimitInfo)
        assertEquals(
            "Set how much time you can spend here each day.\n\n" +
                "With \"Block the whole app\" off, it counts only time on the features turned on below. " +
                "When it runs out, those features are blocked for the rest of the day. " +
                "The rest of the app stays open. This happens right away, even mid-use.",
            text
        )
    }

    @Test
    fun `a whole-app limit with websites says the sites count too`() {
        val text = EnglishStrings.resolve(state(isBrowser = false, webOn = true, mode = BlockMode.DELAY, reels = null).dailyLimitInfo)
        assertTrue(text, text.contains("It counts all your time in the app."))
        assertTrue(text, text.endsWith("Time on the websites below counts too, and they are blocked when it runs out."))
    }

    @Test
    fun `a browser with no websites is told its limit has nothing to count`() {
        val text = EnglishStrings.resolve(state(isBrowser = true, webOn = false, mode = BlockMode.NONE, reels = null).dailyLimitInfo)
        assertTrue(text, text.contains("With none added, it has nothing to count."))
        assertFalse(text, text.contains("right away"))
    }

    @Test
    fun `the duration control is called Hold Duration over a hold rule and Delay Duration otherwise`() {
        val hold = UnifiedAppConfigState(defaultMode = BlockMode.HOLD)
        val delay = UnifiedAppConfigState(defaultMode = BlockMode.DELAY)
        assertEquals("Hold Duration", EnglishStrings.string(hold.delayDurationLabelRes))
        assertEquals("Custom Hold Duration", EnglishStrings.string(hold.customDelayDurationTitleRes))
        assertEquals("Delay Duration", EnglishStrings.string(delay.delayDurationLabelRes))
        assertEquals("Custom Delay Duration", EnglishStrings.string(delay.customDelayDurationTitleRes))
    }

    @Test
    fun `the interaction and scroll counts take the singular for one`() {
        assertEquals("After 1 interaction", EnglishStrings.plural(R.plurals.config_auto_kick_after_interactions, 1))
        assertEquals("After 30 interactions", EnglishStrings.plural(R.plurals.config_auto_kick_after_interactions, 30))
        assertEquals("After 1 scroll", EnglishStrings.plural(R.plurals.config_auto_kick_after_scrolls, 1))
        assertEquals("After 30 scrolls", EnglishStrings.plural(R.plurals.config_auto_kick_after_scrolls, 30))
    }
}

package com.astraedus.nudge.domain.engine

import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.aBlockRuleData
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The block screen's "Rule: <name>" words, pinned in English. They used to be string literals in
 * the engine; now they are string resources, and these are the exact words the overlay showed
 * before, so a translation pass cannot quietly change the English.
 */
class RuleNameTextTest {

    private val evaluator = RuleEvaluator()
    private val directRule = aBlockRuleData(id = 1, packageName = "com.instagram.android")

    private fun name(text: com.astraedus.nudge.domain.text.UiText) = EnglishStrings.resolve(text)

    @Test
    fun `every mode has its editor name`() {
        val expected = mapOf(
            BlockMode.NONE to "Off",
            BlockMode.HARD_BLOCK to "Hard Block",
            BlockMode.DELAY to "Delay",
            BlockMode.HOLD to "Hold",
            BlockMode.BREATHING to "Breathing",
            BlockMode.MIRROR to "Mirror"
        )
        BlockMode.entries.forEach { mode ->
            assertEquals(expected.getValue(mode), EnglishStrings.string(RuleNameText.modeNameRes(mode)))
        }
    }

    @Test
    fun `a NONE rule is called what the user sees`() {
        assertEquals("No block", name(evaluator.buildRuleName(directRule.copy(mode = BlockMode.NONE))))
        assertEquals(
            "Daily limit (30 min/day)",
            name(evaluator.buildRuleName(directRule.copy(mode = BlockMode.NONE, dailyLimitMinutes = 30)))
        )
    }

    @Test
    fun `features prefix the target and qualifiers follow`() {
        assertEquals(
            "Reels, Shorts - Breathing (scheduled)",
            name(
                evaluator.buildRuleName(
                    directRule.copy(
                        mode = BlockMode.BREATHING,
                        inAppFeatures = listOf("reels", "shorts"),
                        scheduleDays = listOf(1)
                    )
                )
            )
        )
    }

    /**
     * Real rules store the enum key ("REELS"). Title-casing the key printed "REELS, SHORTS - Delay"
     * and "TIKTOK_FEED - Delay" on the block screen; the prefix is now each feature's short name.
     */
    @Test
    fun `stored feature keys read as the features' short names`() {
        assertEquals(
            "Reels, Shorts - Delay",
            name(evaluator.buildRuleName(directRule.copy(mode = BlockMode.DELAY, inAppFeatures = listOf("REELS", "SHORTS"))))
        )
        assertEquals(
            "Feed - Delay",
            name(evaluator.buildRuleName(directRule.copy(mode = BlockMode.DELAY, inAppFeatures = listOf("TIKTOK_FEED"))))
        )
        assertEquals(
            "Future_thing - Delay",
            name(evaluator.buildRuleName(directRule.copy(mode = BlockMode.DELAY, inAppFeatures = listOf("FUTURE_THING"))))
        )
    }

    @Test
    fun `the fixed rule names`() {
        assertEquals("All apps", name(RuleEvaluator.ALL_APPS_NAME))
        assertEquals("Group", name(RuleEvaluator.GROUP_FALLBACK_NAME))
        assertEquals("Nuke", name(BlockEngine.NUKE_RULE_NAME))
        assertEquals("Restricted content", name(RuleNameText.RESTRICTED_CONTENT))
    }

    @Test
    fun `a spent limit and a website rule`() {
        assertEquals("Social (limit reached)", name(RuleNameText.limitReached(raw("Social"))))
        assertEquals("Web - Hard Block", name(RuleNameText.web(BlockMode.HARD_BLOCK)))
        assertEquals("Web - Delay", name(RuleNameText.web(BlockMode.DELAY)))
    }
}

package com.astraedus.nudge.ui.screens.stats

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.compactDuration
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.ui.screens.stats.charts.chartDuration
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The stats screens' duration wording. The shapes themselves ("1h 5m", "3m 20s") are pinned once,
 * in `CompactDurationTest`; this pins what the stats wrappers add on top.
 */
class StatsTextTest {

    @Test
    fun `stats durations show seconds beside minutes`() {
        assertEquals("1s", EnglishStrings.resolve(compactDuration(1_000L)))
        assertEquals("45s", EnglishStrings.resolve(compactDuration(45_000L)))
        assertEquals("1m", EnglishStrings.resolve(compactDuration(60_000L)))
        assertEquals("3m 20s", EnglishStrings.resolve(compactDuration(200_000L)))
        assertEquals("3h 0m", EnglishStrings.resolve(compactDuration(3 * 3_600_000L)))
    }

    @Test
    fun `an exact number of hours still shows its zero minutes`() {
        assertEquals("2h 0m", EnglishStrings.resolve(compactDuration(2 * 3_600_000L)))
    }

    @Test
    fun `dayTotal says under a minute only for real sub-minute use`() {
        assertEquals("0s", EnglishStrings.resolve(dayTotal(0L)))
        assertEquals("< 1m", EnglishStrings.resolve(dayTotal(1L)))
        assertEquals("< 1m", EnglishStrings.resolve(dayTotal(59_999L)))
        assertEquals("1m", EnglishStrings.resolve(dayTotal(60_000L)))
    }

    @Test
    fun `chartDuration reads zero as less than a minute or 0m as asked`() {
        assertEquals("< 1m", EnglishStrings.resolve(chartDuration(0L, zeroAsLessThanMinute = true)))
        assertEquals("0m", EnglishStrings.resolve(chartDuration(0L, zeroAsLessThanMinute = false)))
        assertEquals("< 1m", EnglishStrings.resolve(chartDuration(30_000L, zeroAsLessThanMinute = false)))
        assertEquals("12m", EnglishStrings.resolve(chartDuration(12 * 60_000L, zeroAsLessThanMinute = true)))
        assertEquals("1h 5m", EnglishStrings.resolve(chartDuration(65 * 60_000L, zeroAsLessThanMinute = true)))
    }

    @Test
    fun `streak and trend plurals read right for one and many`() {
        assertEquals(" day streak", EnglishStrings.plural(R.plurals.chart_streak_days, 1))
        assertEquals(" days streak", EnglishStrings.plural(R.plurals.chart_streak_days, 5))
        // English grammar fixed with the extraction: these read "1 points", "1 times", "1 blocks"
        // before (the one form was never written).
        assertEquals("Up 1 point vs last week", EnglishStrings.plural(R.plurals.willpower_trend_up, 1, 1))
        assertEquals("Up 4 points vs last week", EnglishStrings.plural(R.plurals.willpower_trend_up, 4, 4))
        assertEquals("Down 1 point vs last week", EnglishStrings.plural(R.plurals.willpower_trend_down, 1, 1))
        assertEquals("Down 7 points vs last week", EnglishStrings.plural(R.plurals.willpower_trend_down, 7, 7))
        // The quantity is the number of block screens (%2$d), as WillpowerScreen passes it.
        assertEquals(
            "You walked away 1 of 1 time",
            EnglishStrings.plural(R.plurals.willpower_hero_walked_away, 1, 1, 1)
        )
        assertEquals(
            "You walked away 2 of 5 times",
            EnglishStrings.plural(R.plurals.willpower_hero_walked_away, 5, 2, 5)
        )
        assertEquals("9 AM: 1 block", EnglishStrings.plural(R.plurals.interventions_blocks_readout, 1, "9 AM", 1))
        assertEquals("Mon: 3 blocks", EnglishStrings.plural(R.plurals.interventions_blocks_readout, 3, "Mon", 3))
    }
}

package com.astraedus.nudge.domain.text

import com.astraedus.nudge.R
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L1: the one formatter every on-screen duration goes through. The English literals are the ones
 * the four formatters it replaced produced (`TimeTracker.formatDuration`, the stats copy, the
 * time-left pill and the block screen's), so an English change fails here.
 */
class CompactDurationTest {

    private fun en(ms: Long, precision: DurationPrecision = DurationPrecision.SECONDS) =
        EnglishStrings.resolve(compactDuration(ms, precision))

    @Test
    fun `seconds precision reads as TimeTracker formatDuration did`() {
        assertEquals("30s", en(30_000L))
        assertEquals("1m 30s", en(90_000L))
        assertEquals("1h 0m", en(3_600_000L))
        assertEquals("2h 5m", en((2L * 3600L + 5L * 60L) * 1000L))
        assertEquals("45m", en(45L * 60L * 1000L))
        assertEquals("0s", en(0L))
        assertEquals("3m 20s", en(200_000L))
        assertEquals("1h 1m", en(3_660_000L))
        assertEquals("1h 30m", en(5_400_000L + 30_000L))
    }

    @Test
    fun `the time-left pill drops seconds once there is a minute`() {
        val pill = DurationPrecision.SECONDS_UNDER_A_MINUTE
        assertEquals("45s", en(45_000L, pill))
        assertEquals("2m", en(150_000L, pill))
        assertEquals("1h 12m", en(72 * 60_000L, pill))
        assertEquals("0s", en(-1_000L, pill))
    }

    @Test
    fun `minutes precision counts whole minutes and reads zero as 0m`() {
        val minutes = DurationPrecision.MINUTES
        assertEquals("0m", en(0L, minutes))
        assertEquals("0m", en(-5L, minutes))
        assertEquals("0m", en(59_999L, minutes))
        assertEquals("25m", en(25 * 60_000L + 59_000L, minutes))
        assertEquals("1h 0m", en(60 * 60_000L, minutes))
    }

    @Test
    fun `every shape is a string resource, so each language spells its own units`() {
        val units = setOf(
            R.string.duration_compact_hours_minutes,
            R.string.duration_compact_minutes_seconds,
            R.string.duration_compact_minutes,
            R.string.duration_compact_seconds
        )
        val samples = listOf(0L, 45_000L, 90_000L, 120_000L, 3_660_000L)
        DurationPrecision.entries.forEach { precision ->
            samples.forEach { ms ->
                val text = compactDuration(ms, precision)
                assertTrue("$precision $ms -> $text", text is UiText.Res && text.id in units)
            }
        }
        assertEquals("< 1m", EnglishStrings.resolve(lessThanAMinute()))
    }

    @Test
    fun `no other file turns a measured duration into text itself`() {
        // Five copies of this logic existed (stats, charts, block screen, time-left pill, and an
        // English-only one in TimeTracker) and the English-only one is how "1h 12m" stayed
        // untranslated on screen. One formatter, so the next surface cannot grow its own.
        // The others below label a SETTING the user picks, not a measured time, and read
        // differently on purpose ("1h", never "1h 0m").
        val settingLabels = setOf(
            "CustomTimeDialog.kt", // the custom limit's label: "45m", "1h", "1h 30m"
            "WaitTimeChips.kt", // the wait presets: "5s", "15s"
            "TourPictures.kt" // the tour's mock block screen: "12m left today"
        )
        val compactUnit = Regex("""R\.string\.duration_compact_\w+""")
        val spellers = SourceScan.kotlinSources()
            .filter { compactUnit.containsMatchIn(SourceScan.code(it)) }
            .map { it.name }
            .toSet()
        assertEquals(setOf("CompactDuration.kt") + settingLabels, spellers)
    }
}

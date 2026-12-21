package com.astraedus.nudge.ui.overlay

import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.usage.SurfaceKey
import com.astraedus.nudge.domain.web.WebSessionKey
import com.astraedus.nudge.testing.EnglishStrings
import com.astraedus.nudge.domain.text.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** L1 (pure unit): the block screen's All apps decisions (spec 3.9) and its used-today line (#202). */
class OverlayBlockInfoTest {

    private fun en(text: UiText) = EnglishStrings.resolve(text)
    private fun enOrNull(text: UiText?) = text?.let(EnglishStrings::resolve)

    @Test
    fun `formatDuration spells whole minutes, then hours and minutes`() {
        assertEquals("0m", en(formatDuration(0)))
        assertEquals("0m", en(formatDuration(-5)))
        assertEquals("25m", en(formatDuration(25 * 60_000L)))
        assertEquals("1h 0m", en(formatDuration(60 * 60_000L)))
        assertEquals("1h 12m", en(formatDuration(72 * 60_000L)))
    }

    private val always: (String) -> Boolean = { true }

    @Test
    fun `allowed icons keep list order`() {
        assertEquals(
            listOf("c", "a", "b"),
            OverlayBlockInfo.allowedIconPackages(listOf("c", "a", "b"), emptySet(), always)
        )
    }

    @Test
    fun `allowed icons are capped at four`() {
        val result = OverlayBlockInfo.allowedIconPackages(
            listOf("a", "b", "c", "d", "e", "f"), emptySet(), always
        )
        assertEquals(listOf("a", "b", "c", "d"), result)
    }

    @Test
    fun `the blocked package is never offered`() {
        val result = OverlayBlockInfo.allowedIconPackages(
            listOf("a", "blocked", "b"), setOf("blocked"), always
        )
        assertEquals(listOf("a", "b"), result)
    }

    @Test
    fun `apps that are not launchable are dropped before the cap applies`() {
        val result = OverlayBlockInfo.allowedIconPackages(
            listOf("gone1", "gone2", "a", "b", "c", "d", "e"), emptySet()
        ) { !it.startsWith("gone") }
        assertEquals(listOf("a", "b", "c", "d"), result)
    }

    @Test
    fun `blank and duplicate entries are dropped`() {
        assertEquals(
            listOf("a", "b"),
            OverlayBlockInfo.allowedIconPackages(listOf("a", "", "a", "b"), emptySet(), always)
        )
    }

    @Test
    fun `nothing surviving gives an empty list so the row is hidden`() {
        assertTrue(OverlayBlockInfo.allowedIconPackages(listOf("a"), setOf("a"), always).isEmpty())
        assertTrue(OverlayBlockInfo.allowedIconPackages(emptyList(), emptySet(), always).isEmpty())
    }

    @Test
    fun `an All apps block shows the all apps title built from the except names`() {
        assertEquals(
            "All apps except Spotify, Maps",
            enOrNull(OverlayBlockInfo.visibleRuleName("All apps", true, listOf("Spotify", "Maps")))
        )
        assertEquals("All apps", enOrNull(OverlayBlockInfo.visibleRuleName("All apps", true, emptyList())))
    }

    @Test
    fun `a normal block keeps the name the service sent`() {
        assertEquals("Social", enOrNull(OverlayBlockInfo.visibleRuleName("Social", false, listOf("ignored"))))
        assertNull(OverlayBlockInfo.visibleRuleName(null, false, emptyList()))
    }

    @Test
    fun `until line is present only when the block carries an end time`() {
        assertEquals("Until 8:42 AM", enOrNull(OverlayBlockInfo.untilLine(123L) { "8:42 AM" }))
        assertNull(OverlayBlockInfo.untilLine(null) { error("must not format without an end time") })
    }

    @Test
    fun `the redirect bubble is hidden for All apps and shown otherwise`() {
        assertFalse(OverlayBlockInfo.showRedirectBubble(isAllApps = true))
        assertTrue(OverlayBlockInfo.showRedirectBubble(isAllApps = false))
    }

    // --- #202: "You've used X for Y today" on the countdown screens ---

    private val minute = OverlayBlockInfo.TODAY_USAGE_MIN_SHOWN_MS

    @Test
    fun `the used-today line names the app and the time in the overlay's duration format`() {
        assertEquals("You've used Instagram for 25m today", enOrNull(OverlayBlockInfo.todayUsageLine("Instagram", 25 * minute)))
        assertEquals(
            "You've used Instagram for 1h 12m today",
            enOrNull(OverlayBlockInfo.todayUsageLine("Instagram", 72 * minute + 59_000L))
        )
        // Same formatter as the "X left today" line beside it, never a second spelling of a duration.
        val ms = 3 * 60 * minute + 5 * minute
        assertEquals("You've used Instagram for ${en(formatDuration(ms))} today", enOrNull(OverlayBlockInfo.todayUsageLine("Instagram", ms)))
    }

    @Test
    fun `under a minute there is no line, and a minute exactly is one`() {
        assertNull(enOrNull(OverlayBlockInfo.todayUsageLine("Instagram", 0L)))
        assertNull(enOrNull(OverlayBlockInfo.todayUsageLine("Instagram", minute - 1)))
        assertEquals("You've used Instagram for 1m today", enOrNull(OverlayBlockInfo.todayUsageLine("Instagram", minute)))
    }

    @Test
    fun `no reading or no app name means no line, never a placeholder`() {
        // null = not read for this block, or the read failed. Usage Access missing reads as 0 (above).
        assertNull(enOrNull(OverlayBlockInfo.todayUsageLine("Instagram", null)))
        assertNull(enOrNull(OverlayBlockInfo.todayUsageLine(null, 30 * minute)))
        assertNull(enOrNull(OverlayBlockInfo.todayUsageLine(" ", 30 * minute)))
    }

    /**
     * Over EVERY mode, so a mode added later has to be placed on one side deliberately. A website
     * block reads it too since #190 (its number is the site's own time, [usageSubject]).
     */
    @Test
    fun `only the countdown screens read today's usage, and never for Nuke`() {
        val countdowns = setOf(BlockMode.DELAY, BlockMode.HOLD, BlockMode.BREATHING, BlockMode.MIRROR)
        BlockMode.values().forEach { mode ->
            assertEquals("$mode", mode in countdowns, OverlayBlockInfo.readsTodayUsage(mode, nuke = false))
            assertFalse("$mode nuked", OverlayBlockInfo.readsTodayUsage(mode, nuke = true))
        }
    }

    // --- #190: the lines are about what the block is on ---

    private val ig = "com.instagram.android"

    @Test
    fun `a feature block is about the feature and reads that feature's time in that app`() {
        val subject = OverlayBlockInfo.usageSubject(
            packageName = ig,
            appLabel = "Instagram",
            featureKey = "REELS",
            featureLabel = "Instagram Reels",
            webDomain = null
        )
        assertEquals("Instagram Reels", subject.label)
        assertEquals(setOf(SurfaceKey.feature("REELS", ig)), subject.surfaces)
        assertEquals(
            "You've used Instagram Reels for 12m today",
            enOrNull(OverlayBlockInfo.todayUsageLine(subject.label, 12 * minute))
        )
    }

    /** The same key the service records under, so `www.` and `m.` read the one site's time. */
    @Test
    fun `a website block is about the site, normalised the way its time is recorded`() {
        val subject = OverlayBlockInfo.usageSubject(
            packageName = ig,
            appLabel = "Instagram",
            featureKey = null,
            featureLabel = null,
            webDomain = "www.instagram.com"
        )
        assertEquals("instagram.com", subject.label)
        assertEquals(setOf(WebSessionKey.forDomain("instagram.com")), subject.surfaces)
    }

    @Test
    fun `any other block is about the app and reads the app's whole time`() {
        val plain = OverlayBlockInfo.usageSubject(ig, "Instagram", featureKey = null, featureLabel = null, webDomain = null)
        assertEquals(OverlayBlockInfo.UsageSubject("Instagram", null), plain)
        // A feature key we cannot name is not a subject we can name either.
        assertEquals(
            OverlayBlockInfo.UsageSubject("Instagram", null),
            OverlayBlockInfo.usageSubject(ig, "Instagram", featureKey = "SOMETHING_NEW", featureLabel = null, webDomain = null)
        )
    }

    @Test
    fun `the left-today line names the surface only for a limit that counts only that surface`() {
        assertEquals("12m left today", en(OverlayBlockInfo.leftTodayText(12 * minute, null)))
        assertEquals("12m left today on Instagram Reels", en(OverlayBlockInfo.leftTodayText(12 * minute, "Instagram Reels")))
        assertEquals("12m left today on youtube.com", en(OverlayBlockInfo.leftTodayText(12 * minute, "youtube.com")))
        assertEquals("12m left today", en(OverlayBlockInfo.leftTodayText(12 * minute, " ")))
        assertEquals("Daily limit reached", en(OverlayBlockInfo.limitReachedText(null)))
        assertEquals("Daily limit reached on Instagram Reels", en(OverlayBlockInfo.limitReachedText("Instagram Reels")))
    }
}

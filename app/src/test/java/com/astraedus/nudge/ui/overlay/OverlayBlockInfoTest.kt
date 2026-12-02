package com.astraedus.nudge.ui.overlay

import com.astraedus.nudge.domain.model.BlockMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** L1 (pure unit): the block screen's All apps decisions (spec 3.9) and its used-today line (#202). */
class OverlayBlockInfoTest {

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
            OverlayBlockInfo.visibleRuleName("All apps", true, listOf("Spotify", "Maps"))
        )
        assertEquals("All apps", OverlayBlockInfo.visibleRuleName("All apps", true, emptyList()))
    }

    @Test
    fun `a normal block keeps the name the service sent`() {
        assertEquals("Social", OverlayBlockInfo.visibleRuleName("Social", false, listOf("ignored")))
        assertNull(OverlayBlockInfo.visibleRuleName(null, false, emptyList()))
    }

    @Test
    fun `until line is present only when the block carries an end time`() {
        assertEquals("Until 8:42 AM", OverlayBlockInfo.untilLine(123L) { "8:42 AM" })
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
        assertEquals("You've used Instagram for 25m today", OverlayBlockInfo.todayUsageLine("Instagram", 25 * minute))
        assertEquals(
            "You've used Instagram for 1h 12m today",
            OverlayBlockInfo.todayUsageLine("Instagram", 72 * minute + 59_000L)
        )
        // Same formatter as the "X left today" line beside it, never a second spelling of a duration.
        val ms = 3 * 60 * minute + 5 * minute
        assertEquals("You've used Instagram for ${formatDuration(ms)} today", OverlayBlockInfo.todayUsageLine("Instagram", ms))
    }

    @Test
    fun `under a minute there is no line, and a minute exactly is one`() {
        assertNull(OverlayBlockInfo.todayUsageLine("Instagram", 0L))
        assertNull(OverlayBlockInfo.todayUsageLine("Instagram", minute - 1))
        assertEquals("You've used Instagram for 1m today", OverlayBlockInfo.todayUsageLine("Instagram", minute))
    }

    @Test
    fun `no reading or no app name means no line, never a placeholder`() {
        // null = not read for this block, or the read failed. Usage Access missing reads as 0 (above).
        assertNull(OverlayBlockInfo.todayUsageLine("Instagram", null))
        assertNull(OverlayBlockInfo.todayUsageLine(null, 30 * minute))
        assertNull(OverlayBlockInfo.todayUsageLine(" ", 30 * minute))
    }

    /** Over EVERY mode, so a mode added later has to be placed on one side deliberately. */
    @Test
    fun `only the countdown screens read today's usage, and never for Nuke or a website`() {
        val countdowns = setOf(BlockMode.DELAY, BlockMode.HOLD, BlockMode.BREATHING, BlockMode.MIRROR)
        BlockMode.values().forEach { mode ->
            assertEquals(
                "$mode",
                mode in countdowns,
                OverlayBlockInfo.readsTodayUsage(mode, nuke = false, isWebBlock = false)
            )
            assertFalse("$mode nuked", OverlayBlockInfo.readsTodayUsage(mode, nuke = true, isWebBlock = false))
            assertFalse("$mode web", OverlayBlockInfo.readsTodayUsage(mode, nuke = false, isWebBlock = true))
        }
    }
}

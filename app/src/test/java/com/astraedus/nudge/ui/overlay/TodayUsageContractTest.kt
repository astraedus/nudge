package com.astraedus.nudge.ui.overlay

import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The WIRING of the countdown screens' "You've used X for Y today" line (#202), which no value test
 * can see: the overlay activity is not JVM-constructible and Compose UI is not JVM-testable here.
 * The line's copy and which blocks read it are value-tested in [OverlayBlockInfoTest]; the bounded
 * first-frame wait itself in `FirstFrameLookupTest`.
 *
 * Each assertion is a CLASS of defect:
 *  - the usage read (a `queryEvents` binder call over today) moving onto the main thread inside the
 *    first frame's `runBlocking`: the 1.32.1 redirect-app ANR (moto g32), with a second reader;
 *  - a second usage source growing in the overlay, so the line and the daily limit's "X left today"
 *    beside it disagree (the recurring two-sources-of-one-number defect, stats-and-charts.md);
 *  - a countdown body that takes the line and never draws it, or a mode whose body is never handed it.
 */
class TodayUsageContractTest {

    private fun code(relativePath: String): String =
        SourceScan.kotlinFile(relativePath).readText().lines()
            .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")

    private val activity by lazy { code("com/astraedus/nudge/ui/overlay/BlockOverlayActivity.kt") }

    private val render by lazy {
        activity.substringAfter("private fun render(intent: Intent)").substringBefore("\n    private fun ")
    }

    @Test
    fun `today's usage is read on IO, never inside the first frame's runBlocking`() {
        val blocking = render.substringAfter("runBlocking {").substringBefore("val redirect = RedirectAppController(")
        assertFalse(
            "usageRepository is read inside the main-thread runBlocking (the 1.32.1 ANR shape)",
            blocking.contains("usageRepository.")
        )
        assertTrue(
            "the first frame waits for today's usage only within its budget",
            blocking.contains("todayUsageLookup?.awaitWithin(OverlayBlockInfo.TODAY_USAGE_FIRST_FRAME_BUDGET_MS)")
        )

        val lookup = render.substringAfter("val todayUsageLookup = ").substringBefore("var todayUsageFirstFrame")
        assertTrue(
            "the lookup runs on IO, never on the activity's Main dispatcher (that would deadlock the wait)",
            lookup.contains("FirstFrameLookup(lifecycleScope, Dispatchers.IO)")
        )
        assertTrue("the read is inside that lookup", lookup.contains("usageRepository.getDailyForegroundTimeMs(packageName)"))
        assertEquals(
            "the overlay reads usage in exactly one place",
            1,
            Regex("""usageRepository\.""").findAll(activity).count()
        )
        assertTrue(
            "a reading that missed the budget still fills the line in",
            render.contains("OverlayBlockInfo.todayUsageLine(usageSubject.label, todayUsageLookup.await())")
        )
    }

    @Test
    fun `the budget stays far below the 5 s input-dispatch ANR`() {
        assertTrue(OverlayBlockInfo.TODAY_USAGE_FIRST_FRAME_BUDGET_MS in 1L..500L)
    }

    /** The one reading the daily limit spends against, never a second interpretation of the event log. */
    @Test
    fun `the overlay has no usage source of its own`() {
        listOf("ScreenTimeProvider", "queryEvents", "UsageStatsManager", "getPerAppSessionStats").forEach {
            assertFalse("BlockOverlayActivity must not read usage through $it", activity.contains(it))
        }
        assertTrue(activity.contains("lateinit var usageRepository: UsageRepository"))
    }

    /** The `BlockMode.X ->` branch of the activity's `when (mode)`, up to the next branch. */
    private fun branchFor(mode: BlockMode): String {
        val whenBlock = activity.substringAfter("when (mode) {").substringBefore("RedirectAppPickerHost(")
        assertTrue("no branch for $mode", whenBlock.contains("BlockMode.${mode.name} ->"))
        return whenBlock.substringAfter("BlockMode.${mode.name} ->").substringBefore("BlockMode.")
    }

    @Test
    fun `every countdown body is handed the line and draws it`() {
        OverlayBlockInfo.TODAY_USAGE_MODES.forEach { mode ->
            val call = branchFor(mode)
            val body = Regex("""\b([A-Z]\w*Content)\(""").find(call)!!.groupValues[1]
            assertTrue("$mode: $body is not handed the line", call.contains("todayUsage = todayUsage.value"))
            val source = code("com/astraedus/nudge/ui/overlay/$body.kt")
            assertTrue("$body must take the line", source.contains("todayUsage: String?"))
            assertTrue("$body must draw the line", source.contains("TodayUsageText(todayUsage"))
        }
        assertEquals(
            "one hand-off per countdown body, none to HARD_BLOCK or Nuke",
            OverlayBlockInfo.TODAY_USAGE_MODES.size,
            Regex("""todayUsage = todayUsage\.value""").findAll(activity).count()
        )
    }

    /** MIRROR has two pictures over one countdown; the camera failing must not drop the line. */
    @Test
    fun `MIRROR carries the line into both its camera body and its delay fallback`() {
        val mirror = code("com/astraedus/nudge/ui/overlay/MirrorContent.kt")
        assertEquals(2, Regex("""todayUsage = todayUsage,""").findAll(mirror).count())
        assertTrue(mirror.substringAfter("private fun MirrorCameraBody(").contains("TodayUsageText(todayUsage"))
        val delay = code("com/astraedus/nudge/ui/overlay/DelayContent.kt")
        assertTrue(delay.substringAfter("internal fun DelayBody(").contains("TodayUsageText(todayUsage)"))
    }
}

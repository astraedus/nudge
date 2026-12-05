package com.astraedus.nudge.service

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * K021: the re-evaluators that look at the app in front WITHOUT a window event of their own must
 * read the window off the main thread. Play ANR e54cdce48146 + crash d8241f2d6ddc (1.33.1, Infinix
 * HOT 30i, Android 12): the main thread was parked in `rootInActiveWindow` <-
 * `activeWindowPackageOrNull` <- `reevaluateForegroundForFirstUnlock`, called from the first-unlock
 * collector inside `withContext(Dispatchers.Main)`, while `NudgeMonitorService.onStartCommand`
 * waited behind it past its `startForeground` deadline.
 *
 * A source scan because this is a SHAPE bug (which thread a call is made on), invisible to any value
 * test: [OffMainForegroundReadTest] proves the helper keeps main free on real threads, the emulator
 * case `window-read-stall` proves it end to end, and this pins that the four call sites go through
 * the helper and nobody hops them back onto main. Event-path reads (the content-change switch,
 * feature detection, the block-arrival check, the picture-in-picture probe) stay on main by
 * platform contract and are out of scope.
 */
class NonEventWindowReadContractTest {

    private val code: String by lazy {
        SourceScan.code(SourceScan.kotlinFile("com/astraedus/nudge/service/NudgeAccessibilityService.kt"))
    }

    private val reevaluators = listOf(
        "reevaluateForegroundForFirstUnlock",
        "reevaluateForegroundForNuke",
        "recheckForegroundAtBoundary",
        "restartForegroundClockAfterRebind"
    )

    @Test
    fun `each non-event re-evaluator reads the window only through the off-main helper`() {
        reevaluators.forEach { name ->
            val body = SourceScan.bodyOf(code, "private suspend fun $name(")
            assertTrue("$name must read the window through readFrontThenOnMain", "readFrontThenOnMain(" in body)
            assertFalse("$name must not read the window itself on its caller's thread", "activeWindowPackageOrNull()" in body)
            assertFalse("$name must not read the window itself on its caller's thread", "rootInActiveWindow" in body)
        }
    }

    @Test
    fun `no caller hops a re-evaluator back onto the main thread`() {
        reevaluators.forEach { name ->
            val hopped = Regex("""withContext\(Dispatchers\.Main\)\s*\{[^}]*\b$name\(""")
            assertFalse(
                "$name is called inside withContext(Dispatchers.Main): the read would block main again (K021)",
                hopped.containsMatchIn(code)
            )
        }
        assertTrue(
            "the boundary watch fires on the main looper, so its re-check must be launched, not called",
            "onBoundary = { serviceScope.launch { recheckForegroundAtBoundary() } }" in code
        )
    }

    @Test
    fun `the helper reads on IO and acts on Main, and nothing hops to Main just to read the window`() {
        val helper = SourceScan.bodyOf(code, "private val offMainForegroundRead by lazy")
        assertTrue("readDispatcher = Dispatchers.IO" in helper)
        assertTrue("mainDispatcher = Dispatchers.Main" in helper)
        assertTrue("read = ::activeWindowPackageOrNull" in helper)
        assertFalse(
            "a coroutine that hops to Main only to call rootInActiveWindow blocks main on a slow system_server",
            Regex("""withContext\(Dispatchers\.Main\)\s*\{\s*try\s*\{\s*rootInActiveWindow""").containsMatchIn(code)
        )
    }

    @Test
    fun `every foreground signal is counted before anything else in applyForegroundSignal`() {
        val body = SourceScan.bodyOf(code, "private fun applyForegroundSignal(signal: ForegroundSignal)")
        val first = body.removePrefix("{").trim().lineSequence().first().trim()
        assertEquals(
            "the generation must be bumped first, so no early return can let a superseded read act",
            "foregroundGeneration.onSignal(signal)",
            first
        )
    }
}

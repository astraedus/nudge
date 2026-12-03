package com.astraedus.nudge.service

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Shape guard for who may start and stop `NudgeMonitorService`, and how a stop is sent.
 *
 * ## The bug (CI emulator run 46645535390, API 35, first launch, 2026-12-01)
 * The watchdog's first check started the monitor while `MainActivity`, still on onboarding,
 * stopped it 211 ms later. The platform brought the service down before `onStartCommand` reached
 * `startForeground` and killed the app with `ForegroundServiceDidNotStartInTimeException`. Two
 * shapes made that possible, and both are pinned here because neither is visible to the compiler:
 *
 * 1. `stop()` was a bare `stopService`, unaware of a start in flight. It must go through
 *    [MonitorStartLatch] under the same lock as `start()`, and `onStartCommand` must settle the
 *    latch after `startForeground` and honour a deferred stop. The latch's ORDER rule is tested on
 *    its own in [MonitorStartLatchTest]; the emulator case `monitor-start-stop` is the end-to-end
 *    proof on a real runtime.
 * 2. The `sync` callers disagreed about whether monitoring should run: the accessibility service
 *    and `BootReceiver` passed the master toggle alone, `MainActivity` passed the toggle AND
 *    onboarding. Every `sync` caller now passes `NudgePreferences.shouldMonitor`.
 *
 * `ProtectionCheck` (the watchdog) still calls `start()` without the onboarding gate, on purpose:
 * gating its restart without teaching `ProtectionWatchdog` about onboarding would turn a silent
 * restart into a "monitor dead" alert for a user who left onboarding half-way, and the watchdog's
 * alert policy is out of this fix's scope. Rule 1 is what makes its start safe against any stop.
 */
class MonitorStartSitesContractTest {

    private val monitorService = SourceScan.kotlinFile("com/astraedus/nudge/service/NudgeMonitorService.kt")
    private val serviceCode: String by lazy { SourceScan.code(monitorService) }

    private fun callersOf(call: String): Set<String> = SourceScan.kotlinSources()
        .filter { it != monitorService && SourceScan.code(it).contains(call) }
        .map { it.name }
        .toSet()

    @Test
    fun `every sync caller passes the one shouldMonitor answer`() {
        val callers = callersOf("NudgeMonitorService.sync(")
        assertEquals(
            "the sync call sites; a new one must read NudgePreferences.shouldMonitor too",
            setOf("MainActivity.kt", "NudgeAccessibilityService.kt", "BootReceiver.kt"),
            callers
        )
        SourceScan.kotlinSources().filter { it.name in callers }.forEach { file ->
            val code = SourceScan.code(file)
            assertTrue(
                "${file.name} calls NudgeMonitorService.sync but never reads shouldMonitor: a caller " +
                    "that asks a different question starts what MainActivity stops (the onboarding " +
                    "flap, and with an unlucky order the first-launch crash)",
                code.contains("shouldMonitor")
            )
            assertTrue(
                "${file.name} must pass shouldMonitor to sync, not the master toggle alone",
                Regex("""NudgeMonitorService\.sync\([^)]*\b(enabled|globalEnabled|isGlobalEnabled)\b""")
                    .find(code) == null
            )
        }
    }

    @Test
    fun `the accessibility service syncs from shouldMonitor, not from its isGlobalEnabled collector`() {
        val code = SourceScan.code(SourceScan.kotlinFile("com/astraedus/nudge/service/NudgeAccessibilityService.kt"))
        assertTrue(
            "NudgeAccessibilityService must call sync from a shouldMonitor collector: it binds the " +
                "moment onboarding gets the accessibility grant, with the toggle on by default",
            Regex("""shouldMonitor\.collect\s*\{[^}]*NudgeMonitorService\.sync\(""").containsMatchIn(code)
        )
    }

    @Test
    fun `direct start callers are only the resume healer and the watchdog`() {
        assertEquals(
            "NudgeMonitorService.start call sites outside the service; anything else goes through sync",
            setOf("MainActivity.kt", "ProtectionCheck.kt"),
            callersOf("NudgeMonitorService.start(")
        )
        val main = SourceScan.code(SourceScan.kotlinFile("com/astraedus/nudge/MainActivity.kt"))
        val healer = SourceScan.bodyOf(main, "private fun retryRefusedServiceStartOnResume(")
        assertTrue(
            "MainActivity's resume healer must gate its start on shouldMonitor",
            healer.contains("shouldMonitor()") && healer.contains("NudgeMonitorService.start(")
        )
    }

    @Test
    fun `stop defers to a pending start instead of calling stopService bare`() {
        val stop = SourceScan.bodyOf(serviceCode, "fun stop(context: Context)")
        assertTrue(
            "stop() must ask the latch before stopService: a bare stopService while a start is " +
                "pending is ForegroundServiceDidNotStartInTimeException",
            Regex("""synchronized\s*\(\s*startStopLock\s*\)[\s\S]*if\s*\(\s*startLatch\.onStopRequested\(\)\s*\)\s*\{[^}]*stopService\(""")
                .containsMatchIn(stop)
        )
        assertEquals("exactly one stopService, the latched one", 1, Regex("""stopService\(""").findAll(serviceCode).count())

        val start = SourceScan.bodyOf(serviceCode, "fun start(context: Context)")
        val record = start.indexOf("startLatch.onStartRequested()")
        val call = start.indexOf("startForegroundService(")
        assertTrue(
            "start() must record the pending start BEFORE startForegroundService, under startStopLock",
            Regex("""fun start\(context: Context\)[^{]*synchronized\(startStopLock\)""").containsMatchIn(serviceCode) &&
                record in 0 until call
        )
        assertTrue(
            "a startForegroundService that threw must un-record its pending start",
            Regex("""catch\s*\([^)]*IllegalStateException\)\s*\{[^}]*startLatch\.onStartRequestFailed\(\)""")
                .containsMatchIn(start)
        )
    }

    @Test
    fun `onStartCommand settles the latch after startForeground and honours a deferred stop`() {
        val body = SourceScan.bodyOf(serviceCode, "override fun onStartCommand(")
        val foreground = body.indexOf("tryStartForeground")
        val delivered = body.indexOf("onStartDelivered()")
        val refusal = Regex("""if\s*\(\s*denied\s*!=\s*null\s*\)""").find(body)?.range?.first ?: -1
        assertTrue(
            "onStartDelivered() must run after startForeground and BEFORE the refusal branch, so a " +
                "refused start (#195) is not left pending forever",
            foreground in 0 until delivered && delivered < refusal
        )
        val deferred = Regex("""if\s*\(\s*stopWasRequested\s*\)""").find(body)
        assertTrue("onStartCommand must branch on the deferred stop", deferred != null)
        val branch = SourceScan.bodyOf(body.substring(deferred!!.range.first), "if")
        assertTrue(
            "the deferred stop must stopSelf(startId) unsticky: a newer queued start must win",
            Regex("""\bstopSelf\(\s*startId\s*\)""").containsMatchIn(branch) &&
                branch.contains("return START_NOT_STICKY")
        )
        assertTrue(
            "a deferred-stop start must stop before it claims to be running or starts the poll",
            body.indexOf("isRunning = true") > deferred.range.first &&
                body.indexOf("startHealthPoll()") > deferred.range.first
        )
    }
}

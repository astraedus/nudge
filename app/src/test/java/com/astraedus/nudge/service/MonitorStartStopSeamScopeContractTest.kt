package com.astraedus.nudge.service

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The monitor-start-stop seam (`src/debug/.../MonitorStartStopDebugReceiver.kt`) starts and stops
 * the monitor service back to back on demand, for the emulator case that reproduces the first-launch
 * `ForegroundServiceDidNotStartInTimeException` (CI run 46645535390). It must exist under
 * `app/src/debug` and nowhere in `app/src/main`, so a release build can never carry it, must answer
 * only the adb shell, and must drive the PRODUCTION start/stop entry points rather than a copy of
 * them (a seam with its own `stopService` would prove nothing about the shipping path).
 */
class MonitorStartStopSeamScopeContractTest {

    private val needles = listOf(
        "MonitorStartStopDebugReceiver",
        "MonitorStartStopSeam",
        "dev.astraedus.nudge.debug.MONITOR_START_STOP"
    )

    private fun sourcesUnder(dir: File): List<File> =
        dir.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.toList()

    private val seamFile = "src/debug/java/com/astraedus/nudge/service/MonitorStartStopDebugReceiver.kt"

    @Test
    fun `the seam and its action appear only under src debug`() {
        val debugText = sourcesUnder(SourceScan.appFile("src/debug")).joinToString("\n") { it.readText() }
        needles.forEach { assertTrue("$it must exist under src/debug", debugText.contains(it)) }

        val leaks = sourcesUnder(SourceScan.appFile("src/main"))
            .filter { f -> needles.any { f.readText().contains(it) } }
            .map { it.path }
        assertTrue("debug-only monitor-start-stop seam leaked into src/main: $leaks", leaks.isEmpty())
    }

    @Test
    fun `the seam receiver only answers the adb shell`() {
        val manifest = SourceScan.appFile("src/debug/AndroidManifest.xml").readText()
            .replace(Regex("""<!--[\s\S]*?-->"""), "")
        val receiver = Regex("""<receiver[^>]*MonitorStartStopDebugReceiver[^>]*>""").find(manifest)?.value
        assertTrue("src/debug/AndroidManifest.xml must declare MonitorStartStopDebugReceiver", receiver != null)
        assertTrue(
            "MonitorStartStopDebugReceiver must be guarded by android.permission.DUMP (shell-only), found: $receiver",
            receiver!!.contains("android:permission=\"android.permission.DUMP\"")
        )
    }

    @Test
    fun `the seam drives the production start and stop, in that order, and nothing else`() {
        val code = SourceScan.code(SourceScan.appFile(seamFile))
        assertTrue(
            "the seam must call NudgeMonitorService.start and then .stop as consecutive statements: " +
                "anything between them could let onStartCommand run first and hide the race",
            Regex("""NudgeMonitorService\.start\(context\)\s+NudgeMonitorService\.stop\(context\)""")
                .containsMatchIn(code)
        )
        listOf("stopService(", "startForegroundService(", "startService(", "stopSelf(").forEach {
            assertTrue("the seam must not call $it itself: it would bypass the code under test", !code.contains(it))
        }
    }
}

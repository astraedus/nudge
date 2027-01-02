package com.astraedus.nudge.service

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The window-read-stall seam (`src/debug/.../WindowReadStallDebugReceiver.kt`) makes one of the
 * accessibility service's active-window reads slow on demand, for the emulator case behind K021
 * (Play ANR e54cdce48146: the main thread parked in `rootInActiveWindow` while
 * `NudgeMonitorService` waited to call `startForeground`). It must exist under `app/src/debug` and
 * nowhere in `app/src/main`, must answer only the adb shell, and must reach the production service
 * through the field names it reflects on, or the case silently stalls nothing.
 */
class WindowReadStallSeamScopeContractTest {

    private val needles = listOf(
        "WindowReadStallDebugReceiver",
        "WindowReadStallSeam",
        "dev.astraedus.nudge.debug.WINDOW_READ_STALL"
    )

    private fun sourcesUnder(dir: File): List<File> =
        dir.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.toList()

    private val seamFile = "src/debug/java/com/astraedus/nudge/service/WindowReadStallDebugReceiver.kt"

    @Test
    fun `the seam and its action appear only under src debug`() {
        val debugText = sourcesUnder(SourceScan.appFile("src/debug")).joinToString("\n") { it.readText() }
        needles.forEach { assertTrue("$it must exist under src/debug", debugText.contains(it)) }

        // src/main may NAME the seam in a comment (the field it reflects on says why it is a field),
        // but no code there may reference it.
        val leaks = sourcesUnder(SourceScan.appFile("src/main"))
            .filter { f ->
                val code = if (f.extension == "kt") SourceScan.code(f) else
                    f.readText().replace(Regex("""<!--[\s\S]*?-->"""), "")
                needles.any { code.contains(it) }
            }
            .map { it.path }
        assertTrue("debug-only window-read-stall seam leaked into src/main: $leaks", leaks.isEmpty())
    }

    @Test
    fun `the seam receiver only answers the adb shell`() {
        val manifest = SourceScan.appFile("src/debug/AndroidManifest.xml").readText()
            .replace(Regex("""<!--[\s\S]*?-->"""), "")
        val receiver = Regex("""<receiver[^>]*WindowReadStallDebugReceiver[^>]*>""").find(manifest)?.value
        assertTrue("src/debug/AndroidManifest.xml must declare WindowReadStallDebugReceiver", receiver != null)
        assertTrue(
            "WindowReadStallDebugReceiver must be guarded by android.permission.DUMP (shell-only), found: $receiver",
            receiver!!.contains("android:permission=\"android.permission.DUMP\"")
        )
    }

    @Test
    fun `the fields the seam reflects on exist in the service, and only the seam reassigns the read`() {
        val seam = SourceScan.code(SourceScan.appFile(seamFile))
        val service = SourceScan.code(
            SourceScan.kotlinFile("com/astraedus/nudge/service/NudgeAccessibilityService.kt")
        )
        assertTrue(seam.contains("const val INSTANCE_FIELD = \"instance\""))
        assertTrue(seam.contains("const val READ_FIELD = \"activeWindowRead\""))
        assertTrue(seam.contains("const val FIRST_UNLOCK_FRAME = \"reevaluateForegroundForFirstUnlock\""))
        assertTrue(
            "the service must keep `private var instance` (the seam reads it by reflection)",
            Regex("""private var instance: NudgeAccessibilityService\?""").containsMatchIn(service)
        )
        assertTrue(
            "the service must keep the `activeWindowRead` field the seam wraps",
            // The body reads rootInActiveWindow, attributed like the events since #277.
            Regex("""private var activeWindowRead: \(\) -> String\? = \{\s*(//[^\n]*\s*)?rootInActiveWindow\?\.let""")
                .containsMatchIn(service)
        )
        assertTrue(
            "nothing in the service may reassign activeWindowRead: it is a field only for the seam",
            Regex("""\bactiveWindowRead\s*=[^=]""").find(service) == null
        )
        assertTrue(
            "the first-unlock re-evaluator the seam targets must exist under that name",
            service.contains("fun reevaluateForegroundForFirstUnlock(")
        )
    }

    @Test
    fun `the seam drives the production monitor start and the production stamp write`() {
        val seam = SourceScan.code(SourceScan.appFile(seamFile))
        assertTrue(seam.contains("NudgeMonitorService.start(context)"))
        assertTrue(seam.contains("preferences.setFirstUnlockAt(stamp)"))
        listOf("stopService(", "startForegroundService(", "startService(", "stopSelf(").forEach {
            assertTrue("the seam must not call $it itself: it would bypass the code under test", !seam.contains(it))
        }
    }
}

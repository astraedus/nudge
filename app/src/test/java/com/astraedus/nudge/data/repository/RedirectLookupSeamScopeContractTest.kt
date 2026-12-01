package com.astraedus.nudge.data.repository

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The redirect-lookup seam (`src/debug/.../RedirectLookupDebugReceiver.kt`) slows the installed-apps
 * listing on purpose, for the emulator case that reproduces the moto g32 block-screen ANR. It must
 * exist under `app/src/debug` and nowhere in `app/src/main`, so a release build can never carry a
 * way to make the block screen slow.
 *
 * It also reaches two private fields of [InstalledAppsRepository] by name (the production class has
 * no injection point for a test source and must not grow one). A rename would only show up as a red
 * emulator run, so the names are pinned here, where a JVM test says exactly what moved.
 */
class RedirectLookupSeamScopeContractTest {

    private val needles = listOf(
        "RedirectLookupDebugReceiver",
        "SlowInstalledAppsSource",
        "OverlayFrameLog",
        "dev.astraedus.nudge.debug.SLOW_REDIRECT_LOOKUP"
    )

    private fun sourcesUnder(dir: File): List<File> =
        dir.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.toList()

    @Test
    fun `the seam and its action appear only under src debug`() {
        val debugText = sourcesUnder(SourceScan.appFile("src/debug")).joinToString("\n") { it.readText() }
        needles.forEach { assertTrue("$it must exist under src/debug", debugText.contains(it)) }

        val leaks = sourcesUnder(SourceScan.appFile("src/main"))
            .filter { f -> needles.any { f.readText().contains(it) } }
            .map { it.path }
        assertTrue("debug-only redirect-lookup seam leaked into src/main: $leaks", leaks.isEmpty())
    }

    @Test
    fun `the seam receiver only answers the adb shell`() {
        val manifest = SourceScan.appFile("src/debug/AndroidManifest.xml").readText()
            .replace(Regex("""<!--[\s\S]*?-->"""), "")
        val receiver = Regex("""<receiver[^>]*RedirectLookupDebugReceiver[^>]*>""").find(manifest)?.value
        assertTrue("src/debug/AndroidManifest.xml must declare RedirectLookupDebugReceiver", receiver != null)
        assertTrue(
            "RedirectLookupDebugReceiver must be guarded by android.permission.DUMP (shell-only), found: $receiver",
            receiver!!.contains("android:permission=\"android.permission.DUMP\"")
        )
    }

    @Test
    fun `the fields the seam swaps still exist under the names it uses`() {
        val repository = SourceScan.mainFile(
            "java/com/astraedus/nudge/data/repository/InstalledAppsRepository.kt"
        ).readText()
        assertTrue(
            "InstalledAppsRepository must keep `private val source: InstalledAppsSource` " +
                "(RedirectLookupDebugReceiver swaps it by name); rename both together",
            Regex("""private\s+val\s+source\s*:\s*InstalledAppsSource""").containsMatchIn(repository)
        )
        assertTrue(
            "InstalledAppsRepository must keep `private var cachedApps` " +
                "(RedirectLookupDebugReceiver clears it by name); rename both together",
            Regex("""private\s+var\s+cachedApps\s*:""").containsMatchIn(repository)
        )

        val seam = SourceScan.appFile(
            "src/debug/java/com/astraedus/nudge/data/repository/RedirectLookupDebugReceiver.kt"
        ).readText()
        assertTrue(seam.contains("SOURCE_FIELD = \"source\""))
        assertTrue(seam.contains("CACHE_FIELD = \"cachedApps\""))
    }
}

package com.astraedus.nudge.ui.overlay

import com.astraedus.nudge.testing.SourceScan
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #71: a block screen shrunk into a floating window or a split-screen half leaves the
 * blocked app usable beside or behind it. Every full-screen Nudge screen that stands between the
 * user and something (the block overlay, the Strict Mode guard, the PiP explainer) must refuse
 * multi-window and picture-in-picture in the manifest.
 *
 * The CLASS, not the instance: every activity on `Theme.Nudge.Overlay`, so a new overlay screen
 * cannot ship without the flags. The manifest is the only place this lives; nothing at runtime
 * can observe a missing flag until a user on the right phone finds the gesture.
 */
class OverlayManifestContractTest {

    private val manifest: String by lazy {
        SourceScan.mainFile("AndroidManifest.xml").readText()
    }

    private val overlayActivities: List<String> by lazy {
        Regex("""<activity\b[^>]*?/?>""").findAll(manifest)
            .map { it.value }
            .filter { it.contains("""android:theme="@style/Theme.Nudge.Overlay"""") }
            .toList()
    }

    private fun nameOf(block: String): String =
        Regex("""android:name="([^"]+)"""").find(block)?.groupValues?.get(1) ?: block

    @Test
    fun `the overlay activities are found, including the block screen`() {
        val names = overlayActivities.map(::nameOf)
        assertTrue(
            "expected the block overlay among the Theme.Nudge.Overlay activities, found $names",
            ".ui.overlay.BlockOverlayActivity" in names
        )
        assertTrue("expected at least 3 overlay activities, found $names", names.size >= 3)
    }

    @Test
    fun `every overlay activity refuses multi-window`() {
        val missing = overlayActivities
            .filterNot { it.contains("""android:resizeableActivity="false"""") }
            .map(::nameOf)
        assertTrue("overlay activities without resizeableActivity=false: $missing", missing.isEmpty())
    }

    /**
     * Issue #231: turning the phone destroyed and rebuilt the block screen, and the rebuilt one
     * started its countdown again from the full delay (the phone pause and the Strict Mode guard's
     * code had the same flaw). Each overlay screen keeps itself across a turn by handling the change
     * in place. The four values are the ones a turn or a window resize sends: missing any one of
     * them and that change still recreates the screen. The behaviour itself is proved on an emulator
     * by `SMOKE_CASE=rotation-countdown` in scripts/emulator-smoke.sh; this pins the mechanism.
     */
    @Test
    fun `every overlay activity keeps itself across a turn of the phone`() {
        val required = setOf("orientation", "screenSize", "screenLayout", "smallestScreenSize")
        val missing = overlayActivities.mapNotNull { block ->
            val handled = Regex("""android:configChanges="([^"]*)"""").find(block)
                ?.groupValues?.get(1)?.split('|')?.map(String::trim)?.toSet().orEmpty()
            (required - handled).takeIf { it.isNotEmpty() }?.let { "${nameOf(block)} lacks $it" }
        }
        assertTrue("overlay activities that a turn would recreate: $missing", missing.isEmpty())
    }

    @Test
    fun `every overlay activity refuses picture-in-picture`() {
        val missing = overlayActivities
            .filterNot { it.contains("""android:supportsPictureInPicture="false"""") }
            .map(::nameOf)
        assertTrue("overlay activities without supportsPictureInPicture=false: $missing", missing.isEmpty())
    }
}

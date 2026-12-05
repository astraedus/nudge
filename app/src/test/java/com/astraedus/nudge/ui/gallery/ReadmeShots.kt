package com.astraedus.nudge.ui.gallery

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.Snapshot
import app.cash.paparazzi.SnapshotHandler
import com.android.resources.NightMode
import com.astraedus.nudge.ui.overlay.BreathingContent
import com.astraedus.nudge.ui.overlay.DelayContent
import com.astraedus.nudge.ui.overlay.HardBlockContent
import com.astraedus.nudge.ui.redirect.RedirectAppBubble
import com.astraedus.nudge.ui.redirect.RedirectAppBubbles
import com.astraedus.nudge.ui.screens.home.HomeContent
import com.astraedus.nudge.ui.screens.nuke.NukeStatusCard
import com.astraedus.nudge.ui.theme.NudgeTheme
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/**
 * The raw screens behind the README pictures (`store-listing/readme/`), rendered from the same
 * fictional [GalleryFixtures] the golden gallery uses, so the README never shows real user data and
 * can be redrawn from code whenever the UI changes (the old pictures sat on the 2026-05 UI for
 * seven months because they were phone screenshots nobody re-took).
 *
 * This is NOT a golden test: it compares nothing. A custom [SnapshotHandler] writes each frame to
 * `app/build/readme-shots/` instead of the goldens folder, and `useDeviceResolution = true` keeps
 * the Pixel 3's full 1080 x 2160 (Paparazzi otherwise scales every frame down to 1000 px tall,
 * which is what the goldens are, and too soft for a README). It lives in the gallery
 * package only because `app/build.gradle.kts` puts layoutlib on the classpath for that package
 * alone; it therefore runs (and writes nothing that is checked) inside every `verifyPaparazziDebug`.
 *
 * Redraw: `./gradlew :app:recordPaparazziDebug --tests '*ReadmeShots*' --max-workers=2`, then
 * `python3 store-listing/readme/build.py` frames them (see that script's header).
 */
class ReadmeShots {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_3,
        snapshotHandler = FullSizePng,
        useDeviceResolution = true
    )

    @Test
    fun home() = shot(dark = false) {
        HomeContent(
            state = GalleryFixtures.home(),
            nukeSummary = GalleryFixtures.nukeSummary(),
            lockCard = null,
            onToggleGlobalEnabled = {},
            onNavigateToApps = {},
            onNavigateToStats = {},
            onNavigateToSettings = {},
            onNavigateToWillpower = {},
            onNavigateToInterventions = {},
            onNavigateToAppDetail = {},
            onNavigateToNuke = {},
            onOpenAllAppsRule = {}
        )
    }

    @Test
    fun delay() = shot(dark = false) {
        DelayContent(
            delaySeconds = 15,
            onComplete = {},
            onCancel = {},
            ruleName = "Evenings",
            appLabel = GalleryFixtures.BLOCKED_LABEL,
            dailyTimeRemainingMs = GalleryFixtures.DELAY_REMAINING_TODAY_MS,
            dailyLimitMinutes = GalleryFixtures.DELAY_DAILY_LIMIT_MINUTES,
            todayUsage = GalleryFixtures.todayUsageLine(),
            titlePool = listOf(GalleryFixtures.delayTitle()),
            subtitlePool = listOf(GalleryFixtures.delaySubtitle()),
            redirect = { RedirectAppBubble(target = null, onLaunch = {}, onEdit = {}) }
        )
    }

    @Test
    fun breathing() = shot(dark = true) {
        BreathingContent(
            delaySeconds = 30,
            onComplete = {},
            onCancel = {},
            ruleName = "Evenings",
            appLabel = GalleryFixtures.BLOCKED_LABEL,
            subtitlePool = listOf(GalleryFixtures.delaySubtitle())
        )
    }

    @Test
    fun hardBlock() = shot(dark = true) {
        HardBlockContent(
            packageName = GalleryFixtures.BLOCKED_PACKAGE,
            appLabel = GalleryFixtures.BLOCKED_LABEL,
            onGoBack = {},
            ruleName = "Evenings",
            untilText = "Until 9:00 PM",
            messagePool = listOf(GalleryFixtures.hardBlockMessage()),
            canUseEmergencyPass = true,
            redirect = { RedirectAppBubbles(targets = GalleryFixtures.redirectApps(), onLaunch = {}, onEdit = {}) }
        )
    }

    @Test
    fun nuke() = shot(dark = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(16.dp)) {
                NukeStatusCard(
                    GalleryFixtures.nukeOn(),
                    hasCamera = true,
                    onScanToggle = {},
                    onNukeNow = {},
                    onEmergencyEnd = {},
                    timerLeftMs = GalleryFixtures.nukeLongLockLeftMs()
                )
            }
        }
    }

    private fun shot(dark: Boolean, content: @Composable () -> Unit) {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_3.copy(nightMode = if (dark) NightMode.NIGHT else NightMode.NOTNIGHT)
        )
        paparazzi.snapshot {
            NudgeTheme(darkTheme = dark, dynamicColor = false) { content() }
        }
    }

    /**
     * Writes the first frame of each snapshot, named after the test method.
     *
     * Built through reflection on purpose: the frame arrives as a `java.awt.image.BufferedImage`,
     * and the unit-test compile classpath is Android's, which has no `java.awt` or `javax.imageio`
     * (the compiler reports both as unresolved). The test JVM itself is a desktop JDK, so the same
     * classes exist at runtime, and a [Proxy] can implement the frame handler without naming them.
     */
    private object FullSizePng : SnapshotHandler {
        private val renderedImage = Class.forName("java.awt.image.RenderedImage")
        private val write = Class.forName("javax.imageio.ImageIO")
            .getMethod("write", renderedImage, String::class.java, File::class.java)

        override fun newFrameHandler(snapshot: Snapshot, frameCount: Int, fps: Int): SnapshotHandler.FrameHandler {
            var written = false
            return Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(SnapshotHandler.FrameHandler::class.java)
            ) { _, method, args ->
                if (method.name == "handle" && !written) {
                    val dir = File("build/readme-shots").apply { mkdirs() }
                    write.invoke(null, args!![0], "png", File(dir, "${snapshot.testName.methodName}.png"))
                    written = true
                }
                null
            } as SnapshotHandler.FrameHandler
        }

        override fun close() = Unit
    }
}

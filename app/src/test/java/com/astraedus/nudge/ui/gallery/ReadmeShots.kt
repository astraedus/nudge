package com.astraedus.nudge.ui.gallery

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import com.astraedus.nudge.data.db.entity.UsageEvent
import com.astraedus.nudge.ui.feedback.FeedbackForm
import com.astraedus.nudge.ui.screens.stats.HistoryRange
import com.astraedus.nudge.ui.screens.stats.UsageHistoryContent
import com.astraedus.nudge.ui.screens.recap.RecapAppRow
import com.astraedus.nudge.ui.screens.recap.RecapBanner
import com.astraedus.nudge.ui.screens.recap.RecapCalculator
import com.astraedus.nudge.ui.screens.recap.RecapContent
import com.astraedus.nudge.ui.screens.recap.RecapShare
import com.astraedus.nudge.ui.screens.recap.RecapUiState
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalContext
import com.astraedus.nudge.domain.text.raw
import com.astraedus.nudge.ui.text.resolve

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
            subtitlePool = listOf(GalleryFixtures.delaySubtitle()),
            // Most of the way through a breath in, when the colour has opened out.
            clock = { _, _ -> remember { mutableLongStateOf(10_000L) } }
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

    // ---- The year recap (1.37.0). One settled card per picture, from a fictional year.

    @Test fun recapIntro() = recap(0)
    @Test fun recapTotal() = recap(1)
    @Test fun recapWalkAways() = recap(2)
    @Test fun recapTopApp() = recap(3)
    @Test fun recapWeakHour() = recap(4)
    @Test fun recapStrongHour() = recap(5)
    @Test fun recapRoughDay() = recap(6)
    @Test fun recapMonths() = recap(7)
    @Test fun recapType() = recap(8)
    @Test fun recapEnd() = recap(9)

    @Test
    fun recapShareCard() = shot(dark = true) {
        val state = recapState()
        val context = LocalContext.current
        val bitmap = RecapShare.render(context, state.summary, state.topApps.first().label.resolve(context), is24Hour = false)
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth())
        }
    }

    @Test
    fun recapBanner() = shot(dark = false) {
        Column(Modifier.fillMaxSize().background(Color(0xFFFBFDF9)).padding(16.dp)) {
            RecapBanner(year = 2026, onClick = {})
        }
    }

    @Test
    fun feedbackForm() = shot(dark = false) {
        Column(Modifier.fillMaxSize().background(Color(0xFFFBFDF9)).padding(top = 24.dp)) {
            FeedbackForm(message = "", onMessageChange = {}, onEmail = {}, onGitHub = {})
        }
    }

    private fun recap(page: Int) = shot(dark = true) {
        RecapContent(
            state = recapState(),
            is24Hour = false,
            onClose = {},
            onShare = {},
            onFeedback = {},
            initialPage = page,
            animate = false
        )
    }

    /** A made-up year: started in August, worst late at night, better by December. */
    private fun recapState(): RecapUiState {
        val zone = ZoneId.of("UTC")
        fun ts(month: Int, day: Int, hour: Int) =
            LocalDateTime.of(2026, month, day, hour, 0).atZone(zone).toInstant().toEpochMilli()
        val events = mutableListOf<UsageEvent>()
        fun add(pkg: String, month: Int, day: Int, hour: Int, walked: Boolean) {
            val t = ts(month, day, hour) + events.size
            events += UsageEvent(packageName = pkg, timestamp = t, wasBlocked = true, blockMode = "DELAY")
            if (walked) events += UsageEvent(packageName = pkg, timestamp = t + 1, wasBlocked = true, userChangedMind = true)
        }
        val random = Random(7)
        val perMonth = mapOf(8 to 150, 9 to 310, 10 to 420, 11 to 290, 12 to 180)
        val walkRate = mapOf(8 to 0.22, 9 to 0.27, 10 to 0.31, 11 to 0.38, 12 to 0.44)
        val apps = listOf("Instagram", "Instagram", "Instagram", "YouTube", "YouTube", "Reddit")
        val hours = listOf(23, 23, 23, 22, 22, 0, 21, 21, 13, 12, 8, 8, 9, 16, 18, 20, 7)
        for ((month, count) in perMonth) repeat(count) {
            val hour = hours[random.nextInt(hours.size)]
            val day = if (month == 10 && random.nextInt(9) == 0) 14 else 1 + random.nextInt(if (month == 12) 20 else 28)
            val morning = hour in 7..9
            add(apps[random.nextInt(apps.size)], month, day, hour, random.nextDouble() < walkRate.getValue(month) + if (morning) 0.3 else 0.0)
        }
        val calc = RecapCalculator()
        val summary = calc.summarize(events, calc.window(ts(12, 21, 10), zone), zone)
        return RecapUiState(false, summary, summary.apps.take(3).map { RecapAppRow(raw(it.packageName), it.attempts, it.walkAways) })
    }

    // ---- Usage history (1.39.0): a fictional year of screen time and block screens.

    @Test fun historyMonth() = history(HistoryRange.MONTH, dark = false, selected = null)
    @Test fun historySixMonths() = history(HistoryRange.SIX_MONTHS, dark = true, selected = 20)
    @Test fun historyYear() = history(HistoryRange.YEAR, dark = false, selected = null)
    @Test fun historyNew() = history(HistoryRange.YEAR, dark = false, selected = null, daysKept = 6)

    private fun history(range: HistoryRange, dark: Boolean, selected: Int?, daysKept: Int = 400) = shot(dark) {
        UsageHistoryContent(
            state = GalleryFixtures.usageHistory(range, selected, daysKept),
            onNavigateBack = {},
            onSelectRange = {},
            onSelectBucket = {},
            onNavigateToAppDetail = {}
        )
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

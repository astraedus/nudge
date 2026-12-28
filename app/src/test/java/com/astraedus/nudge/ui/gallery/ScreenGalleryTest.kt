package com.astraedus.nudge.ui.gallery

import com.astraedus.nudge.ui.screens.stats.HistoryRange
import com.astraedus.nudge.ui.screens.stats.UsageHistoryContent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import com.astraedus.nudge.ui.components.rule.ExtraWindowForm
import com.astraedus.nudge.ui.components.rule.ScheduleKind
import com.astraedus.nudge.ui.guide.GuideContent
import com.astraedus.nudge.ui.guide.GuideContentList
import com.astraedus.nudge.ui.guide.GuideTopicBody
import com.astraedus.nudge.ui.guide.TourScreen
import com.astraedus.nudge.ui.whatsnew.WhatsNew
import com.astraedus.nudge.ui.whatsnew.WhatsNewBody
import com.astraedus.nudge.ui.components.rule.WhenSection
import com.astraedus.nudge.ui.overlay.BreathingContent
import com.astraedus.nudge.ui.overlay.DelayContent
import com.astraedus.nudge.ui.overlay.HardBlockContent
import com.astraedus.nudge.ui.overlay.HoldContent
import com.astraedus.nudge.ui.redirect.RedirectAppBubble
import com.astraedus.nudge.ui.redirect.RedirectAppBubbles
import com.astraedus.nudge.ui.redirect.RedirectAppPickerBody
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.ui.screens.allapps.AllAppsForm
import com.astraedus.nudge.ui.screens.allapps.HowAndWhen
import com.astraedus.nudge.ui.screens.apps.AppListContent
import com.astraedus.nudge.ui.screens.groups.BlockingFields
import com.astraedus.nudge.ui.screens.groups.GroupRuleForm
import com.astraedus.nudge.domain.trust.TrustStart
import com.astraedus.nudge.domain.trust.TrustStartMode
import com.astraedus.nudge.ui.screens.home.HomeContent
import com.astraedus.nudge.ui.screens.home.PowerButton
import com.astraedus.nudge.ui.screens.home.PowerSheetBody
import com.astraedus.nudge.ui.screens.nuke.NukeCustomDurationFields
import com.astraedus.nudge.ui.screens.nuke.NukeStatusCard
import com.astraedus.nudge.ui.theme.NudgeTheme
import androidx.compose.ui.graphics.asImageBitmap
import com.astraedus.nudge.ui.trust.ReceiptPhotoFrame
import com.astraedus.nudge.ui.trust.ReceiptsContent
import com.astraedus.nudge.ui.trust.TrustDoneContent
import com.astraedus.nudge.ui.trust.TrustHome
import com.astraedus.nudge.ui.trust.TrustReminderSheet
import com.astraedus.nudge.ui.trust.TrustRunningState
import com.astraedus.nudge.ui.trust.TrustStartContent
import org.junit.Rule
import org.junit.Test

/**
 * Golden images of curated screen states (Paparazzi, JVM-only via layoutlib; no device, no
 * Robolectric). How to add a screen, record and review a diff: `docs/screenshot-tests.md`.
 *
 * Every screen renders from [GalleryFixtures], never from real user data, through the same
 * stateless `XContent(state, callbacks)` entry point its production screen calls.
 *
 * Pixel 3 geometry (393dp wide) because that is the bench device every manual QA run uses, and a
 * narrow screen is where clipped switches and overflowing labels show first.
 *
 * `dynamicColor = false`: the device's wallpaper palette would replace the brand colours on
 * Android 12+, and a golden must not depend on whatever wallpaper layoutlib assumes.
 */
class ScreenGalleryTest {

    /**
     * `maxPercentDifference = 0.0`: any changed pixel fails. Paparazzi's default lets 0.1% through,
     * and #154's lost 12dp switch inset changes only 0.22% of the Home frame, so a 4dp slip would
     * pass unseen. layoutlib renders in software with its own bundled fonts, and the CI goldens
     * were byte-identical to a laptop render, so zero tolerance does not make the gate flaky.
     */
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_3, maxPercentDifference = 0.0)

    /** A 360dp-wide phone at 1.3x font scale, where the reported folding first showed. */
    private val phone360 = DeviceConfig.PIXEL_3.copy(
        screenWidth = 1080,
        screenHeight = 2400,
        xdpi = 480,
        ydpi = 480,
        orientation = ScreenOrientation.PORTRAIT,
        density = Density.XXHIGH,
        fontScale = 1.3f
    )

    /** The Pixel 3, tall enough for the whole Override form. */
    private val tallPhone = DeviceConfig.PIXEL_3.copy(screenHeight = 3000)

    @Test
    fun home_light() = snapshot(dark = false) { home() }

    @Test
    fun home_dark() = snapshot(dark = true) { home() }

    @Test
    fun manageApps_light() = snapshot(dark = false) {
        AppListContent(
            state = GalleryFixtures.manageApps(),
            onSearchQueryChange = {},
            onNavigateBack = {},
            onNavigateToAppConfig = {},
            onOpenGroup = {},
            onOpenAllAppsRule = {},
            onToggleAllApps = {},
            onToggleGroup = {},
            onToggleApp = {},
            onBlockSeveral = {}
        )
    }

    @Test
    fun blockOverlay_hardBlock_light() = snapshot(dark = false) {
        HardBlockContent(
            packageName = GalleryFixtures.BLOCKED_PACKAGE,
            appLabel = GalleryFixtures.BLOCKED_LABEL,
            onGoBack = {},
            ruleName = "Evenings",
            untilText = "Until 9:00 PM",
            // One entry, so the screen's random pick is deterministic. The text is a real
            // shipped message (NudgeMessages.hardBlockMessages), not one written for the test.
            messagePool = listOf(GalleryFixtures.hardBlockMessage()),
            canUseEmergencyPass = true,
            redirect = { RedirectAppBubble(target = null, onLaunch = {}, onEdit = {}) }
        )
    }

    // The breathing screen (#213) at three fixed moments of a 15 s wait (breaths of 7.5 s).

    @Test
    fun blockOverlay_breathing_start_light() = snapshot(dark = false) { breathingAt(0L) }

    @Test
    fun blockOverlay_breathing_halfIn_dark() = snapshot(dark = true) { breathingAt(1_900L) }

    @Test
    fun blockOverlay_breathing_full_dark() = snapshot(dark = true) { breathingAt(3_700L) }

    /** The wait is over: the question in the ring and the way in under it (#213). */
    @Test
    fun blockOverlay_breathing_choose_light() = snapshot(dark = false) { breathingAt(15_000L) }

    @Composable
    private fun breathingAt(elapsedMs: Long) = BreathingContent(
        delaySeconds = 15,
        onComplete = {},
        onCancel = {},
        ruleName = "Evenings",
        appLabel = GalleryFixtures.BLOCKED_LABEL,
        dailyTimeRemainingMs = GalleryFixtures.DELAY_REMAINING_TODAY_MS,
        dailyLimitMinutes = GalleryFixtures.DELAY_DAILY_LIMIT_MINUTES,
        todayUsage = GalleryFixtures.todayUsageLine(),
        subtitlePool = listOf(GalleryFixtures.delaySubtitle()),
        clock = { remember { mutableLongStateOf(elapsedMs) } },
        redirect = { RedirectAppBubble(target = null, onLaunch = {}, onEdit = {}) }
    )

    /** At its tightest: a 360dp phone at 1.3x text with every optional line showing. */
    @Test
    fun blockOverlay_breathing_everything_360dp() = snapshot(
        dark = false,
        deviceConfig = phone360
    ) { breathingAt(3_700L) }

    /**
     * The DELAY screen with its "You've used Instagram for 1h 12m today" line (#202) beside the
     * daily limit's "X left today". The line is built by the production function from a pinned
     * reading, never read from a clock or the usage service.
     */
    @Test
    fun blockOverlay_delay_todayUsage_light() = snapshot(dark = false) { delayOf(seconds = 15) }

    /** #213: a finished delay asks. The leave button is exactly where it was during the wait. */
    @Test
    fun blockOverlay_delay_choose_light() = snapshot(dark = false) { delayOf(seconds = 0) }

    @Test
    fun blockOverlay_delay_choose_360dp() = snapshot(
        dark = false,
        deviceConfig = phone360
    ) { delayOf(seconds = 0) }

    /** #213: the same question once a hold is complete, in the target the finger was on. */
    @Test
    fun blockOverlay_hold_choose_dark() = snapshot(dark = true) {
        HoldContent(
            holdSeconds = 15,
            onComplete = {},
            onCancel = {},
            ruleName = "Evenings",
            appLabel = GalleryFixtures.BLOCKED_LABEL,
            todayUsage = GalleryFixtures.todayUsageLine(),
            titlePool = listOf(GalleryFixtures.delayTitle()),
            startAsking = true,
            redirect = { RedirectAppBubble(target = null, onLaunch = {}, onEdit = {}) }
        )
    }

    @Composable
    private fun delayOf(seconds: Int) {
        DelayContent(
            delaySeconds = seconds,
            onComplete = {},
            onCancel = {},
            ruleName = "Evenings",
            appLabel = GalleryFixtures.BLOCKED_LABEL,
            dailyTimeRemainingMs = GalleryFixtures.DELAY_REMAINING_TODAY_MS,
            dailyLimitMinutes = GalleryFixtures.DELAY_DAILY_LIMIT_MINUTES,
            todayUsage = GalleryFixtures.todayUsageLine(),
            // One entry each, so the screen's random pick is deterministic; real shipped copy.
            titlePool = listOf(GalleryFixtures.delayTitle()),
            subtitlePool = listOf(GalleryFixtures.delaySubtitle()),
            redirect = { RedirectAppBubble(target = null, onLaunch = {}, onEdit = {}) }
        )
    }

    /**
     * #197 at its tightest: the most redirect apps a block screen shows, on a 360dp phone at 1.3x
     * font scale. The cap is four because four bubbles are exactly the width this body leaves.
     */
    @Test
    fun blockOverlay_hardBlock_redirectApps_360dp() = snapshot(
        dark = false,
        deviceConfig = phone360
    ) {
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

    /** Two redirect apps: the row stays centred, not pushed to one side. */
    @Test
    fun blockOverlay_hardBlock_twoRedirectApps_dark() = snapshot(dark = true) {
        HardBlockContent(
            packageName = GalleryFixtures.BLOCKED_PACKAGE,
            appLabel = GalleryFixtures.BLOCKED_LABEL,
            onGoBack = {},
            ruleName = "Evenings",
            untilText = "Until 9:00 PM",
            messagePool = listOf(GalleryFixtures.hardBlockMessage()),
            canUseEmergencyPass = true,
            redirect = {
                RedirectAppBubbles(targets = GalleryFixtures.redirectApps().take(2), onLaunch = {}, onEdit = {})
            }
        )
    }

    /** The picker at the cap: four ticked in order, the rest disabled until one is unticked. */
    @Test
    fun redirectPicker_full_light() = snapshot(dark = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            RedirectAppPickerBody(
                candidates = GalleryFixtures.redirectPickerCandidates(),
                selected = GalleryFixtures.redirectApps().map { it.packageName },
                onToggle = {},
                onDone = {}
            )
        }
    }

    @Test
    fun whenSection_firstUnlock_360dp() = snapshot(
        dark = false,
        deviceConfig = phone360
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            WhenSection(
                kind = ScheduleKind.FIRST_UNLOCK,
                onKindChange = {},
                days = (1..7).toSet(),
                onDaysChange = {},
                startHour = 9,
                startMinute = 0,
                onStartTimeChange = { _, _ -> },
                endHour = 17,
                endMinute = 0,
                onEndTimeChange = { _, _ -> },
                firstUnlockMinutes = 30,
                onFirstUnlockMinutesChange = {},
                dayStartMinute = 4 * 60,
                onDayStartClick = {},
                startsAtNextUnlock = true
            )
        }
    }

    @Composable
    private fun home() {
        HomeContent(
            state = GalleryFixtures.home(),
            nukeSummary = GalleryFixtures.nukeSummary(),
            lockCard = null,
            onPower = {},
            onNavigateToApps = {},
            onNavigateToStats = {},
            onNavigateToSettings = {},
            onNavigateToWillpower = {},
            onNavigateToInterventions = {},
            onNavigateToAppDetail = {},
            onNavigateToNuke = {},
            onOpenAllAppsRule = {},
            trust = TrustHome.Idle
        )
    }

    /** The sheet behind the power button, with Override idle and running. */
    @Test
    fun home_powerSheet_light() = snapshot(dark = false) { powerSheet(TrustHome.Idle) }

    @Test
    fun home_powerSheet_running_360dp() = snapshot(dark = true, deviceConfig = phone360) {
        powerSheet(GalleryFixtures.trustHomeRunning())
    }

    @Test
    fun home_powerButton_off_light() = snapshot(dark = false) { Surface { PowerButton(on = false, onClick = {}) } }

    @Composable
    private fun powerSheet(trust: TrustHome) = Surface { PowerSheetBody(trust, onOverride = {}, onTurnOff = {}) }

    // Timed sessions, "Override" (#261).

    @Composable
    private fun trustStart(
        running: TrustRunningState? = null,
        enabled: Boolean = true,
        howToStart: TrustStart = TrustStart.DEFAULT
    ) = TrustStartContent(
        state = GalleryFixtures.trustStart(),
        reason = GalleryFixtures.TRUST_REASON,
        running = running,
        enabled = enabled,
        howToStart = howToStart,
        onNavigateBack = {},
        onOpenReceipts = {},
        onOpenSettings = {},
        onReasonChange = {},
        onLengthChange = {},
        onRemindChange = {},
        onOpenFeaturesChange = {},
        onAddApps = {},
        onRemoveApp = {},
        onHowToStartChange = {},
        onStart = {},
        onEnd = {}
    )

    @Test
    fun trust_start_light() = snapshot(dark = false) { trustStart() }

    @Test
    fun trust_start_360dp() = snapshot(dark = true, deviceConfig = phone360) { trustStart() }

    /** A chosen delay with its own seconds: a plain Start button instead of the hold. */
    @Test
    fun trust_start_delay_light() = snapshot(dark = false, deviceConfig = tallPhone) {
        trustStart(howToStart = TrustStart(TrustStartMode.DELAY, 45))
    }

    @Test
    fun trust_start_instant_dark() = snapshot(dark = true, deviceConfig = tallPhone) {
        trustStart(howToStart = TrustStart(TrustStartMode.INSTANT, 30))
    }

    @Test
    fun trust_switchedOff_light() = snapshot(dark = false) { trustStart(enabled = false) }

    @Test
    fun trust_running_light() = snapshot(dark = false) { trustStart(GalleryFixtures.trustRunning()) }

    @Composable
    private fun trustReminder() = TrustReminderSheet(
        reason = GalleryFixtures.TRUST_REASON,
        leftMs = GalleryFixtures.TRUST_LEFT_MS,
        notes = GalleryFixtures.trustNotes,
        note = "",
        onNoteChange = {},
        onKeepGoing = {},
        onDone = {}
    )

    @Test
    fun trust_reminder_light() = snapshot(dark = false) { trustReminder() }

    @Test
    fun trust_reminder_dark() = snapshot(dark = true) { trustReminder() }

    @Composable
    private fun trustDone() = TrustDoneContent(
        state = GalleryFixtures.trustDone(),
        note = "",
        onNoteChange = {},
        onAddNote = {},
        onTakePhoto = {},
        onRemovePhoto = {},
        onSave = {},
        onNeedLonger = {}
    )

    @Test
    fun trust_done_light() = snapshot(dark = false) { trustDone() }

    @Test
    fun trust_done_360dp() = snapshot(dark = true, deviceConfig = phone360) { trustDone() }

    @Test
    fun trust_receipts_light() = snapshot(dark = false) {
        ReceiptsContent(
            receipts = GalleryFixtures.receipts(),
            onNavigateBack = {},
            onRemovePhoto = {},
            onDelete = {},
            whenText = { if (it.isLong) "12 \u2013 14 December" else "Today, 2:15 PM" },
            photo = { ReceiptPhotoFrame(GalleryFixtures.receiptPhoto().asImageBitmap()) }
        )
    }

    /** #198: the off card's "Lock code for" row showing a custom length. */
    @Test
    fun nukeCard_off_customLock_light() = snapshot(dark = false) {
        nukeCard { NukeStatusCard(GalleryFixtures.nukeOffCustomLock(), hasCamera = true, {}, {}, {}) }
    }

    /** #198: the ON card counting a long code lock down in days. */
    @Test
    fun nukeCard_on_lockedForDays_dark() = snapshot(dark = true) {
        nukeCard {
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

    /**
     * #198: the "Custom" entry's two fields (the dialog around them is a separate window, which
     * layoutlib does not draw).
     */
    @Test
    fun nukeCustomDuration_fields_light() = snapshot(dark = false) {
        nukeCard {
            NukeCustomDurationFields(
                hours = TextFieldValue("12"),
                minutes = TextFieldValue(""),
                onHoursChange = {},
                onMinutesChange = {}
            )
        }
    }

    /** A Nuke component on the screen background, at the screen's 16dp gutter. */
    @Composable
    private fun nukeCard(content: @Composable () -> Unit) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(16.dp)) { content() }
        }
    }

    // The How / When block of the two "many apps" editors. Both are drawn here so that sharing
    // one implementation between them can be proved not to move a pixel in either.

    @Test
    fun allAppsEditor_howAndWhen_delay_daysTimes_light() = snapshot(dark = false) {
        editorSection {
            HowAndWhen(
                form = AllAppsForm(mode = BlockMode.DELAY, waitSeconds = 30, scheduled = true),
                onFormChange = {},
                dayStartMinute = 4 * 60,
                startsAtNextUnlock = false,
                onDayStartMinuteChange = {}
            )
        }
    }

    @Test
    fun allAppsEditor_howAndWhen_hardBlock_allTime_dark() = snapshot(dark = true) {
        editorSection {
            HowAndWhen(
                form = AllAppsForm(mode = BlockMode.HARD_BLOCK),
                onFormChange = {},
                dayStartMinute = 4 * 60,
                startsAtNextUnlock = false,
                onDayStartMinuteChange = {}
            )
        }
    }

    @Test
    fun groupEditor_blockingFields_dailyLimit_firstUnlock_light() = snapshot(dark = false) {
        editorSection {
            BlockingFields(
                form = GroupRuleForm(
                    mode = BlockMode.DELAY,
                    waitSeconds = 15,
                    dailyLimitEnabled = true,
                    dailyLimitMinutes = 30,
                    firstUnlock = true,
                    firstUnlockMinutes = 30,
                    scheduleDays = GroupRuleForm.ALL_DAYS
                ),
                onFormChange = {},
                dayStartMinute = 4 * 60,
                startsAtNextUnlock = true,
                onDayStartMinuteChange = {}
            )
        }
    }

    @Test
    fun groupEditor_blockingFields_hold_daysTimes_dark() = snapshot(dark = true) {
        editorSection {
            BlockingFields(
                form = GroupRuleForm(mode = BlockMode.HOLD, waitSeconds = 5, scheduled = true),
                onFormChange = {},
                dayStartMinute = 4 * 60,
                startsAtNextUnlock = false,
                onDayStartMinuteChange = {}
            )
        }
    }

    /**
     * #187: a group rule with three days-and-times windows. Window 1 is drawn as always; windows 2
     * and 3 carry the "Remove this time" button on their "Active days" row; "Add another time" sits
     * below them (it hides only at four). Rendered on a taller Pixel 3 so all three windows fit.
     */
    @Test
    fun groupEditor_blockingFields_threeWindows_light() = snapshot(
        dark = false,
        deviceConfig = DeviceConfig.PIXEL_3.copy(screenHeight = 4400)
    ) {
        editorSection {
            BlockingFields(
                form = threeWindows,
                onFormChange = {},
                dayStartMinute = 4 * 60,
                startsAtNextUnlock = false,
                onDayStartMinuteChange = {}
            )
        }
    }

    /** The same three windows at their tightest: a 360dp phone at 1.3x font scale. */
    @Test
    fun whenSection_threeWindows_360dp() = snapshot(
        dark = false,
        deviceConfig = phone360.copy(screenHeight = 4400)
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            WhenSection(
                kind = ScheduleKind.DAYS_TIMES,
                onKindChange = {},
                days = threeWindows.scheduleDays,
                onDaysChange = {},
                startHour = 9,
                startMinute = 0,
                onStartTimeChange = { _, _ -> },
                endHour = 16,
                endMinute = 0,
                onEndTimeChange = { _, _ -> },
                firstUnlockMinutes = 30,
                onFirstUnlockMinutesChange = {},
                dayStartMinute = 4 * 60,
                onDayStartClick = {},
                startsAtNextUnlock = false,
                extraWindows = threeWindows.extraWindows
            )
        }
    }

    /** Mon-Fri 9:00-16:00 and 20:00-22:00, and the weekend 10:00-12:00. */
    private val threeWindows = GroupRuleForm(
        mode = BlockMode.DELAY,
        waitSeconds = 15,
        scheduled = true,
        scheduleDays = GroupRuleForm.WEEKDAYS,
        startMinute = 9 * 60,
        endMinute = 16 * 60,
        extraWindows = listOf(
            ExtraWindowForm(GroupRuleForm.WEEKDAYS, 20 * 60, 22 * 60),
            ExtraWindowForm(setOf(6, 7), 10 * 60, 12 * 60)
        )
    )

    /**
     * The mode picker registers a camera-permission launcher (Mirror), which needs an activity's
     * result registry. There is no activity here, so it gets one that launches nothing.
     */
    @Composable
    private fun editorSection(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides NoActivityResults) {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column { content() }
            }
        }
    }

    private object NoActivityResults : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) = Unit
        }
    }

    // ── The tour, the guide and "What's new" (1.35.0) ──────────────────────────────────────────

    @Test
    fun tour_pickApps_light() = snapshot(dark = false) { TourScreen(firstRun = true, onDone = {}, initialPage = 0) }

    @Test
    fun tour_modes_light() = snapshot(dark = false) { TourScreen(firstRun = true, onDone = {}, initialPage = 1) }

    @Test
    fun tour_waitOrLeave_dark() = snapshot(dark = true) { TourScreen(firstRun = true, onDone = {}, initialPage = 2) }

    @Test
    fun tour_limits_light() = snapshot(dark = false) { TourScreen(firstRun = true, onDone = {}, initialPage = 3) }

    /** The last page at the end of setup: its button goes to the app list. */
    @Test
    fun tour_feeds_lastPage_firstRun_light() = snapshot(dark = false) {
        TourScreen(firstRun = true, onDone = {}, initialPage = GuideContent.tour.lastIndex)
    }

    /** The tallest picture on the narrowest phone at 1.3x font: nothing may clip or overlap. */
    @Test
    fun tour_modes_360dp() = snapshot(dark = false, deviceConfig = phone360) {
        TourScreen(firstRun = false, onDone = {}, initialPage = 1)
    }

    /**
     * The phone on its side, on the page with the tallest picture. Stacked, the words slid under
     * the dots and could not be read (found on the Pixel, 1.35.0 QA): picture left, words right.
     */
    @Test
    fun tour_waitOrLeave_landscape() = snapshot(
        dark = false,
        deviceConfig = DeviceConfig.PIXEL_3.copy(orientation = ScreenOrientation.LANDSCAPE)
    ) {
        TourScreen(firstRun = true, onDone = {}, initialPage = 2)
    }

    @Test
    fun guide_light() = snapshot(dark = false) {
        GuideContentList(onNavigateBack = {}, onStartTour = {}, onOpenTopic = {})
    }

    /** One topic's sheet contents: names above their sentences. */
    @Test
    fun guide_topic_blockModes_light() = snapshot(dark = false) {
        Surface { GuideTopicBody(GuideContent.topics.first()) }
    }

    /** The after-update sheet for the release that added the guide, with its button to it. */
    @Test
    fun whatsNew_afterUpdate_light() = snapshot(dark = false) {
        Surface {
            WhatsNewBody(notes = WhatsNew.releases.take(1), onDismiss = {}, onOpenGuide = {})
        }
    }

    /** Settings > What's new: every note, version labels shown, no guide button. */
    @Test
    fun whatsNew_history_dark() = snapshot(dark = true) {
        Surface { WhatsNewBody(notes = WhatsNew.releases, onDismiss = {}) }
    }

    /** Usage Stats > History: a full year of data, 30 daily bars. */
    @Test
    fun usageHistory_month_light() = snapshot(dark = false) {
        UsageHistoryContent(GalleryFixtures.usageHistory(HistoryRange.MONTH), {}, {}, {}, {})
    }

    /** A week tapped in the 6-month view, and screen time that starts inside the window. */
    @Test
    fun usageHistory_sixMonths_selected_dark() = snapshot(dark = true) {
        UsageHistoryContent(GalleryFixtures.usageHistory(HistoryRange.SIX_MONTHS, selected = 20, daysKept = 90), {}, {}, {}, {})
    }

    /** The first week after the update: a year of block history, six days of screen time. */
    @Test
    fun usageHistory_year_newInstall_light() = snapshot(dark = false) {
        UsageHistoryContent(GalleryFixtures.usageHistory(HistoryRange.YEAR, daysKept = 6), {}, {}, {}, {})
    }

    private fun snapshot(
        dark: Boolean,
        deviceConfig: DeviceConfig = DeviceConfig.PIXEL_3,
        content: @Composable () -> Unit
    ) {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = if (dark) {
                deviceConfig.copy(nightMode = NightMode.NIGHT)
            } else {
                deviceConfig
            }
        )
        paparazzi.snapshot {
            NudgeTheme(darkTheme = dark, dynamicColor = false) { content() }
        }
    }
}

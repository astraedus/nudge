package com.astraedus.nudge.ui.overlay

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Browser
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.data.repository.DeviceGroupMembers
import com.astraedus.nudge.data.repository.InstalledAppsRepository
import com.astraedus.nudge.data.repository.RedirectAppRepository
import com.astraedus.nudge.data.repository.UsageRepository
import com.astraedus.nudge.domain.apps.InAppFeature
import com.astraedus.nudge.domain.screens.ScreenKey
import com.astraedus.nudge.domain.block.BlockInForce
import com.astraedus.nudge.domain.block.OverlayLifecycle
import com.astraedus.nudge.domain.block.OverlayWindowMode
import com.astraedus.nudge.domain.block.WebBlockEscape
import com.astraedus.nudge.domain.emergency.EmergencyPass
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.model.AllAppsBlock
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.usage.SurfaceTime
import com.astraedus.nudge.domain.usecase.RecordWalkAwayUseCase
import com.astraedus.nudge.service.BlockLaunchGuard
import com.astraedus.nudge.service.EmergencyPassManager
import com.astraedus.nudge.service.InAppDetector
import com.astraedus.nudge.service.NudgeAccessibilityService
import com.astraedus.nudge.service.PassthroughManager
import com.astraedus.nudge.ui.redirect.FirstFrameLookup
import com.astraedus.nudge.ui.redirect.REDIRECT_FIRST_FRAME_BUDGET_MS
import com.astraedus.nudge.ui.redirect.RedirectAppBubbles
import com.astraedus.nudge.ui.redirect.RedirectAppController
import com.astraedus.nudge.ui.redirect.RedirectAppPickerHost
import com.astraedus.nudge.ui.text.resolve
import com.astraedus.nudge.ui.theme.NudgeTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class BlockOverlayActivity : ComponentActivity() {

    @Inject lateinit var passthroughManager: PassthroughManager
    @Inject lateinit var nudgePreferences: NudgePreferences
    @Inject lateinit var emergencyPassManager: EmergencyPassManager
    @Inject lateinit var recordWalkAway: RecordWalkAwayUseCase
    /** Today's use of the app being opened (#202): the reading the daily limits spend against. */
    @Inject lateinit var usageRepository: UsageRepository
    @Inject lateinit var surfaceTime: SurfaceTime
    @Inject lateinit var rootLogger: NudgeLog
    private val nudgeLogger: NudgeLog by lazy { rootLogger.tagged("BlockOverlay") }
    @Inject lateinit var blockLaunchGuard: BlockLaunchGuard
    @Inject lateinit var redirectAppRepository: RedirectAppRepository
    @Inject lateinit var deviceGroupMembers: DeviceGroupMembers
    @Inject lateinit var webBlockEscape: WebBlockEscape

    /** Posts the walk-away fail-safe finish. Cleared in [onDestroy]. */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Closes the screen at the shown block's end (#170). One per delivery; see [scheduleBlockEnd]. */
    private var blockEndJob: Job? = null

    /**
     * EVERY lifecycle decision this activity makes, and the only place any of them is made.
     *
     * This class is a thin ADAPTER over it: each lifecycle callback forwards the platform facts
     * only the Activity can know (`isFinishing`, `isChangingConfigurations`, `isDestroyed`, whether
     * the lifecycle is at least STARTED) and executes the ordered [OverlayLifecycle.Effect]s that
     * come back, through [runEffects].
     *
     * The split exists because an Activity is not JVM-constructible and the bugs this file has
     * shipped (#8, #15, #26, and two of #36's four mechanisms) were all ORDERING bugs, invisible to
     * every value-level test and reachable only by a source-level grep that pinned a spelling. As a
     * pure state machine the same decisions are driven by `OverlayLifecycleTest` and, against the
     * real `BlockLaunchGuard`, by `OverlayLifecycleGuardTest` — each with a counterfactual that runs
     * the pre-fix rule over the same sequence and proves it still fails. What a JVM test still
     * cannot see is whether THIS class calls it correctly; that half stays with the source-level
     * contract tests.
     */
    private val overlayLifecycle = OverlayLifecycle()

    companion object {
        const val EXTRA_BLOCK_MODE = "block_mode"
        const val EXTRA_DELAY_SECONDS = "delay_seconds"
        const val EXTRA_PACKAGE_NAME = "package_name"
        const val EXTRA_FEATURE_KEY = "feature_key"
        const val EXTRA_RULE_NAME = "rule_name"
        const val EXTRA_DAILY_TIME_REMAINING_MS = "daily_time_remaining_ms"
        const val EXTRA_DAILY_LIMIT_MINUTES = "daily_limit_minutes"

        /**
         * True when the block's daily limit counts only time on an in-app feature or a website, not
         * the whole app (#190), so its lines name what it counts ("12m left today on Instagram Reels").
         */
        const val EXTRA_DAILY_LIMIT_SURFACE_ONLY = "daily_limit_surface_only"

        /**
         * The package the passthrough grant and the emergency pass belong to, when that is NOT the
         * package being displayed. Only web blocks set it: a website is blocked under its app's
         * package (so the overlay says "Instagram" and the stats land on Instagram) while the app
         * the user is actually sitting in is the BROWSER.
         *
         * Without this, completing an instagram.com delay in Chrome granted a free pass to the
         * Instagram *app* -- and granted nothing at all to the browser the user was in.
         */
        const val EXTRA_PASSTHROUGH_PACKAGE = "passthrough_package"

        /**
         * The normalised web domain this block is for, or absent for an app block. Carried so the
         * grant is earned on COMPLETION like every other grant in the app; the service used to mark
         * the domain passed the moment it launched this overlay, so walking away still let the site
         * through.
         */
        const val EXTRA_WEB_DOMAIN = "web_domain"

        /**
         * This block is Nuke Mode's (`BlockDecision.Block.nuke`). Rendered by [NukeBlockContent],
         * which has no daily-pass button and one way off the screen: the walk-away. See
         * `docs/architecture/nuke-mode.md`.
         */
        const val EXTRA_NUKE = "nuke"

        /**
         * The deciding rule's "keep the pass on short trips" option
         * (`BlockDecision.Block.keepPassOnShortTrips`, #110), handed to the grant this block earns.
         * Absent = false, the shipped behaviour: every launch site that is not a rule's decision
         * (the auto-kick cooldown screens) leaves it out.
         */
        const val EXTRA_KEEP_PASS_ON_SHORT_TRIPS = "keep_pass_on_short_trips"

        /**
         * When the deciding rule's days-and-times window ends, epoch ms (`BlockDecision.Block.until`,
         * spec 3.9): the footer's "Until 8:42 AM". Absent for a rule that is on all the time.
         */
        const val EXTRA_UNTIL = "until"

        /**
         * When the block stops being in force by the clock, epoch ms (`BlockDecision.Block.endsAt`,
         * #170): the earlier of [EXTRA_UNTIL] and a spent daily limit's midnight reset. Unlike
         * [EXTRA_UNTIL] it is set for a daily-limit block on a rule that is on all the time. The
         * screen closes itself at this instant ([scheduleBlockEnd]), and the daily pass is not spent
         * after it. Absent = nothing on a clock ends this block.
         */
        const val EXTRA_ENDS_AT = "ends_at"

        /**
         * Present only when an All apps rule decided this block (`BlockDecision.Block.allApps`,
         * spec 3.9). The rule's own allowed packages, its allowed groups' names, and every app it
         * leaves open (the "Open an allowed app" icons). The overlay resolves labels and icons, and
         * drops anything not installed or not launchable. When present, the redirect bubble hides.
         */
        const val EXTRA_ALL_APPS_EXCEPT_PACKAGES = "all_apps_except_packages"
        const val EXTRA_ALL_APPS_EXCEPT_GROUPS = "all_apps_except_groups"
        const val EXTRA_ALL_APPS_ALLOWED_PACKAGES = "all_apps_allowed_packages"
        /** The rule's allowed groups that still exist (LongArray): their category members are added here. */
        const val EXTRA_ALL_APPS_EXCEPT_GROUP_IDS = "all_apps_except_group_ids"

        /**
         * `SystemClock.elapsedRealtime()` when THIS delivery was started by [relaunchFullscreen]
         * rather than by the service. Absent on every ordinary delivery. Read by
         * [OverlayWindowMode.decide] so a platform that keeps re-opening us windowed cannot loop.
         */
        const val EXTRA_FULLSCREEN_RELAUNCH_AT = "fullscreen_relaunch_at"
    }

    /**
     * Perform what [OverlayLifecycle] decided, in the order it decided it.
     *
     * The ONE place a lifecycle decision turns into a side effect. Nothing here chooses anything:
     * every `if` that used to live in a lifecycle callback is now a branch in the pure class, where
     * a JVM test can reach it. `when` over a sealed interface, so adding an effect without handling
     * it does not compile.
     */
    private fun runEffects(effects: List<OverlayLifecycle.Effect>) {
        effects.forEach { effect ->
            when (effect) {
                OverlayLifecycle.Effect.MarkOverlayInactive ->
                    NudgeAccessibilityService.markOverlayInactive()

                OverlayLifecycle.Effect.Finish -> finish()

                OverlayLifecycle.Effect.ReportOverlayShown -> blockLaunchGuard.onOverlayShown()

                is OverlayLifecycle.Effect.ReportOverlayDismissed ->
                    blockLaunchGuard.onOverlayDismissed(effect.overlayId)

                is OverlayLifecycle.Effect.ArmWalkAwayWindow ->
                    blockLaunchGuard.onWalkAwayStarted(effect.packageName)

                is OverlayLifecycle.Effect.RecordWalkAway ->
                    recordWalkAway.record(
                        packageName = effect.packageName,
                        blockMode = effect.blockMode
                    )

                OverlayLifecycle.Effect.GoHome -> goHome()

                is OverlayLifecycle.Effect.LaunchRedirectApp -> launchRedirectApp(effect.packageName)

                is OverlayLifecycle.Effect.LeaveBlockedPage -> leaveBlockedPage(effect)

                is OverlayLifecycle.Effect.LeaveScreen ->
                    if (NudgeAccessibilityService.requestLeaveScreen(effect.packageName, effect.screenKey)) {
                        finish()
                    } else {
                        runEffects(effect.fallback)
                    }

                OverlayLifecycle.Effect.GrantPassthrough -> passthroughManager.grant(
                    packageName = passthroughPackage(intent),
                    featureKey = intent.getStringExtra(EXTRA_FEATURE_KEY),
                    webDomain = intent.getStringExtra(EXTRA_WEB_DOMAIN),
                    keepPassOnShortTrips = intent.getBooleanExtra(EXTRA_KEEP_PASS_ON_SHORT_TRIPS, false),
                    // The sitting's clock (monotonic). Arms the #119 hand-back: if finishing reveals
                    // Home rather than this app, the service brings the app back instead of letting
                    // that Home revoke the pass just earned. See CompletionHandBack.
                    completedAtMs = SystemClock.elapsedRealtime()
                )

                is OverlayLifecycle.Effect.ScheduleFailSafeFinish ->
                    scheduleWalkAwayFinish(effect.token, effect.delayMs)

                OverlayLifecycle.Effect.CancelPendingFailSafe ->
                    mainHandler.removeCallbacksAndMessages(null)

                OverlayLifecycle.Effect.LogFailSafeFired -> nudgeLogger.w(
                    "walk-away go-home did not land, finishing overlay on the fail-safe"
                )

                OverlayLifecycle.Effect.RelaunchFullscreen -> relaunchFullscreen()

                OverlayLifecycle.Effect.UseEmergencyPass ->
                    emergencyPassManager.usePass(passthroughPackage(intent))
            }
        }
    }

    /**
     * The package a grant applies to: the browser for a web block, the blocked app otherwise.
     * [EXTRA_PACKAGE_NAME] stays what is DISPLAYED and what stats are attributed to.
     */
    private fun passthroughPackage(intent: Intent): String =
        intent.getStringExtra(EXTRA_PASSTHROUGH_PACKAGE)?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra(EXTRA_PACKAGE_NAME)
            ?: ""

    /**
     * The browser a walk-away from this block must navigate off the blocked page, or null for an
     * app block. The RAW passthrough extra, never [passthroughPackage], which falls back to the
     * displayed package and would make every app block look like a web one.
     */
    private fun browserToEscape(intent: Intent): String? =
        WebBlockEscape.browserToEscape(intent.getStringExtra(EXTRA_PASSTHROUGH_PACKAGE))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreation re-renders the whole block from the full delay. Turning the phone and window
        // resizes no longer cause one (the manifest's configChanges, #231: a turn restarted the
        // countdown); a configuration change we do not handle (a language or dark-mode switch)
        // still does. Logged so a "the block screen refreshes" report (#71) carries its mechanism.
        if (savedInstanceState != null) {
            nudgeLogger.i("block overlay recreated multiWindow=$isInMultiWindowMode")
        }
        registerBackHandler()
        render(intent)
    }

    /**
     * The block screen fills the display, status and navigation bars included. Android 15 and up do
     * this to every app; before that the bars kept a grey and a black strip of their own over the
     * screen's colour. Every overlay body insets its content (`safeDrawingPadding`).
     *
     * The bar icons follow what is under them: white over the camera whatever the theme, otherwise
     * dark icons on the light theme and light ones on the dark theme.
     */
    private fun drawUnderSystemBars(screen: OverlayScreen?, cameraOnBlockScreens: Boolean) {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val onCamera = screen != null &&
            (screen == OverlayScreen.MIRROR || BlockBackdrop.wantsCamera(cameraOnBlockScreens, screen)) &&
            MirrorFallback.bodyFor(
                permissionGranted = hasCameraPermission(this),
                hasFrontCamera = hasFrontCameraFeature(this),
                cameraFailed = false
            ) == MirrorBody.CAMERA
        val bars = if (night || onCamera) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }

    /**
     * Back must ALWAYS walk away, never dismiss the overlay.
     *
     * From targetSdk 36 the platform runs predictive back by default: `onBackPressed()` is no longer
     * called and no KEYCODE_BACK is dispatched, so the override this replaced would have been dead
     * code and the system default would have taken over. That default is `finish()`, and finishing a
     * singleInstance activity with an empty taskAffinity pops straight back to the task underneath:
     * the blocked app. The back gesture would have become a one-swipe bypass of every block.
     *
     * An always-enabled callback keeps the pre-36 semantics exactly: [navigateHome] records the
     * walk-away (once per delivery, see [OverlayLifecycle.onWalkAwayRequested]) and leaves for the
     * launcher. Registered here in [onCreate]
     * rather than in [render] because this activity is singleInstance. [render] also runs from
     * [onNewIntent], which would stack a second callback on every re-delivered block.
     */
    private fun registerBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                navigateHome()
            }
        })
    }

    /**
     * This activity is [android.R.attr.launchMode] singleInstance, so a re-block for a new app or
     * mode (e.g. the user tabbed out of a blocked app and back in, and the service re-fired) is
     * delivered here via [onNewIntent] — NOT onCreate, which never runs a second time. Adopt the
     * new intent so [onTimerComplete] / [navigateHome] read the right package, re-assert the
     * overlay flag, and rebuild the content for the new block instead of showing the stale one.
     */
    override fun onNewIntent(newIntent: Intent) {
        super.onNewIntent(newIntent)
        setIntent(newIntent)
        render(newIntent)
    }

    private fun render(intent: Intent) {
        // A NEW delivery is a NEW attempt: its own walk-away budget, its own timers, its own Compose
        // key. All three of those resets live in OverlayLifecycle.onDelivered, which is where they
        // can be tested; see its doc for why they only became load-bearing once the walk-away
        // stopped finishing immediately.
        //
        // The guard's pending overlay is read HERE, and handed straight to the state machine as
        // this delivery's identity: render() runs synchronously from onCreate/onNewIntent, i.e.
        // immediately after the service's startActivity, so what is pending IS this delivery's.
        // See [OverlayLifecycle.overlayId] and [OverlayLifecycle.onDelivered].
        runEffects(overlayLifecycle.onDelivered(blockLaunchGuard.currentOverlayId()))

        val modeName = intent.getStringExtra(EXTRA_BLOCK_MODE) ?: BlockMode.HARD_BLOCK.name
        val mode = try {
            BlockMode.valueOf(modeName)
        } catch (_: IllegalArgumentException) {
            BlockMode.HARD_BLOCK
        }
        // BlockMode.NONE blocks nothing, so BlockEngine never produces a Block carrying it and this
        // activity should never be launched for one. If it somehow is, dismiss rather than render:
        // there is no "no-op overlay", and showing any of the three below would gate an app the
        // user explicitly chose not to gate.
        if (mode == BlockMode.NONE) {
            runEffects(overlayLifecycle.onUnrenderableBlock())
            return
        }

        // A web block arriving is how a failed escape shows itself: the browser came forward still
        // on the page the last walk-away tried to leave. See [WebBlockEscape.onBlockDelivered].
        browserToEscape(intent)?.let { browser ->
            val escapeFailed = webBlockEscape.onBlockDelivered(
                browserPackage = browser,
                domain = intent.getStringExtra(EXTRA_WEB_DOMAIN),
                nowMs = SystemClock.elapsedRealtime()
            )
            if (escapeFailed) nudgeLogger.w("web walk-away: escape did not take in $browser")
        }

        val delaySeconds = intent.getIntExtra(EXTRA_DELAY_SECONDS, 15)
        val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: ""
        val nuke = intent.getBooleanExtra(EXTRA_NUKE, false)

        // Assert the overlay flag (and WHICH app it is blocking) synchronously here rather than in
        // onCreate/onNewIntent: those run before the intent is parsed, and the service's issue-#19
        // picture-in-picture check needs the package, not just "something is up". render() is called
        // synchronously from both, so there is no window in which the flag is unset. Paths that
        // launch us without pre-marking (the daily-limit HARD_BLOCK in TimeRemainingHandler) are
        // covered here too.
        NudgeAccessibilityService.markOverlayActive(packageName)
        val ruleName = intent.getStringExtra(EXTRA_RULE_NAME)
        val dailyTimeRemainingMs = intent.getLongExtra(EXTRA_DAILY_TIME_REMAINING_MS, -1L)
            .let { if (it < 0) null else it }
        val dailyLimitMinutes = intent.getIntExtra(EXTRA_DAILY_LIMIT_MINUTES, -1)
            .let { if (it < 0) null else it }
        val dailyLimitSurfaceOnly = intent.getBooleanExtra(EXTRA_DAILY_LIMIT_SURFACE_ONLY, false)

        val appLabel = try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) { null }

        // What the time lines are about (#190): the website or the in-app feature the block is on,
        // else the app. A limit that counts only that surface names it in its "left today" line.
        val featureKey = intent.getStringExtra(EXTRA_FEATURE_KEY)
        val usageSubject = OverlayBlockInfo.usageSubject(
            packageName = packageName,
            appLabel = appLabel,
            featureKey = featureKey,
            featureLabel = InAppFeature.forKey(featureKey)?.let { getString(it.nameRes) }
                ?: ScreenKey.classOf(featureKey)?.let { ScreenKey.nameOf(it) },
            webDomain = intent.getStringExtra(EXTRA_WEB_DOMAIN)
        )
        val dailyLimitSurface = if (dailyLimitSurfaceOnly) usageSubject.label else null

        // "You've used Instagram for 25m today" on the countdown screens (#202), from the same
        // reading the daily limits spend against (one queryEvents pass over today, a binder call).
        // Same ANR rule as the redirect app below: read on IO, never inside the main thread's
        // runBlocking; the first frame waits for it at most TODAY_USAGE_FIRST_FRAME_BUDGET_MS and
        // a later answer fills the line in. One state per delivery, so a late answer for an earlier
        // block is never shown on this one.
        val todayUsageLookup = if (
            OverlayBlockInfo.readsTodayUsage(mode, nuke)
        ) {
            FirstFrameLookup(lifecycleScope, Dispatchers.IO) {
                // Never allowed to stop the block from rendering: a failure is no line.
                try {
                    // A feature's or a website's own time (#190), else the app's.
                    usageSubject.surfaces?.let { surfaceTime.todayMs(it) }
                        ?: usageRepository.getDailyForegroundTimeMs(packageName)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    nudgeLogger.e("today's usage could not be read", e)
                    null
                }
            }
        } else {
            null
        }
        var todayUsageFirstFrame: FirstFrameLookup.Ready<Long?>? = null

        // Read the user's custom overlay messages BEFORE setContent so the first
        // composition already has the resolved pool. The overlay is shown instantly
        // on top of the blocked app, so a flash from default->custom message would be a
        // visible bug. DataStore reads of a tiny single-key prefs file are fast, so a
        // brief runBlocking on first-key emission here is acceptable and avoids that flash.
        val titlePool: List<String>
        val subtitlePool: List<String>
        val hardBlockPool: List<String>
        // Emergency "2-minute daily pass" UI state, computed once alongside the message pools so the
        // button/hint is correct on first composition. The lockout is GLOBAL (one pass per 24h across
        // all apps); the free window it grants is scoped to this app. Strict Mode is NOT consulted —
        // the pass is governed by its own Settings toggle alone (v1.10.0); see
        // [resolveEmergencyPassState], which owns the whole decision.
        var passState = EmergencyPassUiState()
        // The redirect app, resolved BEFORE the first frame for the same reason as the messages: a
        // bubble that flashes "Pick a better app" and then turns into Wikipedia is a visible bug.
        // Re-checked on every delivery (RedirectAppPolicy.resolve), so a choice uninstalled or
        // blocked since it was made renders as the empty state instead of a door to another block.
        // The block's own packages are excluded too: the blocked app, and the browser for a web block.
        //
        // The lookup itself is NOT done on the main thread: it can have to list every installed app
        // (a rule's group checks a category), which parked this thread past the ANR limit on a moto
        // g32 (two Play ANRs, 1.31.0 and 1.31.2). It starts on IO now, runs alongside the prefs reads
        // below, and the first frame waits for it at most REDIRECT_FIRST_FRAME_BUDGET_MS; normally it
        // is done long before. On a phone slow enough to miss that, the bubble fills in a moment
        // later (showWhenResolved below). See [FirstFrameLookup] for why the wait is on a Deferred.
        val blockPackages = setOf(packageName, passthroughPackage(intent))
            .filterTo(mutableSetOf()) { it.isNotBlank() }
        val redirectLookup = FirstFrameLookup(lifecycleScope, Dispatchers.IO) {
            // Never allowed to stop the block from rendering: a failure here is an empty bubble.
            try {
                redirectAppRepository.current(blockPackages)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nudgeLogger.e("redirect app could not be resolved", e)
                emptyList()
            }
        }
        var redirectFirstFrame: FirstFrameLookup.Ready<List<InstalledAppsRepository.AppInfo>>? = null
        // "Show the camera on block screens", read before the first frame like everything above:
        // a screen that draws plain and then turns into the camera would be a visible flash.
        var cameraOnBlockScreens = false
        // "Ask before opening": when the wait ends, Continue opens the app instead of the timer.
        var askBeforeOpening = true
        runBlocking {
            titlePool = NudgeMessages.resolvePool(
                nudgePreferences.customDelayTitles.first(), NudgeMessages.delayTitleIds.resolve(resources)
            )
            subtitlePool = NudgeMessages.resolvePool(
                nudgePreferences.customDelaySubtitles.first(), NudgeMessages.delaySubtitleIds.resolve(resources)
            )
            hardBlockPool = NudgeMessages.resolvePool(
                nudgePreferences.customHardBlockMessages.first(), NudgeMessages.hardBlockMessageIds.resolve(resources)
            )

            cameraOnBlockScreens = nudgePreferences.cameraOnBlockScreens.first()
            askBeforeOpening = nudgePreferences.askBeforeOpening.first()

            todayUsageFirstFrame = todayUsageLookup?.awaitWithin(OverlayBlockInfo.TODAY_USAGE_FIRST_FRAME_BUDGET_MS)

            passState = resolveEmergencyPassState(
                packageName = packageName,
                passEnabled = nudgePreferences.emergencyPassEnabled.first(),
                usage = EmergencyPass.parse(nudgePreferences.emergencyPassUsage.first()),
                now = System.currentTimeMillis()
            )

            redirectFirstFrame = redirectLookup.awaitWithin(REDIRECT_FIRST_FRAME_BUDGET_MS)
        }
        val redirect = RedirectAppController(
            repository = redirectAppRepository,
            scope = lifecycleScope,
            blockPackages = blockPackages,
            initialTargets = redirectFirstFrame?.value.orEmpty()
        )
        if (redirectFirstFrame == null) {
            nudgeLogger.w("redirect app not resolved within ${REDIRECT_FIRST_FRAME_BUDGET_MS}ms, filling in")
            redirect.showWhenResolved { redirectLookup.await() }
        }
        // Tap = a walk-away to that app, through the ONE walk-away path; long-press = the picker.
        //
        // An All apps block (spec 3.9) hides the bubble: its "Open an allowed app" icons take the
        // slot, and a tap on one leaves through the SAME navigateHome(redirectPackage = ...).
        val isAllApps = intent.hasExtra(EXTRA_ALL_APPS_EXCEPT_PACKAGES) ||
            intent.hasExtra(EXTRA_ALL_APPS_EXCEPT_GROUPS) ||
            intent.hasExtra(EXTRA_ALL_APPS_ALLOWED_PACKAGES)
        // First frame: what the engine could name (own apps, groups' hand-added apps). The allowed
        // groups' category members are then resolved on the device and fill in, never delaying the
        // block. One state object per delivery, so a late answer for an earlier block is not shown.
        val allowedApps = mutableStateOf(
            if (isAllApps) {
                resolveAllowedApps(
                    intent.getStringArrayExtra(EXTRA_ALL_APPS_ALLOWED_PACKAGES)?.toList().orEmpty(),
                    blockPackages
                )
            } else {
                emptyList()
            }
        )
        if (isAllApps) fillInGroupMembers(intent, blockPackages) { allowedApps.value = it }
        val redirectBubble: @Composable () -> Unit = if (OverlayBlockInfo.showRedirectBubble(isAllApps)) {
            {
                RedirectAppBubbles(
                    targets = redirect.targets,
                    onLaunch = { navigateHome(redirectPackage = it) },
                    onEdit = redirect::openPicker
                )
            }
        } else {
            { AllowedAppsRow(apps = allowedApps.value, onOpen = { navigateHome(redirectPackage = it) }) }
        }
        val untilText = OverlayBlockInfo.untilLine(
            untilMs = intent.getLongExtra(EXTRA_UNTIL, -1L).takeIf { it >= 0 },
            formatClock = { android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(it)) }
        )?.resolve(this)
        val visibleRuleName = OverlayBlockInfo.visibleRuleName(
            ruleName = ruleName,
            isAllApps = isAllApps,
            exceptNames = if (isAllApps) resolveExceptNames(intent) else emptyList()
        )?.resolve(this)
        val todayUsage = mutableStateOf(OverlayBlockInfo.todayUsageLine(usageSubject.label, todayUsageFirstFrame?.value))
        if (todayUsageLookup != null && todayUsageFirstFrame == null) {
            nudgeLogger.w("today's usage not read within the first-frame budget, filling in")
            lifecycleScope.launch {
                todayUsage.value = OverlayBlockInfo.todayUsageLine(usageSubject.label, todayUsageLookup.await())
            }
        }

        // Grant the pass and return to the blocked app. finish() brings it back to the foreground;
        // the service's isPassActive check then lets it through. NOT navigateHome and NOT a
        // "changed my mind" event — this is a deliberate escape, not a walk-away.
        // Scoped to the package the user is actually IN, which for a web block is the browser --
        // the service checks `isPassActive` against the foreground package, so a window opened on
        // the rule's app package would never be seen and the escape would silently re-block.
        //
        // Spent only while the block is still in force (#170): a tap landing after the rule's end
        // closes the screen like the end itself does and keeps the day's one pass. The block's end
        // is read here, once per delivery, so the pass and the screen's own close share one instant.
        val endsAt = intent.getLongExtra(EXTRA_ENDS_AT, -1L).takeIf { it >= 0 }
        val onUsePass = {
            val inForce = BlockInForce.isInForce(endsAt, System.currentTimeMillis())
            if (!inForce) nudgeLogger.i("daily pass not spent, the block had already ended")
            runEffects(overlayLifecycle.onEmergencyPassTapped(inForce))
        }

        // Issue #15: a block delivered while the overlay is already up arrives via onNewIntent, and
        // setContent on an existing ComposeView REUSES the composition — same call positions, so
        // every `remember` slot survives. The new block's appLabel and delaySeconds are parameters
        // and update, but the countdown state does not, so the overlay showed the NEW app's name
        // over the PREVIOUS app's remaining seconds. The progress ring froze too, because
        // `remainingSeconds / delaySeconds` went off-scale (30 remaining over a 15s delay = 2.0).
        //
        // Keying the subtree on a per-delivery token discards all remembered state for a new block.
        // Done once here rather than by keying individual `remember` calls: this covers all three
        // overlays at once, and a per-`remember` key would have to be derived from the block's
        // identity anyway — keying on delaySeconds alone is NOT enough, since two apps sharing the
        // default 15s delay would still hand each other stale state.
        val blockToken = overlayLifecycle.renderToken
        scheduleBlockEnd(blockToken, endsAt)

        drawUnderSystemBars(OverlayScreen.of(mode, nuke), cameraOnBlockScreens)

        setContent {
            NudgeTheme {
                key(blockToken) {
                // While the picker is open the block body is not what the user is looking at, so
                // its timers hold still (see PauseWhile). The picker itself sits outside the pause.
                PauseWhile(paused = redirect.pickerOpen) {
                // The camera, when the user opted in, as the BACKGROUND of whichever screen is
                // below: only the picture changes, never what the screen does. Inside PauseWhile,
                // so the picker (which caps the lifecycle at STARTED) closes the camera too.
                CameraBackdrop(
                    settingOn = cameraOnBlockScreens,
                    screen = OverlayScreen.of(mode, nuke),
                    onCameraFallback = { reason -> nudgeLogger.i("block screen camera fallback: $reason") }
                ) {
                when (mode) {
                    // Unreachable: the early return above already finished us. Present so the
                    // `when` stays exhaustive and a future mode cannot silently fall through.
                    BlockMode.NONE -> Unit

                    // Nuke's block is a HARD_BLOCK to everything that counts and records it, and a
                    // different SCREEN: no daily pass, no rule messages, "Go home" only.
                    BlockMode.HARD_BLOCK -> if (nuke) {
                        NukeBlockContent(
                            packageName = packageName,
                            appLabel = appLabel,
                            onGoHome = { navigateHome() },
                            redirect = redirectBubble
                        )
                    } else {
                        HardBlockContent(
                            packageName = packageName,
                            appLabel = appLabel,
                            dailyTimeRemainingMs = dailyTimeRemainingMs,
                            dailyLimitMinutes = dailyLimitMinutes,
                            dailyLimitSurface = dailyLimitSurface,
                            onGoBack = { navigateHome() },
                            ruleName = visibleRuleName,
                            untilText = untilText,
                            messagePool = hardBlockPool,
                            canUseEmergencyPass = passState.canUse,
                            emergencyLocked = passState.locked,
                            nextPassMs = passState.nextPassMs,
                            onUseEmergencyPass = onUsePass,
                            redirect = redirectBubble
                        )
                    }

                    BlockMode.DELAY -> {
                        DelayContent(
                            delaySeconds = delaySeconds,
                            appLabel = appLabel,
                            dailyTimeRemainingMs = dailyTimeRemainingMs,
                            dailyLimitMinutes = dailyLimitMinutes,
                            dailyLimitSurface = dailyLimitSurface,
                            todayUsage = todayUsage.value,
                            onComplete = { onTimerComplete() },
                            askFirst = askBeforeOpening,
                            onCancel = { navigateHome() },
                            ruleName = visibleRuleName,
                            untilText = untilText,
                            titlePool = titlePool,
                            subtitlePool = subtitlePool,
                            canUseEmergencyPass = passState.canUse,
                            emergencyLocked = passState.locked,
                            nextPassMs = passState.nextPassMs,
                            onUseEmergencyPass = onUsePass,
                            redirect = redirectBubble
                        )
                    }

                    BlockMode.HOLD -> {
                        HoldContent(
                            holdSeconds = delaySeconds,
                            appLabel = appLabel,
                            dailyTimeRemainingMs = dailyTimeRemainingMs,
                            dailyLimitMinutes = dailyLimitMinutes,
                            dailyLimitSurface = dailyLimitSurface,
                            todayUsage = todayUsage.value,
                            onComplete = { onTimerComplete() },
                            askFirst = askBeforeOpening,
                            onCancel = { navigateHome() },
                            ruleName = visibleRuleName,
                            untilText = untilText,
                            titlePool = titlePool,
                            canUseEmergencyPass = passState.canUse,
                            emergencyLocked = passState.locked,
                            nextPassMs = passState.nextPassMs,
                            onUseEmergencyPass = onUsePass,
                            redirect = redirectBubble
                        )
                    }

                    BlockMode.BREATHING -> {
                        BreathingContent(
                            delaySeconds = delaySeconds,
                            appLabel = appLabel,
                            dailyTimeRemainingMs = dailyTimeRemainingMs,
                            dailyLimitMinutes = dailyLimitMinutes,
                            dailyLimitSurface = dailyLimitSurface,
                            todayUsage = todayUsage.value,
                            onComplete = { onTimerComplete() },
                            askFirst = askBeforeOpening,
                            onCancel = { navigateHome() },
                            ruleName = visibleRuleName,
                            untilText = untilText,
                            subtitlePool = subtitlePool,
                            canUseEmergencyPass = passState.canUse,
                            emergencyLocked = passState.locked,
                            nextPassMs = passState.nextPassMs,
                            onUseEmergencyPass = onUsePass,
                            redirect = redirectBubble
                        )
                    }

                    // A DELAY with the front camera as its picture; the plain delay body when the
                    // camera cannot be shown. Same countdown, same exits, same one grant path.
                    BlockMode.MIRROR -> {
                        MirrorContent(
                            delaySeconds = delaySeconds,
                            appLabel = appLabel,
                            dailyTimeRemainingMs = dailyTimeRemainingMs,
                            dailyLimitMinutes = dailyLimitMinutes,
                            dailyLimitSurface = dailyLimitSurface,
                            todayUsage = todayUsage.value,
                            onComplete = { onTimerComplete() },
                            askFirst = askBeforeOpening,
                            onCancel = { navigateHome() },
                            ruleName = visibleRuleName,
                            untilText = untilText,
                            titlePool = titlePool,
                            subtitlePool = subtitlePool,
                            canUseEmergencyPass = passState.canUse,
                            emergencyLocked = passState.locked,
                            nextPassMs = passState.nextPassMs,
                            onUseEmergencyPass = onUsePass,
                            onCameraFallback = { reason -> nudgeLogger.i("mirror fallback to delay: $reason") },
                            redirect = redirectBubble
                        )
                    }
                }
                }
                }
                RedirectAppPickerHost(redirect)
                }
            }
        }
    }

    /**
     * The allowed apps of an All apps block as the ENGINE allows them: the rule's own apps, then every
     * current member of its allowed groups, category members included ([DeviceGroupMembers], the
     * resolution coverage uses; [AllAppsBlock.allowedPackagesOf]). Off the main thread; [show] runs
     * on it. Never allowed to stop the block: a failure keeps the first frame's icons.
     */
    private fun fillInGroupMembers(intent: Intent, blockPackages: Set<String>, show: (List<AllowedApp>) -> Unit) {
        val groupIds = intent.getLongArrayExtra(EXTRA_ALL_APPS_EXCEPT_GROUP_IDS)?.toList().orEmpty()
        if (groupIds.isEmpty()) return
        val own = intent.getStringArrayExtra(EXTRA_ALL_APPS_EXCEPT_PACKAGES)?.toList().orEmpty()
        lifecycleScope.launch {
            try {
                val apps = withContext(Dispatchers.IO) {
                    val members = deviceGroupMembers.of(groupIds)
                    val allowed = AllAppsBlock.allowedPackagesOf(own, groupIds) { members[it].orEmpty() }
                    resolveAllowedApps(allowed, blockPackages)
                }
                show(apps)
            } catch (e: Exception) {
                nudgeLogger.e("allowed group members could not be resolved", e)
            }
        }
    }

    /**
     * The "Open an allowed app" apps for an All apps block out of [allowed]: installed + launchable
     * only, never the blocked package, capped (the rule is [OverlayBlockInfo.allowedIconPackages]).
     */
    private fun resolveAllowedApps(allowed: List<String>, blockPackages: Set<String>): List<AllowedApp> {
        val pm = packageManager
        return OverlayBlockInfo.allowedIconPackages(
            allowed = allowed,
            blockedPackages = blockPackages,
            isLaunchable = { pkg ->
                try {
                    pm.getLaunchIntentForPackage(pkg) != null
                } catch (_: Exception) {
                    false
                }
            }
        ).mapNotNull { pkg ->
            try {
                val info = pm.getApplicationInfo(pkg, 0)
                AllowedApp(pkg, pm.getApplicationLabel(info).toString(), pm.getApplicationIcon(info))
            } catch (_: Exception) {
                null
            }
        }
    }

    /** Except-group names first, then the labels of the except packages that are installed. */
    private fun resolveExceptNames(intent: Intent): List<String> {
        val groups = intent.getStringArrayExtra(EXTRA_ALL_APPS_EXCEPT_GROUPS)?.toList().orEmpty()
        val labels = intent.getStringArrayExtra(EXTRA_ALL_APPS_EXCEPT_PACKAGES)?.toList().orEmpty()
            .mapNotNull { pkg ->
                try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
                } catch (_: Exception) {
                    null
                }
            }
        return groups + labels
    }

    /**
     * Leaving the overlay ABANDONS the block attempt (issue #8). This activity is singleInstance in
     * its own task with an empty taskAffinity, so tabbing out (Home, a recents switch, screen off)
     * only STOPPED it — it stayed alive in the background with its countdown still running, hit zero
     * invisibly, granted passthrough, and the blocked app then opened with no delay at all. Dismissing
     * on stop means the next entry into the blocked app is evaluated fresh and gets a fresh, full
     * delay, and no orphaned overlay task can linger.
     *
     * [isFinishing] guard: [onTimerComplete] / [navigateHome] / the emergency pass already finished us.
     * [isChangingConfigurations] guard: a recreation must NOT dismiss a live block (a turn of the
     * phone no longer recreates it, #231; a language or dark-mode switch still does).
     */
    /**
     * The overlay is now genuinely ON SCREEN, which is a different fact from "we started it".
     *
     * The service sets `isOverlayActive` at `startActivity`, hundreds of milliseconds before this
     * runs, and in that gap the blocked app is still starting up and still firing window events of
     * its own. Those were being read as the user getting PAST the block, which re-evaluated the app
     * and launched a second overlay, writing a second `wasBlocked` row for one entry. Reporting from
     * here is the only reliable evidence of when the gap closes: the accessibility stream cannot
     * supply it, because the overlay task's first window arrives ~600ms early carrying a framework
     * class name. See [com.astraedus.nudge.domain.block.BlockLaunchGate.isGenuineBypass].
     */
    override fun onResume() {
        super.onResume()
        runEffects(overlayLifecycle.onResumed())
        refuseMultiWindow(isInMultiWindowMode)
    }

    /**
     * Issue #71: the manifest's `resizeableActivity="false"` is ignored by OEM floating windows and
     * by large screens on Android 12+, so the block screen checks for itself on every resume and on
     * every windowing-mode change. The size change that comes with entering multi-window is handled
     * in place (manifest configChanges, #231), so this callback is the usual path; an instance
     * recreated by a configuration change we do not handle is caught by [onResume].
     */
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        refuseMultiWindow(isInMultiWindowMode)
    }

    /**
     * Never let the block screen sit in a split-screen half, a floating window or PiP with the
     * blocked app usable beside or behind it: relaunch it fullscreen. The rule, including why it
     * cannot loop, is [OverlayWindowMode.decide].
     */
    private fun refuseMultiWindow(inMultiWindow: Boolean) {
        val relaunchedAt = intent.getLongExtra(EXTRA_FULLSCREEN_RELAUNCH_AT, -1L)
        val decision = OverlayWindowMode.decide(
            inMultiWindow = inMultiWindow,
            isFinishing = isFinishing,
            relaunchInFlight = overlayLifecycle.handedOff,
            msSinceOwnRelaunch = relaunchedAt.takeIf { it >= 0 }
                ?.let { SystemClock.elapsedRealtime() - it }
        )
        when (decision) {
            OverlayWindowMode.Decision.STAY -> Unit
            OverlayWindowMode.Decision.GIVE_UP -> nudgeLogger.w(
                "block overlay still in multi-window after a fullscreen relaunch, not retrying"
            )
            OverlayWindowMode.Decision.RELAUNCH_FULLSCREEN -> {
                nudgeLogger.i("block overlay in multi-window mode, relaunching fullscreen")
                runEffects(overlayLifecycle.onRelaunchingFullscreen())
            }
        }
    }

    /**
     * Remove this (windowed) task FIRST, then start the same block in a new one.
     *
     * The order is the mechanism. This activity is singleInstance: started while the old instance
     * is alive, the platform would re-deliver the intent to it, in its window, via [onNewIntent],
     * which is a visible "refresh" and nothing more. A finishing instance is never reused, so the
     * start below creates a new task, and a new task launched from no source activity takes the
     * display's default windowing mode: fullscreen. The replacement adopts the same pending overlay
     * (see [OverlayLifecycle.handedOff]); its countdown starts from full.
     */
    private fun relaunchFullscreen() {
        val replacement = Intent(intent).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(EXTRA_FULLSCREEN_RELAUNCH_AT, SystemClock.elapsedRealtime())
        }
        finishAndRemoveTask()
        try {
            applicationContext.startActivity(replacement)
        } catch (e: RuntimeException) {
            // This instance is the block again: its stop/destroy report as usual, and the service
            // re-blocks from the blocked app's next window event.
            overlayLifecycle.onRelaunchFailed()
            nudgeLogger.e("block overlay fullscreen relaunch failed", e)
        }
    }

    override fun onStop() {
        super.onStop()
        runEffects(
            overlayLifecycle.onStopped(
                isFinishing = isFinishing,
                isChangingConfigurations = isChangingConfigurations
            )
        )
    }

    /**
     * The user waited, and (with "Ask before opening" on) tapped Continue: let them through to the
     * blocked app.
     */
    private fun onTimerComplete() {
        runEffects(
            overlayLifecycle.onTimerCompleted(
                hasPassthroughTarget = passthroughPackage(intent).isNotEmpty(),
                atLeastStarted = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            )
        )
    }

    /**
     * The user walked away: record it, then leave the blocked app behind.
     *
     * Reached from the "I changed my mind" / "Go Back" button on all three overlays and from the
     * back button. Deliberately does NOT grant passthrough — turning around is not permission to
     * enter, so the next attempt gets a fresh, full block.
     *
     * The decision, its once-only gate and the ORDER of everything below live in
     * [OverlayLifecycle.onWalkAwayRequested]; this method only executes what comes back. Three
     * properties this path owes, each of which used to be missing:
     *
     *  - **Exactly one event per delivery.** A second call inside one delivery returns no effects,
     *     so a double tap, or a tap racing the back button, cannot log two walk-aways for one
     *     attempt — and a re-delivered block gets a fresh budget rather than inheriting a spent
     *     flag. (The countdown cannot also fire: [onTimerComplete] is the only other terminal path
     *     and it finishes, while the ticker is cancelled below RESUMED.)
     *  - **A write that survives us.** [RecordWalkAwayUseCase] is a process-lifetime singleton, so
     *     the insert is not tied to this activity, which is destroyed microseconds later.
     *  - **Actually landing on the launcher.** A bare `startActivity(HOME)` raced our own
     *     [finish]: this activity is singleInstance in its own task with an empty taskAffinity, so
     *     finishing pops back to the task underneath — the blocked app — and whichever of the two
     *     the system got to first decided where the user ended up. That is the backlog item
     *     "'I changed my mind' can leave the user inside the blocked app". The accessibility
     *     service's `GLOBAL_ACTION_HOME` does not race us and is not subject to background
     *     activity-start restrictions; it is already the way [EmergencyPassManager],
     *     `AutoKickExecutor` and `StrictModeGuardActivity` go home. The HOME intent stays as the
     *     fallback for when the service is not connected.
     *  - **Not handing the foreground back on the way out**, issue
     *     [#26](https://github.com/astraedus/nudge/issues/26), *"I changed my mind - have to click
     *     twice"*, three reporters, every time, never once on the bench Pixel 3. `GLOBAL_ACTION_HOME`
     *     removed the race over where the user ENDS UP, but not the one over what happens in
     *     between: it is dispatched asynchronously, and the `finish()` that used to run on the very
     *     next line pops this task immediately, revealing the blocked app underneath. On a device
     *     where that pop wins, the blocked app genuinely resumes and fires a real window event, the
     *     service sees a real foreground app with no overlay up, re-evaluates it (the debounce is
     *     long past, the user has been sitting on the overlay), and re-blocks. The second tap
     *     "works" only because by then the launcher is where the pop lands.
     *
     *     So the walk-away no longer finishes itself. `GLOBAL_ACTION_HOME` stops us, [onStop]
     *     finishes us, and a finish from the background pops nothing forward, the departure is
     *     ordered by the platform instead of raced against it.
     *     [OverlayLifecycle.WALK_AWAY_FINISH_FAILSAFE_MS] covers a go-home that is accepted and
     *     never honoured, and the service-side
     *     [com.astraedus.nudge.domain.block.BlockLaunchGate] window covers what that fail-safe would
     *     then expose. Belt and braces, because the failure mode here is the user being shown the
     *     screen they just dismissed.
     */
    private fun navigateHome(redirectPackage: String? = null) {
        runEffects(
            overlayLifecycle.onWalkAwayRequested(
                attributedPackage = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: "",
                blockMode = intent.getStringExtra(EXTRA_BLOCK_MODE) ?: "",
                // The package the user is sitting IN (the browser, for a web block): that is whose
                // window is underneath us, and whose re-entry must not be read as a fresh arrival.
                walkAwayPackage = passthroughPackage(intent),
                // The redirect bubble: the same walk-away, with the user's chosen app as the
                // destination instead of the launcher. Null for the button and the back gesture.
                redirectPackage = redirectPackage,
                // A website block leaves the PAGE, not just the screen (#78): going home would
                // leave the browser's tab on the blocked URL and re-block it on every launch.
                escapeBrowser = browserToEscape(intent),
                // A block on one screen leaves that screen and keeps the rest of the app (#189).
                screenKey = intent.getStringExtra(EXTRA_FEATURE_KEY)?.takeIf { ScreenKey.isScreen(it) }
            )
        )
    }

    /**
     * Navigate the browser off the blocked page: `about:blank`, in that browser, as our app's tab
     * (see [WebBlockEscape] for every choice here). Falls back to the effect's ordinary go-home
     * tail when [WebBlockEscape] says the last escape from this browser did not take, or when the
     * intent cannot be started (a browser that does not take `about:`, or a refused start). Never
     * throws: failing to leave would strand the user on a spent block.
     *
     * Allowed by the background-activity-start rules for the same reason [launchRedirectApp] is:
     * this activity is in front and the user has just touched it.
     */
    private fun leaveBlockedPage(effect: OverlayLifecycle.Effect.LeaveBlockedPage) {
        val exit = webBlockEscape.decideExit(
            browserPackage = effect.browserPackage,
            domain = intent.getStringExtra(EXTRA_WEB_DOMAIN),
            nowMs = SystemClock.elapsedRealtime()
        )
        if (exit == WebBlockEscape.Exit.LEAVE_THE_PAGE) {
            try {
                startActivity(webEscapeIntent(effect.browserPackage))
                nudgeLogger.i("web walk-away: leaving the page in ${effect.browserPackage}")
                return
            } catch (e: Exception) {
                webBlockEscape.onEscapeUnavailable()
                nudgeLogger.e("web walk-away could not leave the page, going home", e)
            }
        } else {
            nudgeLogger.w("web walk-away: last escape did not take, going home this once")
        }
        runEffects(effect.fallback)
    }

    private fun webEscapeIntent(browserPackage: String): Intent =
        Intent(Intent.ACTION_VIEW, WebBlockEscape.NEUTRAL_URL.toUri()).apply {
            setPackage(browserPackage)
            // Chromium reuses the tab an app id opened before, so escapes never pile up tabs.
            putExtra(Browser.EXTRA_APPLICATION_ID, packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /**
     * Post the fail-safe finish for [token], to fire in [delayMs].
     *
     * Whether it may still act when it fires is [OverlayLifecycle.onFailSafeFired]'s decision, not
     * this method's: a NEW block delivered through [onNewIntent] during the transition must not be
     * killed by the previous attempt's timer, and the re-arm that has to precede the finish is part
     * of the same decision.
     */
    private fun scheduleWalkAwayFinish(token: Int, delayMs: Long) {
        val walkAwayPackage = passthroughPackage(intent)
        mainHandler.postDelayed({
            runEffects(
                overlayLifecycle.onFailSafeFired(
                    token = token,
                    isFinishing = isFinishing,
                    isDestroyed = isDestroyed,
                    walkAwayPackage = walkAwayPackage
                )
            )
        }, delayMs)
    }

    /**
     * Close this screen when the block it shows stops being in force by the clock (#170): the rule's
     * window ends, or a spent daily limit resets at midnight. [OverlayLifecycle.onBlockEnded] decides
     * whether it is still THIS delivery's to close; the finish while resumed pops the app forward and
     * the service evaluates it afresh, so another rule that covers it shows its own block.
     *
     * A coroutine under `repeatOnLifecycle(STARTED)`, NOT [mainHandler]: a new delivery's
     * `CancelPendingFailSafe` clears every message on that handler, and the end must not ride on the
     * walk-away's timer. STARTED because invariant #8 already finishes a stopped overlay, so the wait
     * only runs while the screen is up. The remaining time is re-read from the wall clock every time
     * the wait resumes or elapses: `delay` runs on uptime, so a clock set back while waiting would
     * otherwise close the screen early.
     */
    private fun scheduleBlockEnd(token: Int, endsAt: Long?) {
        blockEndJob?.cancel()
        blockEndJob = null
        if (endsAt == null) return
        blockEndJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val wait = BlockInForce.msUntil(endsAt, System.currentTimeMillis()) ?: return@repeatOnLifecycle
                    if (wait == 0L) break
                    delay(wait)
                }
                val effects = overlayLifecycle.onBlockEnded(
                    token = token,
                    atLeastStarted = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
                    isFinishing = isFinishing,
                    isDestroyed = isDestroyed
                )
                if (effects.isNotEmpty()) {
                    nudgeLogger.i("block ended under the overlay, closing back into the app")
                }
                runEffects(effects)
            }
        }
    }

    /**
     * Send the user to the launcher. Prefers the accessibility service's `GLOBAL_ACTION_HOME`;
     * falls back to a HOME intent when the service is not connected. Never throws — failing to log
     * is a lost stat, but failing to leave would trap the user in the app they walked away from.
     */
    private fun goHome() {
        if (NudgeAccessibilityService.requestGoHome()) return
        try {
            startActivity(
                Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
            )
        } catch (e: Exception) {
            nudgeLogger.e("walk-away could not go home", e)
        }
    }

    /**
     * Open the user's redirect app as the walk-away's destination. Falls back to [goHome] when it
     * cannot be launched (uninstalled since this block rendered, disabled, or the start refused):
     * the walk-away has already been recorded and the overlay marked inactive, so failing to leave
     * would strand the user on a spent block. Never throws, for the same reason.
     *
     * Allowed by the background-activity-start rules because this activity is in the foreground
     * and the user just touched it.
     */
    private fun launchRedirectApp(packageName: String) {
        val launch = try {
            redirectAppRepository.launchIntent(packageName)
        } catch (_: Exception) {
            null
        }
        if (launch != null) {
            try {
                startActivity(launch)
                return
            } catch (e: Exception) {
                nudgeLogger.e("redirect app could not be launched, going home", e)
            }
        }
        goHome()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Nothing is pending once we are gone. Leaving a stale pending overlay behind would let it
        // suppress a genuine bypass for the rest of its settle window -- but only OUR pending
        // overlay is ours to clear: a replacement instance is already on screen by the time a
        // finished one is destroyed. See [OverlayLifecycle.overlayId].
        runEffects(overlayLifecycle.onDestroyed())
    }
}

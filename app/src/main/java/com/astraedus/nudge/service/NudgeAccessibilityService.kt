package com.astraedus.nudge.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.astraedus.nudge.BuildConfig
import com.astraedus.nudge.data.db.entity.UsageEvent
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.data.repository.BlockRuleRepository
import com.astraedus.nudge.data.repository.FirstUnlockStateCache
import com.astraedus.nudge.data.repository.InstalledAppsRepository
import com.astraedus.nudge.data.repository.RuleSnapshotSource
import com.astraedus.nudge.data.repository.SurfaceTimeRecorder
import com.astraedus.nudge.data.repository.UsageRepository
import com.astraedus.nudge.domain.WebDomainMatcher
import com.astraedus.nudge.domain.apps.InAppFeature
import com.astraedus.nudge.domain.engine.BrowserRouting
import com.astraedus.nudge.domain.engine.CoverageFacts
import com.astraedus.nudge.domain.packages.PackageFacts
import com.astraedus.nudge.domain.engine.ScheduleBoundaries
import com.astraedus.nudge.domain.engine.ScheduleEvaluator
import com.astraedus.nudge.domain.engine.FirstUnlockWindow
import com.astraedus.nudge.domain.engine.WholeAppCoverage
import com.astraedus.nudge.domain.block.BlockLaunchGate
import com.astraedus.nudge.domain.autokick.UseReminder
import com.astraedus.nudge.domain.bounce.AppCountability
import com.astraedus.nudge.domain.bounce.BounceAlert
import com.astraedus.nudge.domain.bounce.BounceDetector
import com.astraedus.nudge.domain.block.CooldownGate
import com.astraedus.nudge.domain.events.A11yEventType
import com.astraedus.nudge.domain.events.AccessibilityEventRecord
import com.astraedus.nudge.domain.events.EventClassifier
import com.astraedus.nudge.domain.events.ForegroundSignal
import com.astraedus.nudge.domain.interaction.SyntheticClickWindow
import com.astraedus.nudge.domain.lock.StrictModeEscapeGuard
import com.astraedus.nudge.domain.sitting.SittingEndCause
import com.astraedus.nudge.domain.sitting.SittingEvent
import com.astraedus.nudge.domain.sitting.endedSitting
import com.astraedus.nudge.domain.model.BlockDecision
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.domain.pip.PipEscapeLedger
import com.astraedus.nudge.domain.surfaces.FollowingSteer
import com.astraedus.nudge.domain.surfaces.HostSurface
import com.astraedus.nudge.domain.surfaces.PlatformSurfaces
import com.astraedus.nudge.domain.surfaces.PlatformSurfacesRegistry
import com.astraedus.nudge.domain.surfaces.SteerAction
import com.astraedus.nudge.domain.surfaces.SteerRecipe
import com.astraedus.nudge.domain.surfaces.TabCoverDecider
import com.astraedus.nudge.domain.surfaces.TabCoverEffect
import com.astraedus.nudge.domain.surfaces.TabCoverPlacement
import com.astraedus.nudge.domain.web.WebDomainGate
import com.astraedus.nudge.domain.web.WebSessionKey
import com.astraedus.nudge.domain.usecase.EvaluateBlockUseCase
import com.astraedus.nudge.domain.nuke.NukeEmergencyCode
import com.astraedus.nudge.domain.nudge.PhoneNudge
import com.astraedus.nudge.domain.nudge.PhoneNudgePolicy
import com.astraedus.nudge.domain.nuke.NukePolicy
import com.astraedus.nudge.ui.lock.StrictModeGuardActivity
import com.astraedus.nudge.ui.overlay.BlockOverlayActivity
import com.astraedus.nudge.ui.overlay.PhoneNudgeActivity
import com.astraedus.nudge.ui.overlay.PipEscapeActivity
import com.astraedus.nudge.domain.windows.FloatingCoverEffect
import com.astraedus.nudge.domain.windows.FloatingVerdict
import com.astraedus.nudge.domain.windows.FloatingWindowCover
import com.astraedus.nudge.domain.windows.FloatingWindowSettle
import com.astraedus.nudge.domain.windows.WindowBounds
import com.astraedus.nudge.domain.windows.WindowKind
import com.astraedus.nudge.domain.windows.WindowSnapshot
import com.astraedus.nudge.util.CrashSafeScope
import com.astraedus.nudge.util.InputMethods
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.model.BlockRuleData
import com.astraedus.nudge.domain.usage.DailyBudget
import com.astraedus.nudge.domain.usage.LimitScope
import com.astraedus.nudge.domain.usage.SurfaceKey
import com.astraedus.nudge.util.NudgeLogger
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NudgeAccessibilityService : AccessibilityService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface NudgeAccessibilityEntryPoint {
        fun evaluateBlockUseCase(): EvaluateBlockUseCase
        fun usageRepository(): UsageRepository
        fun nudgePreferences(): NudgePreferences
        fun inAppDetector(): InAppDetector
        fun grayscaleManager(): GrayscaleManager
        fun interactionTracker(): InteractionTracker
        fun counterOverlayManager(): CounterOverlayManager
        fun timeRemainingOverlayManager(): TimeRemainingOverlayManager
        fun tabCoverOverlayManager(): TabCoverOverlayManager
        fun followingSteerExecutor(): FollowingSteerExecutor
        fun blockRuleRepository(): BlockRuleRepository
        fun nudgeLogger(): NudgeLogger
        fun passthroughManager(): PassthroughManager
        fun webDomainDetector(): WebDomainDetector
        fun strictModeEscapeManager(): StrictModeEscapeManager
        fun emergencyPassManager(): EmergencyPassManager
        fun blockLaunchGuard(): BlockLaunchGuard
        fun essentialApps(): EssentialApps
        fun ruleSnapshotSource(): RuleSnapshotSource
        fun installedAppsRepository(): InstalledAppsRepository
        fun scheduleEvaluator(): ScheduleEvaluator
        fun scheduleBoundaries(): ScheduleBoundaries
        fun packageFacts(): PackageFacts
        fun firstUnlockStateCache(): FirstUnlockStateCache
        fun nukeTimerCheckpoint(): NukeTimerCheckpoint
        fun surfaceTimeRecorder(): SurfaceTimeRecorder
    }

    /**
     * The scope every block evaluation, `UsageEvent` write and DataStore collect in this service
     * runs on.
     *
     * [CrashSafeScope] and not a bare `CoroutineScope(SupervisorJob() + Dispatchers.IO)`: the
     * supervisor stops a failed child cancelling its siblings, and does nothing at all about the
     * exception, which without a `CoroutineExceptionHandler` reaches the thread's default handler
     * and kills the process — and with it the accessibility service, which is the only thing
     * enforcing any block (backlog audit F7). Losing one database write must never stop blocking.
     */
    private val serviceScope = CrashSafeScope.create(
        name = "nudge-accessibility-service",
        dispatcher = Dispatchers.IO,
        logger = { log }
    )

    private val entryPoint by lazy {
        EntryPointAccessors.fromApplication(
            applicationContext,
            NudgeAccessibilityEntryPoint::class.java
        )
    }

    /** This service's own lines, under a literal tag: never derived from the class (#120). */
    private val log: NudgeLog by lazy { entryPoint.nudgeLogger().tagged("NudgeA11yService") }

    private var lastPackage: String? = null
    private var lastEvalTime: Long = 0L

    /**
     * Structured per-event trace (see [AccessibilityEventTrace] and
     * `docs/architecture/accessibility-event-pipeline.md`). Enabled only when debug logging is —
     * a debug build, or the seven-tap preference — so a release build pays one boolean test per
     * event. It sits at the very TOP of [onAccessibilityEvent], ahead of every early return, because
     * the events that get dropped are exactly the ones a bug report is usually about.
     */
    private val eventTrace by lazy {
        AccessibilityEventTrace(logger = entryPoint.nudgeLogger())
    }

    /**
     * Converts framework events into the pure [com.astraedus.nudge.domain.events.AccessibilityEventRecord].
     * The `viewIdResourceName` binder read has TWO callers with different budgets, and conflating
     * them is how a doc comes to claim the release build pays nothing:
     *  - this factory reads it into the RECORD only while the trace is on, because there it is a
     *    capture-time diagnostic for a human;
     *  - `InteractionHandler` reads it directly, in every build including release, because telling a
     *    comments sheet from the feed behind it is a production decision the counter cannot make
     *    without it.
     * So the release hot path does pay for it, once per scroll event. That is the deliberate trade
     * documented on `InteractionHandler.sourceViewIdFor`.
     */
    private val eventRecordFactory by lazy {
        AccessibilityEventRecordFactory(
            readSourceViewId = {
                if (eventTrace.isEnabled()) {
                    AccessibilityEventRecordFactory.SourceReadPolicy.SCROLL_AND_CLICK
                } else {
                    AccessibilityEventRecordFactory.SourceReadPolicy.NEVER
                }
            },
            onSourceReadCost = eventTrace::noteSourceReadCost
        )
    }

    /**
     * The single place that answers "what is on screen?". Constructed once with the package sets
     * whose scope has now been narrowed to the one question each of them can honestly answer —
     * see [ForegroundSignal] for why that narrowing is the actual fix for issue #28.
     */
    private val eventClassifier by lazy {
        EventClassifier(
            ownPackageName = applicationContext.packageName,
            systemPackages = SYSTEM_PACKAGES,
            imePackages = { inputMethodPackagesCached },
            frameworkPackage = FRAMEWORK_PACKAGE,
            awarenessOverlayClassNames = AwarenessOverlayWindow.CLASS_NAMES,
            windows = { windowSnapshot }
        )
    }

    private val lastContentChangedTime = mutableMapOf<String, Long>()
    private val contentChangedDebounceMs = 2000L

    /** Per-package throttle for the issue #7 content-change app-switch check. */
    private val lastSwitchCheckTime = mutableMapOf<String, Long>()

    /**
     * The [WebSessionKey] of the blocked domain currently in the foreground, or null when the user
     * is not on one. This is the web equivalent of "which app is in front" and is what the web
     * foreground-time clock, the auto-kick and its cooldown are keyed by.
     */
    @Volatile
    private var activeWebSessionKey: String? = null

    /**
     * The web foreground-time clock. Deliberately a SECOND job rather than a reuse of
     * [foregroundTimeJob]: browsers are not in the counter cache, so every browser window event runs
     * `clearOverlays` -> `stopForegroundTimeTicker()` and the shared job would be torn down and
     * restarted (re-reading usage) on each one. Keeping them separate also means nothing on the
     * app-level hot path changes shape.
     */
    private lateinit var webClock: ForegroundClock

    /** Resolves a `web:` key to the browser's clock. See [WebSessionUsageProvider]. */
    private lateinit var webSessionUsageProvider: WebSessionUsageProvider

    /** The time-based auto-kick, reading the web clock. Same class, same evaluator, same executor. */
    private lateinit var autoKickWebTimeHandler: AutoKickTimeHandler

    @Volatile
    private var grayscaleActiveForPackage: String? = null

    private val counterCache = CounterCacheRefresher()

    /**
     * Show / move / hide / leave-alone for the Reels tab cover. Pure; holds no state of its own
     * beyond what it is handed, so the "is a cover up, and where" question has exactly one owner
     * ([TabCoverOverlayManager]).
     */
    private val tabCoverDecider = TabCoverDecider()

    /**
     * "Have we already steered this arrival at the home feed, and is a menu tap outstanding."
     *
     * Lives on the service rather than in the manager because it is a fact about the USER'S VISIT,
     * not about a window: it has to survive the dropdown opening (which makes the tree stop looking
     * like the home feed) and it has to be forgotten when they leave the app.
     */
    private val followingSteer = FollowingSteer()

    /**
     * Remembers that the click the platform is about to report was OURS.
     *
     * The steer's `ACTION_CLICK` is reported exactly like a finger, so without this the blocker's
     * own taps land in the user's "taps today" -- measured on device as `reason=click session=14`
     * straight after a steer. A counter that includes the blocker's own actions is measuring itself.
     */
    private val syntheticClicks = SyntheticClickWindow()

    private lateinit var interactionHandler: InteractionHandler
    private lateinit var timeRemainingHandler: TimeRemainingHandler
    private lateinit var autoKickExecutor: AutoKickExecutor
    private lateinit var autoKickTimeHandler: AutoKickTimeHandler

    /**
     * The periodic foreground-time clock (see [updateForegroundTimeTicker]). At most one package is
     * clocked at a time. [ForegroundClock] owns the loop so that one throwing tick cannot end it in
     * silence, and so every start/stop is logged with its reason.
     */
    private lateinit var foregroundClock: ForegroundClock

    companion object {
        private const val DEBOUNCE_MS = 1000L

        /**
         * Cadence of the foreground-time clock. Matches the time-remaining overlay's existing
         * update interval, so the two share one tick and one usage read. A time-based auto-kick can
         * therefore overshoot its threshold by up to this much — acceptable against thresholds
         * measured in minutes, and cheaper than a tighter poll on the 3GB Pixel 3.
         */
        private const val FOREGROUND_TICK_MS = 30_000L

        /** Upper bound on nodes scanned when harvesting Settings window text (bounded traversal). */
        private const val MAX_NODES_SCANNED = 800

        /**
         * Minimum gap between active-window reads for the issue #7 content-change switch check.
         * Short enough that a real re-entry is still caught on its first event (the previous check
         * for that package is always older than this), long enough that a sustained stream of
         * content changes cannot hammer the node tree.
         */
        private const val SWITCH_CHECK_DEBOUNCE_MS = 500L

        val SYSTEM_PACKAGES = setOf(
            "com.android.systemui",
            "com.android.launcher",
            "com.android.launcher3",
            "com.google.android.apps.nexuslauncher",
            "com.android.settings",
            "com.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.samsung.android.launcher",
        )

        /** The `android` framework package: hosts toasts, transient dialogs, and — the important
         *  one for issue #5 — the floating text-selection / paste toolbar and long-press popups. */
        const val FRAMEWORK_PACKAGE = "android"

        /**
         * Static soft-keyboard packages. A floor only: the classifier also treats the default
         * keyboard ([currentImePackage]) and every ENABLED input method ([inputMethodPackagesCached])
         * as transient, which is what covers third-party keyboards (FUTO, SwiftKey, …) that are on
         * no list. The rule itself lives in ONE place, `EventClassifier.isTransient`; the companion
         * copy of it that `TransientWindowTest` used to pin was deleted (issue #76), because a test
         * of a copy stays green while production drifts.
         *
         * `com.samsung.android.honeyboard` is the Samsung Keyboard on One UI (the old
         * `com.sec.android.inputmethod` predates it), added for the S24 Ultra report in #76.
         */
        val IME_PACKAGES = setOf(
            "com.android.inputmethod.latin",
            "com.google.android.inputmethod.latin",
            "com.sec.android.inputmethod",
            "com.samsung.android.honeyboard",
        )

        /**
         * How long a resolved launcher set is trusted before it is re-read from PackageManager.
         *
         * The default home app can change (the user picks a new launcher, or installs one), and the
         * set is only consulted when a system package is already in front, so a lazy throttled
         * refresh costs one small binder query every few minutes at worst. A stale set degrades to
         * the OLD behaviour (passthrough simply isn't cleared) — never to a false "user left".
         */
        private const val LAUNCHER_REFRESH_MS = 5 * 60_000L

        /**
         * Packages that answer a `CATEGORY_HOME` query but are NOT the user's home screen, and must
         * never be read as "the user left the app".
         *
         * `com.android.settings` is the load-bearing one: AOSP declares `Settings$FallbackHome`
         * with `CATEGORY_HOME` + `CATEGORY_DEFAULT` (it is the placeholder home shown before the
         * user unlocks after a reboot), so a plain `queryIntentActivities` DOES return Settings on a
         * stock device. Treating Settings as home would clear passthrough for every permission /
         * settings excursion. The rest are defence in depth against an OEM declaring a home filter
         * on a system-surface package.
         */
        internal val NEVER_LAUNCHER_PACKAGES = setOf(
            "com.android.settings",
            "com.android.systemui",
            "com.android.packageinstaller",
            "com.android.permissioncontroller",
        )

        /**
         * Filter a raw `CATEGORY_HOME` resolution down to packages that may legitimately be treated
         * as the home screen. Pure so the exclusions are unit-tested rather than eyeballed.
         *
         * Drops blanks, our own package, the [FRAMEWORK_PACKAGE] (an unset default home resolves to
         * the framework's chooser/ResolverActivity), every [NEVER_LAUNCHER_PACKAGES] entry, and any
         * IME (a keyboard is the canonical "surfaced without the user leaving" window — it must
         * never end up in this set by any route).
         */
        internal fun sanitizeLauncherPackages(
            resolved: Collection<String?>,
            ownPackageName: String
        ): Set<String> = resolved.asSequence().filterNotNull().filterTo(mutableSetOf()) { candidate ->
            candidate.isNotBlank() &&
                candidate != ownPackageName &&
                candidate != FRAMEWORK_PACKAGE &&
                candidate !in NEVER_LAUNCHER_PACKAGES &&
                candidate !in IME_PACKAGES
        }

        val WINDOW_CHANGE_EVENT_TYPES = setOf(
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED
        )

        @Volatile
        var isOverlayActive = false
            private set

        /**
         * Every package we have actually put a block overlay in front of since the process started.
         *
         * Used only to decide whether a picture-in-picture escape is worth EXPLAINING (issue #19):
         * an app floating in PiP is unremarkable, an app we were blocking floating in PiP is the
         * escape. Deliberately not "is there a block up right now" — the field failure showed the
         * escape usually outlives the overlay (the overlay dismisses, the bubble keeps playing), and
         * the reported repro reaches PiP minutes later via an emergency pass.
         *
         * Session-scoped and unbounded-by-design: it can only ever hold packages the user has rules
         * for, and it is a plain in-memory set that dies with the process.
         */
        private val blockedThisSession: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /**
         * The block overlay is now on screen for [packageName].
         *
         * Paired with [markOverlayInactive] rather than assigning [isOverlayActive] at each of the
         * six launch and dismissal sites: this is also where [blockedThisSession] is recorded, and
         * a launch site that set the flag but forgot the record would silently disable the PiP
         * explainer for that path.
         */
        fun markOverlayActive(packageName: String?) {
            packageName?.takeIf { it.isNotBlank() }?.let { blockedThisSession.add(it) }
            isOverlayActive = true
        }

        /** The block overlay is gone (dismissed, completed, or bypassed). */
        fun markOverlayInactive() {
            isOverlayActive = false
        }

        /** True if we have put a block overlay in front of [packageName] this session. */
        internal fun hasBlockedThisSession(packageName: String): Boolean =
            packageName in blockedThisSession

        /** Test seam: clear the session block record. */
        internal fun clearBlockedThisSession() = blockedThisSession.clear()

        @Volatile
        var passthroughManagerInstance: PassthroughManager? = null
            private set

        /**
         * The running service instance, used so the Strict Mode guard overlay can request a
         * reliable "go home" via [AccessibilityService.performGlobalAction]. Null when the service
         * is not connected; callers MUST provide their own fallback (a HOME intent) so the user is
         * never trapped on a Settings screen.
         */
        @Volatile
        private var instance: NudgeAccessibilityService? = null

        /**
         * Is the accessibility service bound and enforcing *right now*?
         *
         * Deliberately a different question from "is Nudge listed in
         * `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`". After an OS process kill (the nightly
         * `full_backup_package`, memory pressure, a force stop) the setting still says yes and this
         * says no, for as long as it takes the system to rebind. Every block Nudge enforces hangs
         * off this being true, so [NudgeMonitorService] polls it and tells the user when it is not.
         */
        fun isConnected(): Boolean = instance != null

        /**
         * Send the user to the home screen. Uses [AccessibilityService.GLOBAL_ACTION_HOME] when the
         * service is connected (cleanly exits whatever Settings screen they are on). Returns true if
         * the global action was dispatched; false if the service was unavailable so the caller can
         * fall back to a HOME intent. Either way the user must end up home — this is a safety-critical
         * "never trap the user" path.
         */
        fun requestGoHome(): Boolean {
            val service = instance ?: return false
            return try {
                service.performGlobalAction(GLOBAL_ACTION_HOME)
            } catch (_: Exception) {
                false
            }
        }

        /**
         * The class NAMESPACE this app's own classes live in, read off a real class.
         *
         * Never a literal, and never `applicationContext.packageName`. That second mistake is
         * [#33](https://github.com/astraedus/nudge/issues/33): the applicationId is
         * `dev.astraedus.nudge` and every class name an accessibility event can carry starts with
         * `com.astraedus.nudge`, so `className.startsWith(packageName)` was false for every event
         * this app can emit and [shouldClearForOwnPackageEvent] was dead in production for months.
         * Its unit tests passed throughout, because they supplied a matching value production never
         * did — which is why `OwnClassNamespaceContractTest` now ties the test's constants to the
         * real `BuildConfig.APPLICATION_ID` and the real namespace.
         *
         * `BuildConfig` is generated INTO the namespace, so this is the namespace by construction
         * and a rename moves it. Taken off the class NAME rather than `Class.getPackageName()`,
         * which is API 31 and this app's minSdk is 26: an unguarded call there is a
         * `NoSuchMethodError` on every Android 8-11 device, in the companion initialiser of the
         * accessibility service, i.e. blocking would simply never start. `lintDebug` is the only
         * check in this repo that can see that, and it did. (Release builds run R8 since 1.22.4 but with `-dontobfuscate`,
         * so shipped class names match what the tests see. Obfuscation would NOT rename both
         * sides together: manifest activities keep their names, BuildConfig would not. See
         * `app/proguard-rules.pro`.)
         */
        internal val OWN_CLASS_NAMESPACE: String =
            BuildConfig::class.java.name.substringBeforeLast('.')

        /**
         * Is this a window event for one of OUR OWN windows, i.e. should the awareness overlays be
         * cleared because Nudge itself came forward?
         *
         * **Takes no identity argument, deliberately.** It reads [OWN_CLASS_NAMESPACE], which is
         * derived from a real class, and there is no parameter for a caller to hand it the
         * applicationId instead. That was the one remaining way to write issue #33 again at this
         * layer, and `docs/testing-strategy.md` rule (a) asks first whether an invariant can be
         * made unwritable rather than policed. It can, so it is: the fix is no longer something a
         * test has to notice.
         *
         * The counterfactual that reproduces #33 still exists, one level down, on
         * [BlockLaunchGate.isOwnNudgeClass], the shared predicate this delegates to, which keeps
         * its namespace parameter so `OwnClassNamespaceContractTest` can show that a class name
         * tested against the applicationId matches nothing, ever.
         */
        internal fun shouldClearForOwnPackageEvent(
            eventType: Int,
            className: String?
        ): Boolean {
            return eventType in WINDOW_CHANGE_EVENT_TYPES &&
                BlockLaunchGate.isOwnNudgeClass(className, OWN_CLASS_NAMESPACE)
        }

        // "Is this Nudge's own MAIN app window?" (issue #36) is deliberately NOT here, next to its
        // sibling above: it lives in `BlockLaunchGate.isOwnMainAppWindow` because naming an
        // Activity class inside a service file is exactly what `MonitorServiceContractTest`
        // forbids, and it is right to forbid it — "a service put its UI over another app" is a bug
        // report this repo has already received. The predicate compares a class NAME and starts
        // nothing, but the contract is worth more than the convenience of keeping the two together.

        // The overlay-bypass rule used to live here as `isOverlayBypassedByForeground`, and it is
        // now `BlockLaunchGate.isGenuineBypass`, which needs state this companion cannot hold: it
        // has to know whether the overlay we launched has actually reached the screen yet. Keeping
        // a second copy of the rule here, even an unused one, is the "two answers to one question"
        // shape that produced #5, #7, #19 and #28. `PassthroughTest` and `TransientWindowTest` pin
        // the surviving one; with no pending overlay it reduces to exactly the old rule, so every
        // case those suites cover still reads the same.
    }

    /** Cached once: our own user-visible app label, used to anchor escape-screen detection. */
    private val ownAppLabel: String by lazy {
        try {
            val info = packageManager.getApplicationInfo(applicationContext.packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            ""
        }
    }

    /** Debounce: don't re-launch the guard overlay repeatedly for the same Settings window burst. */
    private var lastStrictGuardLaunchTime: Long = 0L

    /**
     * Cached Strict Mode state, collected off-main so the hot accessibility-event path never blocks
     * on DataStore. Read on the main thread when deciding whether to guard a Settings escape screen.
     */
    @Volatile private var strictModeEnabledCached: Boolean = false
    @Volatile private var strictModeChallengeLengthCached: Int =
        com.astraedus.nudge.domain.lock.StrictModeChallenge.DEFAULT_LENGTH

    /**
     * Cached global-enabled state (the home-screen master toggle), collected off-main so the hot
     * accessibility-event path can gate ALL enforcement synchronously without blocking on DataStore.
     * Defaults to true (fail toward enforcement) until the first emission corrects it — the pref
     * itself defaults to true. When it flips OFF, [onGlobalDisabled] neutralizes any active
     * enforcement state so a disabled Nudge behaves as if uninstalled.
     */
    @Volatile private var globalEnabledCached: Boolean = true

    /**
     * The "Bro. wtf." bounce check-in (docs/architecture/bounce-check-in.md). Fed from exactly two
     * places this service already runs: [applyForegroundSignal] (every app the user opens) and the
     * two "Nudge stopped this app" points, [launchBlockOverlay] and the auto-kick. Its on/off switch
     * is cached inside it, collected in [onServiceConnected]; while off, neither feed does any work.
     * In memory only: a process death forgets a streak, which is the right direction for a nudge.
     *
     * Only an app counts (#181): [bounceCountability] answers from cached package facts, and a miss
     * is read on [serviceScope] (IO), never here on the event thread, then re-checked.
     */
    private val bounceCheckIn = BounceCheckIn(
        detector = BounceDetector(
            excludedPackages = BounceDetector.neverCountedPackages(BuildConfig.APPLICATION_ID),
            countability = { pkg -> bounceCountability(pkg) },
            onNotCounted = { pkg, why -> eventTrace.bounceSkip(pkg, why) }
        ),
        notify = { alert ->
            val unit = if (alert.unit == BounceAlert.Unit.SITES) "sites" else "apps"
            log.i(
                "bounce check-in posted $unit=${alert.count} minutes=${alert.minutes}"
            )
            eventTrace.bounce(alert)
            BounceCheckInNotifier.notify(applicationContext, alert)
        },
        clock = { android.os.SystemClock.elapsedRealtime() }
    )

    /**
     * "Is this an app the user opened?" for the bounce count (#181): launchable and not a home
     * screen, from the cached facts plus [launcherPackagesCached]. A cache miss answers "not known
     * yet" and reads the facts here on IO; when they land, the streak is re-checked.
     */
    private val bounceCountability: AppCountability by lazy {
        AppCountability(
            facts = entryPoint.packageFacts(),
            homePackages = { launcherPackagesCached },
            requestLookup = { pkg ->
                serviceScope.launch {
                    entryPoint.packageFacts().factsFor(pkg)
                    if (bounceCountability.lookupFinished(pkg)) bounceCheckIn.onFactsLanded()
                }
            }
        )
    }

    /**
     * The whole-phone pause (issue #123). A Handler, not an alarm or WorkManager: the pause only
     * matters while the screen is on, and a Handler dies with the process, which is the same
     * failure direction the bounce check-in takes. [phoneNudge] is the pure state machine; this
     * class owns the Android half (the timer, the receiver, the activity launch).
     */
    private val phoneNudgeHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val phoneNudgeRunnable: Runnable by lazy {
        Runnable {
            log.d("phone nudge timer fired")
            phoneNudge.onTimerFired(canInterrupt = canPhoneNudgeInterrupt())
        }
    }
    private val phoneNudge: PhoneNudge by lazy {
        PhoneNudge(
            clock = { android.os.SystemClock.elapsedRealtime() },
            onPause = ::showPhoneNudgePause,
            schedule = { delayMs ->
                log.d("phone nudge armed in ${delayMs}ms")
                phoneNudgeHandler.removeCallbacks(phoneNudgeRunnable)
                phoneNudgeHandler.postDelayed(phoneNudgeRunnable, delayMs)
            },
            cancelSchedule = { phoneNudgeHandler.removeCallbacks(phoneNudgeRunnable) }
        )
    }

    @Volatile private var phoneNudgeEnabledCached = false
    @Volatile private var cameraInUse = false
    private val navigationCategoryCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * The platform facts the pause policy needs (#136 review). Called only when the timer fires, so
     * the binder reads (audio mode, keyguard, package category) stay off the event path.
     */
    private fun canPhoneNudgeInterrupt(): Boolean {
        val audio =
            getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        val inCall = audio.mode == android.media.AudioManager.MODE_IN_CALL ||
            audio.mode == android.media.AudioManager.MODE_IN_COMMUNICATION ||
            audio.mode == android.media.AudioManager.MODE_RINGTONE
        val uiMode =
            getSystemService(android.content.Context.UI_MODE_SERVICE) as android.app.UiModeManager
        val carMode = uiMode.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_CAR
        val power =
            getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        val foreground = entryPoint.blockLaunchGuard().foregroundPackage
        val facts = PhoneNudgePolicy.Facts(
            inCall = inCall,
            // In front OR in PiP: driving with Maps over Spotify is the case that matters most.
            navigationActive = (pipOnlyPackagesCached + listOfNotNull(foreground)).any { pkg ->
                PhoneNudgePolicy.isNavigationPackage(pkg, isNavigationCategory(pkg))
            },
            carMode = carMode,
            // The guard's sticky foreground plus the PiP explainer, which returns before the
            // signal path and so never reaches it (#136 review).
            ownUiInFront = foreground == packageName || PipEscapeActivity.isActive,
            blockOverlayActive = isOverlayActive,
            deviceLocked = isKeyguardLockedNow(),
            screenInteractive = power.isInteractive,
            cameraInUse = cameraInUse
        )
        val canInterrupt = PhoneNudgePolicy.canInterrupt(facts)
        if (!canInterrupt) log.d("phone nudge deferred $facts")
        return canInterrupt
    }

    private fun isNavigationCategory(packageName: String?): Boolean {
        if (packageName == null) return false
        navigationCategoryCache[packageName]?.let { return it }
        val result = try {
            packageManager.getApplicationInfo(packageName, 0).category ==
                android.content.pm.ApplicationInfo.CATEGORY_MAPS
        } catch (_: Exception) {
            false
        }
        navigationCategoryCache[packageName] = result
        return result
    }

    /** Camera availability for the pause policy. No CAMERA permission is needed for this callback. */
    private val cameraAvailabilityCallback:
        android.hardware.camera2.CameraManager.AvailabilityCallback by lazy {
        object : android.hardware.camera2.CameraManager.AvailabilityCallback() {
            private val unavailable =
                java.util.Collections.synchronizedSet(mutableSetOf<String>())

            override fun onCameraAvailable(cameraId: String) {
                unavailable.remove(cameraId)
                cameraInUse = unavailable.isNotEmpty()
            }

            override fun onCameraUnavailable(cameraId: String) {
                unavailable.add(cameraId)
                cameraInUse = true
            }
        }
    }

    /**
     * Shows the pause. Not a block: no `UsageEvent`, no passthrough, no launch gate. The policy has
     * already said it may interrupt; the overlay check is a belt-and-braces for a race.
     */
    private fun showPhoneNudgePause(pause: PhoneNudge.Pause) {
        if (isOverlayActive) {
            log.i("phone nudge skipped reason=overlay_active")
            return
        }
        log.i("phone nudge pause minutes=${pause.minutes} seconds=${pause.seconds}")
        try {
            startActivity(
                Intent(this, PhoneNudgeActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(PhoneNudgeActivity.EXTRA_MINUTES, pause.minutes)
                    putExtra(PhoneNudgeActivity.EXTRA_PAUSE_SECONDS, pause.seconds)
                }
            )
        } catch (t: Throwable) {
            log.e("phone nudge launch failed", t)
        }
    }

    /**
     * Nuke Mode, cached for the synchronous hot path exactly like [strictModeEnabledCached]:
     * collected off-main in [onServiceConnected], so the event path answers "is this app nuked?"
     * with a set lookup and never blocks on DataStore or PackageManager.
     *
     * [nukedPackagesCached] is the ENFORCEABLE set -- the stored list with this device's safety floor
     * already removed ([NukePolicy.enforceable]), because the floor needs binder calls the hot path
     * must not make. [isNukedNow] re-applies the static floor on top, so even a stale cache cannot
     * nuke the dialer. Both default to "off": before the first emission we cannot know, and the
     * evaluation use case asks the persisted state independently, so a nuked app is still blocked
     * through the ordinary path in that window -- it merely does not yet skip the grants below.
     */
    @Volatile private var nukeActiveCached: Boolean = false
    @Volatile private var nukedPackagesCached: Set<String> = emptySet()

    /** Is [packageName] nuked right now? Synchronous; see [nukeActiveCached]. */
    private fun isNukedNow(packageName: String): Boolean =
        nukeActiveCached &&
            packageName in nukedPackagesCached &&
            !NukePolicy.isProtected(packageName, emptySet())

    /**
     * Is [packageName] a BROWSER that a whole-app group rule covers right now? (spec 5.5,
     * docs/architecture/web-domain-blocking.md "Browsers in a group")
     *
     * A browser normally gets website rules only, which made it the way out of every "block all of
     * Social" group: open Chrome, go to youtube.com (#109). A covered browser is evaluated as an app
     * first. The answer is [WholeAppCoverage.coversNow] over the rule snapshot the service already
     * holds; this only adds "is a browser" and the source of the rules.
     *
     * Synchronous and DB-free, like [isNukedNow]: it reads [RuleSnapshotSource.snapshot]'s current
     * value. It serves the two SYNCHRONOUS sites only (the grant check [passthroughEarned] and the
     * feature-detection guard). The decision to evaluate a browser as an app is made in
     * [evaluateBrowser] through [EvaluateBlockUseCase.isCoveredWhole], which reads the tables
     * directly when cold, exactly like every app evaluation.
     *
     * COLD (before the snapshot's first emission, or while its collector is failing) this answers
     * TRUE for a browser: fail closed. At the grant site that means only a whole-app grant lets the
     * browser skip evaluation, and [evaluateBrowser] then makes the real, table-backed decision; a
     * browser that turns out not to be covered goes on to its website rules as always. Answering
     * false would let a plain website grant open a browser its group hard-blocks.
     */
    private fun isCoveredWholeNow(packageName: String): Boolean {
        if (!entryPoint.webDomainDetector().isBrowser(packageName)) return false
        val snapshot = entryPoint.ruleSnapshotSource().snapshot.value ?: return true
        val schedule = entryPoint.scheduleEvaluator()
        // Fail closed on both facts: a browser is treated as launchable, and an essentials list not
        // resolved yet as empty. Either only sends the browser to the real (suspending) evaluation.
        val essentials = entryPoint.essentialApps().cachedOrNull() ?: emptySet()
        // A browser joins no group by category (spec 5.2: Chrome says SOCIAL, and checking Social
        // must not take the whole web), so its category is never needed here: only a group it was
        // added to by hand, or an All apps rule, covers it whole. Every browser this site sees is on
        // the one browser list ([EssentialApps.KNOWN_BROWSERS] is part of it).
        return WholeAppCoverage.coversNow(
            packageName = packageName,
            rules = snapshot.ruleData,
            membership = snapshot.membership,
            facts = CoverageFacts(
                essential = packageName in essentials,
                launchable = true,
                category = null,
                browser = true
            )
        ) { rule -> schedule.isActiveNow(rule) }
    }

    /**
     * Package of the currently-selected default keyboard (IME), read from
     * [Settings.Secure.DEFAULT_INPUT_METHOD]. Cached so the hot accessibility path can recognise
     * ANY keyboard's window events as transient (issue #5) without a hardcoded list. Kept fresh via
     * [imeSettingObserver] so switching keyboards is picked up.
     */
    @Volatile private var currentImePackage: String? = null

    /**
     * Packages that count as the HOME SCREEN, resolved from PackageManager (`CATEGORY_HOME`) rather
     * than hardcoded, because the default launcher is user-choosable and OEM-specific. Cached like
     * the other hot-path flags so [onAccessibilityEvent] answers "did the user go home?" with a set
     * lookup and no binder call; refreshed lazily by [refreshLauncherPackagesIfStale].
     *
     * Empty until resolved (and on any failure), which degrades to the pre-fix behaviour: nothing is
     * treated as home, so nothing is cleared.
     */
    @Volatile private var launcherPackagesCached: Set<String> = emptySet()

    /** Main-thread only: when [launcherPackagesCached] was last read from PackageManager. */
    private var lastLauncherResolveTime: Long = 0L

    /**
     * Packages we have already shown the picture-in-picture escape explainer for (issue #19), cached
     * off-main from DataStore exactly like the Strict Mode / global-enabled flags so the hot path can
     * check "have we already explained this app?" synchronously.
     */
    @Volatile private var pipEscapePromptedCached: Set<String> = emptySet()

    /**
     * Every keyboard to treat as transient right now: [IME_PACKAGES] plus the default and every
     * ENABLED input method (issue #76). Read off the main thread (it is a binder call) on connect
     * and whenever the keyboard settings change, and read on the hot path as a set lookup.
     */
    @Volatile private var inputMethodPackagesCached: Set<String> = IME_PACKAGES

    /**
     * The accessibility window list, as of the last window-change event (issues #76, #71, and #19's
     * picture-in-picture before them). Null until first read, and whenever the read fails: every
     * consumer treats null as "no window evidence", i.e. the behaviour this service had before.
     * Main thread writes; the classifier and the launch site read.
     */
    @Volatile private var windowSnapshot: WindowSnapshot? = null

    /** Builds [windowSnapshot]; owns the per-window owner cache. Main thread only. */
    private val windowSnapshotReader by lazy {
        WindowSnapshotReader(readRawWindows = ::readRawWindows, readDisplaySize = ::readDisplaySize)
    }

    /** Main-thread only: when [windowSnapshot] was last read, for the `WINDOWS_CHANGED` throttle. */
    private var lastWindowReadAt: Long = WindowSnapshotReader.NEVER
    private var trailingWindowReadPosted = false
    private var lastWindowDescription: String? = null
    private val windowReadHandler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * How long each package has been floating-sized (issue #119). Fed on every window read, before
     * [windowSnapshot] is published, and asked by every floating decision: one window list cannot
     * tell a floating window from a fullscreen app still animating into place.
     */
    private val floatingSettle = FloatingWindowSettle()

    /**
     * A blocked package that was floating-SIZED when its block launched but not yet settled
     * (#119). The ordinary overlay went up instead; [confirmPendingFloating] re-reads the window
     * list once the window has had time to settle and adds the #71 cover only if it really is a
     * floating window. Written from the launch path (background) and the main thread.
     */
    @Volatile private var pendingFloatingTarget: String? = null
    private val confirmPendingFloatingRead = Runnable { refreshWindowState(force = true) }

    /**
     * The cover over a blocked app's floating window (issue #71). A plain instance rather than an
     * injected singleton: it has one owner, this service, and needs this service's context and its
     * global BACK action.
     */
    private val floatingCover by lazy {
        FloatingWindowCoverManager(
            logger = entryPoint.nudgeLogger(),
            onCloseRequested = {
                log.i("floating cover close requested, pressing BACK")
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        )
    }

    /**
     * Packages whose ONLY presence on screen is a floating picture-in-picture window (issue #19).
     *
     * Refreshed on window-change events (a PiP window can only appear or vanish via one) and read on
     * EVERY event as a zero-cost set lookup — which is what makes it affordable to gate the whole
     * event pipeline on it rather than one branch of it.
     */
    @Volatile private var pipOnlyPackagesCached: Set<String> = emptySet()

    /**
     * Starts the away clock on the user's sitting when the screen goes off (backlog F5, issue
     * [#54](https://github.com/astraedus/nudge/issues/54)).
     *
     * The repro this closes: *complete Instagram's delay, lock the phone, unlock hours later
     * straight back into Instagram, no delay.* `PassthroughManager` has no time expiry by design
     * (issue #5: a timer would re-block a user mid-use), and the keyguard is a system surface, so
     * nothing ever ended that sitting.
     *
     * It used to end the sitting outright, on the reasoning that *a screen-off is not a timer, it is
     * an observation that the user stopped using the phone*. That reasoning has one hole and #54 is
     * it: Android blanks the display on lack of INPUT, not lack of attention, and the Pixel default
     * is 30 seconds — so reading inside a blocked app times the screen out, and unlocking straight
     * back into it cost a full fresh block. A lock and a timeout are the same broadcast and only
     * their LENGTH tells them apart, so the length is now what decides
     * ([SittingTracker.onScreenOff]); hours still costs a fresh block, forty seconds does not.
     *
     * `ACTION_SCREEN_OFF` cannot be declared in a manifest (it is a protected, registered-only
     * broadcast), which is why it lives here and not in `BootReceiver`.
     */
    private val screenOffReceiver by lazy {
        object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                // [sittingClock], never wall time: the whole point of this call is to measure an
                // interval in which the device is allowed to sleep, and `elapsedRealtime` is the
                // only clock that both counts through sleep and cannot be jumped from Settings.
                // Pinned by `EventDispatchOrderContractTest`.
                entryPoint.passthroughManager().onScreenOff(sittingClock())
                // The ARRIVAL (issue #36) deliberately does NOT end here any more. It used to, on
                // the same premise the sitting used to run on -- that the broadcast itself is the
                // departure -- and leaving it behind would have split the app's definition of
                // "the user left" in two: enforcement would forgive a display timeout while
                // counting still charged for it, so a user who blanked the screen mid-hold and
                // came straight back would meet the SAME overlay and be counted TWICE for it.
                // That is #36's invariant ("no row without a genuine departure") failing on #54's
                // own definition of genuine. The departure is now raised from [onSittingEvent],
                // when the sitting actually ends on cause SCREEN_OFF -- one definition, both
                // consumers. See that method for why the other two end causes do not route there.
                //
                // The STEER's "already steered this arrival" does not end here either, for the same
                // reason and one release later (issue #56): this line used to reach it through
                // `hideAllOverlays`, so a thirty-second display timeout on the Home feed re-steered
                // a user who had deliberately switched back to it. That memory now dies where the
                // sitting does, in [onSittingEnded].
                //
                // What DOES belong here is only what is being drawn: the awareness overlays, the
                // cover and the clocks behind them belong to a screen nobody is looking at.
                hideAllOverlays()
                // The whole-phone session banks its screen-on time and stops its clock (#123).
                phoneNudge.onScreenOff()
                // A running Nuke timer banks its time too (#184), so a later hard power-off
                // loses only what came after this.
                serviceScope.launch { nukeTimerCheckpoint.checkpoint() }
            }
        }
    }

    private val nukeTimerCheckpoint by lazy { entryPoint.nukeTimerCheckpoint() }

    /**
     * A clean shutdown or reboot banks a running Nuke timer's time (#184): after a reboot only the
     * banked time carries over ([com.astraedus.nudge.domain.nuke.NukeTimer]). Registered-only, like
     * [screenOffReceiver]: the shutdown broadcast is sent to runtime receivers only.
     *
     * [goAsync] because the write is a DataStore edit on [serviceScope]; the system waits for a
     * shutdown receiver to finish (for a few seconds at most) before powering off.
     */
    private val shutdownReceiver by lazy {
        object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SHUTDOWN) return
                val pending = goAsync()
                serviceScope.launch {
                    try {
                        nukeTimerCheckpoint.checkpoint()
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    /**
     * Unlock and screen-on, for the phone nudge (#123/#136) AND the first-unlock anchor (spec 5.3).
     * Both are runtime-only broadcasts on API 26+, so they live beside [screenOffReceiver] and not in
     * the manifest.
     *
     * ONE receiver, not two. #136 and #155 each added one; they watch the same broadcast and the
     * second would only duplicate the first's work (review, 2026-11-05). The split is by action:
     * `SCREEN_ON` keeps #136's behaviour exactly (a locked screen does not start or resume a
     * session), and the first-unlock stamp moves on `USER_PRESENT` only, because a screen-on is not
     * an unlock. The stamp's evidence line is still logged for the bench runs.
     */
    private val unlockReceiver by lazy {
        object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_ON -> {
                        // Only an UNLOCKED screen starts or resumes a session. A locked screen is
                        // not "using the phone", and resuming here was a real bug (#136 review).
                        val locked = isKeyguardLockedNow()
                        log.d("phone nudge screen on locked=$locked")
                        if (!locked) phoneNudge.onUnlocked()
                        // The boundary timer ran on uptime while the screen was off (#169).
                        boundaryWatch.onScreenOn()
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        log.i("phone nudge unlock")
                        phoneNudge.onUnlocked()
                        // A boundary crossed behind the lock screen is re-checked now (#169).
                        boundaryWatch.onUnlocked()
                        logFirstUnlockEvidence(source = "user_present")
                        val now = System.currentTimeMillis()
                        // The decision that writes is the cache's, against the PERSISTED anchor:
                        // the in-memory one is empty for the first milliseconds of a process, and
                        // a re-stamp there would move the window's end later (device QA).
                        serviceScope.launch {
                            val stamped = firstUnlockState.stampIfStale(now)
                            log.i("first-unlock stamp source=user_present stamped=$stamped")
                        }
                    }
                }
            }
        }
    }

    /**
     * The first-unlock anchor's state, for the unlock receiver above and the app-window fallback
     * below. The receiver's evidence fields are what the bench runs read: `screenOn`,
     * `keyguardShowing`, `secureLock` and `sinceBootMs`, plus the `stamped=` line that says whether
     * a delivery wrote the anchor or kept a fresh one.
     */
    private val firstUnlockState by lazy { entryPoint.firstUnlockStateCache() }

    /**
     * ONE timer to the next instant a rule's answer changes by the clock alone (#169): a window
     * starts or ends, or a daily limit's day rolls over. At it the app in front is looked at again
     * ([recheckForegroundAtBoundary]), which is the only way a block can START over an app the user
     * is sitting still in. A main-looper Handler on its own token, no alarm and no permission, and
     * no timer at all when no rule has a clock (#63); why, and what it does about Doze, is in
     * [ScheduleBoundaryWatch]'s KDoc.
     *
     * `by lazy`, not lateinit, so the teardown step that cancels it can never throw on a service
     * that never connected.
     */
    /**
     * Time on in-app features and websites, for the daily limits that count only those (#190).
     * Told what is on screen by [observeSurface], when the user leaves by [clearOverlays],
     * [evaluateForegroundPackage], [onWentHome] and [hideAllOverlays], and confirmed by both clocks'
     * ticks. Every call is a few map operations; the recorder writes in batches off this thread.
     */
    private val surfaceTime by lazy { entryPoint.surfaceTimeRecorder() }

    /** [recordedSurfacesFor]'s answer for the last rule list it saw, by identity. */
    private var recordedSurfacesCache: Pair<List<BlockRuleData>, Set<String>>? = null

    /**
     * The surfaces some enabled rule names (`LimitScope.recordedSurfaces`), worked out once per rule
     * snapshot. Before the first snapshot nothing is recorded, which can only under-count.
     */
    private fun recordedSurfaces(): Set<String> {
        val rules = entryPoint.ruleSnapshotSource().snapshot.value?.ruleData ?: return emptySet()
        recordedSurfacesCache?.let { (cachedFor, keys) -> if (cachedFor === rules) return keys }
        return LimitScope.recordedSurfaces(rules).also { recordedSurfacesCache = rules to it }
    }

    /**
     * [key] (a [SurfaceKey]; null: nothing a rule names) is on screen in [owner]. A surface no rule
     * names is recorded as nothing. When what is counting changes, the daily-limit readout and its
     * enforcement are re-read at once rather than on the next 30-second tick, so moving from the
     * Home feed onto Reels with that limit spent blocks Reels straight away.
     */
    private fun observeSurface(key: String?, owner: String) {
        if (!surfaceTime.observe(key?.takeIf { it in recordedSurfaces() }, owner)) return
        serviceScope.launch(Dispatchers.Main) {
            if (!::timeRemainingHandler.isInitialized) return@launch
            timeRemainingHandler.resetDebounce()
            timeRemainingHandler.maybeUpdate(owner)
        }
    }

    /** The in-app feature on screen in [packageName], as far as limits care, or null. */
    private fun featureOnScreen(packageName: String): String? =
        SurfaceKey.featureOf(surfaceTime.currentSurfaceIn(packageName), packageName)

    /**
     * The daily limit that applies to what is on screen in [packageName] now, with its time left
     * (#190): the feature on screen in an app, the website in a browser's URL bar.
     */
    private suspend fun dailyBudgetOnScreen(packageName: String): DailyBudget? {
        val browser = entryPoint.webDomainDetector().isBrowser(packageName)
        return entryPoint.evaluateBlockUseCase().budgetOnScreen(
            packageName = packageName,
            browser = browser,
            detectedFeature = if (browser) null else featureOnScreen(packageName),
            urlBarText = if (browser) currentUrlBarText(packageName) else null
        )
    }

    private val boundaryWatch by lazy {
        ScheduleBoundaryWatch(
            scheduler = HandlerScheduler(),
            wallClock = { System.currentTimeMillis() },
            nextBoundary = { nowMs ->
                val rules = entryPoint.ruleSnapshotSource().snapshot.value?.ruleData
                if (!globalEnabledCached || rules == null) {
                    null
                } else {
                    entryPoint.scheduleBoundaries().next(
                        rules,
                        java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
                    )
                }
            },
            deviceReady = { isPastKeyguardNow() },
            onBoundary = { recheckForegroundAtBoundary() },
            logger = entryPoint.nudgeLogger()
        )
    }

    /**
     * The wall clock, the timezone or the date changed: every schedule reads the local wall clock,
     * so the boundary timer re-checks the app in front and re-arms from the new time (#169).
     * Runtime-registered beside [unlockReceiver], because only a live service can act on them.
     */
    private val timeChangeReceiver by lazy {
        object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                val reason = when (intent?.action) {
                    Intent.ACTION_TIME_CHANGED -> "time_set"
                    Intent.ACTION_TIMEZONE_CHANGED -> "timezone_changed"
                    Intent.ACTION_DATE_CHANGED -> "date_changed"
                    else -> return
                }
                boundaryWatch.onClockChanged(reason)
            }
        }
    }

    /**
     * The fallback anchor (spec 5.3, #109): an app window in front while the device is past the
     * keyguard means the user got there even though no USER_PRESENT reached us. Covers devices with
     * no secure lock and a broadcast an OEM dropped.
     *
     * The write goes through the same `FirstUnlockStateCache.stampIfStale` the receiver uses, so the
     * two sites converge on one anchor and neither restarts a fresh one. The cheap check above is
     * only the hot-path exit that keeps the keyguard binder call off every app switch; the decision
     * that writes is taken against the persisted stamp.
     *
     * It logs only when it actually stamped, so the bench log is naturally at most one line per
     * logical day: after that, the anchor is fresh and the early return fires first.
     */
    private fun logFirstUnlockFallback(packageName: String) {
        val now = System.currentTimeMillis()
        val state = firstUnlockState
        // Cheapest exit first, on the app-switch hot path: with a fresh anchor there is nothing to
        // do, and the keyguard read is a binder call this must not spend per event.
        // On a cold cache this reads `0` and falls through once; [stampIfStale] then re-checks the
        // persisted anchor and writes nothing if there is one.
        if (!FirstUnlockWindow.shouldStamp(
                nowMs = now,
                stampMs = state.firstUnlockAt(),
                dayStartMinute = state.dayStartMinute(),
                zone = state.zoneId()
            )
        ) {
            return
        }
        // Return unless the device is actually PAST the keyguard. The shared predicate is also what
        // #136's phone-nudge fallback asks, so the two cannot disagree.
        if (!isPastKeyguardNow()) return
        serviceScope.launch {
            // Log only a stamp that was actually written: a kept anchor needs no second line, so
            // the log is naturally at most one per logical day without a throttle of its own.
            val stamped = state.stampIfStale(now)
            if (stamped != FirstUnlockWindow.NO_STAMP) {
                logFirstUnlockEvidence(source = "app_window_fallback package=$packageName stamped=$stamped")
            }
        }
    }

    /** One log line, every field the first-unlock decision (spec 5.3) needs. Never throws: it is a log. */
    private fun logFirstUnlockEvidence(source: String) {
        val power = getSystemService(android.os.PowerManager::class.java)
        val keyguard = getSystemService(android.app.KeyguardManager::class.java)
        log.i(
            "first-unlock evidence source=$source screenOn=${power?.isInteractive} " +
                "keyguardShowing=${keyguard?.isKeyguardLocked} " +
                "secureLock=${keyguard?.isKeyguardSecure} " +
                "sinceBootMs=${android.os.SystemClock.elapsedRealtime()}"
        )
    }

    /** Refreshes [currentImePackage] whenever the default keyboard changes. */
    private val imeSettingObserver by lazy {
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refreshCurrentImePackage()
            }
        }
    }

    /**
     * The Android half of [WindowSnapshotReader]: the raw window list. Throws on failure; the reader
     * turns that into "no snapshot".
     *
     * Owners are resolved lazily through [RawWindow.resolvePackage] and only for application
     * windows the reader has not seen before (`getRoot` is a binder read per window).
     * `isInPictureInPictureMode` is API 26, the minSdk.
     */
    private fun readRawWindows(): List<RawWindow> = windows.orEmpty().map { window ->
        val rect = android.graphics.Rect()
        window.getBoundsInScreen(rect)
        RawWindow(
            windowId = window.id,
            kind = when (window.type) {
                AccessibilityWindowInfo.TYPE_APPLICATION -> WindowKind.APPLICATION
                AccessibilityWindowInfo.TYPE_INPUT_METHOD -> WindowKind.INPUT_METHOD
                AccessibilityWindowInfo.TYPE_SYSTEM -> WindowKind.SYSTEM
                AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> WindowKind.ACCESSIBILITY_OVERLAY
                else -> WindowKind.OTHER
            },
            isActive = window.isActive,
            isFocused = window.isFocused,
            isPictureInPicture = window.isInPictureInPictureMode,
            bounds = WindowBounds(rect.left, rect.top, rect.right, rect.bottom),
            resolvePackage = { window.root?.packageName?.toString() }
        )
    }

    /** The physical display size in the CURRENT orientation, or null if it cannot be read. */
    @Suppress("DEPRECATION")
    private fun readDisplaySize(): Pair<Int, Int>? {
        val wm = getSystemService(WINDOW_SERVICE) as? android.view.WindowManager ?: return null
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val p = android.graphics.Point()
            wm.defaultDisplay.getRealSize(p)
            p.x to p.y
        }.takeIf { it.first > 0 && it.second > 0 }
    }

    /**
     * Re-read the window list and run everything that hangs off it: picture-in-picture (#19) and
     * the floating-window cover (#71). The classifier reads the result on this same event.
     *
     * @param force re-read even inside the throttle. True for `TYPE_WINDOW_STATE_CHANGED`: the
     *   platform recomputes the window list right before dispatching that event, so a fresh read is
     *   the only one guaranteed to show the window it is about (the classifier's evidence depends on
     *   it). `TYPE_WINDOWS_CHANGED` arrives in bursts, so it is throttled, with ONE trailing read so
     *   the last change of a burst (a floating window closing) is never missed.
     */
    private fun refreshWindowState(force: Boolean) {
        val now = android.os.SystemClock.uptimeMillis()
        if (!WindowSnapshotReader.shouldRead(force, lastWindowReadAt, now)) {
            if (!trailingWindowReadPosted) {
                trailingWindowReadPosted = true
                windowReadHandler.postDelayed({
                    trailingWindowReadPosted = false
                    refreshWindowState(force = true)
                }, WindowSnapshotReader.THROTTLE_MS)
            }
            return
        }
        lastWindowReadAt = now
        val snapshot = windowSnapshotReader.read()
        // Observed BEFORE it is published, so any snapshot a floating decision reads has a history.
        floatingSettle.observe(snapshot, now)
        windowSnapshot = snapshot
        val description = WindowSnapshotReader.describe(snapshot)
        if (description != lastWindowDescription) {
            lastWindowDescription = description
            log.d("windows changed $description")
        }
        refreshPipOnlyPackages(snapshot)
        maintainFloatingCover(snapshot)
        confirmPendingFloating(snapshot, now)
    }

    /**
     * Keep the floating-window cover honest after the window list changed (issue #71): move it with
     * the window, and take it off when the window is gone or fullscreen, or the user has earned
     * their way in. Decided by [FloatingWindowCover.maintain]; nothing here re-states the rule.
     */
    private fun maintainFloatingCover(snapshot: WindowSnapshot?) {
        val covered = floatingCover.coveredPackage() ?: return
        val effect = FloatingWindowCover.maintain(
            snapshot = snapshot,
            covered = covered,
            shownBounds = floatingCover.shownBounds(),
            grantAlive = grantAliveFor(covered)
        )
        floatingCover.apply(effect)
    }

    /**
     * Has the user earned their way into [packageName] (a completed delay, or the daily emergency
     * pass)? Read-only: unlike [grantLetsThrough] this launches nothing. Nuke skips every grant, so a
     * nuked package never has one here either.
     *
     * A browser covered by a group (spec 5.5) is let through only by a WHOLE-APP grant: a completed
     * website delay must not keep a browser open that its group blocks. See [passthroughEarned].
     */
    private fun grantAliveFor(packageName: String): Boolean {
        if (isNukedNow(packageName)) return false
        return passthroughEarned(packageName, entryPoint.passthroughManager()) ||
            entryPoint.emergencyPassManager().isPassActive(packageName)
    }

    /**
     * The settled floating verdict for [packageName] against the current window list (#119). Every
     * floating decision in this service goes through here, never through a bare
     * `WindowSnapshot.isFloating`: one list cannot tell a floating window from a launch animation.
     */
    private fun floatingVerdictFor(packageName: String, snapshot: WindowSnapshot? = windowSnapshot): FloatingVerdict =
        floatingSettle.verdict(
            snapshot = snapshot,
            packageName = packageName,
            nowMs = android.os.SystemClock.uptimeMillis(),
            covered = floatingCover.coveredPackage() == packageName
        )

    /**
     * A block is about to be shown for [targetPackage]. If it is FLOATING (issue #71), the overlay
     * alone cannot block it: cover the window, and press BACK on it once while it holds focus.
     *
     * Only once the window has SETTLED at a floating size (#119). A window that is merely
     * floating-sized right now may be a fullscreen app caught mid-launch-animation, and BACK on that
     * destroys the activity the user is waiting to enter. That case gets the ordinary overlay, and
     * [confirmPendingFloating] adds the cover later if the window turns out to be floating after all.
     *
     * @return true when the target is floating, so the caller can skip relaunching an overlay that
     *   is already up underneath it.
     */
    private fun coverIfFloating(targetPackage: String): Boolean {
        val snapshot = windowSnapshot
        val bounds = when (val verdict = floatingVerdictFor(targetPackage, snapshot)) {
            FloatingVerdict.NotFloating -> return false
            is FloatingVerdict.Unsettled -> {
                deferFloatingCover(targetPackage, verdict)
                return false
            }
            is FloatingVerdict.Settled -> verdict.bounds
        }
        // BACK FIRST, before the cover and before any overlay launch: it goes to the window with
        // input focus, and the overlay activity will take focus the moment it starts. Pressed on
        // the overlay instead, BACK would read as a walk-away.
        FloatingWindowCover.backTarget(snapshot, targetPackage, floatingCover.backPressedWindows())?.let { id ->
            floatingCover.noteBackPressed(id)
            log.i("floating window blocked, pressing BACK once package=$targetPackage window=$id")
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
        floatingCover.apply(FloatingCoverEffect.Show(targetPackage, bounds))
        return true
    }

    /**
     * [targetPackage] is floating-sized but unsettled: block it as fullscreen now, and re-read the
     * window list once it has had time to settle. Safe from any thread (Handler posts are).
     */
    private fun deferFloatingCover(targetPackage: String, verdict: FloatingVerdict.Unsettled) {
        pendingFloatingTarget = targetPackage
        log.i(
            "floating-sized window not settled, blocking as fullscreen package=$targetPackage " +
                "bounds=${verdict.bounds.width}x${verdict.bounds.height} recheckInMs=${verdict.recheckInMs}"
        )
        windowReadHandler.removeCallbacks(confirmPendingFloatingRead)
        windowReadHandler.postDelayed(confirmPendingFloatingRead, verdict.recheckInMs)
    }

    /**
     * Settle the question [deferFloatingCover] left open, on every window read until it is answered.
     *
     *  - No longer floating: it was a fullscreen app animating in (#119's Clock, which our own overlay
     *    then occluded). The ordinary overlay was the right block. Nothing to do.
     *  - Still unsettled: ask again later.
     *  - Settled: it is a real floating window (#71). Cover it, if its block is still up and the
     *    user has not earned their way in meanwhile.
     */
    private fun confirmPendingFloating(snapshot: WindowSnapshot?, nowMs: Long) {
        val target = pendingFloatingTarget ?: return
        when (val verdict = floatingSettle.verdict(snapshot, target, nowMs)) {
            FloatingVerdict.NotFloating -> {
                pendingFloatingTarget = null
                log.i("floating-sized window settled as not floating package=$target")
            }
            is FloatingVerdict.Unsettled -> {
                windowReadHandler.removeCallbacks(confirmPendingFloatingRead)
                windowReadHandler.postDelayed(confirmPendingFloatingRead, verdict.recheckInMs)
            }
            is FloatingVerdict.Settled -> {
                pendingFloatingTarget = null
                if (isOverlayActive && !grantAliveFor(target)) {
                    log.i("floating-sized window settled as floating, covering package=$target")
                    coverIfFloating(target)
                } else {
                    log.d("floating window settled with no live block package=$target")
                }
            }
        }
    }

    /**
     * Recompute [pipOnlyPackagesCached] (issue #19) from [snapshot]. Called on every window read.
     *
     * The active-window read happens only when something is actually in PiP, so the steady-state
     * cost of this is nothing beyond the window read itself.
     *
     * When the set CHANGES we log it and run the explainer decision. Doing both here rather than
     * per-event is what keeps the logging bounded — and the log line is unconditional, which the
     * previous implementation got wrong: it logged only in the branch that actually showed the
     * explainer, so the field failure produced total silence with no way to tell whether detection
     * had fired and been suppressed, or never fired at all.
     */
    private fun refreshPipOnlyPackages(snapshot: WindowSnapshot?) {
        // The same filter #19's field failure produced (application windows only, a set), now fed
        // from the one window read instead of a second `getWindows()` of its own. An unreadable list
        // is "nothing in PiP", exactly as before.
        val inPip = PipWindowProbe.pipPackages(
            snapshot?.windows.orEmpty().map {
                PipWindow(
                    packageName = it.packageName,
                    isPictureInPicture = it.isPictureInPicture,
                    isApplicationWindow = it.kind == WindowKind.APPLICATION
                )
            }
        )
        val next = if (inPip.isEmpty()) {
            emptySet()
        } else {
            PipWindowProbe.pipOnlyPackages(inPip, activeWindowPackageOrNull())
        }
        if (next == pipOnlyPackagesCached) return

        pipOnlyPackagesCached = next
        log.i("picture-in-picture windows changed pipOnly=$next")
        next.forEach { maybeExplainPipEscape(it) }
    }

    /**
     * Show the picture-in-picture explainer for [packageName], at most once ever (issue #19).
     *
     * Gated on [hasBlockedThisSession]: an app floating in PiP is unremarkable, an app we were
     * blocking floating in PiP is the escape worth explaining. Both suppression reasons are logged,
     * because "detection fired but stayed silent" and "detection never fired" are indistinguishable
     * from the outside and that ambiguity cost a whole release cycle.
     */
    private fun maybeExplainPipEscape(packageName: String) {
        if (!hasBlockedThisSession(packageName)) {
            log.d(
                "pip escape not explained package=$packageName reason=never_blocked_this_session"
            )
            return
        }
        if (packageName in pipEscapePromptedCached) {
            log.d(
                "pip escape not explained package=$packageName reason=already_explained"
            )
            return
        }

        // Mark before the DataStore write and before starting the activity, so a burst of window
        // changes cannot stack explainers while the write is in flight.
        pipEscapePromptedCached = pipEscapePromptedCached + packageName
        serviceScope.launch {
            entryPoint.nudgePreferences().recordPipEscapePrompted(packageName)
        }

        log.i(
            "picture-in-picture escape detected package=$packageName — explaining once"
        )

        val intent = Intent(applicationContext, PipEscapeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(PipEscapeActivity.EXTRA_PACKAGE_NAME, packageName)
        }
        applicationContext.startActivity(intent)
    }

    /**
     * Re-read the home-screen packages if the cached set is older than [LAUNCHER_REFRESH_MS].
     *
     * Called from [onAccessibilityEvent] on every `TYPE_WINDOW_STATE_CHANGED`, because the
     * classifier needs the launcher set to answer "is this Home?" and now runs BEFORE the branch
     * that used to own this call. The per-event cost is one `Long` comparison; the throttle means
     * the worst case is still one small `queryIntentActivities` every five minutes.
     */
    private fun refreshLauncherPackagesIfStale(now: Long) {
        if (now - lastLauncherResolveTime < LAUNCHER_REFRESH_MS) return
        lastLauncherResolveTime = now
        launcherPackagesCached = resolveLauncherPackages()
    }

    /**
     * Ask PackageManager which packages can act as the home screen: the CURRENT default first (the
     * one Home actually goes to), plus every installed home-capable app so switching launchers is
     * covered between refreshes. `QUERY_ALL_PACKAGES` in the manifest makes the query complete on
     * API 30+.
     *
     * Fails soft to an empty set — an unresolvable launcher means "we cannot tell when the user goes
     * home", which is exactly how this service behaved before, not a licence to guess.
     */
    private fun resolveLauncherPackages(): Set<String> = try {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val candidates = mutableListOf<String?>()
        candidates += packageManager
            .resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        packageManager
            .queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            .mapTo(candidates) { it.activityInfo?.packageName }
        sanitizeLauncherPackages(candidates, applicationContext.packageName).also {
            log.d("launcher packages resolved packages=$it")
        }
    } catch (e: Exception) {
        log.w("failed to resolve launcher packages", e)
        emptySet()
    }

    /**
     * A Delay for [packageName] was just completed, but the overlay finished onto the home screen:
     * the app's task was gone underneath it (#119). Open the app, as a tap on its icon would, so the
     * pass the user waited for is spent where they meant to spend it. Decided by
     * [com.astraedus.nudge.domain.block.CompletionHandBack]; this only executes it.
     *
     * The launcher's own intent and flags, so an existing task is brought forward rather than a
     * second one started. A bound accessibility service is exempt from background-activity-start
     * limits, which is also how this service launches the block overlay.
     *
     * @return false when nothing was started, and the caller then applies the Home as usual.
     */
    private fun handBackToCompletedApp(packageName: String): Boolean {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: run {
            log.w("delay completed onto home, no launch intent package=$packageName")
            return false
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            startActivity(launch)
            log.i("delay completed onto home, handing back to the app package=$packageName")
            true
        } catch (e: Exception) {
            log.w("delay completed onto home, hand-back failed package=$packageName", e)
            false
        }
    }

    /**
     * The user pressed Home: drop the post-overlay passthrough (and the web-domain equivalent) for
     * whatever app they were in, so re-opening it gets a fresh block.
     *
     * Deliberately touches NOTHING else. Session counts, the auto-kick cooldown and the interaction
     * tracker's 5-minute session-expiry semantics all treat a quick trip home as the SAME sitting on
     * purpose (a tab-out-and-back must not refill a time budget), and that stays true — leaving the
     * app revokes permission to skip the delay, it does not end the session.
     *
     * **Both passthrough axes are already gone by the time this runs**, unless the rule that granted
     * the pass has "keep the pass on short trips" on (#110): then the launcher only started the
     * sitting's away clock, and the grant goes on return if they stayed away too long. `ForegroundSignal.Home` is
     * one of only two signals [com.astraedus.nudge.domain.sitting.SittingTracker] allows to end a
     * sitting, and the single `applyForegroundSignal` call at the top of [onAccessibilityEvent] revokes the
     * grant — app axis and web axis together — when it does. Clearing again here would be the "a
     * second piece of state means a second thing to remember to clear" trap that
     * `docs/architecture/foreground-detection.md` documents, and which left the web grant alive
     * across Home until v1.15.2. What remains is the web CLOCK, which is not a grant.
     *
     * One Home does not revoke (#119): the one a just-completed Delay's reveal landed on, when
     * [handBackToCompletedApp] brought the app back. The grant survives it on purpose.
     */
    private fun onWentHome(packageName: String) {
        log.d(
            "home screen in front package=$packageName " +
                "keepPassOnShortTrips=${entryPoint.passthroughManager().keepsPassOnShortTrips}"
        )
        endWebSession("went_home")
        surfaceTime.stop()
    }

    private fun refreshCurrentImePackage() {
        currentImePackage = try {
            Settings.Secure.getString(
                contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD
            )?.substringBefore('/')?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
        // Every ENABLED keyboard too (issue #76). `getEnabledInputMethodList` is a binder call, so
        // it is read off the main thread; until it lands the static floor plus the default
        // keyboard above still apply, and a failed read keeps whatever was last known.
        serviceScope.launch {
            try {
                inputMethodPackagesCached = IME_PACKAGES + InputMethods.enabledPackages(applicationContext)
            } catch (e: Exception) {
                log.w("failed to read enabled input methods", e)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        // The bind has just completed. Anything displaying protection state read the settings
        // string BEFORE this moment and saw "granted but not connected", i.e. crashed, so tell it
        // to look again. See AccessibilityConnectionSignal for the latch this deletes.
        AccessibilityConnectionSignal.onConnectionChanged()

        // A bind ends a gap we could not observe, so the AWAY CLOCK is meaningless -- it was timing
        // an interval whose end we did not see. The grant is a different question, and dropping it
        // here was wrong: `docs/BACKLOG.md` records this service churning and reconnecting on this
        // device under memory pressure, so a revoke-on-bind re-blocks a user who never left their
        // app. That is issue #28's own defect, reintroduced by its own fix.
        //
        // Same "unverifiable means do nothing" call this service makes for a null active window and
        // an unresolved launcher set, with the same failure direction: miss a revoke rather than
        // interrupt someone mid-use.
        entryPoint.passthroughManager().onObservationResumed()
        // The launch guard's claim about what is in front was made BEFORE a gap we did not observe,
        // so it is not a claim any more. Dropping it is not the same call as the sitting's above:
        // "no evidence" here means the gate never suppresses, which is the fail-toward-enforcement
        // direction, whereas dropping the sitting would revoke a grant and re-block someone who
        // never left. Same gap, opposite safe answers.
        entryPoint.blockLaunchGuard().reset()
        entryPoint.passthroughManager().setSittingReaction(::onSittingEvent)
        entryPoint.passthroughManager().setHandBackReaction(::handBackToCompletedApp)

        entryPoint.counterOverlayManager().setServiceContext(this)
        entryPoint.timeRemainingOverlayManager().setServiceContext(this)
        entryPoint.tabCoverOverlayManager().setServiceContext(this)
        floatingCover.setServiceContext(this)

        val passthrough = entryPoint.passthroughManager()
        passthroughManagerInstance = passthrough

        timeRemainingHandler = TimeRemainingHandler(
            timeRemainingOverlayManager = entryPoint.timeRemainingOverlayManager(),
            // The limit that applies to what is on screen (#190): a limit on Reels counts and
            // enforces only on Reels, a browser's only on its websites.
            budgets = { dailyBudgetOnScreen(it) },
            preferences = entryPoint.nudgePreferences(),
            counterCache = counterCache,
            logger = entryPoint.nudgeLogger(),
            serviceScope = serviceScope,
            // THE CLOCK REPORTS, IT DOES NOT DECIDE (v1.18.4).
            //
            // This used to own a Context and start `BlockOverlayActivity` itself, then (still
            // wrongly) build its own launch inside this service: either way it was a SECOND
            // implementation of "block this app", which is why it wrote no `UsageEvent` for two
            // versions while the rule path did (`docs/BACKLOG.md`). It now hands the fact back to
            // [enforceExhaustedBudget], which re-derives the decision from the rules and goes
            // through [handleDecision] like every other block -- one launch gate, one arrival
            // invariant, one row.
            onTimeLimitExceeded = { limitedPackage, dailyLimitMinutes ->
                // Logged unconditionally and BEFORE the re-evaluation can decline. This is the only
                // enforcement in the app with no user action behind it, so "the budget ran out and
                // the rules no longer agree" and "the budget never ran out" have to be
                // distinguishable in logcat -- the ambiguity that cost this repo a release cycle
                // twice. It is also the device gate's oracle for the mid-session case, and
                // deliberately NOT the engine's `reason=time_budget_exceeded` wording: the two are
                // different TRIGGERS for the same decision (a foreground event vs a clock tick) and
                // a shared substring would make a grep for either match both.
                log.i(
                    "block package=$limitedPackage reason=daily_limit_reached " +
                        "limitMinutes=$dailyLimitMinutes source=foreground_clock"
                )
                serviceScope.launch { enforceExhaustedBudget(limitedPackage) }
                Unit
            }
        )

        // ONE kick path, shared by both auto-kick triggers (interaction count and session time).
        autoKickExecutor = AutoKickExecutor(
            interactionTracker = entryPoint.interactionTracker(),
            counterOverlayManager = entryPoint.counterOverlayManager(),
            counterCache = counterCache,
            logger = entryPoint.nudgeLogger(),
            // A kick is a wall too. A web kick is keyed by `web:<domain>`, not a package, so it is
            // reported as the browser the user was actually in, plus the site that was kicked.
            onKicked = { key -> bounceCheckIn.onKicked(key, webSessionUsageProvider.browserPackage) },
            // Prefer the accessibility global action, exactly as EmergencyPassManager does: a HOME
            // intent is not always honoured from inside another app's task, and a kick that leaves
            // the user sitting in the app they were meant to be removed from is a silent failure.
            goHome = {
                if (!requestGoHome()) {
                    startActivity(
                        Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                    )
                }
            }
        )

        autoKickTimeHandler = AutoKickTimeHandler(
            counterCache = counterCache,
            interactionTracker = entryPoint.interactionTracker(),
            usageProvider = entryPoint.usageRepository(),
            logger = entryPoint.nudgeLogger()
        )

        // Both clocks are ForegroundClock instances so a throwing tick cannot silently end either
        // one, and so logcat says when each started, stopped, or died and why.
        foregroundClock = ForegroundClock(
            scope = serviceScope,
            tickIntervalMs = FOREGROUND_TICK_MS,
            logger = entryPoint.nudgeLogger(),
            label = "app"
        )
        webClock = ForegroundClock(
            scope = serviceScope,
            tickIntervalMs = FOREGROUND_TICK_MS,
            logger = entryPoint.nudgeLogger(),
            label = "web"
        )

        // The same time-based auto-kick, for websites. Only the clock differs: a `web:` key has no
        // UsageStatsManager stream of its own, so it reads the browser's.
        webSessionUsageProvider = WebSessionUsageProvider(entryPoint.usageRepository())
        autoKickWebTimeHandler = AutoKickTimeHandler(
            counterCache = counterCache,
            interactionTracker = entryPoint.interactionTracker(),
            usageProvider = webSessionUsageProvider,
            logger = entryPoint.nudgeLogger()
        )

        interactionHandler = InteractionHandler(
            interactionTracker = entryPoint.interactionTracker(),
            counterOverlayManager = entryPoint.counterOverlayManager(),
            inAppDetector = entryPoint.inAppDetector(),
            timeRemainingHandler = timeRemainingHandler,
            counterCache = counterCache,
            logger = entryPoint.nudgeLogger(),
            autoKickExecutor = autoKickExecutor
        )

        log.i("accessibility service connected")

        // Track the active keyboard so its window events are recognised as transient (issue #5),
        // and keep it fresh if the user switches keyboards.
        refreshCurrentImePackage()

        // Which packages are the home screen — needed to tell "the user went home" (clears
        // passthrough) apart from the rest of SYSTEM_PACKAGES (transient, must not clear).
        refreshLauncherPackagesIfStale(System.currentTimeMillis())
        try {
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD),
                false,
                imeSettingObserver
            )
            // The ENABLED list too (issue #76): every enabled keyboard is transient, not only the
            // default. One observer for both; `unregisterContentObserver` drops both registrations.
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS),
                false,
                imeSettingObserver
            )
        } catch (e: Exception) {
            log.w("failed to observe default IME setting", e)
        }

        // Backlog F5: a completed delay must not survive a locked phone. Registered here rather
        // than in the manifest because ACTION_SCREEN_OFF is a protected broadcast the system only
        // delivers to runtime-registered receivers.
        try {
            registerReceiver(screenOffReceiver, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF))
        } catch (e: Exception) {
            // A failed registration degrades to the OLD behaviour (a grant survives screen-off) —
            // never to a false revoke. Same failure direction as an unresolvable launcher set.
            log.w("failed to register screen-off receiver", e)
        }
        try {
            registerReceiver(shutdownReceiver, android.content.IntentFilter(Intent.ACTION_SHUTDOWN))
        } catch (e: Exception) {
            // Degrades to the screen-off checkpoint alone: a timer that runs longer, never shorter.
            log.w("failed to register shutdown receiver", e)
        }
        try {
            registerReceiver(
                unlockReceiver,
                android.content.IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
            )
        } catch (e: Exception) {
            log.w("failed to register unlock receiver", e)
        }
        try {
            registerReceiver(
                timeChangeReceiver,
                android.content.IntentFilter().apply {
                    addAction(Intent.ACTION_TIME_CHANGED)
                    addAction(Intent.ACTION_TIMEZONE_CHANGED)
                    addAction(Intent.ACTION_DATE_CHANGED)
                }
            )
        } catch (e: Exception) {
            // Degrades to re-arming at the next rule change, screen-on or boundary, never to a block.
            log.w("failed to register time change receiver", e)
        }
        try {
            (getSystemService(android.content.Context.CAMERA_SERVICE) as
                android.hardware.camera2.CameraManager).registerAvailabilityCallback(
                cameraAvailabilityCallback,
                Handler(Looper.getMainLooper())
            )
        } catch (e: Exception) {
            log.w("failed to register camera availability callback", e)
        }

        // The first-unlock stamp can move AFTER the app in front was already decided: the app opened
        // straight after an unlock can be evaluated before the DataStore write returns, and after a
        // reboot the fallback writes on the same event that evaluates. When the stamp the evaluator
        // reads changes, look at the front again (review, 2026-11-05). About once a day, so the hot
        // path is untouched.
        serviceScope.launch {
            var previous = firstUnlockState.firstUnlockAt()
            firstUnlockState.stamp.collect { stamp ->
                if (FirstUnlockWindow.stampChanged(previous, stamp)) {
                    previous = stamp
                    withContext(Dispatchers.Main) {
                        reevaluateForegroundForFirstUnlock()
                        // A first-unlock window's END moved with its anchor (#170).
                        boundaryWatch.rearm("first_unlock")
                    }
                }
            }
        }

        // Keep Strict Mode state cached so the hot accessibility-event path can read it without
        // blocking on DataStore.
        serviceScope.launch {
            entryPoint.nudgePreferences().isStrictModeEnabled.collect { strictModeEnabledCached = it }
        }
        serviceScope.launch {
            entryPoint.nudgePreferences().strictModeChallengeLength.collect {
                strictModeChallengeLengthCached = it
            }
        }

        // Cache the global master toggle so the hot path can gate all enforcement synchronously.
        // On a true→false transition, neutralize any live enforcement state immediately (toggle off
        // = behave as if uninstalled).
        serviceScope.launch {
            entryPoint.nudgePreferences().isGlobalEnabled.collect { enabled ->
                val wasEnabled = globalEnabledCached
                globalEnabledCached = enabled
                if (wasEnabled && !enabled) onGlobalDisabled()
                // Nudge off means no boundary timer at all; on, it arms from the rules (#169).
                withContext(Dispatchers.Main) {
                    if (enabled) boundaryWatch.rearm("global_on") else boundaryWatch.cancel()
                }
            }
        }

        // The monitor service's existence must track whether monitoring should run, not whether
        // the phone has rebooted since install. It is also what tells the user when the OS has
        // stopped THIS service, so it has to be running whenever Nudge is on and set up.
        // shouldMonitor, not isGlobalEnabled: this service binds the moment onboarding gets the
        // accessibility grant, and starting the monitor then (toggle on by default) put a "Nudge is
        // active" notification up mid-onboarding that MainActivity, which gates on onboarding,
        // stopped again. One answer for every caller: NudgePreferences.shouldMonitor.
        serviceScope.launch {
            entryPoint.nudgePreferences().shouldMonitor.collect { shouldMonitor ->
                NudgeMonitorService.sync(applicationContext, shouldMonitor)
            }
        }

        // The bounce check-in's switch, cached so the event path never reads DataStore.
        serviceScope.launch {
            entryPoint.nudgePreferences().bounceCheckInEnabled.collect { enabled ->
                bounceCheckIn.setEnabled(enabled)
                log.i("bounce check-in enabled=$enabled")
            }
        }

        // The phone nudge's settings, cached for the same reason. The session itself is in memory
        // and starts at the next unlock.
        serviceScope.launch {
            combine(
                entryPoint.nudgePreferences().isGlobalEnabled,
                entryPoint.nudgePreferences().phoneNudgeEnabled,
                entryPoint.nudgePreferences().phoneNudgeThresholdMinutes,
                entryPoint.nudgePreferences().phoneNudgePauseSeconds
            ) { global, enabled, threshold, pause ->
                PhoneNudge.Config(
                    // Nudge off means the whole feature is off, not just the block paths (#136).
                    enabled = global && enabled,
                    thresholdMinutes = threshold,
                    firstPauseSeconds = pause
                )
            }.collect { config ->
                phoneNudgeEnabledCached = config.enabled
                phoneNudge.setConfig(config)
                log.i(
                    "phone nudge enabled=${config.enabled} threshold=${config.thresholdMinutes} " +
                        "pause=${config.firstPauseSeconds}"
                )
            }
        }

        // The boundary timer follows the rules (#169): every snapshot (an edit, an import, a group
        // change, the cold-start read) re-arms it to the earliest boundary of the rules as they are
        // now. Main, because the timer and the re-check it posts are main-thread only.
        serviceScope.launch {
            entryPoint.ruleSnapshotSource().snapshot.collect { snapshot ->
                if (snapshot != null) withContext(Dispatchers.Main) { boundaryWatch.rearm("rules") }
            }
        }

        // Nuke Mode, cached for the hot path. On Nuke turning ON (or apps being ADDED while it is
        // on), the app in front is re-evaluated at once: a passthrough grant, a daily 2-minute pass
        // or a cooldown that was open when Nuke started must not keep a nuked app on screen until
        // the user happens to generate another window event. See docs/architecture/nuke-mode.md.
        serviceScope.launch {
            entryPoint.nudgePreferences().nukeState.collect { state ->
                val enforced = if (state.active) {
                    NukePolicy.enforceable(state.packages, entryPoint.essentialApps().packages())
                } else {
                    emptySet()
                }
                val newlyNuked = enforced - nukedPackagesCached
                nukedPackagesCached = enforced
                nukeActiveCached = state.active
                log.i(
                    "nuke state active=${state.active} enforced=${enforced.size} " +
                        "newlyNuked=${newlyNuked.size}"
                )
                if (newlyNuked.isNotEmpty()) {
                    withContext(Dispatchers.Main) { reevaluateForegroundForNuke(newlyNuked) }
                }
            }
        }

        // Issue #19: which apps we have already explained the picture-in-picture escape for. Cached
        // off-main so the check is synchronous on the event path.
        serviceScope.launch {
            entryPoint.nudgePreferences().pipEscapePromptedPackages.collect { raw ->
                pipEscapePromptedCached = PipEscapeLedger.parse(raw)
            }
        }

        serviceScope.launch {
            counterCache.forceRefresh { loadCounterCacheEntries() }
            log.d("counter cache eagerly populated packages=${counterCache.snapshot().size}")
            // AND RESTART THE CLOCK FOR WHATEVER THE USER IS ALREADY SITTING IN.
            //
            // A rebind destroys this service instance, which cancels `serviceScope` and with it the
            // foreground clock. The clock is only ever started from `evaluateForegroundPackage`,
            // i.e. from a window EVENT — and somebody sitting still generates none. So without this,
            // every rebind silently ends the clock for the rest of that sitting: the time-based
            // auto-kick stops, the time-remaining overlay freezes, and (since v1.18.4) a daily limit
            // stops being enforced mid-session. Nothing is visibly broken and nothing is logged; the
            // user simply stops being stopped.
            //
            // Measured on the bench, and NOT a contrived case -- one `uiautomator dump` from the QA
            // harness was enough:
            //   15:17:45.634  app clock stopped key=…calculator reason=service_destroyed
            //   15:17:46.806  accessibility service connected
            //   (no clock again, for the remaining 100 seconds of the sitting)
            // `docs/architecture/service-lifecycle-and-watchdog.md` records this device rebinding
            // under memory pressure on its own, so the field version needs no harness at all.
            //
            // The CLOCK only, deliberately -- not a full re-evaluation. A rebind is not evidence the
            // user did anything (`PassthroughManager.onObservationResumed` makes the same call for
            // the same reason), so this restores observation and lets the ordinary tick decide,
            // gated and counted like any other block, rather than re-blocking on reconnect.
            withContext(Dispatchers.Main) { restartForegroundClockAfterRebind() }
        }
    }

    /**
     * Restart the foreground-time clock for the app that is in front RIGHT NOW, after a rebind.
     *
     * Reads the live window rather than any remembered state, because there is none: a rebind builds
     * a NEW service instance, so `lastPackage` is null and the event that would have set it happened
     * to a service that no longer exists.
     *
     * Silent and harmless when there is nothing to do -- no active window, our own UI in front, or a
     * package nothing clock-driven is configured for. [updateForegroundTimeTicker] makes that last
     * call itself.
     */
    private fun restartForegroundClockAfterRebind() {
        val front = try {
            rootInActiveWindow?.packageName?.toString()
        } catch (e: Exception) {
            log.w("could not read the active window after rebind", e)
            null
        }
        if (front.isNullOrBlank() || front == packageName) return
        if (counterCache.getEntry(front)?.needsForegroundTimeTick != true) return
        log.i("foreground clock restarted after rebind package=$front")
        updateForegroundTimeTicker(front)
    }

    /**
     * Nuke just started covering [newlyNuked]: if one of them is the app in front RIGHT NOW, block it
     * now rather than on the user's next window event.
     *
     * Reads the live active window (like [restartForegroundClockAfterRebind]), and does nothing when
     * that is unreadable, Nudge itself (the usual case: the user armed Nuke from inside Nudge), or not
     * a newly nuked app. The debounce is spent so the evaluation below is not swallowed as a repeat
     * of one that happened a moment ago under a grant. It then goes through [evaluateForegroundPackage]
     * like any other arrival -- the launch gate, the arrival invariant and the row are all the
     * ordinary ones.
     */
    /**
     * The first-unlock stamp moved after the app in front was decided, so that decision used the old
     * anchor. Same shape as [reevaluateForegroundForNuke]: the active window, the debounce spent, and
     * the ordinary evaluation on Main so the launch gate and the row are the usual ones.
     */
    private fun reevaluateForegroundForFirstUnlock() {
        if (!globalEnabledCached) return
        val front = activeWindowPackageOrNull() ?: return
        if (front == packageName) return
        log.i("first-unlock stamp moved, re-evaluating package=$front")
        lastEvalTime = 0L
        evaluateForegroundPackage(front)
    }

    private fun reevaluateForegroundForNuke(newlyNuked: Set<String>) {
        if (!globalEnabledCached) return
        val front = activeWindowPackageOrNull() ?: return
        if (front == packageName || front !in newlyNuked) return
        log.i("nuke started over the app in front package=$front")
        lastEvalTime = 0L
        evaluateForegroundPackage(front)
    }

    /**
     * A schedule boundary was crossed (#169): a window started or ended, or a daily limit's day
     * rolled over, while the user sat in an app that produces no window event of its own. Same shape
     * as [reevaluateForegroundForNuke], and on purpose: the debounce is spent and the arrival goes
     * through [evaluateForegroundPackage] like any other, so the launch gate, the row and EVERY
     * grant are the ordinary ones. A pass earned before the boundary (a completed delay, the daily
     * 2-minute pass, a cooldown) is honoured by `grantLetsThrough` there, exactly as on a window
     * event: a schedule starting ends a sitting that holds no grant, and never takes one away
     * (groups spec 534-537). Gated by [ScheduleBoundaryWatch.recheckTarget]: a block screen that is
     * up owns its own end (`BlockOverlayActivity.scheduleBlockEnd`).
     */
    private fun recheckForegroundAtBoundary() {
        val front = ScheduleBoundaryWatch.recheckTarget(
            globalEnabled = globalEnabledCached,
            overlayActive = isOverlayActive,
            frontPackage = activeWindowPackageOrNull(),
            ownPackage = packageName
        ) ?: return
        log.i("schedule boundary re-check package=$front")
        lastEvalTime = 0L
        evaluateForegroundPackage(front)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // `TYPE_WINDOWS_CHANGED` is raised by the platform itself and usually carries NO package,
        // so the line below drops it, and with it the only notice that a floating window closed or
        // moved (issue #71). The window list is the one thing it is evidence about, so read it
        // first. Not a return, and nothing is classified from it: there is no package to classify.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED && event.packageName == null) {
            refreshWindowState(force = false)
        }
        val packageName = event.packageName?.toString() ?: return

        // ONE conversion, at the top, into pure data. Everything below reads the record rather than
        // the framework object, which is what lets a captured device session replay through the same
        // classifier and the same sitting model in a JVM test.
        val record = eventRecordFactory.toRecord(event) ?: return

        // The trace is FIRST, ahead of every gate below, on purpose: the events this method drops
        // (picture-in-picture, our own package, transient windows, system surfaces) are precisely
        // the ones a report like #5 / #7 / #28 turns out to be about, and a capture that could not
        // see them would be a capture of our assumptions rather than of the device.
        eventTrace.record(record)

        // Issue #19: the picture-in-picture explainer is a Nudge screen standing IN FOR the block
        // overlay — the block has not been abandoned, it has been superseded by the screen telling
        // the user why it failed. Re-evaluating behind it would relaunch the block overlay on top of
        // the explainer and log a second `wasBlocked` event for a block the user never re-triggered.
        // It is a short-lived modal the user dismisses in a tap, so swallowing events while it is up
        // costs nothing.
        if (PipEscapeActivity.isActive) return

        // Issue #19, and the root cause of the v1.12.0 field failure. A picture-in-picture window
        // fires accessibility events carrying its app's package, but that app is NOT in front — the
        // user is somewhere else entirely. Every evaluation path below is built on "an event
        // carrying package P means P is the foreground app", so a PiP bubble walks straight into
        // them: YouTube was re-blocked nine times in five minutes and the all-time Blocked count
        // rose by eleven during ONE incident, while the tester was navigating inside Nudge itself.
        //
        // The first attempt at this fix only guarded the branch where a block overlay was live, so
        // it missed the common case entirely — the overlay dismisses (markOverlayInactive) and the
        // orphaned bubble keeps firing events with no block in sight.
        //
        // So the gate is general and sits ahead of everything: a package present only as a PiP
        // window is not the foreground app, and its events drive nothing — no evaluation, no block,
        // no UsageEvent, no overlay bypass, no interaction counting.
        //
        // The same read now feeds the classifier's window evidence (issues #76, #71), which is why
        // a `TYPE_WINDOW_STATE_CHANGED` always re-reads: the platform recomputes the list right
        // before dispatching one, so only a fresh read shows the window this event is about.
        if (record.type.isWindowChange) {
            refreshWindowState(force = record.type == A11yEventType.WINDOW_STATE_CHANGED)
        }

        // CLASSIFY ONCE, AND APPLY THE SITTING ONCE, AHEAD OF EVERY EARLY RETURN BELOW.
        //
        // This ordering is the fix for issue #28 and the guard against the next bug of its family.
        // Every defect this file has shipped -- #5 (a keyboard cleared the passthrough), the Home
        // path (a launcher event returned before the clear), #7 (a re-entry returned before
        // evaluation), #19 (a gate added below a path that needed it), #28 (a picker cleared the
        // passthrough) -- was a branch that returned before something that had to happen. Deriving
        // "what is on screen" separately inside six branches is what made that possible.
        //
        // Now there is exactly one classification and exactly one sitting update, both above every
        // `return` in this method, and `SittingTracker` makes every signal except an app window and
        // Home structurally incapable of ending a sitting. A future early return therefore cannot
        // re-create this bug class: there is nothing left below it to skip.
        // Pinned at source level by `EventDispatchOrderContractTest`.
        if (record.type == A11yEventType.WINDOW_STATE_CHANGED) {
            refreshLauncherPackagesIfStale(System.currentTimeMillis())
        }
        val signal = eventClassifier.classify(
            record = record,
            currentImePackage = currentImePackage,
            launcherPackages = launcherPackagesCached,
            pipOnlyPackages = pipOnlyPackagesCached
        )
        applyForegroundSignal(signal)

        if (signal is ForegroundSignal.PipOnly) {
            return
        }

        // One of OUR OWN awareness overlays (the interaction counter, the time-remaining pill)
        // firing a window or content event. It is drawn OVER the app the user is still sitting in,
        // so it says nothing about what is in front and must drive nothing at all — exactly like
        // a keyboard or a toast, and unlike every other Nudge window.
        //
        // The foreground claim is where this bit (issue #41): `applyForegroundSignal` above has
        // already run, and `BlockLaunchGate.foregroundAfter` leaves the foreground alone for this
        // signal where it would have moved it to Nudge for `OwnUi`. Once it had moved, nothing
        // moved it back while the user sat still in the blocked app, so every 30-second daily-limit
        // tick was refused with DROP_FOREGROUND_MOVED and someone past their limit went unblocked.
        if (signal is ForegroundSignal.AwarenessOverlay) {
            return
        }

        if (isOverlayActive) {
            // If a real app has come to the foreground, the overlay is no longer covering it — the
            // user tabbed out and back into the blocked app, orphaning the overlay in its own task.
            // Clear the stale flag and fall through to normal evaluation so the block re-asserts.
            // (Same-package trailing events within DEBOUNCE_MS are still absorbed downstream, so a
            // genuinely-live overlay doesn't re-fire.) Everything else — the overlay's own window,
            // system windows, content-change churn under a live overlay — is swallowed as before.
            // ...but only once the overlay is genuinely ON SCREEN. Between `startActivity` and the
            // overlay's own `onResume` the blocked app is still starting up underneath and keeps
            // firing window events of its own; reading one of those as a bypass re-evaluated the
            // app and launched a SECOND overlay, writing a second `wasBlocked` row for one entry.
            // Device QA measured `wasBlocked` +25 across 10 launches. See
            // [BlockLaunchGate.isGenuineBypass] for the captured timings.
            //
            // ...and never for a FLOATING window (issue #71). A freeform window is stacked above
            // the overlay, so a touch on it is not the user getting past anything; reading it as a
            // bypass relaunched the overlay underneath the window on every touch, forever. It falls
            // through to evaluation instead WITHOUT dropping the overlay, so a blocked floating app
            // reaches `launchBlockOverlay`, which covers its window rather than relaunching.
            //
            // ...and only a window that has SETTLED as floating (#119). A fullscreen app animating
            // back in over the overlay is floating-sized for a few frames; reading that as "not a
            // bypass" would leave the user in the app with the overlay gone and the flag still up.
            val floating = signal is ForegroundSignal.AppWindow &&
                floatingVerdictFor(signal.packageName) is FloatingVerdict.Settled
            if (entryPoint.blockLaunchGuard().isGenuineBypass(record.type, signal, floating)) {
                markOverlayInactive()
                log.i(
                    "block overlay bypassed by foreground switch, re-evaluating package=$packageName"
                )
            } else if (floating && record.type == A11yEventType.WINDOW_STATE_CHANGED) {
                log.i(
                    "floating window over a live block overlay, not a bypass package=$packageName"
                )
            } else {
                clearOverlays(applicationContext.packageName, "block_overlay_active")
                return
            }
        }

        if (signal is ForegroundSignal.OwnUi) {
            // ANY window of ours coming forward hides the awareness overlays: the user is looking
            // at Nudge, not at the app they were counting interactions in. Live again as of issue
            // #33 — this predicate compared the class name against the applicationId, which is
            // never its prefix, so for months this line ran and did nothing. The awareness
            // overlays' OWN windows cannot reach it: they classify as `AwarenessOverlay` and
            // returned above, so a pill can no longer order itself hidden.
            if (isOwnAppWindowEvent(event)) {
                clearOverlays(packageName, "own_app_window")
            }
            // Nudge's MAIN app window really is the user somewhere else, so it ends the arrival and
            // the next block for whatever they were in is a fresh confrontation that owes a row
            // (issue #36). Reported from here rather than read off the signal because the
            // classifier calls our block OVERLAY `OwnUi` too -- and the overlay is on screen for
            // every confrontation by construction, so letting it end an arrival would re-open the
            // arrival it belongs to. See [isOwnMainAppWindowEvent] for why this asks by exact
            // class instead of reusing the predicate on the line above.
            if (BlockLaunchGate.isOwnMainAppWindow(record.type, record.className)) {
                entryPoint.blockLaunchGuard().onDeparture("own_app_window")
            }
            return
        }

        // Transient, non-application windows (any soft keyboard, or the `android` framework package
        // that hosts the paste/long-press popups + toasts) must NOT be treated as an app switch.
        // Doing so cleared post-delay passthrough and re-triggered the block on return (issue #5).
        // Ignore the event entirely: don't clear overlays, don't clear passthrough, don't move
        // lastPackage — the real app underneath hasn't changed.
        if (signal is ForegroundSignal.Transient) {
            log.d("ignoring transient non-app window package=$packageName")
            return
        }

        // Strict Mode Phase 2: guard the OS escape routes (Settings → Accessibility toggle,
        // App Info → Force stop / Uninstall) BEFORE the system-surface early-return swallows
        // settings events. Only inspects window content on settings packages and only on window
        // change events; cheap pure checks gate the (more expensive) node-tree read.
        // DELIBERATELY still a package-set membership test, and not the classifier's business.
        // The classifier answers "is this the app the user is in"; this asks "is this one of the OS
        // surfaces from which Nudge can be switched off", which is a different question with a
        // different failure direction -- missing an OEM security-centre package costs a commitment
        // lock, not a spurious re-block. Widening the classifier to carry it would put an
        // enforcement concern inside the thing that decides what is on screen.
        if (packageName in StrictModeEscapeGuard.SETTINGS_PACKAGES && record.type.isWindowChange) {
            maybeGuardSettingsEscape(packageName)
            // fall through to the system-surface handling below (clears any stale counter overlays)
        }

        if (signal is ForegroundSignal.Home || signal is ForegroundSignal.SystemSurface) {
            // Going HOME is the user genuinely leaving the app — and it is the exit path this
            // early-return used to swallow, so a completed delay never re-armed for it. The GRANT
            // itself was already revoked above, by the one sitting update: `ForegroundSignal.Home`
            // is one of only two signals that can end a sitting, so there is no second piece of
            // state to remember to clear here. Every other system surface (shade, permission
            // dialog, installer, the Pixel's volume panel) is transient and ends nothing.
            val home = signal is ForegroundSignal.Home
            if (home) onWentHome(packageName)
            // ...and the SAME distinction governs the foreground-time clock. Stopping it for every
            // system surface meant a heads-up notification, a shade pull or a permission dialog
            // silently ended the clock mid-session, and nothing restarted it until the next
            // foreground RE-EVALUATION — which for a browser never arrives from content changes at
            // all. That is how a configured time-based auto-kick could sit minutes past its
            // threshold and never fire, with an empty logcat.
            clearOverlays(packageName, "system_package", stopClocks = home)
            return
        }

        // Global master-toggle gate (Bug 3): when Nudge is disabled, do NO enforcement of any kind —
        // no rule evaluation, no auto-kick cooldown overlay, no auto-kick, no counter/time-remaining
        // overlays, no web-domain/content-filter blocking, no in-app feature detection. This runs on
        // the cached flag so it is synchronous and correct on the hot path (the async globalEnabled
        // reads deeper in the pipeline were bypassed by the cooldown block that fired before them).
        // The Strict Mode escape guard above is intentionally independent — it is a commitment lock,
        // not app-blocking enforcement.
        if (!globalEnabledCached) {
            hideAllOverlays()
            resetHostAppActuation("globally_disabled")
            return
        }

        refreshCounterCacheIfNeeded()

        // Exhaustive over the event types this service is registered for. `OTHER` is listed rather
        // than swept into an `else` so that registering for a new type in
        // `accessibility_service_config.xml` forces a decision here instead of silently doing
        // nothing — which is how an event type can be "handled" for a year without being handled.
        when (record.type) {
            A11yEventType.WINDOW_STATE_CHANGED,
            A11yEventType.WINDOWS_CHANGED -> {
                // A window-typed event the classifier says claims nothing about the foreground: an
                // accessibility-pane change (`AccessibilityEventRecord.isPaneChange`). It is not an
                // arrival, so it is not evaluated as one. Evaluating it anyway is how YouTube's
                // player pane, torn down just after the user pressed Home, put a Delay overlay on
                // the launcher. Read off the SIGNAL rather than re-tested here, so "what is on
                // screen" keeps one answer.
                if (signal is ForegroundSignal.NotForeground) return
                // THE SETTLE THAT FINISHES A BLOCK WE RACED OURSELVES OUT OF (issue #58).
                //
                // A launch refused with DROP_FOREGROUND_MOVED because the evaluation finished a
                // few milliseconds after the foreground twitched leaves the user unblocked and
                // nothing behind to notice: `evaluateForegroundPackage` below finds `lastPackage`
                // already equal to this package -- the dropped evaluation set it -- and returns on
                // the same-package debounce. So the block is simply gone.
                //
                // The deferral is redeemed by the event the race was about, the target genuinely
                // in front again, and all it does is spend the debounce so the question is ASKED
                // once more. It never replays the dropped decision: by now that decision is as old
                // as issue #50's stale overlay.
                if (entryPoint.blockLaunchGuard().redeemDeferredLaunch(record.type, signal)) {
                    log.i(
                        "re-evaluating a dropped block target=$packageName reason=foreground_settled"
                    )
                    lastEvalTime = 0L
                }
                evaluateForegroundPackage(packageName)
            }

            A11yEventType.WINDOW_CONTENT_CHANGED -> handleWindowContentChanged(record)

            A11yEventType.VIEW_CLICKED,
            A11yEventType.VIEW_SCROLLED -> {
                // A click we performed ourselves (the Following steer) is reported by the platform
                // exactly like a finger. Counting it would inflate the number this overlay exists to
                // make honest -- issue #28's mistake from the other direction, with the blocker as
                // the phantom user. Scrolls are never ours, so only clicks consult the window.
                val ours = record.type == A11yEventType.VIEW_CLICKED &&
                    syntheticClicks.shouldSuppress(android.os.SystemClock.elapsedRealtime())
                if (ours) {
                    log.d("interaction ignored reason=our_own_click")
                } else {
                    // THE SITTING FIRST, exactly as every other path into this service does it.
                    // A touch inside the app the user is sitting in is the one piece of evidence
                    // the sitting model had no way to hear: `EventClassifier` calls a click or a
                    // scroll `NotForeground`, so before issue #64 an away clock armed by a Custom
                    // Tab or a share sheet could only be cancelled by an in-app NAVIGATION, and a
                    // user who just kept scrolling paid their whole hold again minutes later.
                    // Counting these events as "what the user did in app X" while telling the
                    // sitting they had left it was one question with two answers.
                    entryPoint.passthroughManager().onInteraction(packageName, sittingClock())
                    interactionHandler.handleInteraction(record) {
                        eventRecordFactory.readSourceViewId(event)
                    }
                }
            }

            A11yEventType.OTHER -> Unit
        }
    }

    /**
     * Feed the ONE classification to everything that consumes it, once per event, above every early
     * return.
     *
     * There are exactly four consumers and they must never disagree:
     *
     *  - [PassthroughManager] owns *is the user still in a sitting with app X* (issue #28).
     *    Everything it does is inside that class deliberately: the grant and the sitting that owns
     *    it cannot be updated out of step, because there is one call that does both. What is left
     *    here is the *reaction*, the log, the counter's per-source state, and the web clock.
     *  - [BlockLaunchGuard] owns *what is in front right now, and is a departure in flight*
     *    (issues #31 and #26). It is fed here, from the same signal, rather than at the branches
     *    that happen to care: a branch-local update is precisely the shape that produced #5, #7,
     *    #19 and #28, each of which was a path that returned before something that had to happen.
     *  - [TabCoverOverlayManager] owns *is the cover over the Reels tab still over the app it was
     *    drawn for*. It is here for the same reason and not in the six branches that each mean "the
     *    user is somewhere else": a cover left behind is a black rectangle floating over the
     *    launcher, and there is no branch you can add one hide to that covers all of them. It
     *    delegates the whole decision to `TabCoverPresence`, which is exhaustive over
     *    [ForegroundSignal] with no `else`, so a signal added later cannot be forgotten here.
     *  - [BounceCheckIn] owns *which apps did the user open since they last hit a wall* (the
     *    "Bro. wtf." check-in, docs/architecture/bounce-check-in.md). A pure observer: it changes
     *    nothing about enforcement, and it is exhaustive over [ForegroundSignal] too.
     *
     * This method used to be called `applySitting`, which was accurate when the sitting was the only
     * consumer. A name that describes one of two consumers is how the next person adds the third
     * one somewhere else -- and the third one did arrive, right here.
     */
    private fun applyForegroundSignal(signal: ForegroundSignal) {
        // The fallback half of the first-unlock anchor: observe it before anything can return
        // early. It writes only when `shouldStamp` says the anchor is missing or stale; the
        // decision path below is untouched.
        if (signal is ForegroundSignal.AppWindow) logFirstUnlockFallback(signal.packageName)
        entryPoint.blockLaunchGuard().onForegroundSignal(signal)
        entryPoint.passthroughManager().onForegroundSignal(signal, sittingClock())
        entryPoint.tabCoverOverlayManager().onForegroundSignal(signal)
        // The fourth consumer: "which apps did the user open" for the bounce check-in. Here for the
        // same reason as the other three, so no early return below can starve it. A no-op unless
        // the feature is on AND a wall has armed a streak.
        bounceCheckIn.onForegroundSignal(signal)

        // The phone nudge's session normally starts on unlock, but a device with no keyguard never
        // sends ACTION_USER_PRESENT, and a dead process misses the broadcast. The first real app
        // window is the same evidence one step later. Only when there is no session yet, so the
        // keyguard binder call stays off the per-event path (#136 review).
        if (phoneNudgeEnabledCached &&
            signal is ForegroundSignal.AppWindow &&
            !phoneNudge.isActive &&
            isPastKeyguardNow()
        ) {
            phoneNudge.onUnlocked()
        }
    }

    /** True while the lock screen is up. A locked screen is not "using the phone" (#123). */
    private fun isKeyguardLockedNow(): Boolean =
        (getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager)
            .isKeyguardLocked

    /**
     * The ONE "past the keyguard" question for the app-window fallbacks (review, 2026-11-05):
     * #136's phone-nudge fallback and 5b's first-unlock fallback now ask the same predicate.
     * `isKeyguardLocked` rather than `isDeviceLocked`, which is false on swipe-only phones while the
     * lock screen is up, and the screen must be interactive. `SCREEN_ON` keeps its own check, since
     * a screen-on with the keyguard up is not an unlock either way.
     */
    private fun isPastKeyguardNow(): Boolean {
        val keyguard = getSystemService(android.app.KeyguardManager::class.java) ?: return false
        val power = getSystemService(android.os.PowerManager::class.java)
        return FirstUnlockWindow.isPastKeyguard(keyguard.isKeyguardLocked, power?.isInteractive)
    }

    /**
     * The clock the sitting's return window is measured on.
     *
     * `SystemClock.elapsedRealtime()` rather than wall time: the window decides whether a grant
     * survives, and an epoch clock can jump. An NTP correction or a manual time change mid-sub-flow
     * would revoke a pass the user earned thirty seconds ago, or extend one indefinitely by moving
     * the clock backwards -- and the second of those is a bypass anyone could trigger from the
     * Settings app. Monotonic since boot, unaffected by both, and it counts while the device sleeps,
     * which is what "how long have they been away" means.
     */
    private fun sittingClock(): Long = android.os.SystemClock.elapsedRealtime()

    /**
     * React to every sitting transition, wherever it came from.
     *
     * Registered on `PassthroughManager` rather than called after each mutation, because a grant is
     * earned in `BlockOverlayActivity` and used to move the sitting with nobody listening.
     */
    private fun onSittingEvent(event: SittingEvent) {
        // Exhaustive rather than an `is Unchanged` guard, so a new SittingEvent variant forces a
        // decision here instead of silently inheriting "log nothing".
        when (event) {
            is SittingEvent.Unchanged -> return
            is SittingEvent.Ended -> Unit
            is SittingEvent.Started ->
                log.i("sitting started package=${event.packageName}")
        }
        // ONE unwrapping of "which sitting ended in this event", shared with `PassthroughManager`'s
        // revocation — a departure reaches us as an outright `Ended` (Home) or as a `Started`
        // carrying the sitting it replaced (a return past the window), and every consumer that
        // unwrapped that itself was one more place the answer could drift.
        event.endedSitting?.let(::onSittingEnded)
        // A new sitting means a new screen: scroll sources from the old one must not be able to
        // count, or to hold the primary-source election, in the new one.
        interactionHandler.onSittingChanged()
    }

    /**
     * A sitting ended: log it, and for the one cause that cannot reach [BlockLaunchGuard] any other
     * way, report the departure ([#54](https://github.com/astraedus/nudge/issues/54)).
     *
     * A screen-off is the only end cause whose evidence never enters the accessibility stream --
     * `ACTION_SCREEN_OFF` is a broadcast -- AND whose verdict is not known when that evidence
     * arrives. Since #54, a screen-off merely starts the away clock, and whether it was a departure
     * at all is decided on the user's RETURN, by [com.astraedus.nudge.domain.sitting.SittingTracker]'s return window. This is where
     * that verdict lands, so it is where the arrival has to end.
     *
     * The other two causes are deliberately absent, and their absence is not an oversight:
     *  - [SittingEndCause.WENT_HOME] and [SittingEndCause.ANOTHER_APP_HELD_FOREGROUND] both arrive
     *    as ordinary [ForegroundSignal]s, and `BlockLaunchGate.arrivalAfterSignal` already ends the
     *    arrival on the launcher window and on a foreign app window -- at once, and on the SAME
     *    signal that feeds the sitting. Routing them through here as well would not add a departure;
     *    it would only make the arrival for an app switch end TWICE, once eagerly and once two
     *    minutes later, which is a difference no consumer can observe and a second source of truth
     *    nobody needs.
     *  - Their windows also differ ON PURPOSE. The arrival ends the moment another app is in front,
     *    while the sitting holds for two minutes; the two answer different questions (*is this block
     *    worth a ROW* versus *is the user still in this app*) and the safe direction differs for
     *    each. #54 changes only which of them a screen-off belongs to.
     */
    private fun onSittingEnded(ended: SittingEvent.Ended) {
        log.i(
            "sitting ended package=${ended.packageName} cause=${ended.cause} — passthrough revoked"
        )
        if (ended.cause == SittingEndCause.SCREEN_OFF) {
            entryPoint.blockLaunchGuard().onDeparture("screen_off")
        }
        // THE STEER'S VISIT ENDS HERE TOO, on every cause, and nowhere else (issue #56). All three
        // causes are departures by the only definition this app has left -- Home, another app in
        // front past the return window, or a screen dark past the same window -- and the steer must
        // not own a fourth opinion about what leaving means. The narrower alternative, resetting
        // only on SCREEN_OFF next to the line above, would have left "press Home, come straight
        // back" unable to re-steer at all, which the 1.18.0 changelog explicitly promises it does.
        resetHostAppActuation("sitting_ended_${ended.cause}")
    }

    private fun isOwnAppWindowEvent(event: AccessibilityEvent): Boolean {
        return shouldClearForOwnPackageEvent(
            eventType = event.eventType,
            className = event.className?.toString()
        )
    }

    /**
     * Strict Mode Phase 2: if the user has landed on a protected Settings escape route (the Nudge
     * accessibility-service toggle, or Nudge's App Info / Force-stop / Uninstall page), intercept
     * with the unlock challenge. Reads the foreground node tree to harvest visible text, runs the
     * pure [StrictModeEscapeGuard.shouldGuardSettingsScreen] matcher, and launches
     * [StrictModeGuardActivity] on a match.
     *
     * Safety: Strict Mode OFF or an active grace window short-circuits inside the matcher; the
     * node read is wrapped so an exception can never crash the service or trap the user.
     */
    private fun maybeGuardSettingsEscape(packageName: String) {
        // Cheap, non-blocking gates BEFORE touching the node tree (the expensive part). State is
        // read from the cached flags so this hot path never blocks on DataStore.
        // Nuke engages the same guard as Strict Mode: disabling the accessibility service or
        // uninstalling is the one exit Nuke cannot otherwise see. Its unlock there costs the Nuke
        // emergency code's length (see below), and the guard's own invariants are unchanged:
        // cancel always goes home, the challenge is always solvable.
        val nukeGuarding = nukeActiveCached
        if (!strictModeEnabledCached && !nukeGuarding) return
        val escapeManager = entryPoint.strictModeEscapeManager()
        if (escapeManager.isWithinGrace()) return
        // The guard overlay is itself a Nudge activity; don't re-guard while it's up.
        if (StrictModeGuardActivity.isActive) return

        val now = System.currentTimeMillis()
        if ((now - lastStrictGuardLaunchTime) < DEBOUNCE_MS) return

        val windowText = harvestWindowText()
        if (windowText.isEmpty()) return

        val shouldGuard = StrictModeEscapeGuard.shouldGuardSettingsScreen(
            foregroundPkg = packageName,
            windowText = windowText,
            appLabel = ownAppLabel,
            strictEnabled = true,
            withinGrace = false
        )
        if (!shouldGuard) return

        lastStrictGuardLaunchTime = now
        log.i("strict mode: guarding settings escape screen package=$packageName")

        val intent = Intent(applicationContext, StrictModeGuardActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            // While Nuke is on, getting past this screen is a way out of Nuke, so it costs what
            // ending Nuke without the key costs. Never LESS than the Strict Mode difficulty.
            putExtra(
                StrictModeGuardActivity.EXTRA_CHALLENGE_LENGTH,
                if (nukeGuarding) {
                    maxOf(NukeEmergencyCode.LENGTH, strictModeChallengeLengthCached)
                } else {
                    strictModeChallengeLengthCached
                }
            )
            putExtra(StrictModeGuardActivity.EXTRA_NUKE, nukeGuarding)
        }
        applicationContext.startActivity(intent)
    }

    /**
     * Concatenate the visible text + content descriptions of the foreground window's node tree into
     * one lowercase-able blob for the escape matcher. Bounded traversal (≤ [MAX_NODES_SCANNED]) so a
     * pathological tree can't stall the service. Returns "" on any failure (fail closed: no guard).
     */
    private fun harvestWindowText(): String {
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return ""
        val sb = StringBuilder()
        var scanned = 0
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        try {
            while (queue.isNotEmpty() && scanned < MAX_NODES_SCANNED) {
                val node = queue.removeFirst()
                scanned++
                node.text?.let { if (it.isNotBlank()) sb.append(it).append('\n') }
                node.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append('\n') }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            }
        } catch (_: Exception) {
            return ""
        }
        return sb.toString()
    }

    /**
     * The GRANTS: the ways a user gets into an app its rules gate without meeting the block this
     * time -- the daily 2-minute pass, the auto-kick cooldown (which shows its own overlay instead
     * of the rule's) and a completed delay's passthrough. Returns true when one of them handled this
     * arrival, i.e. when [evaluateForegroundPackage] must stop here.
     *
     * Extracted from [evaluateForegroundPackage] so Nuke can skip all of them with one condition
     * rather than a flag threaded through each (docs/architecture/nuke-mode.md): a nuked app has no
     * way in but the key or the emergency code, so none of these may be consulted for it. The order
     * inside is unchanged from when it was inline.
     */
    private fun grantLetsThrough(packageName: String, passthrough: PassthroughManager): Boolean {
        // Emergency "2-minute daily pass": while a free window is open for this app, let it through —
        // overriding normal evaluation AND any auto-kick cooldown (placed before the cooldown block so
        // the user gets genuinely free use). The window is per-app; the lockout it recorded is global.
        // At expiry the manager kicks home and the next foreground event re-blocks normally as a
        // backstop.
        if (entryPoint.emergencyPassManager().isPassActive(packageName)) {
            log.d("skip evaluation package=$packageName reason=emergency_pass")
            if (counterCache.isCounterEnabled(packageName) && !interactionHandler.isCounterVisible()) {
                interactionHandler.onAppChanged(packageName)
            }
            return true
        }

        val tracker = entryPoint.interactionTracker()
        // The ONE enforcement path in this service that runs before any rule is looked up, and the
        // only one that writes no UsageEvent. Its authority must be derived from a rule that still
        // exists, never remembered from one that used to: delete a rule (or turn its auto-kick off)
        // with a cooldown armed and the in-memory map would keep ejecting the user from an app
        // nothing is configured to block, invisibly, for the whole cooldown. See [CooldownGate].
        //
        // The authority is `configuresAutoKick`, NOT bare cache membership: since a daily limit
        // alone now puts a package in the cache, membership would have said "some rule still wants
        // this package" for a rule that cannot kick at all, and turning auto-kick off while keeping
        // a limit would have left the armed cooldown enforcing. Same question, narrower evidence.
        val autoKickConfigured = counterCache.getEntry(packageName)?.configuresAutoKick == true
        if (CooldownGate.isStale(autoKickConfigured, tracker.isInCooldown(packageName))) {
            log.i(
                "stale auto-kick cooldown dropped package=$packageName reason=no_auto_kick_configured"
            )
            tracker.clearCooldown(packageName)
        }
        if (CooldownGate.shouldEnforce(autoKickConfigured, tracker.isInCooldown(packageName))) {
            val remainingMs = tracker.getCooldownRemainingMs(packageName)
            val remainingSeconds = ((remainingMs + 999) / 1000).toInt().coerceAtLeast(1)
            log.i(
                "cooldown enforced package=$packageName remaining=${remainingSeconds}s"
            )
            launchBlockOverlay(
                targetPackage = packageName,
                attributedPackage = packageName,
                // `remainingSeconds` is deliberately NOT part of this: it counts down every time
                // the cooldown is read, and a fingerprint over a moving number would make every
                // re-launch inside the settle window look like a different block. See
                // [BlockLaunchGate.decisionFingerprint].
                decisionKey = BlockLaunchGate.decisionFingerprint(
                    attributedPackage = packageName,
                    blockMode = "DELAY"
                )
            ) {
                putExtra(BlockOverlayActivity.EXTRA_BLOCK_MODE, "DELAY")
                putExtra(BlockOverlayActivity.EXTRA_DELAY_SECONDS, remainingSeconds)
                putExtra(BlockOverlayActivity.EXTRA_PACKAGE_NAME, packageName)
                putExtra(BlockOverlayActivity.EXTRA_RULE_NAME, "Auto-kick cooldown")
            }
            return true
        }

        // Show time remaining overlay before passthrough check (awareness overlays always show)
        timeRemainingHandler.showIfNeeded(packageName)

        if (passthroughEarned(packageName, passthrough)) {
            log.d("skip evaluation package=$packageName reason=passthrough")
            // Ensure counter is visible post-delay (onAppChanged may not re-fire)
            if (counterCache.isCounterEnabled(packageName) && !interactionHandler.isCounterVisible()) {
                interactionHandler.onAppChanged(packageName)
            }
            return true
        }
        return false
    }

    /**
     * Has the user completed a block that lets [packageName] skip foreground evaluation? The
     * passthrough grant of [grantLetsThrough], also read by [grantAliveFor], so the two cannot
     * disagree about it.
     *
     * For a browser covered by a whole-app group rule ([isCoveredWholeNow], spec 5.5) only a grant
     * earned against the WHOLE app counts ([PassthroughManager.isGrantedWhole]). The plain package
     * grant would also accept a finished website delay, and finishing youtube.com's delay is not a
     * way past "Social is hard blocked". Every other package keeps the plain grant.
     */
    private fun passthroughEarned(packageName: String, passthrough: PassthroughManager): Boolean =
        if (isCoveredWholeNow(packageName)) {
            passthrough.isGrantedWhole(packageName)
        } else {
            passthrough.shouldSkipForegroundEvaluation(packageName)
        }

    private fun evaluateForegroundPackage(packageName: String) {
        val now = System.currentTimeMillis()
        val passthrough = entryPoint.passthroughManager()
        // Another app in front ends the feature or website being counted (#190).
        surfaceTime.leaveUnlessIn(packageName)

        val grayscalePkg = grayscaleActiveForPackage
        if (grayscalePkg != null && grayscalePkg != packageName) {
            entryPoint.grayscaleManager().disableGrayscale()
            grayscaleActiveForPackage = null
        }

        // Leaving a browser stops the web session's CLOCK — the user is no longer looking at the
        // site, and the clock restarts by itself on return.
        //
        // It deliberately does NOT drop the web grant any more. That was issue #28 one axis over:
        // opening a photo picker or a share sheet from Chrome is not a browser package, so this
        // branch fired and the completed delay for the SITE was revoked exactly as the app-level one
        // was. Both axes now expire with the sitting (`PassthroughManager.clear()` drops both), and
        // a genuine navigation away is still caught by `WebDomainGate.Action.EVALUATE` below, which
        // is the check that actually knows the domain changed.
        if (entryPoint.webDomainDetector().isBrowser(lastPackage ?: "") &&
            !entryPoint.webDomainDetector().isBrowser(packageName)
        ) {
            endWebSession("left_the_browser")
        }

        if (!counterCache.hasEntry(packageName)) {
            clearOverlays(packageName, "counter_disabled", markForeground = false)
        } else if (packageName != lastPackage) {
            // The label is NOT cleared here any more. It belongs to the session (InteractionTracker
            // owns it) and a foreign package reaching this function is usually a sub-flow the user
            // will return from -- a picker, a share sheet. Wiping it dropped a correctly-detected
            // "reels" caption back to the generic word for the rest of the visit, until detection
            // happened to fire again. The session's own reset paths clear it.
            interactionHandler.onAppChanged(packageName)
            timeRemainingHandler.resetDebounce()
            // TRACKED IS NOT THE SAME AS WANTS-AN-OVERLAY, and only the branch above ever said so.
            //
            // `clearOverlays` hides both awareness overlays for an UNtracked app, and nothing did
            // it for a tracked app that wants neither -- so walking from an app with the counter on
            // into one without it left the previous app's counter floating over it. Latent since
            // v1.10.0 for time-kick-only rules; a daily limit alone now puts a package in the cache
            // too, which is a far more common shape, so the hide is made explicit here rather than
            // left to a membership test that no longer answers this question.
            hideUnwantedAwarenessOverlays(packageName)
        }

        // Start/stop the foreground-time clock for this app. Deliberately BEFORE the emergency-pass,
        // cooldown and passthrough early-returns below: a user who has just completed a delay is
        // exactly who a time-based auto-kick is for, and their minutes must keep accruing.
        updateForegroundTimeTicker(packageName)

        // NUKE SKIPS EVERY GRANT (docs/architecture/nuke-mode.md). The daily 2-minute pass, the
        // auto-kick cooldown overlay and a completed delay's passthrough are all ways INTO an app a
        // rule gates; none of them is a way into a nuked app. So for a nuked package
        // [grantLetsThrough] is never consulted and it goes straight to the debounce and the
        // evaluation below, where `EvaluateBlockUseCase` returns Nuke's hard block as the engine's
        // first step. Everything ABOVE this line (grayscale, the web session, the counter, the
        // clock) still runs for it: this skips the grants, it is not an early return.
        val nuked = isNukedNow(packageName)
        if (!nuked && grantLetsThrough(packageName, passthrough)) return

        // THE LINE THAT ISSUE #28 WAS: `passthrough.clearIfAppChanged(packageName)` used to sit
        // here, so ANY foreign package reaching this function revoked the user's completed delay.
        // A photo picker, a share sheet, the Pixel's `com.google.android.permissioncontroller`
        // dialog and an OEM volume panel are all ordinary app packages, so all of them re-blocked
        // the user on return, and no list would ever have contained them all. Revocation now belongs
        // to the sitting (see `applyForegroundSignal`), which a sub-flow cannot end. Nothing replaces it here
        // — a stale grant still cannot let the wrong app through, because
        // `shouldSkipForegroundEvaluation` compares against the granted package.

        if (packageName == lastPackage && (now - lastEvalTime) < DEBOUNCE_MS) {
            return
        }

        log.i("foreground evaluation package=$packageName")
        lastPackage = packageName
        lastEvalTime = now

        serviceScope.launch {
            val globalEnabled = entryPoint.nudgePreferences().isGlobalEnabled.first()
            if (!globalEnabled) return@launch

            // For browsers, evaluate web domain blocking instead of (or alongside) app blocking.
            // Not for a NUKED browser: Nuke blocks the app itself, whatever site is open.
            // A browser a whole-app group rule covers is evaluated as an app first (spec 5.5);
            // the passthrough above has already let an earned one through, hence grantAlive = false.
            if (!nuked && entryPoint.webDomainDetector().isBrowser(packageName)) {
                evaluateBrowser(packageName, grantAlive = false)
            } else {
                val decision = entryPoint.evaluateBlockUseCase().invoke(packageName)
                log.d("whole-app decision package=$packageName decision=$decision")
                handleDecision(decision, packageName)
            }
        }
    }

    private suspend fun evaluateWebDomain(browserPackage: String) {
        val rootNode = withContext(Dispatchers.Main) {
            try { rootInActiveWindow } catch (_: Exception) { null }
        }
        val urlBarText = entryPoint.webDomainDetector().detectUrl(rootNode, browserPackage)

        if (urlBarText.isNullOrBlank()) {
            log.d("web domain: no URL detected in browser")
            return
        }

        val extractedDomain = WebDomainMatcher.extractDomain(urlBarText)
        val passthrough = entryPoint.passthroughManager()

        when (WebDomainGate.decide(extractedDomain, passthrough.lastDomain)) {
            // The URL bar was readable but held no domain (a page title, a search query, a
            // half-typed address, an internal scheme). Unverifiable means DO NOTHING -- the old code
            // treated it as "a different domain" and revoked a live pass mid-visit, re-blocking a
            // user who had not gone anywhere. Same call the issue-#7 fallback makes for a null
            // active window.
            WebDomainGate.Action.UNREADABLE -> {
                log.d("web domain: url=$urlBarText yields no domain — ignoring")
                return
            }

            // Still on the site whose block the user completed. The SESSION bookkeeping below the
            // `when` must still run: this is the branch the user spends their whole visit in, and
            // everything that measures that visit used to sit AFTER this return, which is why a
            // blocked website tracked nothing at all once you were on it.
            WebDomainGate.Action.PASSTHROUGH -> {
                onWebDomainForeground(browserPackage, extractedDomain)
                log.d(
                    "web domain: passthrough for already-blocked domain=$extractedDomain"
                )
                return
            }

            WebDomainGate.Action.EVALUATE -> passthrough.clearWebGrant()
        }

        onWebDomainForeground(browserPackage, extractedDomain)

        // The 2-minute daily pass is scoped to the app the user is IN -- the browser -- exactly as
        // the overlay grants it. Checked here for the same reason evaluateForegroundPackage checks
        // it: without this, taking the escape hatch on a website re-blocked on the next event.
        if (entryPoint.emergencyPassManager().isPassActive(browserPackage)) {
            log.d("web domain: skip evaluation reason=emergency_pass")
            return
        }

        if (enforceWebCooldown(browserPackage, extractedDomain)) return

        val result = entryPoint.evaluateBlockUseCase().evaluateWebDomain(urlBarText)
        log.d("web domain: url=$urlBarText decision=${result.decision}")

        when (result.decision) {
            is BlockDecision.Block -> {
                // The pass is EARNED, in BlockOverlayActivity.onTimerComplete, like every other
                // grant in this app. It used to be handed over here, before the overlay had even
                // been shown, so walking away from a website's delay (or tabbing out of it) let the
                // site through anyway. HARD_BLOCK has no completion path and so can never grant.
                handleDecision(
                    decision = result.decision,
                    packageName = result.trackingPackage ?: browserPackage,
                    web = WebBlockContext(browserPackage, extractedDomain)
                )
            }
            is BlockDecision.Allow -> {
                // Not blocked -- nothing to do
            }
        }
    }

    /**
     * Evaluate a browser that is in front: as an app first when a whole-app group rule covers it
     * (spec 5.5), then its open website. Both browser sites ([evaluateForegroundPackage] and the
     * content-change re-check in [handleWindowContentChanged]) come through here, routed by
     * [BrowserRouting], so they cannot disagree about what a browser in a group gets.
     *
     * The app evaluation resolves GROUP rules only (`excludeDirectRules`): a direct rule on a
     * browser keeps its web-only meaning (spec follow-up F5). A block from it goes to
     * [handleDecision] WITHOUT a [WebBlockContext], which is what makes it a block of the browser
     * itself: the overlay targets the browser package, the grant it can earn is a whole-app grant
     * ([PassthroughManager.isGrantedWhole]) and walking away goes home rather than back to a tab.
     * Only an Allow continues to the website's own rules.
     *
     * Coverage comes from [EvaluateBlockUseCase.isCoveredWhole], NOT the synchronous
     * [isCoveredWholeNow]: it reads the rule tables directly while the in-memory snapshot is cold,
     * so a browser in a hard-blocked group is blocked in the first moments after the process starts
     * exactly like any other app in that group (fail closed).
     *
     * @param grantAlive a grant already lets the browser through (the caller's [grantAliveFor]); the
     *   app evaluation is then skipped and only the website's rules run.
     */
    private suspend fun evaluateBrowser(browserPackage: String, grantAlive: Boolean) {
        val coveredWhole = !grantAlive &&
            entryPoint.evaluateBlockUseCase().isCoveredWhole(browserPackage)
        if (BrowserRouting.route(coveredWhole) == BrowserRouting.Route.APP_FIRST) {
            val decision = entryPoint.evaluateBlockUseCase()
                .invoke(browserPackage, excludeDirectRules = true)
            log.d("covered browser app decision package=$browserPackage decision=$decision")
            if (!BrowserRouting.continuesToWeb(decision)) {
                // The user is not on a website while the browser itself is blocked, so a web
                // session's clock (a site with a time-based auto-kick) must not keep running
                // behind the overlay. It restarts by itself through `onWebDomainForeground`.
                endWebSession("browser_blocked_as_app")
                handleDecision(decision, browserPackage)
                return
            }
        }
        evaluateWebDomain(browserPackage)
    }

    /**
     * Record that [domain] is the website in the foreground of [browserPackage], starting or
     * continuing its session.
     *
     * This is the web equivalent of the `counterCache.hasEntry` / `onAppChanged` /
     * `updateForegroundTimeTicker` block at the top of [evaluateForegroundPackage], and it is called
     * from BOTH the passthrough branch and the evaluate branch of [evaluateWebDomain] for the reason
     * that block sits above that function's own early returns: a user who has just completed a delay
     * is exactly who a time-based auto-kick is for, and their minutes must keep accruing.
     *
     * A domain with no cache entry (no rule wants a clock on it) ends any running session, so the
     * ticker only exists while it can do something.
     */
    private suspend fun onWebDomainForeground(browserPackage: String, domain: String?) {
        // Counted whatever the clock below does: a website's time counts towards a daily limit
        // whether or not any rule also gives it an auto-kick (#190).
        observeSurface(domain?.let { SurfaceKey.web(it) }, browserPackage)
        val key = domain
            ?.let { WebSessionKey.forDomain(it) }
            ?.takeIf { counterCache.getEntry(it) != null }

        if (key == null) {
            endWebSession("not_a_tracked_domain")
            return
        }
        // Cheap guard first: this runs on every debounced content change for the whole visit, and
        // everything below it only has to happen when the domain actually changes.
        if (key == activeWebSessionKey && webClock.isRunning) return

        activeWebSessionKey = key
        webSessionUsageProvider.browserPackage = browserPackage
        // Same session semantics as an app: a short hop away and back CONTINUES the session (a
        // detour must not refill a time budget), a real break restarts it.
        //
        // On Main because InteractionTracker holds plain (non-concurrent) maps and its other
        // structural writer, `interactionHandler.onAppChanged`, always runs on the accessibility
        // event thread. This function runs on the service's IO scope, so without the hop the two
        // would interleave on `currentPackage` / `lastLeftAt` whenever a browser window event and a
        // domain change land together — which is exactly when they both fire.
        withContext(Dispatchers.Main) { entryPoint.interactionTracker().onAppChanged(key) }
        startWebTimeTicker(key)
    }

    /**
     * After a web auto-kick, returning to the same site inside the cooldown gets the same DELAY
     * overlay the app-level cooldown gets. Keyed by DOMAIN, never by the browser package -- a
     * cooldown on `com.android.chrome` would lock every website the user has.
     *
     * @return true when the cooldown overlay was shown and evaluation must stop.
     */
    private fun enforceWebCooldown(browserPackage: String, domain: String?): Boolean {
        val key = domain?.let { WebSessionKey.forDomain(it) } ?: return false
        val tracker = entryPoint.interactionTracker()
        // Same gate as the app-level cooldown, for the same reason: a cooldown keyed on a domain no
        // rule enforces on any more is stale state, and acting on it blocks a site nothing blocks.
        // `configuresAutoKick`, not mere membership, for the same reason the app path uses it: a
        // cache entry no longer implies anything can kick, and a web rule could hold an entry for
        // another clock-driven reason (per-domain daily budgets are an open backlog item).
        val autoKickConfigured = counterCache.getEntry(key)?.configuresAutoKick == true
        if (CooldownGate.isStale(autoKickConfigured, tracker.isInCooldown(key))) {
            log.i(
                "stale web auto-kick cooldown dropped domain=$domain reason=no_auto_kick_configured"
            )
            tracker.clearCooldown(key)
        }
        if (!CooldownGate.shouldEnforce(autoKickConfigured, tracker.isInCooldown(key))) return false

        val remainingMs = tracker.getCooldownRemainingMs(key)
        val remainingSeconds = ((remainingMs + 999) / 1000).toInt().coerceAtLeast(1)
        log.i(
            "web cooldown enforced domain=$domain remaining=${remainingSeconds}s"
        )
        launchBlockOverlay(
            targetPackage = browserPackage,
            attributedPackage = browserPackage,
            // The DOMAIN is what makes two web cooldowns different blocks; the browser alone would
            // collapse every site behind one fingerprint, exactly as it does for
            // [BlockLaunchGate.confrontationKey].
            decisionKey = BlockLaunchGate.decisionFingerprint(
                attributedPackage = browserPackage,
                blockMode = "DELAY",
                webDomain = domain
            ),
            webDomain = domain
        ) {
            putExtra(BlockOverlayActivity.EXTRA_BLOCK_MODE, "DELAY")
            putExtra(BlockOverlayActivity.EXTRA_DELAY_SECONDS, remainingSeconds)
            putExtra(BlockOverlayActivity.EXTRA_PACKAGE_NAME, browserPackage)
            putExtra(BlockOverlayActivity.EXTRA_PASSTHROUGH_PACKAGE, browserPackage)
            putExtra(BlockOverlayActivity.EXTRA_WEB_DOMAIN, domain)
            // Named with the site, not just "Auto-kick cooldown": the overlay's app label resolves
            // to the BROWSER here (it is the package we are blocking re-entry to), and "Chrome" on
            // its own would not tell the user which site they were just removed from.
            putExtra(BlockOverlayActivity.EXTRA_RULE_NAME, "Auto-kick cooldown — $domain")
        }
        // True regardless of whether the overlay was actually shown: the cooldown IS in force, so
        // evaluation must stop either way. Falling through to a rule lookup because the gate
        // refused would evaluate a site the user has already navigated away from.
        return true
    }

    /**
     * Start (or keep) the 30s web foreground-time clock for [key].
     *
     * Idempotent per key for the same reason [updateForegroundTimeTicker] is: this is re-entered on
     * every debounced content change while the user browses, and restarting the job each time would
     * keep resetting the `delay` so the clock would never tick.
     */
    private fun startWebTimeTicker(key: String) {
        webClock.start(key) { tickWebTime(it) }
    }

    /**
     * End the current web session: no domain is in front, so nothing should be on its clock.
     *
     * Guarded for the same reason as [stopForegroundTimeTicker], and it was the same latent crash:
     * [onDestroy] calls this, and `webClock.isRunning` is read even when `activeWebSessionKey` is
     * already null, so a teardown before [onServiceConnected] would have thrown here too the moment
     * the clock above it was fixed ([#57](https://github.com/astraedus/nudge/issues/57)).
     */
    private fun endWebSession(reason: String) {
        if (!::webClock.isInitialized || !::webSessionUsageProvider.isInitialized) return
        if (activeWebSessionKey == null && !webClock.isRunning) return
        activeWebSessionKey = null
        webSessionUsageProvider.browserPackage = null
        webClock.stop(reason)
    }

    /**
     * One pass of the web foreground-time clock. Mirrors [tickForegroundTime]: re-check the master
     * toggle and the emergency pass (a timer is not covered by the synchronous event gate), then
     * feed the same [AutoKickTimeHandler] / [AutoKickExecutor] the app path uses.
     */
    private suspend fun tickWebTime(key: String) {
        if (!globalEnabledCached) return
        if (activeWebSessionKey != key) return
        val browser = webSessionUsageProvider.browserPackage ?: return
        surfaceTime.confirm(browser)
        if (entryPoint.emergencyPassManager().isPassActive(browser)) return

        val entry = counterCache.getEntry(key)
        // A website's own daily limit (#190), enforced mid-visit like an app's. Only when the
        // browser has no limit of its own: then the browser's app clock already asks
        // [TimeRemainingHandler], which reads the same budget, and asking twice would block twice.
        if (entry?.dailyLimitMinutes != null &&
            counterCache.getEntry(browser)?.dailyLimitMinutes == null &&
            dailyBudgetOnScreen(browser)?.spent == true
        ) {
            log.i("block package=$browser reason=daily_limit_reached site=$key source=web_clock")
            enforceExhaustedBudget(browser)
            return
        }

        if (entry?.configuresAutoKick != true || !autoKickWebTimeHandler.shouldKick(key)) return

        withContext(Dispatchers.Main) {
            autoKickExecutor.kick(key, reason = "web session time")
        }
        // The kick is only real if the site re-blocks on return: leaving the completed-delay pass
        // in place would put the user straight back on the page they were just removed from.
        entryPoint.passthroughManager().clearWebGrant()
        endWebSession("auto_kicked")
    }

    /** Identifies a block that happened on a website rather than in an app. */
    private data class WebBlockContext(val browserPackage: String, val domain: String?)

    /**
     * @param stopClocks whether the user has genuinely stopped looking at the app being clocked.
     *   **Not the same question as "should the awareness overlays go away"**, and conflating the two
     *   is what made the time-based auto-kick unreliable in the field: this function is reached from
     *   the `SYSTEM_PACKAGES` branch, which fires for the notification shade, a permission dialog,
     *   the installer and the launcher alike — and it killed the foreground-time clock for every one
     *   of them. A shade pull or a heads-up notification does NOT mean the user left the app, but it
     *   left the clock stopped until the next foreground *re-evaluation*, which for a browser never
     *   arrives from content changes at all. The minutes then simply stopped accruing, silently.
     *
     *   This is the same grouped-constant trap `SYSTEM_PACKAGES` already sprang on the passthrough
     *   grant (see `docs/architecture/foreground-detection.md`): one membership test answering two
     *   different questions. The launcher branch already knows how to tell "went home" from
     *   "transient", so the clock now uses that answer instead of stopping for all of them.
     */
    private fun clearOverlays(
        packageName: String,
        reason: String,
        markForeground: Boolean = true,
        stopClocks: Boolean = true
    ) {
        if (markForeground) {
            lastPackage = packageName
        }
        interactionHandler.onAppChanged(packageName)
        if (stopClocks) {
            stopForegroundTimeTicker(reason)
            surfaceTime.leaveUnlessIn(packageName)
            // The web clock is separate precisely so a browser's own events don't tear it down —
            // a browser IS in front while a blocked site is open. Everything else (our own overlay,
            // another app) means the user is no longer looking at that site.
            if (!entryPoint.webDomainDetector().isBrowser(packageName)) endWebSession(reason)
        }

        try {
            interactionHandler.hideCounter()
            timeRemainingHandler.hide()
        } catch (e: Exception) {
            log.w("overlay clear failed package=$packageName", e)
        }
    }

    /**
     * Hide everything Nudge is currently DRAWING: the awareness overlays (interaction counter +
     * time-remaining) and the tab cover, plus the clocks behind them.
     *
     * Two callers, and they want the same thing for different reasons: Nudge going globally
     * disabled must behave as if uninstalled, and a screen that has just gone dark owes no overlay
     * to anyone. Both are safe to repeat, and both leave the next foreground evaluation free to put
     * a cover straight back if the rule still says so.
     *
     * Deliberately does NOT touch [followingSteer] or [syntheticClicks] — see
     * [resetHostAppActuation] for why a dark screen is not the end of a visit
     * ([#56](https://github.com/astraedus/nudge/issues/56)).
     */
    private fun hideAllOverlays() {
        stopForegroundTimeTicker("globally_disabled")
        endWebSession("globally_disabled")
        try {
            surfaceTime.stop()
            if (::interactionHandler.isInitialized) interactionHandler.hideCounter()
            if (::timeRemainingHandler.isInitialized) timeRemainingHandler.hide()
            // The cover is enforcement, so it goes with the rest of it: a globally-disabled Nudge
            // must behave as if uninstalled, and a screen nobody is looking at owes no cover either.
            entryPoint.tabCoverOverlayManager().hide()
            // Same reasoning for the floating-window cover (issue #71). After a screen-off the
            // window may still be there; the next touch on it re-evaluates and re-covers it.
            floatingCover.hide()
        } catch (e: Exception) {
            log.w("overlay hide-all failed", e)
        }
    }

    /**
     * Forget everything Nudge has DONE inside a host app on this visit: the steer's "already steered
     * this arrival" memory, and the record of the clicks it dispatched.
     *
     * ## The bug this closes ([#56](https://github.com/astraedus/nudge/issues/56))
     *
     * These two lines used to live in [hideAllOverlays], which the `ACTION_SCREEN_OFF` receiver
     * calls — carrying the comment *"the steer's 'already done this arrival' is about a visit that
     * has now ended"*. That is the exact premise
     * [#54](https://github.com/astraedus/nudge/issues/54) removed everywhere else: Android blanks
     * the display on lack of INPUT, not lack of attention, and the Pixel default is 30 seconds. So
     * read the Home feed for half a minute without touching the screen, let the display time out,
     * tap it back on — and the steer, freshly reset with Instagram still in front, dragged the user
     * off the feed they had deliberately chosen. 1.18.0's changelog promised the opposite: *"Nudge
     * will not drag you out of it again until your next visit."*
     *
     * The fix is not another rule about screen-offs. It is that the steer now takes its "this is a
     * new visit" verdict from **the same place the grant takes it from** — [onSittingEnded], i.e.
     * [com.astraedus.nudge.domain.sitting.SittingTracker]'s departure verdict, which already knows
     * that a blink is not a departure and that two minutes away is. #36, #54 and #64 were all one
     * subsystem holding two definitions of "the user left"; this is the third of them being
     * deleted rather than fixed in place. There is deliberately **no second timer here**.
     *
     * Also called when Nudge goes globally disabled, where the reasoning is the older one: a
     * disabled Nudge behaves as if uninstalled, so a memory of what it did inside someone else's
     * app has to go with it.
     *
     * [syntheticClicks] comes along because it is the same kind of state — a fact about what WE
     * just did — though moving it changes nothing observable: its window is one second and expires
     * on its own long before any of these callers fire.
     */
    private fun resetHostAppActuation(reason: String) {
        log.d("host-app actuation reset reason=$reason")
        followingSteer.reset()
        syntheticClicks.reset()
    }

    /**
     * React to the master toggle flipping OFF: neutralize all active enforcement state so a disabled
     * Nudge behaves as if uninstalled. Clears auto-kick cooldowns, cancels any emergency-pass windows
     * and their scheduled home-kicks, and tears down awareness overlays (posted to the main thread —
     * this runs on the collector's IO scope). New events are already gated by [globalEnabledCached].
     */
    private fun onGlobalDisabled() {
        // ALL of this on Main, not just the sitting reset. This runs on the isGlobalEnabled
        // collector, which lives on serviceScope (Dispatchers.IO), and `InteractionTracker` holds
        // the same plain non-concurrent maps that the accessibility thread reads on the hot path
        // (`isInCooldown` on every foreground evaluation). Hopping only the newest of the three
        // calls would have left the two older ones racing, which is how this kind of thing survives
        // a fix.
        serviceScope.launch(Dispatchers.Main) {
            entryPoint.interactionTracker().clearAllCooldowns()
            entryPoint.emergencyPassManager().cancelAll()
            // A disabled Nudge must behave as if uninstalled, and a live sitting is enforcement
            // state: leaving one standing would mean the first app re-enabling Nudge finds itself
            // mid-sitting with a grant it never earned in this session.
            //
            // ON MAIN, not on this collector's IO scope. `SittingTracker` holds plain fields that
            // `onAccessibilityEvent` writes from the main thread, so an IO-thread reset would race
            // them — the exact hop `onWebDomainForeground` already makes for `InteractionTracker`,
            // and which that class's own doc requires.
            entryPoint.passthroughManager().resetSitting()
            // Same reason, and the same direction: whatever the guard believed is in front was
            // observed under a Nudge that is now off, and a stale claim could suppress the FIRST
            // block after the user switches back on. "No claim" never suppresses anything.
            entryPoint.blockLaunchGuard().reset()
            // A bounce streak observed under a Nudge that is now off is not one to finish later.
            bounceCheckIn.reset()
            // Same for a phone session: no pause may arrive after the user switched Nudge off.
            phoneNudge.reset()
            hideAllOverlays()
            // A disabled Nudge behaves as if uninstalled, so the steer's memory of what it did
            // inside the host app goes too. This is the ONE reset that is not a departure verdict.
            resetHostAppActuation("globally_disabled")
        }
    }

    private fun handleWindowContentChanged(record: AccessibilityEventRecord) {
        val packageName = record.packageName
        // A NUKED browser is an app, not a website: its content changes take the same verified
        // re-entry check every other unsupported app gets (issue #7), instead of the URL-bar read
        // below, which could only ever block a SITE. Supported packages already re-evaluate the
        // whole app on every content change further down.
        // (Spelled with `contains` so the supported-packages gate below stays the first
        // `!in SUPPORTED_PACKAGES` in this file, which FollowingSteerCadenceContractTest locates.)
        if (isNukedNow(packageName) && !InAppDetector.SUPPORTED_PACKAGES.contains(packageName)) {
            maybeEvaluateContentChangeAsAppSwitch(record)
            return
        }
        // For browsers, content changes may indicate URL navigation -- re-evaluate web domain
        if (entryPoint.webDomainDetector().isBrowser(packageName)) {
            val now = System.currentTimeMillis()
            val lastTime = lastContentChangedTime[packageName] ?: 0L
            if ((now - lastTime) < contentChangedDebounceMs) return
            lastContentChangedTime[packageName] = now

            // A browser a whole-app group rule covers is re-checked as an app too (spec 5.5): this
            // is how a group's schedule starting, or its daily limit running out, reaches a user
            // who is still browsing. NOT while a grant lets the browser through (a completed group
            // delay, the emergency pass): the foreground path skips the same evaluation for the
            // same grant. Overlays cannot stack from here: under a live block overlay these events
            // never reach this method (the `isOverlayActive` branch above swallows them), the
            // re-check is debounced to `contentChangedDebounceMs`, and `BlockLaunchGate` drops a
            // second launch of the same decision. The grant is read HERE, on the event thread, like
            // every other grant read; coverage itself is decided inside evaluateBrowser.
            val grantAlive = grantAliveFor(packageName)
            serviceScope.launch {
                val globalEnabled = entryPoint.nudgePreferences().isGlobalEnabled.first()
                if (!globalEnabled) return@launch
                evaluateBrowser(packageName, grantAlive)
            }
            return
        }

        // THE STEER'S FAST PATH, and it sits ABOVE the debounce deliberately.
        //
        // `detectAndEvaluateFeature` is debounced to `contentChangedDebounceMs` (2s) because a tree
        // read is expensive and these events arrive in bursts. That debounce made
        // `SteerAction.ClickFollowing` UNREACHABLE on a real device: we click the dropdown, the menu
        // opens ~250ms later and fires a burst of content changes, and every one of them is swallowed
        // until 2s have passed -- by which time the attempt had already aged out. Nudge opened
        // Instagram's dropdown and then never clicked anything, leaving it hanging open over the feed
        // until the user pressed back. The state machine was correct in isolation and every unit test
        // passed, because the tests drive `onObservation` directly and the CADENCE is what was wrong.
        //
        // Cost is bounded to the ~250ms between our click and the menu appearing, once per home-feed
        // arrival, and only while an attempt is actually in flight.
        if (followingSteer.isMenuPending) completePendingSteer(packageName)

        if (packageName !in InAppDetector.SUPPORTED_PACKAGES) {
            // Issue #7: a re-entry the OS delivers WITHOUT a TYPE_WINDOW_STATE_CHANGED (recents
            // overview, notification tap) would otherwise never be evaluated for this package —
            // only SUPPORTED_PACKAGES fell through to evaluation below. Verify against the real
            // active window before treating it as a switch (see the pure decision function), and
            // throttle the attempt: evaluation early-returns (emergency pass, passthrough) leave
            // lastPackage untouched, so without this the node-tree read would repeat on every
            // content change for the whole of that window.
            maybeEvaluateContentChangeAsAppSwitch(record)

            // What used to be here: `interactionHandler.handleContentChanged(packageName)`, which
            // counted one "tap" per second of content change for any package outside
            // SUPPORTED_PACKAGES, as a proxy for input in React Native apps. It is gone. A content
            // change is not input — a captured Instagram session with ZERO gestures produced a
            // steady stream of them (issue #28), so the proxy counted autoplaying video as taps and
            // fed that to auto-kick. Those apps now get a real count from their scroll events
            // instead, and where we genuinely cannot measure, the counter reads zero rather than
            // making a number up.
            return
        }

        evaluateForegroundPackage(packageName)
        detectAndEvaluateFeature(packageName)
    }

    /**
     * Inspect the foreground tree for an in-app feature (Reels / Shorts / TikTok feed) and block if
     * a feature rule matches. Debounced per package via [lastContentChangedTime] — the tree read is
     * the expensive part and these events arrive in bursts.
     *
     * Driven by `TYPE_WINDOW_CONTENT_CHANGED`, which is plentiful inside these apps — a device
     * capture measured ~26k content-change events against ~1.8k scrolls during a few minutes of
     * Instagram use, of which ~800 detection attempts survived the debounce. Detection opportunity
     * has never been the bottleneck; recognising the surface is.
     */
    private fun detectAndEvaluateFeature(packageName: String) {
        // A nuked app is blocked WHOLE by `evaluateForegroundPackage`, which its caller has just run.
        // A feature-level evaluation on top would only launch the same Nuke block a second time under
        // a different confrontation key, and the Reels cover / Following steer have nothing to do in
        // an app the user cannot be in.
        if (isNukedNow(packageName)) return
        // The same for a browser a whole-app group rule covers (spec 5.5): it is evaluated as an app
        // by the browser path, and a feature evaluation on top would be a second evaluation of an
        // app whose whole-app decision is already made. No browser is in the supported set today,
        // so this pins the rule for the day one is, rather than changing what runs now.
        if (isCoveredWholeNow(packageName)) return
        val now = System.currentTimeMillis()
        val lastTime = lastContentChangedTime[packageName] ?: 0L
        if ((now - lastTime) < contentChangedDebounceMs) return
        lastContentChangedTime[packageName] = now

        val rootNode = try { rootInActiveWindow } catch (_: Exception) { null } ?: return

        // Tab Vanish and the Following steer ride THIS tree read rather than adding one. Both are
        // node-tree questions about the same instant, the read is the expensive part on this path
        // (a device capture measured ~26k content-change events in a few minutes of Instagram use),
        // and asking them here means they inherit the same debounce the detector already pays for.
        maintainHostSurfaces(packageName, rootNode)

        val feature = entryPoint.inAppDetector().detectFeature(packageName, rootNode)

        // TOLD FIRST, AND TOLD EVEN WHEN THE ANSWER IS NULL. This used to be
        // `detectFeature(...) ?: return`, which meant `noteDetectedFeature` was only ever reached
        // with a RECOGNISED feature -- so the null branch that invalidates a stale caption was
        // unreachable from production, and the caption stayed stuck to whatever surface last set it.
        // Device-reproduced 2026-09-12: YouTube opens on Shorts, the user taps the Home tab, and
        // every item counted on the feed is still captioned "shorts". A guard clause that skips
        // telling someone the answer is not a guard clause, it is a dropped message.
        //
        // The counter's LABEL is the only thing detection still owes it. It used to owe it
        // permission to count at all, which is why the counter has never worked on surfaces we
        // cannot recognise (`docs/BACKLOG.md`: "counter doesn't increment on YouTube swipes"). This
        // reuses the tree read that was already happening here rather than adding one.
        interactionHandler.noteDetectedFeature(packageName, feature)
        // The surface a daily limit may count (#190), told even when null: leaving Reels for the
        // Home feed must stop Reels' time.
        observeSurface(feature?.let { SurfaceKey.feature(it.key, packageName) }, packageName)
        if (feature == null) return

        val passthrough = entryPoint.passthroughManager()

        if (passthrough.shouldSkipFeatureEvaluation(packageName, feature.key)) return

        serviceScope.launch {
            val globalEnabled = entryPoint.nudgePreferences().isGlobalEnabled.first()
            if (!globalEnabled) return@launch

            val decision = entryPoint.evaluateBlockUseCase().invoke(
                packageName = packageName,
                detectedFeature = feature.key,
                includeWholeAppRulesForFeature = !passthrough.shouldSkipForegroundEvaluation(packageName)
            )
            // No feature handed over (#131): the block is about the feature only when a FEATURE
            // rule decided it, and the decision says so itself. A whole-app rule found here is the
            // same block the foreground path is launching for this tap.
            handleDecision(decision, packageName)
        }
    }

    /**
     * Maintain the two IN-HOST-APP surfaces for [packageName]: the Reels tab cover (Tab Vanish) and
     * the Following steer. Called from [detectAndEvaluateFeature] with the tree read it already did.
     *
     * ## Everything the node tree is asked is asked HERE, synchronously, before anything suspends
     *
     * Both features need a database read (the block decision, the per-rule steer toggle) and an
     * [AccessibilityNodeInfo] is only valid while its window is. So this function converts the tree
     * into PURE VALUES on the event thread -- a classified [HostSurface], a boolean, a
     * [TabCoverPlacement] -- and everything past the `launch` reasons about those values. It is the
     * same boundary `AccessibilityEventRecord` draws for the event pipeline, and for the same
     * reason: what crosses a suspend point has to be data, not a handle.
     *
     * The one exception is the steer's tap, which needs a live node and therefore re-reads the tree
     * on the main thread -- but only on the rare tick where a tap is actually due (once per arrival),
     * never in the steady state.
     */
    private fun maintainHostSurfaces(packageName: String, rootNode: AccessibilityNodeInfo) {
        val surfaces = PlatformSurfacesRegistry.forPackage(packageName) ?: return

        val executor = entryPoint.followingSteerExecutor()
        val surface = surfaces.classify(executor.observe(rootNode, surfaces))
        val menuVisible = surfaces.followingSteer?.let { executor.isMenuVisible(rootNode, it) } ?: false

        // The tab we would cover, if any is on screen at all. Absent inside the reel player, a
        // story, a DM thread and the Following screen -- all of which drop the nav bar entirely.
        val vanishable = surfaces.vanishableTabs.entries.firstNotNullOfOrNull { (feature, locator) ->
            HostNodeFinder.findPlacement(rootNode, locator)?.let { feature to it }
        }

        serviceScope.launch {
            if (!entryPoint.nudgePreferences().isGlobalEnabled.first()) return@launch
            maintainTabCover(packageName, surfaces, vanishable)
            maintainFollowingSteer(packageName, surfaces, surface, menuVisible)
        }
    }

    /**
     * Draw, move or drop the cover over [packageName]'s vanishable tab.
     *
     * The cover is wanted only where the decision for that FEATURE is a hard block and the deciding
     * rule opted in -- which is what makes Anti's headline behaviour fall out of the existing rule
     * model rather than needing a mechanism of its own: a `NONE` + daily-limit rule evaluates to
     * `HARD_BLOCK` the moment the budget is spent, so the tab goes on its own, on the same tick the
     * limit is crossed, with nothing here that knows what a daily limit is.
     *
     * DELAY / HOLD / BREATHING deliberately do not qualify. Those modes are friction with a choice
     * at the end of it, and the tab has to stay tappable to reach the interstitial -- covering it
     * would remove the choice the mode exists to offer.
     */
    private suspend fun maintainTabCover(
        packageName: String,
        surfaces: PlatformSurfaces,
        vanishable: Pair<String, TabCoverPlacement>?
    ) {
        val cover = entryPoint.tabCoverOverlayManager()

        val requested = vanishable != null && run {
            val decision = entryPoint.evaluateBlockUseCase().invoke(
                packageName = packageName,
                detectedFeature = vanishable.first
            )
            decision is BlockDecision.Block &&
                decision.mode == BlockMode.HARD_BLOCK &&
                decision.tabVanish
        }

        val effect = tabCoverDecider.decide(
            vanishRequested = requested,
            bounds = vanishable?.second,
            shown = cover.shownPlacement()
        )
        if (effect is TabCoverEffect.None) return

        cover.apply(
            packageName = packageName,
            effect = effect,
            color = surfaces.navBarColor(isNightMode()),
            label = coverLabel(vanishable?.first)
        )
    }

    /**
     * Steer [packageName]'s home feed to its Following feed, at most once per arrival.
     *
     * The decision is [FollowingSteer]'s; this function only supplies the observation and performs
     * whatever it asks for. When the per-rule toggle is off the state machine is RESET rather than
     * simply skipped, so switching the toggle on mid-session starts from a clean arrival instead of
     * inheriting an "already steered" that was recorded while the feature was inert.
     */
    private suspend fun maintainFollowingSteer(
        packageName: String,
        surfaces: PlatformSurfaces,
        surface: HostSurface,
        menuVisible: Boolean
    ) {
        val recipe = surfaces.followingSteer ?: return

        if (!entryPoint.evaluateBlockUseCase().isFollowingSteerEnabled(packageName)) {
            followingSteer.reset()
            return
        }

        val action = followingSteer.onObservation(
            surface = surface,
            inHostApp = true,
            menuVisible = menuVisible,
            // Monotonic, for the reason `sittingClock` is: this measures "how long have we been
            // waiting for the menu", and an epoch clock can jump backwards mid-wait.
            nowMs = android.os.SystemClock.elapsedRealtime()
        )
        if (action is SteerAction.None) return

        withContext(Dispatchers.Main) { performSteerAction(action, recipe, packageName) }
    }

    /**
     * Resolve a steer attempt that is ALREADY in flight, off the debounced feature path.
     *
     * Asks only "is the menu up", which is the one thing a caller here can actually vouch for, and
     * lets [FollowingSteer.resolvePending] decide. Main thread, no suspend, no database read: the
     * toggle was already checked when the attempt was started, and re-reading it here would put a
     * Room query on the burst of content changes the opening menu produces.
     */
    private fun completePendingSteer(packageName: String) {
        val surfaces = PlatformSurfacesRegistry.forPackage(packageName) ?: return
        val recipe = surfaces.followingSteer ?: return

        val menuRoot = findMenuRoot(recipe)
        val action = followingSteer.resolvePending(
            menuVisible = menuRoot != null,
            nowMs = android.os.SystemClock.elapsedRealtime()
        )
        if (action is SteerAction.None) return
        performSteerAction(action, recipe, packageName, menuRoot)
    }

    /**
     * The root of whichever window currently holds the dropdown, or null when it is not up.
     *
     * Checks the active window first and then every other window, because a dropdown is a POPUP and
     * we cannot assume which window `rootInActiveWindow` will hand back while one is open -- the
     * recorded device dump of that moment contains the popup alone, with none of the activity's own
     * chrome. Searching one window would make this feature depend on an ordering nobody controls.
     * `flagRetrieveInteractiveWindows` is already set in the service config, so the list is available.
     *
     * Only ever called while an attempt is pending, so the per-window `root` binder reads are paid
     * for a few hundred milliseconds once per home-feed arrival, not on the hot path.
     */
    private fun findMenuRoot(recipe: SteerRecipe): AccessibilityNodeInfo? {
        val executor = entryPoint.followingSteerExecutor()
        try {
            rootInActiveWindow?.let { if (executor.isMenuVisible(it, recipe)) return it }
        } catch (_: Exception) {
            // fall through to the full window sweep
        }
        return try {
            windows.orEmpty().firstNotNullOfOrNull { window ->
                val root = try { window.root } catch (_: Exception) { null }
                root?.takeIf { executor.isMenuVisible(it, recipe) }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Perform one steer action on the main thread, and mark it as OURS so the interaction counter
     * does not attribute our click to the user.
     */
    private fun performSteerAction(
        action: SteerAction,
        recipe: SteerRecipe,
        packageName: String,
        knownMenuRoot: AccessibilityNodeInfo? = null
    ) {
        if (action is SteerAction.CloseMenu) {
            // We opened this dropdown and could not finish; leaving it hanging over the user's feed
            // is a half-performed interaction in someone else's app, which is worse than not acting.
            //
            // BUT THE BACK PRESS IS GUARDED, and this is the important half. `CloseMenu` is emitted
            // on TIMEOUT, i.e. precisely when we could NOT see the menu -- which covers two very
            // different situations: the menu is open and we failed to find it, or the user already
            // dismissed it themselves. Pressing back blindly is only correct in the first. In the
            // second it is a back navigation the user did not ask for, inside their app, possibly
            // out of the feed or out of Instagram entirely. So we look ONE more time, across every
            // window, and press back only with the menu actually in front of us. No evidence, no
            // action: the same fail-toward-doing-nothing this whole feature is built on.
            val stillOpen = findMenuRoot(recipe) != null
            if (!stillOpen) {
                log.i(
                    "following steer gave up, menu already gone package=$packageName"
                )
                return
            }
            val dismissed = try {
                performGlobalAction(GLOBAL_ACTION_BACK)
            } catch (e: Exception) {
                log.w("following steer menu dismiss failed", e)
                false
            }
            log.i(
                "following steer gave up and closed the menu dismissed=$dismissed package=$packageName"
            )
            return
        }

        val root = knownMenuRoot
            ?: try { rootInActiveWindow } catch (_: Exception) { null }
        if (root == null) {
            log.d("following steer skipped action=$action reason=no_root")
            return
        }

        // BEFORE the click, not after: the accessibility event our own click produces can be
        // delivered before `execute` returns.
        syntheticClicks.onDispatch(android.os.SystemClock.elapsedRealtime())
        val performed = entryPoint.followingSteerExecutor().execute(root, recipe, action)

        // `i`, not `d`, and this is the one line in the feature that earns it: this is Nudge
        // performing a CLICK inside somebody else's app. Debug logging is off by default, so a
        // `d` here would make the only action this app takes in another app invisible in every
        // field report -- the failure this repo has paid for twice ("a surface you cannot
        // observe cannot be debugged"). At most two lines per home-feed arrival, so it cannot
        // flood. `performed=false` is the interesting half: the node was absent and the steer
        // silently did nothing, which is the designed failure and otherwise looks identical to
        // never having run.
        log.i(
            "following steer action=$action performed=$performed package=$packageName"
        )
    }

    /**
     * Whether the device is in dark mode, which is what the host app's nav-bar colour follows.
     *
     * Read per call rather than cached: the user can flip the system theme (or cross a scheduled
     * light/dark boundary) while sitting in the app, and a cached white rectangle on a black nav bar
     * is the single most visible way this feature can look broken.
     */
    private fun isNightMode(): Boolean =
        (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    /**
     * What TalkBack says about the covered tab.
     *
     * DERIVED from the feature enum rather than written out: this app's own accessibility service
     * is what puts a blank region over somebody's navigation bar, so leaving it unlabelled would be
     * the wrong end of that -- and a hand-typed "Reels" here would be a second name for a thing that
     * already has one (`docs/TESTING.md`, fixture honesty).
     */
    private fun coverLabel(featureKey: String?): String {
        val feature = InAppFeature.forKey(featureKey)
        return "${feature?.displayName ?: "This tab"} blocked by $ownAppLabel"
    }

    /**
     * Issue #7 fallback: treat a content-change event as a genuine foreground app switch when the
     * event's package really does own the active window, and route it into normal evaluation so the
     * re-entry gets its delay re-block / counter session / time-remaining overlay.
     *
     * Throttled per package: [evaluateForegroundPackage] early-returns (an active emergency pass,
     * post-delay passthrough) without advancing `lastPackage`, so the cheap same-package rejection
     * inside the decision function would not fire and the active-window read would run on every
     * content-change event for the duration of that window.
     */
    private fun maybeEvaluateContentChangeAsAppSwitch(record: AccessibilityEventRecord) {
        val packageName = record.packageName
        val now = System.currentTimeMillis()
        val lastAttempt = lastSwitchCheckTime[packageName] ?: 0L
        if ((now - lastAttempt) < SWITCH_CHECK_DEBOUNCE_MS) return
        lastSwitchCheckTime[packageName] = now

        // The cheap rejection that is about COST, not about what is on screen: an event from the
        // app we already believe we are in cannot be a switch into it, and skipping it here is what
        // keeps the node-tree read off the overwhelmingly common case.
        if (packageName.isBlank() || packageName == lastPackage) return

        // Then ONE classification, from the same classifier every other path uses. This used to be
        // a second, parallel eligibility gate (`shouldTreatContentChangeAsAppSwitch`) re-testing
        // blank / own / system / transient by hand before the classifier tested them again: "what is
        // on screen" answered twice, on the one entry point where the two answers could disagree.
        val signal = eventClassifier.classifyVerifiedContentChangeAsSwitch(
            record = record,
            currentImePackage = currentImePackage,
            launcherPackages = launcherPackagesCached,
            pipOnlyPackages = pipOnlyPackagesCached
        )
        // The two signals that make a claim about what is in front, and no others. Home joins
        // AppWindow here for issue #58: the launcher sometimes arrives as a content change and
        // nothing else, and while it does not, the sitting never ends and a completed delay
        // survives a trip home. Everything else -- a keyboard, a system surface, our own UI, a PiP
        // bubble -- is rejected here for free, before the binder read.
        if (signal !is ForegroundSignal.AppWindow && signal !is ForegroundSignal.Home) return

        // Only NOW is the binder read worth paying for, and it is what earns the promotion: a
        // content change claims nothing about the foreground unless its package owns the REAL
        // active window. A null or unreadable window is never a switch -- a false positive costs
        // the user their passthrough, a false negative just retries on the next event.
        //
        // It is also the ENTIRE safety margin on the Home promotion. `EventClassifier.classify`
        // refuses to read a launcher content change as Home because widget churn behind a
        // fullscreen app is not a departure (#5, #28) -- and such churn cannot reach this line,
        // because the app, not the launcher, owns the active window while it is in front.
        if (activeWindowPackageOrNull() != packageName) return

        log.i(
            "foreground switch detected from content change package=$packageName signal=$signal"
        )
        // THE SITTING MUST BE UPDATED HERE TOO. This is the service's SECOND entry point into
        // evaluation, and the only one that is not a window event, so the classification at the top
        // of onAccessibilityEvent saw a `NotForeground` signal and correctly did nothing with it.
        // Without this the away clock never starts for an app entered via a notification tap
        // (exactly the case issue #7 exists for), and the user could switch away for half an hour,
        // come back, and still skip the delay.
        applyForegroundSignal(signal)
        // ...and for Home that is the WHOLE job. Ending the sitting is what a trip home means; the
        // launcher has no rule to evaluate, and running a rule lookup against it would only move
        // `lastPackage` onto a package nothing blocks.
        if (signal is ForegroundSignal.AppWindow) evaluateForegroundPackage(packageName)
    }

    /**
     * Package that owns the current active window, or null if it cannot be read. Null means "not
     * verified", which callers must treat as "do not act" — never as a match.
     */
    private fun activeWindowPackageOrNull(): String? = try {
        rootInActiveWindow?.packageName?.toString()
    } catch (_: Exception) {
        null
    }

    /**
     * THE ONE PLACE THIS APP PUTS A BLOCK OVERLAY ON SCREEN.
     *
     * Four paths used to build their own intent, set the overlay flag and call `startActivity`
     * themselves: a rule block, the auto-kick cooldown, the web auto-kick cooldown and the
     * daily-limit hard block. Four copies of a launch means four places to remember a gate, and
     * remembering it in three of four is how [#19](https://github.com/astraedus/nudge/issues/19)
     * shipped, its first fix guarded the branch that had been reported and missed the common case.
     *
     * @param targetPackage the package a launch would block RE-ENTRY to: the app the user is
     *   sitting in. For a web block that is the browser, not the rule's app. This is what the gate
     *   compares against the foreground; see [BlockLaunchGate.decide] for why using the attributed
     *   package here would drop every web block ever written.
     * @param attributedPackage what the block is recorded against: the overlay's label, the
     *   `UsageEvent`, the picture-in-picture session record.
     * @param decisionKey [BlockLaunchGate.decisionFingerprint] for the block about to be shown:
     *   WHICH block this is, so the gate can tell a genuine duplicate from a stale pending overlay
     *   describing a block the rules no longer produce (issue #50). No default, for the same
     *   reason the parameters above have none -- every launch site must say what it is showing.
     * @param webDomain the site this block is about, for a website block. Reported to the bounce
     *   check-in so three different blocked sites count as three walls, not one browser (#106).
     * @param extras fills in the intent. Called only when the launch is going to happen.
     * @return false when the gate refused, in which case the caller must not record the block
     *   either, a `UsageEvent` for an overlay nobody saw is the stat inflation issue #19 measured.
     *   True for a launch AND for a re-show of a buried overlay (#143): both put the block in front
     *   of the user, and the caller's `claimConfrontation` is what keeps a re-show from counting
     *   twice (the guard has already restored the arrival the original launch was counted in).
     */
    private fun launchBlockOverlay(
        targetPackage: String,
        attributedPackage: String,
        decisionKey: String,
        webDomain: String? = null,
        extras: Intent.() -> Unit
    ): Boolean {
        // A FLOATING target is stacked above any overlay we could launch (issue #71), so the
        // block for it is a cover over its window. Asked here, at the one launch site, so every
        // kind of block (rule, cooldown, daily limit, web) gets it. Ahead of the gate on purpose:
        // the cover must go up even when the gate refuses a duplicate launch.
        if (coverIfFloating(targetPackage) && isOverlayActive) {
            // The overlay is already on screen underneath. Relaunching it would only re-deliver it
            // (the visible "refresh" in the report) and claim a confrontation nobody walked into.
            log.i(
                "block overlay launch skipped target=$targetPackage attributed=$attributedPackage " +
                    "reason=floating_window_covered_overlay_already_up"
            )
            return false
        }

        val guard = entryPoint.blockLaunchGuard()
        val decision = guard.decide(targetPackage, decisionKey)

        // THE STORM DIAGNOSTIC (issue #36), and it counts ATTEMPTS rather than launches.
        //
        // The arrival invariant below (`claimConfrontation`) makes the intervention count safe
        // whatever loop produces the launches, which is the point of it -- and it also makes the
        // loop invisible, because a mechanism that used to arrive as "2500 interventions" now
        // arrives as nothing at all. One `w` line per storm, naming the target, how many attempts,
        // what the gate said and what it believed was in front, so the NEXT field report carries
        // its own mechanism instead of costing a device session to find.
        guard.onLaunchAttempt(targetPackage, decision)?.let { storm ->
            log.w(
                "block overlay launch storm target=${storm.targetPackage} " +
                    "attempts=${storm.launches} withinMs=${storm.windowMs} " +
                    "decisions=${storm.decisions.joinToString("/")} ${guard.stateDescription()}"
            )
        }

        // THE SAME BLOCK, BURIED BEFORE IT ARRIVED (#143). A trampoline launcher (Google Camera's
        // cold start through the permission dialog) put its own task back in front of the overlay
        // before the overlay was even created. It is re-shown through the same `startActivity`
        // (singleInstance brings its existing task forward), but it is not a new block: no wall,
        // no new pending overlay, and the guard restores the arrival so the caller's claim finds
        // this tap already counted.
        val reshow = decision == BlockLaunchGate.Decision.RESHOW_HIDDEN
        if (decision != BlockLaunchGate.Decision.LAUNCH && !reshow) {
            // Logged unconditionally and with BOTH the target and what is actually in front,
            // because "the block was dropped" and "the block never happened" are indistinguishable
            // from a device otherwise, the ambiguity that cost the v1.12.0 release cycle.
            log.i(
                "block overlay launch dropped target=$targetPackage " +
                    "attributed=$attributedPackage reason=${decision.name} " +
                    "foreground=${guard.foregroundPackage}"
            )
            return false
        }

        val overlayIntent = Intent(applicationContext, BlockOverlayActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            extras()
        }
        // Mark the overlay active synchronously (before any further event) so the flag is
        // authoritative even if the singleInstance activity is re-delivered via onNewIntent
        // (which never re-runs onCreate).
        markOverlayActive(attributedPackage)
        // A new block owns what happens next: a Delay completed before it must not read this
        // block's go-home as its own reveal landing on Home (#119).
        entryPoint.passthroughManager().cancelHandBack()
        if (reshow) {
            log.i(
                "block overlay re-shown target=$targetPackage attributed=$attributedPackage " +
                    "reason=hidden_behind_target_before_shown foreground=${guard.foregroundPackage}"
            )
            guard.onOverlayReshown(targetPackage)
        } else {
            // A wall, for the bounce check-in: the app the user was actually IN (the browser, for
            // a website block) and, when it is a website, the site. Every NEW overlay in this
            // service passes through here exactly once per launch the gate allows, which is what
            // makes this the one place to report it. A re-show is the same wall, already reported.
            bounceCheckIn.onBlockLaunched(decision, targetPackage, webDomain)
            // ...and record that it is only STARTED, not yet on screen. Those are different facts
            // and conflating them is what produced two blocks for one app entry: see
            // [BlockLaunchGate.isGenuineBypass]. Keyed on the TARGET, because that is the package
            // whose trailing window events must not be mistaken for the user getting past it.
            guard.onOverlayLaunched(targetPackage, decisionKey)
        }
        // ...and confirm it actually ARRIVED. A same-app trampoline can put the blocked app back in
        // front of this overlay with no event left to notice it by; see
        // [BlockLaunchGate.OVERLAY_ARRIVAL_CHECK_MS] for the two measured shapes.
        val checkSeq = guard.armArrivalCheck(targetPackage)
        windowReadHandler.postDelayed(
            { checkOverlayArrived(targetPackage, checkSeq) },
            BlockLaunchGate.OVERLAY_ARRIVAL_CHECK_MS
        )
        applicationContext.startActivity(overlayIntent)
        return true
    }

    /**
     * The arrival check for the launch numbered [checkSeq]: if the blocked app itself owns the
     * active window, the block we launched is not in front of it, so re-assert it.
     *
     * The re-assertion is an EVALUATION, never a replay of the launched decision (issue #50's
     * stale overlay): a Delay the user has since completed, an emergency pass, a rule switched off
     * all answer it the ordinary way. It mirrors the bypass branch in [onAccessibilityEvent], whose
     * event this case never gets: the overlay flag is dropped, and the foreground claim is set from
     * the window the screen just reported, as #7's verified content-change switch sets it.
     *
     * The tap is not counted twice: the arrival never ended, so the caller's `claimConfrontation`
     * finds it already counted (and a re-show restores it, #143).
     */
    private fun checkOverlayArrived(targetPackage: String, checkSeq: Long) {
        val guard = entryPoint.blockLaunchGuard()
        val activeWindowPackage = activeWindowPackageOrNull()
        when (guard.arrivalVerdict(targetPackage, checkSeq, activeWindowPackage)) {
            BlockLaunchGate.ArrivalVerdict.RESCUE -> {
                log.i(
                    "block overlay not in front of its target, re-evaluating package=$targetPackage " +
                        "reason=buried_by_target ${guard.stateDescription()}"
                )
                guard.onArrivalRescue(targetPackage)
                applyForegroundSignal(ForegroundSignal.AppWindow(targetPackage))
                markOverlayInactive()
                lastEvalTime = 0L
                evaluateForegroundPackage(targetPackage)
            }
            BlockLaunchGate.ArrivalVerdict.SPENT -> log.w(
                "block overlay still not in front of its target after " +
                    "${BlockLaunchGate.MAX_ARRIVAL_RESCUES} re-evaluations, giving up " +
                    "package=$targetPackage ${guard.stateDescription()}"
            )
            BlockLaunchGate.ArrivalVerdict.UNVERIFIED -> log.i(
                "block overlay arrival unverified package=$targetPackage reason=no_active_window"
            )
            BlockLaunchGate.ArrivalVerdict.NOT_BURIED,
            BlockLaunchGate.ArrivalVerdict.SUPERSEDED,
            BlockLaunchGate.ArrivalVerdict.MOVED_ON -> Unit
        }
    }

    /**
     * @param packageName what the block is ATTRIBUTED to: the app whose rule matched. Drives the
     *   `UsageEvent`, the overlay's app label and the PiP session record. For a web block this is
     *   the rule's app (Instagram), not the browser, so a website block still shows up in that
     *   app's stats and the overlay still names the app the user recognises.
     *   The in-app feature, when there is one, is read off [BlockDecision.Block.feature]: it is
     *   the deciding rule's, never the calling path's (#131).
     * @param web set when the block happened on a website. Carries the browser (the app the user is
     *   actually in, and therefore what a passthrough grant or an emergency pass must apply to) and
     *   the domain (so the grant is scoped to the site, not the whole browser).
     */
    private suspend fun handleDecision(
        decision: BlockDecision,
        packageName: String,
        web: WebBlockContext? = null
    ) {
        when (decision) {
            is BlockDecision.Block -> {
                // Both keys from the decision alone (#131): the foreground path, the feature
                // detector and the #58 deferred re-evaluation can all surface the SAME rule for one
                // tap, and only a key they all agree on lets the gate see one block.
                val identity = BlockLaunchGate.identityOf(decision, packageName, web?.domain)
                log.i(
                    "handling block package=$packageName mode=${decision.mode} " +
                        "delaySeconds=${decision.delaySeconds} grayscale=${decision.grayscale} " +
                        "feature=${decision.feature}"
                )

                // THE GATE, AND IT IS AHEAD OF THE `UsageEvent` DELIBERATELY (issue #31).
                //
                // This function is the far side of a coroutine: `evaluateForegroundPackage` decided
                // the user was in this app, then handed off to the IO scope for a rule lookup, a
                // usage read and sometimes a URL-bar read, while foreground changes kept arriving on
                // the main thread. By the time we get here the premise may be false, the reporter's
                // words are "a race between asynchronous rule evaluation and foreground changes".
                //
                // Recording the block and then refusing to show it would be worse than either
                // outcome: the all-time Blocked count would climb for overlays nobody ever saw,
                // which is exactly the stat inflation issue #19 measured (+11 in one incident).
                // So the gate runs before grayscale, before the row, before everything.
                val launched = launchBlockOverlay(
                    targetPackage = web?.browserPackage ?: packageName,
                    attributedPackage = packageName,
                    // THE #50 CASE ITSELF. A daily limit raised between two launches changes this
                    // decision from the daily-limit HARD_BLOCK to an ordinary DELAY, and until the
                    // gate could see that, the fresh launch was refused as a duplicate of the
                    // screen the user was trying to get past.
                    decisionKey = identity.decisionKey,
                    webDomain = web?.domain
                ) {
                    putExtra(BlockOverlayActivity.EXTRA_BLOCK_MODE, decision.mode.name)
                    putExtra(BlockOverlayActivity.EXTRA_DELAY_SECONDS, decision.delaySeconds)
                    putExtra(BlockOverlayActivity.EXTRA_PACKAGE_NAME, packageName)
                    putExtra(BlockOverlayActivity.EXTRA_FEATURE_KEY, decision.feature)
                    putExtra(BlockOverlayActivity.EXTRA_RULE_NAME, decision.ruleName)
                    putExtra(BlockOverlayActivity.EXTRA_NUKE, decision.nuke)
                    putExtra(
                        BlockOverlayActivity.EXTRA_KEEP_PASS_ON_SHORT_TRIPS,
                        decision.keepPassOnShortTrips
                    )
                    web?.let {
                        putExtra(BlockOverlayActivity.EXTRA_PASSTHROUGH_PACKAGE, it.browserPackage)
                        putExtra(BlockOverlayActivity.EXTRA_WEB_DOMAIN, it.domain)
                    }
                    decision.dailyTimeRemainingMs?.let {
                        putExtra(BlockOverlayActivity.EXTRA_DAILY_TIME_REMAINING_MS, it)
                    }
                    decision.dailyLimitMinutes?.let {
                        putExtra(BlockOverlayActivity.EXTRA_DAILY_LIMIT_MINUTES, it)
                    }
                    if (decision.dailyLimitSurfaceOnly) {
                        putExtra(BlockOverlayActivity.EXTRA_DAILY_LIMIT_SURFACE_ONLY, true)
                    }
                    decision.until?.let { putExtra(BlockOverlayActivity.EXTRA_UNTIL, it) }
                    // When the block ends by the clock (#170): the screen closes itself then.
                    decision.endsAt?.let { putExtra(BlockOverlayActivity.EXTRA_ENDS_AT, it) }
                    decision.allApps?.let {
                        putExtra(
                            BlockOverlayActivity.EXTRA_ALL_APPS_EXCEPT_PACKAGES,
                            it.exceptPackages.toTypedArray()
                        )
                        putExtra(
                            BlockOverlayActivity.EXTRA_ALL_APPS_EXCEPT_GROUPS,
                            it.exceptGroupNames.toTypedArray()
                        )
                        putExtra(
                            BlockOverlayActivity.EXTRA_ALL_APPS_ALLOWED_PACKAGES,
                            it.allowedPackages.toTypedArray()
                        )
                        putExtra(
                            BlockOverlayActivity.EXTRA_ALL_APPS_EXCEPT_GROUP_IDS,
                            it.exceptGroupIds.toLongArray()
                        )
                    }
                }
                if (!launched) return

                if (decision.grayscale) {
                    entryPoint.grayscaleManager().enableGrayscale()
                    grayscaleActiveForPackage = packageName
                }

                // ONE CONFRONTATION PER ARRIVAL (issue #36), and it sits BELOW the launch and below
                // grayscale on purpose: this refuses a ROW, never a block. The overlay is already
                // on its way, and it should be -- somebody still sitting in a blocked app should go
                // on meeting the block. What must not go on is the COUNT rising for a confrontation
                // the user never walked into.
                //
                // The 2500-in-a-day report is what happens without it. Nothing above this line
                // answers "has the user arrived here since the last time we counted them", so every
                // mechanism that can re-launch an overlay by itself -- an overlay stopped and
                // finished by a screen-off or a re-fronting app, a re-delivery through
                // `onNewIntent`, the walk-away fail-safe popping the app back, and since v1.18.4
                // the 30-second foreground clock behind a spent daily budget -- also re-counted it,
                // once per iteration, for as long as it ran.
                val counted = entryPoint.blockLaunchGuard().claimConfrontation(
                    targetPackage = web?.browserPackage ?: packageName,
                    key = identity.confrontationKey
                )
                if (!counted) {
                    log.i(
                        "block shown but NOT counted package=$packageName " +
                            "reason=already_counted_this_arrival feature=${decision.feature} " +
                            "domain=${web?.domain}"
                    )
                    return
                }

                entryPoint.usageRepository().logEvent(
                    UsageEvent(
                        packageName = packageName,
                        wasBlocked = true,
                        blockMode = decision.mode.name
                    )
                )
            }

            is BlockDecision.Allow -> {
                // The rules no longer block it (a rule turned off, a schedule ended): a cover left
                // over its floating window would be a block nothing asked for (issue #71).
                floatingCover.hideIfCovering(web?.browserPackage ?: packageName)
                entryPoint.usageRepository().logEvent(
                    UsageEvent(packageName = packageName)
                )
            }
        }
    }

    /**
     * The foreground clock says [packageName]'s daily budget has run out while the user is still
     * sitting in it (v1.18.4). RE-EVALUATE, and let the ordinary block path do the rest.
     *
     * ## Why this re-evaluates instead of launching the overlay itself
     * The clock's trigger is read off `CounterCacheRefresher`, which is a snapshot refreshed on a
     * 10-second timer -- so "the budget is spent" is a belief that can be up to ten seconds stale,
     * and acting on it directly is the [#50](https://github.com/astraedus/nudge/issues/50) shape:
     * a user who has just RAISED their limit (or switched the rule off) would be blocked with the
     * old one, from a timer, with nothing they did to trigger it. Asking
     * `EvaluateBlockUseCase` re-derives the answer from the database, which also means the schedule
     * window, the rule's enabled flag and the usage read are all the CURRENT ones.
     *
     * It also means there is exactly one enforcement path in this service: the reason the
     * daily-limit block wrote no `UsageEvent` for two versions (`docs/BACKLOG.md`) was that it was a
     * SECOND implementation of "block this app", and a second implementation is what drifts. The
     * row, the `claimConfrontation` arrival invariant, grayscale and the launch gate now come from
     * [handleDecision] for free.
     *
     * ## It may only ever ESCALATE to a HARD_BLOCK
     * If the rules no longer say hard-block, this does nothing at all -- and in particular it must
     * never act on a DELAY/HOLD/BREATHING answer. A budget that turns out NOT to be spent would
     * otherwise put a countdown in front of someone who is already inside the app and has done
     * nothing, which is a worse bug than the one this fixes. Same failure direction as the rest of
     * the clock: when the evidence has gone stale, do nothing.
     */
    private suspend fun enforceExhaustedBudget(packageName: String) {
        // A BROWSER IS RE-DERIVED THE WAY ITS ENTRY PATH DERIVES IT (#192). Its own rule is
        // websites-only there, so evaluating it here as an app hard-blocked the whole browser on
        // any site once the limit ran out. `evaluateSpentBudget` routes a browser like
        // [evaluateBrowser] (a group or All apps rule as an app, then the site on screen) and
        // every other package through `invoke`, exactly as before.
        val browser = entryPoint.webDomainDetector().isBrowser(packageName)
        val urlBarText = if (browser) currentUrlBarText(packageName) else null
        val spent = entryPoint.evaluateBlockUseCase().evaluateSpentBudget(
            packageName,
            browser = browser,
            urlBarText = urlBarText,
            // A limit narrowed to a feature blocks that feature (#190), so the engine is told
            // which one is on screen.
            detectedFeature = if (browser) null else featureOnScreen(packageName)
        )
        val decision = spent.decision
        if (decision !is BlockDecision.Block || decision.mode != BlockMode.HARD_BLOCK) {
            log.i(
                "daily limit NOT enforced package=$packageName " +
                    "reason=rules_disagree site=${spent.webDomain} decision=$decision"
            )
            return
        }
        // Only now, as the block goes up: a completed delay/hold/breathing grant suppresses the
        // EVENT path, so it must not outlive the budget or the user walks straight back in. It used
        // to be cleared on every tick, before anything was decided, which on a browser revoked a
        // finished website delay every 30 seconds on a page no spent budget blocks.
        entryPoint.passthroughManager().clear()
        val site = spent.webDomain
        if (site == null) {
            // The browser itself is blocked (a group's limit), so a web session's clock must not
            // keep running behind the overlay; same as [evaluateBrowser]'s app block.
            if (browser) endWebSession("browser_blocked_as_app")
            handleDecision(decision, packageName)
        } else {
            handleDecision(
                decision = decision,
                packageName = spent.trackingPackage ?: packageName,
                web = WebBlockContext(packageName, site)
            )
        }
    }

    /** The URL bar text of [browserPackage] on screen now, null when it cannot be read. */
    private suspend fun currentUrlBarText(browserPackage: String): String? {
        val rootNode = withContext(Dispatchers.Main) {
            try { rootInActiveWindow } catch (_: Exception) { null }
        }
        return entryPoint.webDomainDetector().detectUrl(rootNode, browserPackage)
    }

    /**
     * Hide the awareness overlays the app now in front did NOT ask for.
     *
     * `clearOverlays` does this for an app with no cache entry at all; this is the same job for a
     * TRACKED app that wants none of them, which nothing did. It was reachable before v1.18.4 only
     * for a time-kick-only rule; a daily limit alone now puts a package in the cache, so walking
     * from a counter app into one with a plain budget would otherwise leave the previous app's
     * counter floating over it.
     *
     * Deliberately asks the entry what it WANTS rather than testing membership -- membership is the
     * question that stopped answering this one.
     */
    private fun hideUnwantedAwarenessOverlays(packageName: String) {
        try {
            if (!counterCache.isCounterEnabled(packageName)) interactionHandler.hideCounter()
            if (counterCache.getEntry(packageName)?.showTimeRemaining != true) {
                timeRemainingHandler.hide()
            }
        } catch (e: Exception) {
            log.w("awareness overlay hide failed package=$packageName", e)
        }
    }

    /**
     * Starts (or keeps) the periodic foreground-time clock for [packageName], or stops it if this
     * app has nothing clock-driven configured.
     *
     * Why a clock at all: every other awareness path in this service is edge-triggered by
     * accessibility events, which is fine for counting taps and scrolls but useless for a user
     * watching passively — no events means no ticks means a time-based auto-kick that never fires
     * and a daily limit that is only noticed the next time something happens to be tapped. One
     * timer per foreground app closes that hole for both.
     *
     * Idempotence, the immediate first tick, the per-tick exception guard and the start/stop logging
     * all live in [ForegroundClock] — see that class for why the inline loop this replaced was a
     * silent single-point-of-failure.
     */
    private fun updateForegroundTimeTicker(packageName: String) {
        val entry = counterCache.getEntry(packageName)
        if (entry == null || !entry.needsForegroundTimeTick) {
            stopForegroundTimeTicker("no_clock_config")
            return
        }
        foregroundClock.start(packageName) { tickForegroundTime(it) }
    }

    /**
     * Stops the foreground-time clock, if there is one yet.
     *
     * The guard is not defensive noise: [onDestroy] calls this, and a service can be created and
     * destroyed without [onServiceConnected] ever running (install-over, force stop, a
     * memory-pressure kill and rebind, a fast permission toggle). Reading the unassigned `lateinit`
     * threw out of `onDestroy`, which Android records as a **crashed** accessibility service — and
     * a crashed service is never rebound, so every rule silently stopped enforcing with nothing
     * shown to the user ([#57](https://github.com/astraedus/nudge/issues/57)). Same shape as
     * [hideAllOverlays]'s guards; `ServiceTeardownContractTest` discovers new instances of it.
     */
    private fun stopForegroundTimeTicker(reason: String) {
        if (::foregroundClock.isInitialized) foregroundClock.stop(reason)
    }

    /**
     * One pass of the foreground-time clock: read usage once, feed the time-based auto-kick and the
     * usage reminder (#77), then refresh the time-remaining overlay / daily-limit block.
     *
     * Runs on the service's IO scope (the usage read is a binder call); anything touching the
     * WindowManager is hopped to Main.
     */
    private suspend fun tickForegroundTime(packageName: String) {
        // A disabled Nudge behaves as if uninstalled — same invariant as the synchronous gate in
        // onAccessibilityEvent, re-checked here because this runs on a timer, not on an event.
        if (!globalEnabledCached) return

        // The daily pass promises uninterrupted minutes; it overrides the time trigger exactly as
        // it already overrides rule evaluation and the auto-kick cooldown.
        if (entryPoint.emergencyPassManager().isPassActive(packageName)) return

        // Still in front: the feature being counted, if any, still is too (#190).
        surfaceTime.confirm(packageName)

        when (val verdict = autoKickTimeHandler.tick(packageName)) {
            AutoKickTimeHandler.Verdict.Kick -> {
                withContext(Dispatchers.Main) {
                    autoKickExecutor.kick(packageName, reason = "session time")
                }
                // The user is on their way home; the next foreground event restarts the clock.
                stopForegroundTimeTicker("auto_kicked")
                return
            }
            // The usage reminder (#77): one notification, already recorded as this session's one,
            // and nothing else changes -- the clock keeps running for the kick and the limit.
            // NotificationManager is thread-safe, so this stays on the IO tick.
            is AutoKickTimeHandler.Verdict.Remind -> UseReminderNotifier.notify(
                applicationContext,
                UseReminder(appLabelFor(packageName), verdict.minutes)
            )
            AutoKickTimeHandler.Verdict.None -> Unit
        }

        withContext(Dispatchers.Main) { timeRemainingHandler.maybeUpdate(packageName) }
    }

    /** The user-visible name of [packageName] for a notification, or the package itself. */
    private fun appLabelFor(packageName: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: Exception) {
        packageName
    }

    private fun refreshCounterCacheIfNeeded() {
        val now = System.currentTimeMillis()
        serviceScope.launch {
            val refreshed = counterCache.refreshIfNeeded(now) { loadCounterCacheEntries() }
            if (refreshed) {
                log.d("counter cache refreshed packages=${counterCache.snapshot().size}")
            }
        }
    }

    private suspend fun loadCounterCacheEntries(): Map<String, CounterCacheEntry> {
        // Which packages get an entry, and with what, is `CounterCacheCoverage` (pure,
        // `CounterCacheGroupEntriesTest` + `CounterCacheCoverageDriftTest`): every app ANY enabled
        // rule covers, group and All apps rules included (#146), asked of the same resolver and the
        // same snapshot block evaluation reads, so the clock runs for exactly the apps whose
        // evaluation finds the rule. The per-rule predicate is still DERIVED from
        // `CounterCacheEntry.needsForegroundTimeTick` (`CounterCacheRefresher.entryFor`), so a new
        // clock consumer cannot be filtered out here. Website entries are unchanged: keyed per site,
        // gated on the resolved WEB mode (#21).
        //
        // The device lists are read only when a rule that wants an entry can reach past its own
        // package (a group, a category group, All apps); all three are in-memory caches once warm.
        val essentials = entryPoint.essentialApps()
        return CounterCacheCoverage.load(
            snapshot = entryPoint.ruleSnapshotSource().current(),
            readLaunchable = {
                entryPoint.installedAppsRepository().getInstalledApps().associate { it.packageName to it.category }
            },
            readEssentials = { essentials.current() },
            readBrowsers = { essentials.browsers() }
        )
    }

    override fun onInterrupt() {}

    /**
     * Teardown, as a sequence of steps that cannot take each other — or the service — down.
     *
     * Every statement goes through [ServiceTeardown] rather than running bare, because a throw out
     * of `onDestroy` is the worst failure this app has: Android reports *"Unable to stop service"*
     * and lists the component under `Crashed services:`, it is never rebound, and **every rule
     * becomes a silent no-op** ([#57](https://github.com/astraedus/nudge/issues/57)). It also skips
     * whatever teardown came after it — before this, an uninitialised clock on the third line meant
     * the scope was never cancelled and the overlay managers kept a dead service as their context.
     *
     * Nothing here is allowed to depend on a completed [onServiceConnected]: a service can be
     * created and destroyed without one. The ordering that *is* load-bearing is unchanged — the
     * instance is cleared first (so anything reading connection state during the rest of teardown
     * gets the truth), and the scope is cancelled last.
     */
    override fun onDestroy() {
        super.onDestroy()
        val teardown = ServiceTeardown { step, error ->
            // runCatching: `entryPoint` is a lazy Hilt lookup, and a logger that throws while
            // reporting a teardown failure must not become the crash it was reporting.
            runCatching { log.e("teardown step failed step=$step", error) }
        }
        teardown.step("clear_instance") { if (instance === this) instance = null }
        // The other direction: blocking has just stopped, and a screen sitting on a green tick
        // needs to stop claiming otherwise.
        teardown.step("connection_signal") { AccessibilityConnectionSignal.onConnectionChanged() }
        teardown.step("stop_foreground_clock") { stopForegroundTimeTicker("service_destroyed") }
        teardown.step("end_web_session") { endWebSession("service_destroyed") }
        // Writes what was counted; at worst the last batch is lost, which only gives time back.
        teardown.step("stop_surface_time") { surfaceTime.stop() }
        // The observer and receiver may never have registered (registration failed, or the connect
        // never happened) — unregistering an unregistered one throws, and is nothing to report.
        teardown.step("unregister_ime_observer") {
            contentResolver.unregisterContentObserver(imeSettingObserver)
        }
        teardown.step("unregister_screen_off_receiver") { unregisterReceiver(screenOffReceiver) }
        teardown.step("unregister_unlock_receiver") { unregisterReceiver(unlockReceiver) }
        teardown.step("unregister_shutdown_receiver") { unregisterReceiver(shutdownReceiver) }
        teardown.step("unregister_time_change_receiver") { unregisterReceiver(timeChangeReceiver) }
        teardown.step("cancel_schedule_boundary_watch") { boundaryWatch.cancel() }
        teardown.step("phone_nudge_stop") {
            phoneNudgeHandler.removeCallbacks(phoneNudgeRunnable)
            phoneNudge.reset()
        }
        teardown.step("unregister_camera_callback") {
            try {
                (getSystemService(android.content.Context.CAMERA_SERVICE) as
                    android.hardware.camera2.CameraManager).unregisterAvailabilityCallback(
                    cameraAvailabilityCallback
                )
            } catch (_: Exception) {
            }
        }
        teardown.step("clear_sitting_reaction") { entryPoint.passthroughManager().setSittingReaction(null) }
        teardown.step("clear_hand_back_reaction") { entryPoint.passthroughManager().setHandBackReaction(null) }
        teardown.step("clear_counter_overlay") { entryPoint.counterOverlayManager().clearServiceContext() }
        teardown.step("clear_time_remaining_overlay") {
            entryPoint.timeRemainingOverlayManager().clearServiceContext()
        }
        teardown.step("clear_tab_cover_overlay") { entryPoint.tabCoverOverlayManager().clearServiceContext() }
        teardown.step("clear_floating_cover") { floatingCover.clearServiceContext() }
        // A trailing WINDOWS_CHANGED read may still be queued; it must not run against a dead service.
        teardown.step("cancel_window_reads") {
            windowReadHandler.removeCallbacksAndMessages(null)
            trailingWindowReadPosted = false
            pendingFloatingTarget = null
            floatingSettle.reset()
        }
        teardown.step("clear_passthrough_instance") { passthroughManagerInstance = null }
        teardown.step("disable_grayscale") {
            if (grayscaleActiveForPackage != null) {
                entryPoint.grayscaleManager().disableGrayscale()
                grayscaleActiveForPackage = null
            }
        }
        teardown.step("cancel_scope") { serviceScope.cancel() }
    }
}

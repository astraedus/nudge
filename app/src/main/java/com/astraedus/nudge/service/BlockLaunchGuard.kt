package com.astraedus.nudge.service

import android.os.SystemClock
import com.astraedus.nudge.domain.block.BlockLaunchGate
import com.astraedus.nudge.domain.events.A11yEventType
import com.astraedus.nudge.domain.events.ForegroundSignal
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the state [BlockLaunchGate] decides on: what is in front, and whether a walk-away's
 * "go home" is still in flight.
 *
 * A `@Singleton` rather than fields on the accessibility service because it has two writers in two
 * classes. The foreground comes from the service's one classification; the walk-away is armed by
 * `BlockOverlayActivity` at the instant the user taps "I changed my mind", which is a different
 * object with a different lifetime. That is exactly the split
 * [PassthroughManager] already has (a grant is earned in the activity, the sitting is moved by the
 * service), and it is held the same way for the same reason: the two must not be able to drift.
 *
 * Every field is `@Volatile` and every mutation is a single reference write. The writers are on the
 * main thread (accessibility dispatch, and the activity), the reader is on the service's IO scope
 * where a decision finishes, so a read is a snapshot and can be nothing else.
 */
@Singleton
class BlockLaunchGuard @Inject constructor() {

    /**
     * The last package observed genuinely in front, or null before the first such observation.
     *
     * Deliberately NOT `NudgeAccessibilityService.lastPackage`, which looks like the same thing and
     * is not: that field is the debounce cursor for `evaluateForegroundPackage`, it is advanced by
     * `clearOverlays` for reasons that have nothing to do with what is on screen, and it is left
     * deliberately untouched by paths that early-return. Reusing it here would be one field
     * answering two questions, which is the trap this subsystem has sprung on three times already
     * (`docs/architecture/foreground-detection.md`).
     */
    @Volatile
    var foregroundPackage: String? = null
        private set

    @Volatile
    private var walkAway: BlockLaunchGate.WalkAway? = null

    /**
     * The overlay we have started and not yet seen on screen.
     *
     * Resolved by evidence from the overlay itself ([onOverlayShown], called from its `onResume`)
     * rather than by watching for a Nudge window in the accessibility stream. The stream cannot tell
     * us: the overlay TASK's first window arrives ~600ms before the overlay does and carries a
     * framework class name, and `className.startsWith(ownPackageName)` cannot separate them either,
     * because this app's applicationId (`dev.astraedus.nudge`) is not the prefix of its class names
     * (`com.astraedus.nudge.*`). The activity knows when it is on screen; asking it is both simpler
     * and correct.
     */
    @Volatile
    private var pendingOverlay: BlockLaunchGate.PendingOverlay? = null

    /**
     * The confrontations already COUNTED for the arrival the user is currently in (issue #36).
     *
     * Every other field here governs whether an overlay is SHOWN. This one governs only whether a
     * `UsageEvent` is WRITTEN, which is a different question that had no owner until 2500
     * interventions landed in one day: a row was written whenever a launch happened, so every
     * mechanism that could re-launch an overlay on its own could also re-count it. See
     * [BlockLaunchGate.Arrival].
     */
    @Volatile
    private var arrival: BlockLaunchGate.Arrival? = null

    /** Launch attempts for one target with no departure in between. [BlockLaunchGate.LaunchStorm]. */
    @Volatile
    private var storm: BlockLaunchGate.LaunchStorm? = null

    /**
     * A launch we refused because the foreground had moved, waiting for its target to settle
     * ([BlockLaunchGate.DeferredLaunch], issue #58).
     *
     * The one piece of state here written from the IO scope: a decision finishes there, the gate
     * refuses it there, and the settle that redeems it arrives on the main thread. `@Volatile` plus
     * the `@Synchronized` mutators is the same discipline every other field in this class has, for
     * the same reason.
     */
    @Volatile
    private var deferredLaunch: BlockLaunchGate.DeferredLaunch? = null

    /**
     * The block most recently put on screen, for the arrival check that confirms it is in front
     * (`BlockLaunchGate.OVERLAY_ARRIVAL_CHECK_MS`). Numbered by [launchSeqs] so a check posted for a
     * launch that a later one replaced stands down instead of acting twice.
     */
    @Volatile
    private var arrivalWatch: BlockLaunchGate.ArrivalWatch? = null

    private val launchSeqs = java.util.concurrent.atomic.AtomicLong(0L)

    /** Why the last arrival ended. Diagnostic only; it appears in the storm line. */
    @Volatile
    private var lastDepartureReason: String = "none"

    /** Hands out [BlockLaunchGate.PendingOverlay.id]s. Monotonic, so an id is never reused. */
    private val overlayIds = java.util.concurrent.atomic.AtomicLong(0L)

    /**
     * Apply the ONE classification the service made for this event.
     *
     * Called from the same place, and only from the same place, that feeds the sitting model, so
     * "what is in front" cannot fall out of step with "is the user still in this sitting", and no
     * future early return can skip one but not the other. Pinned by
     * `EventDispatchOrderContractTest`.
     */
    // Synchronized since #143 made this a read-modify-write of [pendingOverlay], which the IO
    // scope also writes ([onOverlayLaunched]); a lost update there would forget a fresh launch.
    @Synchronized
    fun onForegroundSignal(signal: ForegroundSignal) {
        // FIRST, and with the arrival as it stands BEFORE this signal (#143): a window that buries
        // an overlay still on its way to the screen also ends the arrival two lines down, and the
        // re-show that follows must be able to put that arrival back rather than count it again.
        pendingOverlay = BlockLaunchGate.pendingOverlayAfterSignal(signal, pendingOverlay, arrival)
        foregroundPackage = BlockLaunchGate.foregroundAfter(signal, foregroundPackage)
        walkAway = BlockLaunchGate.walkAwayAfter(signal, walkAway)
        arrival = BlockLaunchGate.arrivalAfterSignal(signal, arrival)
        storm = BlockLaunchGate.stormAfterSignal(signal, storm)
        deferredLaunch = BlockLaunchGate.deferredLaunchAfterSignal(signal, deferredLaunch)
        arrivalWatch = BlockLaunchGate.arrivalWatchAfterSignal(signal, arrivalWatch)
    }

    /**
     * Is this event the settle that redeems a launch we dropped because the foreground had moved?
     * Consumes the deferral, so one drop buys at most one re-evaluation (issue #58).
     *
     * Called from the service's dispatch, AFTER [onForegroundSignal] has applied the same signal:
     * the deferral's departure rule keeps it alive across a window event for its own target, which
     * is precisely the event being asked about here.
     */
    @Synchronized
    fun redeemDeferredLaunch(eventType: A11yEventType, signal: ForegroundSignal): Boolean {
        val redeemed = BlockLaunchGate.isDeferredLaunchRedeemed(
            deferred = deferredLaunch,
            eventType = eventType,
            signal = signal,
            nowMs = nowMs()
        )
        if (redeemed) deferredLaunch = null
        return redeemed
    }

    /**
     * The foreground left the blocked app by a route the accessibility stream cannot describe.
     *
     * There are exactly two, and both are real departures the user made: Nudge's own MAIN app
     * window coming forward (the stream classifies that as [ForegroundSignal.OwnUi], which is also
     * what our block overlay is, and only `isOwnAppWindowEvent` can tell them apart), and the
     * screen going off (`ACTION_SCREEN_OFF`, which is a broadcast and not an accessibility event at
     * all -- the same evidence `SittingTracker.SCREEN_OFF` runs on).
     *
     * Both end the ARRIVAL, which means the next block for that app is a fresh confrontation and
     * owes a row. Enforcement is unaffected either way.
     */
    @Synchronized
    fun onDeparture(reason: String) {
        if (arrival == null && storm == null && deferredLaunch == null && arrivalWatch == null) return
        arrival = null
        storm = null
        arrivalWatch = null
        // A departure the stream cannot describe is still a departure, so a block we owed the user
        // on their way INTO this app is no longer owed (issue #58). Same rule the ordinary signals
        // get in `BlockLaunchGate.deferredLaunchAfterSignal`; this is the route for the two that
        // never reach it.
        deferredLaunch = null
        lastDepartureReason = reason
    }

    /**
     * The user tapped "I changed my mind" (or pressed back) on the block overlay for [packageName],
     * and a "go home" has been dispatched.
     *
     * [packageName] is the package the user is sitting IN, the browser for a web block, because
     * that is whose window is about to resurface underneath the finishing overlay, and whose
     * re-entry must not be read as a fresh arrival.
     *
     * Also armed when a timed session's "Done?" screen is about to cover [packageName] (#261), for
     * the same reason: that app is on its way out, and its trailing events are not an arrival.
     */
    fun onWalkAwayStarted(packageName: String) {
        if (packageName.isBlank()) return
        walkAway = BlockLaunchGate.WalkAway(packageName, nowMs())
    }

    /**
     * The walk-away from [packageName] has arrived somewhere that is allowed to be judged on its
     * own: another screen of the SAME app (#189), which no window event can tell the gate.
     */
    @Synchronized
    fun onWalkAwayLanded(packageName: String) {
        if (walkAway?.packageName == packageName) walkAway = null
    }

    /**
     * A block overlay for [packageName] has been started, and has not reached the screen yet.
     *
     * @param decisionKey [BlockLaunchGate.decisionFingerprint] for the block being shown, so the
     *   NEXT launch for this package can ask whether it is the same one (issue #50).
     */
    @Synchronized
    fun onOverlayLaunched(packageName: String, decisionKey: String) {
        val current = pendingOverlay
        pendingOverlay = BlockLaunchGate.pendingOverlayAfterLaunch(
            pending = current,
            target = packageName,
            nowMs = nowMs(),
            id = if (current != null && current.packageName == packageName && current.windowShown) {
                current.id
            } else {
                overlayIds.incrementAndGet()
            },
            decisionKey = decisionKey
        )
    }

    /**
     * The overlay [decide] answered [BlockLaunchGate.Decision.RESHOW_HIDDEN] for is being brought
     * back to the front ([#143](https://github.com/astraedus/nudge/issues/143)).
     *
     * Same overlay, same id, on its way to the screen again; and same confrontation, so the arrival
     * the burying window ended is put back (merged with anything counted since) and the claim that
     * follows the re-show finds this tap already counted.
     */
    @Synchronized
    fun onOverlayReshown(packageName: String) {
        val pending = pendingOverlay ?: return
        if (pending.packageName != packageName) return
        arrival = BlockLaunchGate.arrivalAfterReshow(arrival, pending.displacedArrival)
        pendingOverlay = BlockLaunchGate.pendingOverlayAfterReshow(pending, nowMs())
    }

    /**
     * A launch or re-show of the overlay over [targetPackage] has just been handed to the platform.
     * @return the number the arrival check posted for it must quote; see [arrivalVerdict].
     */
    @Synchronized
    fun armArrivalCheck(targetPackage: String): Long {
        val seq = launchSeqs.incrementAndGet()
        arrivalWatch = BlockLaunchGate.arrivalWatchAfterLaunch(arrivalWatch, targetPackage, seq)
        return seq
    }

    /**
     * Is the overlay launched as [checkSeq] the thing in front of [targetPackage]?
     * [activeWindowPackage] is the package owning the active window, null when unreadable.
     */
    fun arrivalVerdict(
        targetPackage: String,
        checkSeq: Long,
        activeWindowPackage: String?
    ): BlockLaunchGate.ArrivalVerdict = BlockLaunchGate.arrivalVerdict(
        watch = arrivalWatch,
        checkSeq = checkSeq,
        target = targetPackage,
        activeWindowPackage = activeWindowPackage
    )

    /**
     * The arrival check found [targetPackage] in front of its own block and is about to re-assert
     * it: spend one rescue, and mark an overlay that never reached the screen as displaced so the
     * re-block is a re-show rather than a refusal (`BlockLaunchGate.pendingOverlayAfterRescue`).
     */
    @Synchronized
    fun onArrivalRescue(targetPackage: String) {
        arrivalWatch = arrivalWatch
            ?.takeIf { it.targetPackage == targetPackage }
            ?.let { it.copy(rescues = it.rescues + 1) }
        pendingOverlay = BlockLaunchGate.pendingOverlayAfterRescue(pendingOverlay, targetPackage, arrival)
    }

    /**
     * The id of the overlay currently in flight, read by `BlockOverlayActivity` as it renders so it
     * can later say which overlay it was. [BlockLaunchGate.NO_OVERLAY_ID] when there is none.
     */
    fun currentOverlayId(): Long = pendingOverlay?.id ?: BlockLaunchGate.NO_OVERLAY_ID

    /**
     * The block overlay is on screen (reported from `BlockOverlayActivity.onResume`).
     *
     * Only from here on can a window event for the blocked app mean the user got PAST the overlay;
     * before it, the app is simply still starting up underneath one that has not arrived.
     */
    fun onOverlayShown() {
        pendingOverlay = BlockLaunchGate.pendingOverlayAfter(pendingOverlay, overlayShown = true)
    }

    /**
     * The overlay instance holding [overlayId] is gone; there is nothing pending to protect.
     *
     * Identified rather than unconditional: see [BlockLaunchGate.pendingOverlayAfterDismissal].
     */
    @Synchronized
    fun onOverlayDismissed(overlayId: Long) {
        pendingOverlay = BlockLaunchGate.pendingOverlayAfterDismissal(pendingOverlay, overlayId)
    }

    /**
     * Claim the right to write a `UsageEvent` for this confrontation, or report that this arrival
     * has already been counted for it (issue #36).
     *
     * **This never refuses a block, only a row.** The caller has already shown the overlay by the
     * time it gets here, and it must go on showing it: someone still sitting in a blocked app
     * should keep meeting the block. What must not keep happening is the COUNT rising for a
     * confrontation the user never walked into.
     *
     * @param targetPackage the app the user is sitting in (the browser, for a web block) -- the
     *   same package [decide] compares against the foreground, and the one whose departure opens
     *   the next arrival.
     * @param key [BlockLaunchGate.confrontationKey] for what the user actually ran into.
     * @return true when a row is owed.
     */
    @Synchronized
    fun claimConfrontation(targetPackage: String, key: String): Boolean {
        if (!BlockLaunchGate.isNewConfrontation(arrival, targetPackage, key)) return false
        arrival = BlockLaunchGate.arrivalAfterConfrontation(arrival, targetPackage, key)
        return true
    }

    /**
     * Record one launch ATTEMPT for [targetPackage] and return the storm line to log, if this is
     * the attempt that crosses [BlockLaunchGate.STORM_LAUNCH_THRESHOLD].
     *
     * Attempts, not launches: a run the gate keeps dropping writes no rows and so is invisible in
     * the stats, which after this change is exactly where a new loop would hide.
     */
    @Synchronized
    fun onLaunchAttempt(
        targetPackage: String,
        decision: BlockLaunchGate.Decision
    ): BlockLaunchGate.StormReport? {
        val now = nowMs()
        val next = BlockLaunchGate.stormAfterLaunch(storm, targetPackage, decision, now)
        val report = BlockLaunchGate.stormReport(next, now)
        storm = if (report == null) next else next.copy(reported = true)
        // Every launch attempt already passes through here with its verdict, which makes it the one
        // place that can see a block refused because we raced ourselves -- and therefore the one
        // place that can remember to finish it (issue #58).
        deferredLaunch = BlockLaunchGate.deferredLaunchAfterDecision(
            deferred = deferredLaunch,
            decision = decision,
            target = targetPackage,
            nowMs = now
        )
        return report
    }

    /** One line of everything the storm log needs that is not in the report itself. */
    fun stateDescription(): String {
        val pending = pendingOverlay
        return "foreground=$foregroundPackage " +
            "pendingOverlay=" + (
                pending?.let {
                    "${it.packageName}(shown=${it.windowShown},displaced=${it.displaced}," +
                        "age=${nowMs() - it.launchedAtMs}ms)"
                } ?: "none"
                ) +
            " countedThisArrival=${arrival?.countedKeys?.size ?: 0}" +
            " lastDeparture=$lastDepartureReason"
    }

    /**
     * Is this event the user getting back past a live overlay, or the blocked app still settling
     * under one that has not appeared? See [BlockLaunchGate.isGenuineBypass].
     *
     * @param floating the signal's package is a non-fullscreen window (issue #71). No default:
     *   forgetting it would quietly bring back the relaunch loop.
     */
    fun isGenuineBypass(eventType: A11yEventType, signal: ForegroundSignal, floating: Boolean): Boolean =
        BlockLaunchGate.isGenuineBypass(
            eventType = eventType,
            signal = signal,
            pending = pendingOverlay,
            nowMs = nowMs(),
            floating = floating
        )

    /**
     * Whether a block overlay for [targetPackage] may still be shown.
     *
     * @param decisionKey [BlockLaunchGate.decisionFingerprint] for the block being launched. No
     *   default, deliberately: this is the ONLY production caller of [BlockLaunchGate.decide], and
     *   a forgotten argument would quietly restore the package-only "already pending" test that
     *   issue #50 is about.
     */
    fun decide(targetPackage: String, decisionKey: String): BlockLaunchGate.Decision =
        BlockLaunchGate.decide(
            target = targetPackage,
            foreground = foregroundPackage,
            walkAway = walkAway,
            nowMs = nowMs(),
            pendingOverlay = pendingOverlay,
            decisionKey = decisionKey
        )

    /**
     * The clock the walk-away window is measured on, and a test seam.
     *
     * Monotonic for the same reason `SittingTracker`'s return window is: the window decides whether
     * a block is suppressed, and an epoch clock can be moved backwards from the Settings app, which
     * would turn 1.5 seconds into an indefinite bypass.
     *
     * It lives HERE rather than as a `nowMs` parameter on the two mutators, because the two callers
     * are in different classes and a caller that reached for `System.currentTimeMillis()` would
     * reopen that bypass silently. One clock, one place, one decision about which clock.
     */
    internal var nowMs: () -> Long = { SystemClock.elapsedRealtime() }

    /** Test seam / global-disable: forget everything. */
    @Synchronized
    fun reset() {
        foregroundPackage = null
        walkAway = null
        pendingOverlay = null
        // An observation gap (a service rebind) or a global disable means we cannot claim the user
        // is still in the arrival we were counting, and "no claim" must never SUPPRESS a row for a
        // confrontation that really is fresh. Same fail-toward-honesty direction the foreground
        // claim is dropped in.
        arrival = null
        storm = null
        deferredLaunch = null
        arrivalWatch = null
        lastDepartureReason = "reset"
    }
}

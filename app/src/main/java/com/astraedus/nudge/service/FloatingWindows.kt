package com.astraedus.nudge.service

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.view.accessibility.AccessibilityWindowInfo
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.windows.FloatingCoverEffect
import com.astraedus.nudge.domain.windows.FloatingVerdict
import com.astraedus.nudge.domain.windows.FloatingWindowCover
import com.astraedus.nudge.domain.windows.FloatingWindowSettle
import com.astraedus.nudge.domain.windows.WindowBounds
import com.astraedus.nudge.domain.windows.WindowKind
import com.astraedus.nudge.domain.windows.WindowSnapshot
import com.astraedus.nudge.util.NudgeLogger

/**
 * The accessibility window list, and what the service does about a blocked app's FLOATING window
 * (issues #71, #119): the throttled read, the settle history, and the cover.
 *
 * The rules are pure and live in `domain/windows` ([FloatingWindowCover], [FloatingWindowSettle]);
 * this class is the Android half and the state between reads. The accessibility service owns one.
 *
 * @param handler the main-thread handler trailing reads are posted on. The service's own, so its
 *   teardown cancels them together with its other window-driven posts.
 * @param grantAlive has the user earned their way into this package (a completed delay, the pass)?
 * @param onWindowsRead run on every read, after the snapshot is published and before the cover is
 *   maintained. The service refreshes its picture-in-picture set here.
 */
internal class FloatingWindows(
    private val service: AccessibilityService,
    private val log: NudgeLog,
    logger: NudgeLogger,
    private val handler: Handler,
    private val grantAlive: (String) -> Boolean,
    private val isBlockOverlayActive: () -> Boolean,
    private val onWindowsRead: (WindowSnapshot?) -> Unit
) {

    /**
     * The accessibility window list, as of the last window-change event (issues #76, #71, and #19's
     * picture-in-picture before them). Null until first read, and whenever the read fails: every
     * consumer treats null as "no window evidence", i.e. the behaviour this service had before.
     * Main thread writes; the classifier and the launch site read.
     */
    @Volatile var snapshot: WindowSnapshot? = null
        private set

    /** Builds [snapshot]; owns the per-window owner cache. Main thread only. */
    private val windowSnapshotReader by lazy {
        WindowSnapshotReader(readRawWindows = ::readRawWindows, readDisplaySize = ::readDisplaySize)
    }

    /** Main-thread only: when [snapshot] was last read, for the `WINDOWS_CHANGED` throttle. */
    private var lastWindowReadAt: Long = WindowSnapshotReader.NEVER
    private var trailingWindowReadPosted = false
    private var lastWindowDescription: String? = null

    /**
     * How long each package has been floating-sized (issue #119). Fed on every window read, before
     * [snapshot] is published, and asked by every floating decision: one window list cannot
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
    private val confirmPendingFloatingRead = Runnable { refresh(force = true) }

    /**
     * The cover over a blocked app's floating window (issue #71). A plain instance rather than an
     * injected singleton: it has one owner and needs the service's context and its global BACK
     * action.
     */
    val cover by lazy {
        FloatingWindowCoverManager(
            logger = logger,
            onCloseRequested = {
                log.i("floating cover close requested, pressing BACK")
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            }
        )
    }

    /** Teardown: forget the pending read state. The caller cancels the handler's posts. */
    fun reset() {
        trailingWindowReadPosted = false
        pendingFloatingTarget = null
        floatingSettle.reset()
    }

    /**
     * The Android half of [WindowSnapshotReader]: the raw window list. Throws on failure; the reader
     * turns that into "no snapshot".
     *
     * Owners are resolved lazily through [RawWindow.resolvePackage] and only for application
     * windows the reader has not seen before (`getRoot` is a binder read per window).
     * `isInPictureInPictureMode` is API 26, the minSdk.
     */
    private fun readRawWindows(): List<RawWindow> = service.windows.orEmpty().map { window ->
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
        val wm = service.getSystemService(android.content.Context.WINDOW_SERVICE)
            as? android.view.WindowManager ?: return null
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
    fun refresh(force: Boolean) {
        val now = android.os.SystemClock.uptimeMillis()
        if (!WindowSnapshotReader.shouldRead(force, lastWindowReadAt, now)) {
            if (!trailingWindowReadPosted) {
                trailingWindowReadPosted = true
                handler.postDelayed({
                    trailingWindowReadPosted = false
                    refresh(force = true)
                }, WindowSnapshotReader.THROTTLE_MS)
            }
            return
        }
        lastWindowReadAt = now
        val snapshot = windowSnapshotReader.read()
        // Observed BEFORE it is published, so any snapshot a floating decision reads has a history.
        floatingSettle.observe(snapshot, now)
        this.snapshot = snapshot
        val description = WindowSnapshotReader.describe(snapshot)
        if (description != lastWindowDescription) {
            lastWindowDescription = description
            log.d("windows changed $description")
        }
        onWindowsRead(snapshot)
        maintainFloatingCover(snapshot)
        confirmPendingFloating(snapshot, now)
    }

    /**
     * Keep the floating-window cover honest after the window list changed (issue #71): move it with
     * the window, and take it off when the window is gone or fullscreen, or the user has earned
     * their way in. Decided by [FloatingWindowCover.maintain]; nothing here re-states the rule.
     */
    private fun maintainFloatingCover(snapshot: WindowSnapshot?) {
        val covered = cover.coveredPackage() ?: return
        val effect = FloatingWindowCover.maintain(
            snapshot = snapshot,
            covered = covered,
            shownBounds = cover.shownBounds(),
            grantAlive = grantAlive(covered)
        )
        cover.apply(effect)
    }

    /**
     * The settled floating verdict for [packageName] against the current window list (#119). Every
     * floating decision in the service goes through here, never through a bare
     * `WindowSnapshot.isFloating`: one list cannot tell a floating window from a launch animation.
     */
    fun verdictFor(packageName: String, snapshot: WindowSnapshot? = this.snapshot): FloatingVerdict =
        floatingSettle.verdict(
            snapshot = snapshot,
            packageName = packageName,
            nowMs = android.os.SystemClock.uptimeMillis(),
            covered = cover.coveredPackage() == packageName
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
    fun coverIfFloating(targetPackage: String): Boolean {
        val snapshot = this.snapshot
        val bounds = when (val verdict = verdictFor(targetPackage, snapshot)) {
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
        FloatingWindowCover.backTarget(snapshot, targetPackage, cover.backPressedWindows())?.let { id ->
            cover.noteBackPressed(id)
            log.i("floating window blocked, pressing BACK once package=$targetPackage window=$id")
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        }
        cover.apply(FloatingCoverEffect.Show(targetPackage, bounds))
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
        handler.removeCallbacks(confirmPendingFloatingRead)
        handler.postDelayed(confirmPendingFloatingRead, verdict.recheckInMs)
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
                handler.removeCallbacks(confirmPendingFloatingRead)
                handler.postDelayed(confirmPendingFloatingRead, verdict.recheckInMs)
            }
            is FloatingVerdict.Settled -> {
                pendingFloatingTarget = null
                if (isBlockOverlayActive() && !grantAlive(target)) {
                    log.i("floating-sized window settled as floating, covering package=$target")
                    coverIfFloating(target)
                } else {
                    log.d("floating window settled with no live block package=$target")
                }
            }
        }
    }
}

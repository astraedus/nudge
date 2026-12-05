package com.astraedus.nudge.domain.events

/**
 * A count of the window events that could have moved what is in front, so a read of the active
 * window made OFF the main thread can tell, back on the main thread, whether it is still the newest
 * word on the subject (K021).
 *
 * ## Why it exists
 * The four re-evaluators that look at the app in front without a window event of their own (a
 * first-unlock stamp move, Nuke turning on, a schedule boundary, a rebind) used to read the window
 * AND act on it in one main-thread turn. The read is a synchronous binder call into system_server,
 * and on a slow phone straight after a boot it held the main looper long enough that
 * `NudgeMonitorService.onStartCommand` missed its `startForeground` deadline (Play ANR
 * e54cdce48146 + crash d8241f2d6ddc, 1.33.1, Android 12). So the read now happens off the main
 * thread and only the action hops back. That opens a gap one turn wide: a window event can be
 * handled on main between the read and the action, and it was handled with data at least as fresh
 * as the read. Acting on the read after that could re-evaluate an app that is no longer in front.
 * This counter closes the gap: capture [current] before the read, and act only if [isCurrent] still
 * holds on main. A superseded read is dropped, never acted on; the event that superseded it already
 * did the evaluation.
 *
 * ## Which signals count
 * Every signal that can mean a different window is in front: [ForegroundSignal.AppWindow],
 * [ForegroundSignal.Home], [ForegroundSignal.OwnUi] and [ForegroundSignal.SystemSurface]. The rest
 * say nothing about what is in front by construction (a keyboard, a toast, our own awareness pill, a
 * picture-in-picture bubble, a content change that was not promoted), and counting them would drop
 * a re-evaluation on every scroll of a busy app for no gain: the read they would supersede is still
 * the window in front. The `when` is exhaustive, so a new signal type has to choose.
 *
 * Bumped on the main thread only (from `applyForegroundSignal`); read from any thread.
 */
class ForegroundGeneration {

    @Volatile
    private var value: Long = 0L

    /** Record [signal]. Main thread only. */
    fun onSignal(signal: ForegroundSignal) {
        if (movesForeground(signal)) value++
    }

    /** The generation now: capture it BEFORE the read. */
    fun current(): Long = value

    /** No foreground-moving signal has been recorded since [captured] was taken. */
    fun isCurrent(captured: Long): Boolean = value == captured

    companion object {
        /** Can [signal] mean a different window is now in front? */
        fun movesForeground(signal: ForegroundSignal): Boolean = when (signal) {
            is ForegroundSignal.AppWindow,
            is ForegroundSignal.Home,
            is ForegroundSignal.OwnUi,
            is ForegroundSignal.SystemSurface -> true
            is ForegroundSignal.AwarenessOverlay,
            is ForegroundSignal.Transient,
            is ForegroundSignal.PipOnly,
            is ForegroundSignal.NotForeground -> false
        }
    }
}

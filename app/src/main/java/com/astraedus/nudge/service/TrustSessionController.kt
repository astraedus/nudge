package com.astraedus.nudge.service

import com.astraedus.nudge.domain.events.ForegroundSignal
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.trust.TrustNow
import com.astraedus.nudge.domain.trust.TrustReminder
import com.astraedus.nudge.domain.trust.TrustSession

/**
 * The clock side of a running timed session (#261): one timer, armed for whichever comes first of
 * the next "You're here to ..." and the end. It decides WHEN; the service does the showing and the
 * ending.
 *
 * One timer at a time, and none without a session or with the screen off (#63). Nothing is owed while
 * it is off, because evaluation asks the clock itself whether the session still runs.
 *
 * Main thread only.
 *
 * @param clock monotonic milliseconds that count through sleep.
 * @param isNuked a nuked app stays blocked during a session, so it is never one to remind about.
 */
internal class TrustSessionController(
    private val scheduler: ScheduleBoundaryWatch.Scheduler,
    private val clock: () -> Long,
    private val now: () -> TrustNow,
    private val isNuked: (String) -> Boolean,
    private val canInterrupt: () -> Boolean,
    private val showReminder: (TrustSession) -> Unit,
    private val onTimeUp: (TrustSession) -> Unit,
    private val log: NudgeLog
) {
    private val reminder = TrustReminder(clock)
    private var session: TrustSession? = null

    /** The app in front, or null at home and before anything was seen. Kept while covered or dark. */
    private var app: String? = null
    private var covered = false
    private var screenOff = false

    /** Whether an app this session covers is what the user is looking at. */
    val inSessionApp: Boolean
        get() = !covered && !screenOff && app?.let { session?.covers(it) } == true

    /** [value] is running now, or null: none is. */
    fun setSession(value: TrustSession?) {
        session = value
        reminder.setSession(value)
        applyFront(mayShow = false)
    }

    /** What the window in front was read to be, for a session found running with nothing seen yet. */
    fun onFrontRead(packageName: String) {
        if (app != null || covered) return
        app = packageName
        applyFront(mayShow = false)
    }

    fun onSignal(signal: ForegroundSignal) {
        when (signal) {
            is ForegroundSignal.AppWindow -> {
                if (app == signal.packageName && !covered) return
                app = signal.packageName
                covered = false
            }
            is ForegroundSignal.Home -> {
                app = null
                covered = false
            }
            is ForegroundSignal.OwnUi -> covered = true
            is ForegroundSignal.SystemSurface,
            is ForegroundSignal.AwarenessOverlay,
            is ForegroundSignal.Transient,
            is ForegroundSignal.PipOnly,
            is ForegroundSignal.NotForeground -> return
        }
        if (session != null) applyFront(mayShow = true)
    }

    fun onScreenOff() {
        screenOff = true
        if (session != null) applyFront(mayShow = false)
    }

    /** The screen is on and unlocked. */
    fun onScreenOn() {
        screenOff = false
        if (session != null) applyFront(mayShow = true)
    }

    fun onClockChanged() = arm()

    fun stop() {
        scheduler.cancel()
        session = null
        reminder.setSession(null)
    }

    private fun applyFront(mayShow: Boolean) {
        val opened = when {
            covered -> {
                reminder.onCovered()
                false
            }
            screenOff -> reminder.onFront(null)
            else -> reminder.onFront(app?.takeUnless(isNuked))
        }
        val running = session
        // Right after the start the reason was only just typed, so opening the first app says nothing.
        // Nor when its time ran out with the screen off: "Done?" is what is due then.
        if (opened && mayShow && running != null && running.remainingMs(now()) > 0 &&
            running.elapsedMs(now()) >= QUIET_AFTER_START_MS && canInterrupt()
        ) {
            show(running, "opened")
        }
        arm()
    }

    private fun arm() {
        val running = session
        // Nobody to tell while the screen is off: what came due is caught up when it is unlocked.
        if (running == null || screenOff) {
            scheduler.cancel()
            return
        }
        post(minOf(running.remainingMs(now()), reminder.dueInMs() ?: Long.MAX_VALUE))
    }

    private fun post(delayMs: Long) = scheduler.post(delayMs.coerceAtLeast(0L), ::fire)

    private fun fire() {
        val running = session ?: return
        val remaining = running.remainingMs(now())
        when {
            remaining <= 0 -> {
                log.i("session time is up id=${running.id}")
                onTimeUp(running)
            }
            reminder.dueInMs() != 0L -> arm()
            canInterrupt() -> {
                show(running, "timer")
                arm()
            }
            else -> post(minOf(RETRY_MS, remaining))
        }
    }

    private fun show(running: TrustSession, why: String) {
        log.i("session reminder shown id=${running.id} why=$why")
        reminder.onShown()
        showReminder(running)
    }

    internal companion object {
        /** A call, a map or a camera is in the way of the reminder: ask again after this long. */
        const val RETRY_MS = 30_000L
        const val QUIET_AFTER_START_MS = 5 * 60_000L
    }
}

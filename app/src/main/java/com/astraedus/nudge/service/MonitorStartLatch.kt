package com.astraedus.nudge.service

/**
 * Makes "stop the monitor" safe to call while a start of it is still on its way.
 *
 * ## The crash this exists for (CI emulator run 46645535390, API 35, 2026-12-01)
 * `startForegroundService` promises the platform that the service will call `startForeground`.
 * If the service is stopped BEFORE its `onStartCommand` gets that far, the platform logs
 * "Bringing down service while still waiting for start foreground" and kills the app with
 * `ForegroundServiceDidNotStartInTimeException`. In the captured run the watchdog's first check
 * started the monitor 211 ms before `MainActivity`, still on the onboarding screen, stopped it:
 * the app crashed on the user's very first launch. `stopService` and the queued `onStartCommand`
 * race on the main looper, so a bare `stopService` can never be made safe by its caller.
 *
 * ## The rule
 * A stop that arrives while a start is pending is not sent to the platform. It is recorded, and
 * the start, once its `startForeground` has run, stops itself. A start that arrives after such a
 * stop cancels it (the newest request wins, as it would have without the race).
 *
 * Pure and platform-free so the JVM tests can drive every interleaving. It counts starts rather than
 * holding one flag: two starts can be queued (the watchdog and the accessibility service both call
 * `start`), and `stopSelf(startId)` only stops the service on the NEWEST start id, so a pending stop
 * has to survive until the last queued start has been delivered.
 *
 * Not thread-safe on its own: [NudgeMonitorService] calls it under one lock, the same lock it holds
 * across the `startForegroundService` / `stopService` binder calls, so the order the platform sees
 * them in is the order recorded here. `stop` runs on the main thread (MainActivity) and `start` on
 * a worker thread (the watchdog), so that ordering is real, not theoretical.
 */
internal class MonitorStartLatch {

    /** Starts handed to the platform whose `onStartCommand` has not yet run. */
    var pendingStarts: Int = 0
        private set

    /** A stop that arrived while [pendingStarts] was non-zero, owed by the start(s) still coming. */
    var stopRequested: Boolean = false
        private set

    /** About to call `startForegroundService`. A newer start cancels an older pending stop. */
    fun onStartRequested() {
        pendingStarts++
        stopRequested = false
    }

    /** `startForegroundService` threw: that start will never be delivered. */
    fun onStartRequestFailed() {
        if (pendingStarts > 0) pendingStarts--
        if (pendingStarts == 0) stopRequested = false
    }

    /**
     * A caller wants the service stopped.
     *
     * @return true when it is safe to call `stopService` now; false when a start is pending and the
     * stop has been deferred to it instead.
     */
    fun onStopRequested(): Boolean {
        if (pendingStarts == 0) return true
        stopRequested = true
        return false
    }

    /**
     * `onStartCommand` has run its `startForeground` (allowed or refused).
     *
     * An OS-scheduled restart reaches `onStartCommand` with no start of ours pending, so the count is
     * floored at zero rather than trusted to balance.
     *
     * @return true when a stop arrived while this start was pending: the service must stop itself
     * now that stopping it is safe.
     */
    fun onStartDelivered(): Boolean {
        if (pendingStarts > 0) pendingStarts--
        val stop = stopRequested
        if (pendingStarts == 0) stopRequested = false
        return stop
    }
}

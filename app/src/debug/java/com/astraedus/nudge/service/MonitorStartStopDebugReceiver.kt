package com.astraedus.nudge.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * QA-only seam for the emulator's `monitor-start-stop` case (`scripts/emulator-smoke.sh`,
 * `SMOKE_CASE=monitor-start-stop`). **Debug builds only**: this file is in the `debug` source set
 * and its manifest entry is in `src/debug/AndroidManifest.xml`, so neither exists in a release APK
 * (`MonitorStartStopSeamScopeContractTest`). Guarded by `android.permission.DUMP`, so only the adb
 * shell can send it.
 *
 * ## What it reproduces
 * CI emulator run 46645535390 (API 35, first launch): the watchdog started the monitor service and
 * `MainActivity`, still on onboarding, stopped it 211 ms later, before the service's
 * `onStartCommand` reached `startForeground`. The platform punishes that with
 * `ForegroundServiceDidNotStartInTimeException`, and it hit 1 of 28 emulator jobs by luck of
 * timing. This takes the luck out: it calls the PRODUCTION [NudgeMonitorService.start] and
 * [NudgeMonitorService.stop] back to back inside one `onReceive`, on the main thread, so the
 * service's `onStartCommand` (queued on the same looper) cannot run between them. On code where
 * `stop` is a bare `stopService` that is the crash, every time; with the stop deferred to the
 * pending start, the service comes up, goes foreground, and stops itself.
 *
 * It calls nothing but those two entry points: a seam that re-implemented the stop would prove
 * nothing about the shipping path.
 *
 * Vacuity: if the service is already running, `start` returns early and `stop` is an ordinary stop,
 * which proves nothing. That happens on a real launch: the watchdog's first check can start the
 * monitor after `MainActivity`'s onboarding-time stop, and nothing stops it again. So a round that
 * finds it running only stops it (the same production `stop`, on a service that is already
 * foreground, so safe on any code) and reports "skipped"; the script retries the round.
 */
class MonitorStartStopDebugReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val round = intent.getIntExtra(EXTRA_ROUND, 0)
        val result = if (NudgeMonitorService.isRunning) {
            NudgeMonitorService.stop(context)
            "skipped round=$round: monitor was running (a start would return early), stopped it first"
        } else {
            val started = NudgeMonitorService.start(context)
            NudgeMonitorService.stop(context)
            "fired round=$round start=$started then stop, same main-thread turn"
        }
        Log.i(TAG, result)
        try {
            setResultData(result)
        } catch (_: RuntimeException) {
            // Not an ordered broadcast; the log line is the record.
        }
    }

    private companion object {
        const val TAG = "MonitorStartStopSeam"
        const val EXTRA_ROUND = "round"
    }
}

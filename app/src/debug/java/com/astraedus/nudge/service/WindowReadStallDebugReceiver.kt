package com.astraedus.nudge.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.astraedus.nudge.data.preferences.NudgePreferences
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * The seam behind the emulator's `window-read-stall` case (`scripts/emulator-smoke.sh`,
 * `SMOKE_CASE=window-read-stall`). **Debug builds only**: this file is in the `debug` source set and
 * its manifest entry is in `src/debug/AndroidManifest.xml`, so neither exists in a release APK
 * (`WindowReadStallSeamScopeContractTest`). Guarded by `android.permission.DUMP`, so only the adb
 * shell can send it.
 *
 * `adb shell am broadcast -a dev.astraedus.nudge.debug.WINDOW_READ_STALL
 *   -n dev.astraedus.nudge/com.astraedus.nudge.service.WindowReadStallDebugReceiver --el stall_ms 4000`
 *
 * ## What it reproduces
 * Play ANR e54cdce48146 + crash d8241f2d6ddc (1.33.1, Infinix HOT 30i, Android 12, K021): right
 * after a boot the first-unlock stamp moved, the service re-evaluated the app in front, and the MAIN
 * thread sat in `rootInActiveWindow` (a synchronous binder call) while system_server was slow to
 * answer. `NudgeMonitorService.onStartCommand`, queued on the same looper, could not reach
 * `startForeground` in time: "did not then call Service.startForeground()", then
 * `ForegroundServiceDidNotStartInTimeException`. Emulators answer that call in milliseconds, so this
 * makes ONE such read slow on demand and times the monitor's start against it.
 *
 * ## What it does, and why each step is the production path
 * 1. The monitor must not be running, or [NudgeMonitorService.start] returns early and proves
 *    nothing: a running one is stopped with the production [NudgeMonitorService.stop] first.
 * 2. The service's window read (`NudgeAccessibilityService.activeWindowRead`, by reflection: the
 *    production class has no injection point and must not grow one) is wrapped so that the next read
 *    made by a NON-EVENT re-evaluator sleeps [EXTRA_STALL_MS] before reading for real, like a slow
 *    binder reply. "Non-event": any read off the main thread, or a main-thread read whose stack is
 *    the first-unlock re-evaluation. An event-path read (a content change, the block-arrival check)
 *    is never stalled: those run on main by platform contract and are not what this case is about.
 * 3. The first-unlock stamp is moved through the SAME preference the unlock path writes
 *    ([NudgePreferences.setFirstUnlockAt]); `FirstUnlockStateCache` and the service's own collector
 *    then drive the re-evaluation exactly as after a boot.
 * 4. Once the stalled read has begun, the production [NudgeMonitorService.start] is called and two
 *    clocks are read from that instant: when a runnable posted to the main looper ran
 *    (`main_ms`), and when [NudgeMonitorService.isRunning] turned true, which `onStartCommand` sets
 *    after `startForeground` (`foreground_ms`). On code that reads the window on the main thread
 *    both are about the stall's length; with the read off main both are a few ms.
 *
 * Every line is tagged `WindowReadStallSeam`; the last is `result ...`, which the script judges.
 */
class WindowReadStallDebugReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SeamEntryPoint {
        fun nudgePreferences(): NudgePreferences
    }

    override fun onReceive(context: Context, intent: Intent) {
        val stallMs = intent.getLongExtra(EXTRA_STALL_MS, DEFAULT_STALL_MS).coerceIn(0L, MAX_STALL_MS)
        val app = context.applicationContext
        Log.i(TAG, "received stall_ms=$stallMs")
        // Never on the main thread: the main thread is what is being measured.
        Thread({
            val result = try {
                fire(app, stallMs)
            } catch (e: Throwable) {
                "error ${e.javaClass.name}: ${e.message}"
            }
            Log.i(TAG, "result $result")
        }, "window-read-stall-seam").start()
    }

    private fun fire(context: Context, stallMs: Long): String {
        if (NudgeMonitorService.isRunning) {
            NudgeMonitorService.stop(context)
            val until = SystemClock.uptimeMillis() + STOP_WAIT_MS
            while (NudgeMonitorService.isRunning && SystemClock.uptimeMillis() < until) SystemClock.sleep(POLL_MS)
            if (NudgeMonitorService.isRunning) return "vacuous: the monitor was still running after a stop"
            Log.i(TAG, "monitor was running, stopped it so the start below is a real start")
        }

        val instanceField = NudgeAccessibilityService::class.java.getDeclaredField(INSTANCE_FIELD)
            .apply { isAccessible = true }
        val service = instanceField.get(null) as? NudgeAccessibilityService
            ?: return "vacuous: the accessibility service is not connected"
        val readField = NudgeAccessibilityService::class.java.getDeclaredField(READ_FIELD)
            .apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val original = readField.get(service) as () -> String?

        val armed = AtomicBoolean(true)
        val began = CountDownLatch(1)
        val stallThread = AtomicReference("none")
        val stalled: () -> String? = {
            if (isNonEventRead() && armed.compareAndSet(true, false)) {
                val name = Thread.currentThread().name
                val onMain = Looper.myLooper() == Looper.getMainLooper()
                stallThread.set(name)
                Log.i(TAG, "stall begin thread=$name main=$onMain stall_ms=$stallMs")
                began.countDown()
                SystemClock.sleep(stallMs)
                Log.i(TAG, "stall end thread=$name")
            }
            original()
        }
        readField.set(service, stalled)
        try {
            val stamp = System.currentTimeMillis()
            val preferences = EntryPointAccessors.fromApplication(context, SeamEntryPoint::class.java)
                .nudgePreferences()
            runBlocking { preferences.setFirstUnlockAt(stamp) }
            Log.i(TAG, "first-unlock stamp moved to $stamp")
            if (!began.await(BEGIN_WAIT_MS, TimeUnit.MILLISECONDS)) {
                return "vacuous: no re-evaluation read reached the stall within ${BEGIN_WAIT_MS}ms of the stamp move"
            }
            // The stalled read is now in progress on whichever thread made it.
            SystemClock.sleep(SETTLE_MS)

            val t0 = SystemClock.uptimeMillis()
            val mainRanAt = AtomicLong(-1L)
            Handler(Looper.getMainLooper()).post { mainRanAt.set(SystemClock.uptimeMillis()) }
            val started = NudgeMonitorService.start(context)
            var foregroundAt = -1L
            val until = t0 + stallMs + RESULT_WAIT_MS
            while (SystemClock.uptimeMillis() < until) {
                if (foregroundAt < 0 && NudgeMonitorService.isRunning) foregroundAt = SystemClock.uptimeMillis()
                if (foregroundAt >= 0 && mainRanAt.get() >= 0) break
                SystemClock.sleep(POLL_MS)
            }
            val mainMs = mainRanAt.get().let { if (it < 0) -1L else it - t0 }
            val foregroundMs = if (foregroundAt < 0) -1L else foregroundAt - t0
            return "fired start=$started stall_thread=${stallThread.get()} stall_ms=$stallMs " +
                "main_ms=$mainMs foreground_ms=$foregroundMs"
        } finally {
            // The wrapper holds `original`, so a read still sleeping in it finishes normally.
            readField.set(service, original)
        }
    }

    /** Off the main thread, or the first-unlock re-evaluation's own read on it. */
    private fun isNonEventRead(): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return true
        return Thread.currentThread().stackTrace.any { it.methodName.contains(FIRST_UNLOCK_FRAME) }
    }

    private companion object {
        const val TAG = "WindowReadStallSeam"
        const val EXTRA_STALL_MS = "stall_ms"
        const val DEFAULT_STALL_MS = 4_000L
        const val MAX_STALL_MS = 30_000L
        const val STOP_WAIT_MS = 5_000L
        const val BEGIN_WAIT_MS = 10_000L
        const val SETTLE_MS = 300L
        const val RESULT_WAIT_MS = 8_000L
        const val POLL_MS = 10L

        /** Field names on [NudgeAccessibilityService], pinned by the scope contract test. */
        const val INSTANCE_FIELD = "instance"
        const val READ_FIELD = "activeWindowRead"
        const val FIRST_UNLOCK_FRAME = "reevaluateForegroundForFirstUnlock"
    }
}

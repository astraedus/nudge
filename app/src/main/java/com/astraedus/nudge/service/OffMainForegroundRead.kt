package com.astraedus.nudge.service

import com.astraedus.nudge.domain.events.ForegroundGeneration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Read which package owns the active window OFF the main thread, then act on it ON the main thread,
 * unless a window event moved the foreground in between (K021).
 *
 * The read ([read], the service's `activeWindowPackageOrNull`) is a synchronous binder call into
 * system_server. Made on the main thread, a slow answer after a boot held the looper while
 * `NudgeMonitorService.onStartCommand` waited behind it, and the platform raised "did not then call
 * Service.startForeground()" and then `ForegroundServiceDidNotStartInTimeException` (Play ANR
 * e54cdce48146, 1.33.1). `AccessibilityInteractionClient` keeps one client per calling thread
 * (AOSP 8.0 and 12 source), so the read is as valid from [readDispatcher] as from main.
 *
 * What is evaluated, and when, is unchanged: the same read, then the same main-thread action. Only
 * which thread waits for system_server changes. Two rules carried over:
 * - **Null means "not verified, do not act"**, exactly as before: [act] is not called.
 * - **The read and the action are still one turn as far as window events are concerned.** The
 *   [ForegroundGeneration] is captured before the read and compared on main; if a foreground-moving
 *   event was handled in between, the read is dropped ([Outcome.Superseded]). That event already
 *   evaluated with data at least as fresh, so acting on the older read could only re-evaluate a
 *   package that is no longer in front. No timeout: a slow-but-correct read is waited for, because a
 *   dropped first-unlock or boundary re-check is a block missed for that moment.
 */
class OffMainForegroundRead(
    private val readDispatcher: CoroutineDispatcher,
    private val mainDispatcher: CoroutineDispatcher,
    private val generation: ForegroundGeneration,
    private val read: () -> String?,
) {

    sealed interface Outcome {
        /** [act] ran on main with [packageName]. */
        data class Acted(val packageName: String) : Outcome

        /** The window could not be read: nothing was done. */
        data object Unreadable : Outcome

        /** A window event moved the foreground during the read: [packageName] was dropped. */
        data class Superseded(val packageName: String) : Outcome
    }

    suspend fun thenOnMain(act: (String) -> Unit): Outcome {
        val captured = generation.current()
        val front = withContext(readDispatcher) { read() } ?: return Outcome.Unreadable
        return withContext(mainDispatcher) {
            if (!generation.isCurrent(captured)) {
                Outcome.Superseded(front)
            } else {
                act(front)
                Outcome.Acted(front)
            }
        }
    }
}

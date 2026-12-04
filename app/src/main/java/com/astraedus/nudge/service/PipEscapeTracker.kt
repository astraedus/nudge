package com.astraedus.nudge.service

import android.content.Context
import android.content.Intent
import com.astraedus.nudge.data.preferences.NudgePreferences
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.windows.WindowKind
import com.astraedus.nudge.domain.windows.WindowSnapshot
import com.astraedus.nudge.ui.overlay.PipEscapeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Picture-in-picture (issue #19): which packages are on screen ONLY as a floating PiP window, and
 * the explainer shown once per app when a blocked app escapes into one.
 *
 * Fed by the accessibility service on every window read; the service reads [pipOnlyPackages] on
 * every event.
 */
internal class PipEscapeTracker(
    private val context: Context,
    private val log: NudgeLog,
    private val scope: CoroutineScope,
    private val preferences: NudgePreferences,
    /** The package that owns the active window, or null when it cannot be read. */
    private val activeWindowPackage: () -> String?,
    /** Has a block been shown for this package since the service connected? */
    private val hasBlockedThisSession: (String) -> Boolean
) {

    /**
     * Packages whose ONLY presence on screen is a floating picture-in-picture window (issue #19).
     *
     * Refreshed on window-change events (a PiP window can only appear or vanish via one) and read on
     * EVERY event as a zero-cost set lookup — which is what makes it affordable to gate the whole
     * event pipeline on it rather than one branch of it.
     */
    @Volatile var pipOnlyPackages: Set<String> = emptySet()
        private set

    /**
     * Packages we have already shown the picture-in-picture escape explainer for (issue #19), cached
     * off-main from DataStore exactly like the Strict Mode / global-enabled flags so the hot path can
     * check "have we already explained this app?" synchronously.
     */
    @Volatile private var prompted: Set<String> = emptySet()

    /** The stored "already explained" set, as collected from DataStore by the service. */
    fun setPrompted(packages: Set<String>) {
        prompted = packages
    }

    /**
     * Recompute [pipOnlyPackages] (issue #19) from [snapshot]. Called on every window read.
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
    fun refresh(snapshot: WindowSnapshot?) {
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
            PipWindowProbe.pipOnlyPackages(inPip, activeWindowPackage())
        }
        if (next == pipOnlyPackages) return

        pipOnlyPackages = next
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
        if (packageName in prompted) {
            log.d(
                "pip escape not explained package=$packageName reason=already_explained"
            )
            return
        }

        // Mark before the DataStore write and before starting the activity, so a burst of window
        // changes cannot stack explainers while the write is in flight.
        prompted = prompted + packageName
        scope.launch {
            preferences.recordPipEscapePrompted(packageName)
        }

        log.i(
            "picture-in-picture escape detected package=$packageName — explaining once"
        )

        val intent = Intent(context, PipEscapeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(PipEscapeActivity.EXTRA_PACKAGE_NAME, packageName)
        }
        context.startActivity(intent)
    }
}

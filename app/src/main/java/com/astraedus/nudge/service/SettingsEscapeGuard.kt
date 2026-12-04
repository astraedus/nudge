package com.astraedus.nudge.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import com.astraedus.nudge.domain.lock.StrictModeEscapeGuard
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.nuke.NukeEmergencyCode
import com.astraedus.nudge.ui.lock.StrictModeGuardActivity

/**
 * The Android half of the OS escape-route guard: reads the Settings screen in front, asks the pure
 * [StrictModeEscapeGuard] whether it is one that switches Nudge off, and puts the unlock challenge
 * over it. Engaged by Strict Mode and by Nuke.
 *
 * The three state lambdas read the accessibility service's cached flags, so nothing here blocks on
 * DataStore.
 */
internal class SettingsEscapeGuard(
    private val service: AccessibilityService,
    private val log: NudgeLog,
    private val escapeManager: StrictModeEscapeManager,
    private val ownAppLabel: () -> String,
    private val isStrictModeEnabled: () -> Boolean,
    private val isNukeActive: () -> Boolean,
    private val strictModeChallengeLength: () -> Int
) {

    /** Debounce: don't re-launch the guard overlay repeatedly for the same Settings window burst. */
    private var lastStrictGuardLaunchTime: Long = 0L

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
    fun maybeGuardSettingsEscape(packageName: String) {
        // Cheap, non-blocking gates BEFORE touching the node tree (the expensive part). State is
        // read from the cached flags so this hot path never blocks on DataStore.
        // Nuke engages the same guard as Strict Mode: disabling the accessibility service or
        // uninstalling is the one exit Nuke cannot otherwise see. Its unlock there costs the Nuke
        // emergency code's length (see below), and the guard's own invariants are unchanged:
        // cancel always goes home, the challenge is always solvable.
        val nukeGuarding = isNukeActive()
        if (!isStrictModeEnabled() && !nukeGuarding) return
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
            appLabel = ownAppLabel(),
            strictEnabled = true,
            withinGrace = false
        )
        if (!shouldGuard) return

        lastStrictGuardLaunchTime = now
        log.i("strict mode: guarding settings escape screen package=$packageName")

        val intent = Intent(service.applicationContext, StrictModeGuardActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            // While Nuke is on, getting past this screen is a way out of Nuke, so it costs what
            // ending Nuke without the key costs. Never LESS than the Strict Mode difficulty.
            putExtra(
                StrictModeGuardActivity.EXTRA_CHALLENGE_LENGTH,
                if (nukeGuarding) {
                    maxOf(NukeEmergencyCode.LENGTH, strictModeChallengeLength())
                } else {
                    strictModeChallengeLength()
                }
            )
            putExtra(StrictModeGuardActivity.EXTRA_NUKE, nukeGuarding)
        }
        service.applicationContext.startActivity(intent)
    }

    /**
     * Concatenate the visible text + content descriptions of the foreground window's node tree into
     * one lowercase-able blob for the escape matcher. Bounded traversal (≤ [MAX_NODES_SCANNED]) so a
     * pathological tree can't stall the service. Returns "" on any failure (fail closed: no guard).
     */
    private fun harvestWindowText(): String {
        val root = try { service.rootInActiveWindow } catch (_: Exception) { null } ?: return ""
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

    private companion object {
        const val DEBOUNCE_MS = 1000L

        /** Upper bound on nodes scanned when harvesting Settings window text (bounded traversal). */
        const val MAX_NODES_SCANNED = 800
    }
}

package com.astraedus.nudge.domain.events

import com.astraedus.nudge.domain.windows.WindowSnapshot

/**
 * An app whose screen is drawn inside ANOTHER app's window.
 *
 * @param targetPackage the app the user picked (and made a rule for).
 * @param hostPackage the app that actually owns the window and names itself on every event.
 * @param activityPrefix the host's activities that ARE the target's screen. A prefix, not one exact
 *   class, because the host is updated on its own schedule and renames activities inside it.
 */
data class HostedApp(
    val targetPackage: String,
    val hostPackage: String,
    val activityPrefix: String
)

/**
 * Says which app a host window really is, so a rule on an app that only exists as a shortcut into
 * another app can match (issue [#277](https://github.com/astraedus/nudge/issues/277)).
 *
 * ## Why
 *
 * The Gemini app (`com.google.android.apps.bard`) is a shell. Its launcher activity hands off at
 * once, and the Gemini screen, its Recents card and the focused window all belong to the Google app
 * (`com.google.android.googlequicksearchbox`), activity
 * `com.google.android.apps.search.assistant.surfaces.voice.robin.main.MainActivity`. Nudge's app
 * picker lists Gemini, so a person can make a rule for it, but no accessibility event ever names it:
 * the rule could never fire. Captured on the bench Pixel 3, 2027-01-02:
 *
 * ```
 * EV {"t":"WINDOW_STATE_CHANGED","p":"com.google.android.googlequicksearchbox",
 *     "c":"com.google.android.apps.search.assistant.surfaces.voice.robin.main.MainActivity","w":9223}
 * windows changed ... [9223:application:com.google.android.googlequicksearchbox:focused:active]
 * ```
 *
 * ## What it does
 *
 * A `TYPE_WINDOW_STATE_CHANGED` from the host whose class is one of the target's activities is
 * the target, and so is every later event from the host IN THAT WINDOW (content changes, scrolls,
 * clicks), keyed by the event's window id. The window list and the active-window read are relabelled
 * the same way ([relabel], [packageOfWindow]), so the window evidence in [EventClassifier] and the
 * re-checks that read the active window agree with the event about who the user is in.
 *
 * A window is forgotten when the host reports a different activity of its own in it. Window ids are
 * handed out once per boot and never reused, so a window that simply closed cannot be confused with
 * a new one; the table is only bounded ([maxTracked]) so it cannot grow.
 *
 * When the target is NOT installed, nothing is attributed: the window stays the host's, exactly as
 * before, because there is no rule a person could have made for an app they do not have.
 *
 * ## Where it sits
 *
 * Once per event, right after the framework event becomes a record and BEFORE classification, so the
 * classifier, the sitting, the rule lookup, the block and its usage row all read the same package.
 * This is the only place the mapping lives; the service never re-derives it.
 *
 * Pure: no Android types. Synchronized, because the active-window read runs off the main thread.
 */
class HostWindowAttribution(
    private val hosted: List<HostedApp> = HOSTED_APPS,
    private val maxTracked: Int = MAX_TRACKED
) {

    /** Host window id -> the target it is. Access order, so the oldest untouched window goes first. */
    private val byWindow = object : LinkedHashMap<Int, HostedApp>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, HostedApp>): Boolean =
            size > maxTracked
    }

    /**
     * [record], with its package changed to the target when it comes from a host window that is the
     * target's screen. Also learns and forgets windows, so call it exactly once per event.
     *
     * @param isInstalled whether a target package is installed right now (a cached read; this is the
     *   accessibility hot path).
     */
    @Synchronized
    fun attribute(
        record: AccessibilityEventRecord,
        isInstalled: (String) -> Boolean
    ): AccessibilityEventRecord {
        val windowId = record.windowId
        val tracked = windowId != AccessibilityEventRecord.UNDEFINED

        if (record.type == A11yEventType.WINDOW_STATE_CHANGED && !record.isPaneChange) {
            val className = record.className
            val opened = hosted.firstOrNull {
                it.hostPackage == record.packageName &&
                    className != null && className.startsWith(it.activityPrefix)
            }
            if (opened != null) {
                if (!isInstalled(opened.targetPackage)) {
                    if (tracked) byWindow.remove(windowId)
                    return record
                }
                if (tracked) byWindow[windowId] = opened
                return record.copy(packageName = opened.targetPackage)
            }
            // The host showing one of its OWN activities in a window we had attributed: that
            // window is the host again. A framework or library class (a layout, a dialog, a pane)
            // is not an activity and says nothing about which screen this is.
            if (tracked && className != null && !isFrameworkClass(className)) {
                val known = byWindow[windowId]
                if (known != null && known.hostPackage == record.packageName) {
                    byWindow.remove(windowId)
                    return record
                }
            }
        }

        if (!tracked) return record
        val hostedApp = byWindow[windowId] ?: return record
        // Only the host's own events in that window are the target's; anything else reporting the
        // id (an autofill service drawing into it) keeps its own package.
        if (record.packageName != hostedApp.hostPackage) return record
        if (!isInstalled(hostedApp.targetPackage)) {
            byWindow.remove(windowId)
            return record
        }
        return record.copy(packageName = hostedApp.targetPackage)
    }

    /**
     * The package to believe for window [windowId], which the platform says [packageName] owns.
     * Used for the active-window read, so a re-check of "who is in front" agrees with the events.
     */
    @Synchronized
    fun packageOfWindow(windowId: Int, packageName: String?): String? {
        val hostedApp = byWindow[windowId] ?: return packageName
        return if (packageName == hostedApp.hostPackage) hostedApp.targetPackage else packageName
    }

    /**
     * [snapshot] with every attributed host window labelled as its target, or the same snapshot
     * when none is. Feeds the classifier's window evidence: without it, typing in the target (the
     * keyboard up, the "target" owning no window in the list) would look like a panel drawn with the
     * keyboard and be ignored.
     */
    @Synchronized
    fun relabel(snapshot: WindowSnapshot?): WindowSnapshot? {
        if (snapshot == null || byWindow.isEmpty()) return snapshot
        if (snapshot.windows.none { window -> byWindow[window.windowId]?.hostPackage == window.packageName }) {
            return snapshot
        }
        return snapshot.copy(
            windows = snapshot.windows.map { window ->
                val hostedApp = byWindow[window.windowId]
                if (hostedApp != null && window.packageName == hostedApp.hostPackage) {
                    window.copy(packageName = hostedApp.targetPackage)
                } else {
                    window
                }
            }
        )
    }

    /** Every target package this attribution can produce, for the installed-apps read. */
    val targetPackages: Set<String> get() = hosted.mapTo(mutableSetOf()) { it.targetPackage }

    private fun isFrameworkClass(className: String): Boolean =
        FRAMEWORK_CLASS_PREFIXES.any { className.startsWith(it) }

    companion object {
        const val GEMINI_PACKAGE = "com.google.android.apps.bard"
        const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"

        /** The Gemini screen's activities inside the Google app (the "robin" assistant surface). */
        const val GEMINI_ACTIVITY_PREFIX = "com.google.android.apps.search.assistant.surfaces.voice.robin."

        val HOSTED_APPS: List<HostedApp> = listOf(
            HostedApp(
                targetPackage = GEMINI_PACKAGE,
                hostPackage = GOOGLE_APP_PACKAGE,
                activityPrefix = GEMINI_ACTIVITY_PREFIX
            )
        )

        /** A handful of windows is plenty: one Gemini screen is open at a time. */
        const val MAX_TRACKED = 8

        /** Classes a window-state event can carry that are views or dialogs, never an activity. */
        private val FRAMEWORK_CLASS_PREFIXES = listOf(
            "android.",
            "androidx.",
            "com.android.internal.",
            "com.google.android.material."
        )
    }
}

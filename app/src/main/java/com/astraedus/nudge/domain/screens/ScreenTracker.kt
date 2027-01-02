package com.astraedus.nudge.domain.screens

import com.astraedus.nudge.domain.events.A11yEventType
import com.astraedus.nudge.domain.events.AccessibilityEventRecord

/**
 * Which activity of an app is on screen, learned from `TYPE_WINDOW_STATE_CHANGED`
 * (issue [#189](https://github.com/astraedus/nudge/issues/189)).
 *
 * An activity's window names its own class on that event. So do things that are NOT an activity: a
 * dialog, a menu, a pane, a keyboard. Reading one of those as "the user is on another screen" would
 * stop the block (and the time counted for a daily limit) the moment a comment box opened, so a
 * class only moves the answer when [isActivity] says the app declares it.
 *
 * Every window belongs to one activity for its whole life and window ids are not reused within a
 * boot, so the id also answers for an app that comes back with no window event at all (issue #7):
 * see [onVerifiedReturn].
 *
 * The main thread updates windows. Background evaluations also read the latest activity.
 */
class ScreenTracker(private val maxTracked: Int = MAX_TRACKED) {

    private data class Screen(val packageName: String, val className: String)

    /** Window id -> the activity in it. Access order, so the oldest untouched window goes first. */
    private val byWindow = object : LinkedHashMap<Int, Screen>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Screen>): Boolean =
            size > maxTracked
    }

    private val latest = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The activity last seen in front in [packageName], or null when none was seen. */
    fun screenIn(packageName: String): String? = latest[packageName]

    /**
     * Learn from [record]. Returns the activity it brought forward, or null when it says nothing
     * about the screen.
     */
    fun onEvent(record: AccessibilityEventRecord, isActivity: (String) -> Boolean): String? {
        if (record.type != A11yEventType.WINDOW_STATE_CHANGED || record.isPaneChange) return null
        val className = record.className?.takeIf { it.isNotBlank() } ?: return null
        if (!isActivity(className)) return null
        if (record.windowId != AccessibilityEventRecord.UNDEFINED) {
            byWindow[record.windowId] = Screen(record.packageName, className)
        }
        latest[record.packageName] = className
        return className
    }

    /**
     * [record]'s app is in front again and no window event said so. Its window says which screen
     * that is; a window never seen before could be any screen, so the old answer is dropped rather
     * than believed.
     */
    fun onVerifiedReturn(record: AccessibilityEventRecord) {
        val screen = byWindow[record.windowId]?.takeIf { it.packageName == record.packageName }
        if (screen != null) latest[record.packageName] = screen.className else latest.remove(record.packageName)
    }

    private companion object {
        const val MAX_TRACKED = 16
    }
}

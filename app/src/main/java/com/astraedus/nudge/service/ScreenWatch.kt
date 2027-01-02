package com.astraedus.nudge.service

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.astraedus.nudge.domain.events.AccessibilityEventRecord
import com.astraedus.nudge.domain.model.BlockRuleData
import com.astraedus.nudge.domain.screens.ScreenKey
import com.astraedus.nudge.domain.screens.ScreenRecorder
import com.astraedus.nudge.domain.screens.ScreenTracker

/**
 * The service's one answer to "is a screen some rule names in front?" (#189), and the feed for the
 * editor's screen picker.
 *
 * Costs nothing for everyone who has no such rule: an app with no screen rule that is not being
 * recorded is one map lookup per window event, no [declaresActivity] call and nothing remembered.
 *
 * @param rules the current rule snapshot, null before the first one has loaded.
 * @param declaresActivity does this package's manifest declare this class as an activity.
 */
internal class ScreenWatch(
    private val rules: () -> List<BlockRuleData>?,
    private val recorder: ScreenRecorder,
    private val declaresActivity: (packageName: String, className: String) -> Boolean,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private val tracker = ScreenTracker()
    private val activityCache = HashMap<Pair<String, String>, Boolean>()
    @Volatile private var ruledCache: Pair<List<BlockRuleData>, Map<String, Set<String>>>? = null

    /**
     * @param ownerPackage the package that really owns the window, which is the one that declares
     *   the activity; [record] may already name the app hosted in it (`HostWindowAttribution`).
     */
    fun onEvent(record: AccessibilityEventRecord, ownerPackage: String) {
        val recording = recorder.isRecording(record.packageName)
        // Before the first snapshot any app may have a screen rule, so the screen is remembered.
        if (!recording && ruled()?.containsKey(record.packageName) == false) return
        val className = tracker.onEvent(record) { isActivity(ownerPackage, it) } ?: return
        if (recording) recorder.onScreen(record.packageName, className, nowMs())
    }

    /** See [ScreenTracker.onVerifiedReturn]. */
    fun onVerifiedReturn(record: AccessibilityEventRecord) = tracker.onVerifiedReturn(record)

    /** Does an enabled rule name a screen of [packageName]? */
    fun hasRulesFor(packageName: String): Boolean = ruled()?.containsKey(packageName) == true

    /**
     * The key of the screen in front in [packageName] when an enabled rule names it, else null.
     * Before the first snapshot the screen is handed over as it is and the engine, which reads the
     * rules itself on a cold start, decides.
     */
    fun ruledOnScreen(packageName: String): String? {
        val key = tracker.screenIn(packageName)?.let { ScreenKey.of(it) } ?: return null
        val ruled = ruled() ?: return key
        return key.takeIf { it in ruled[packageName].orEmpty() }
    }

    /** The screen keys enabled rules name, by package, worked out once per snapshot. */
    private fun ruled(): Map<String, Set<String>>? {
        val current = rules() ?: return null
        ruledCache?.let { (cachedFor, keys) -> if (cachedFor === current) return keys }
        val keys = HashMap<String, MutableSet<String>>()
        for (rule in current) {
            val packageName = rule.packageName ?: continue
            if (!rule.enabled) continue
            rule.inAppFeatures?.filter { ScreenKey.isScreen(it) }?.takeIf { it.isNotEmpty() }
                ?.let { keys.getOrPut(packageName) { mutableSetOf() }.addAll(it) }
        }
        ruledCache = current to keys
        return keys
    }

    private fun isActivity(packageName: String, className: String): Boolean {
        if (activityCache.size >= MAX_CACHED) activityCache.clear()
        return activityCache.getOrPut(packageName to className) { declaresActivity(packageName, className) }
    }

    companion object {
        private const val MAX_CACHED = 256

        /** [declaresActivity] from PackageManager. An unreadable answer is "not an activity": the screen stays what it was. */
        fun declaredBy(context: Context): (String, String) -> Boolean = { packageName, className ->
            try {
                context.packageManager.getActivityInfo(
                    ComponentName(packageName, className),
                    PackageManager.MATCH_DISABLED_COMPONENTS
                )
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            } catch (_: RuntimeException) {
                false
            }
        }
    }
}

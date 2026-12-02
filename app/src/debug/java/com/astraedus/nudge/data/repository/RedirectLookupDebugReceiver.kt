package com.astraedus.nudge.data.repository

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Log
import android.view.ViewTreeObserver
import com.astraedus.nudge.data.preferences.NudgePreferences
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The seam behind the emulator's `redirect-lookup` case (`scripts/emulator-smoke.sh`,
 * `SMOKE_CASE=redirect-lookup`): makes the installed-apps listing deliberately SLOW, so the only
 * thing that can make the block screen late is the redirect-app lookup, and logs when the block
 * screen really draws. **Debug builds only**: this file is in the `debug` source set and its
 * manifest entry is in `src/debug/AndroidManifest.xml`, so neither exists in a release APK
 * (`RedirectLookupSeamScopeContractTest` fails if either leaks into `src/main`).
 *
 * `adb shell am broadcast -a dev.astraedus.nudge.debug.SLOW_REDIRECT_LOOKUP
 *   -n dev.astraedus.nudge/com.astraedus.nudge.data.repository.RedirectLookupDebugReceiver
 *   --el delay_ms 10000 --es redirect_package <pkg>`
 *
 * ## Why it exists
 *
 * Two Play ANRs (moto g32, Android 13, 1.31.0 and 1.31.2): the block screen's main thread was
 * parked in `runBlocking` while a worker listed every installed app for the redirect app (a rule's
 * group checks a category, the installed-app cache was cold). The bench Pixel and the CI emulators
 * list their apps in well under a second, so on them the bug never shows. This makes the listing
 * as slow as that phone was, on demand, and nothing else: the production lookup path
 * (`BlockOverlayActivity.render` -> `RedirectAppRepository.current` -> `DeviceGroupMembers.of` ->
 * `InstalledAppsRepository.getInstalledApps`) runs unchanged.
 *
 * ## What it does, and why each part is a fixture rather than a second code path
 *
 * - `redirect_package` saves the redirect app through the SAME preference the picker writes
 *   (the picker is UI the case does not test). Whether it may be shown is still decided by
 *   `RedirectAppPolicy.resolve` on every block, so a bad choice renders as the empty bubble and
 *   the case fails, it cannot pass on a wrong fixture.
 * - `delay_ms` wraps the repository's [InstalledAppsSource] in [SlowInstalledAppsSource] (a
 *   blocking sleep, like the binder call it stands for: cancellation cannot interrupt either) and
 *   drops the in-memory app list, so the next lookup is the cold one. Reflection, because the
 *   production class has no injection point for this and must not grow one for a test; `0`
 *   restores the real source. The field names are pinned by the contract test.
 * - The first call installs [OverlayFrameLog]: one log line when the block screen is created,
 *   resumed and FIRST DRAWN. The platform's own "resumed" state is set when the resume is
 *   scheduled, not when the app gets there, so only the app can say when the screen was drawn.
 *
 * The reply (and a `RedirectLookupSeam` log line) carries `label=<name>`: the redirect app's
 * label, read from PackageManager here so the script never retypes it.
 */
class RedirectLookupDebugReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SeamEntryPoint {
        fun installedAppsRepository(): InstalledAppsRepository
        fun nudgePreferences(): NudgePreferences
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as Application
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val summary = try {
                val entryPoint = EntryPointAccessors.fromApplication(app, SeamEntryPoint::class.java)
                val delayMs = intent.getLongExtra(EXTRA_DELAY_MS, 0L).coerceAtLeast(0L)
                val redirect = intent.getStringExtra(EXTRA_REDIRECT_PACKAGE)?.trim()?.takeIf { it.isNotEmpty() }
                if (redirect != null) entryPoint.nudgePreferences().setRedirectAppPackages(listOf(redirect))
                val label = redirect?.let { labelOf(app.packageManager, it) }
                val source = SlowInstalledAppsSource.arm(entryPoint.installedAppsRepository(), delayMs)
                OverlayFrameLog.install(app)
                "armed delayMs=$delayMs source=$source redirect=$redirect label=$label"
            } catch (t: Throwable) {
                "ERROR ${t.javaClass.simpleName}: ${t.message}"
            }
            Log.i(TAG, summary)
            try {
                pending.setResultData(summary)
            } catch (_: RuntimeException) {
                // Not an ordered broadcast; the log line above is the record.
            }
            pending.finish()
        }
    }

    private fun labelOf(pm: PackageManager, packageName: String): String? = try {
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        const val TAG = "RedirectLookupSeam"
        private const val EXTRA_DELAY_MS = "delay_ms"
        private const val EXTRA_REDIRECT_PACKAGE = "redirect_package"
    }
}

/**
 * The real [InstalledAppsSource] with [delayMs] of blocking wait in front of [launcherApps] (the
 * full listing, the slow call on the moto g32). [label] and [icon] are one app each and stay real.
 */
internal class SlowInstalledAppsSource(
    val real: InstalledAppsSource,
    private val delayMs: Long
) : InstalledAppsSource {

    override fun launcherApps(): List<InstalledAppsRepository.AppInfo> {
        Log.i(RedirectLookupDebugReceiver.TAG, "launcherApps start delayMs=$delayMs thread=${Thread.currentThread().name}")
        Thread.sleep(delayMs)
        val apps = real.launcherApps()
        Log.i(RedirectLookupDebugReceiver.TAG, "launcherApps end apps=${apps.size} thread=${Thread.currentThread().name}")
        return apps
    }

    override fun label(packageName: String): String? = real.label(packageName)

    override fun icon(packageName: String): Drawable? = real.icon(packageName)

    companion object {
        /** Field names in [InstalledAppsRepository]; pinned by `RedirectLookupSeamScopeContractTest`. */
        private const val SOURCE_FIELD = "source"
        private const val CACHE_FIELD = "cachedApps"

        /**
         * Puts a [delayMs] wait in front of [repository]'s listing (0 = the real source again) and
         * drops its cached list, WITHOUT `refresh()`: that bumps `changes`, and a screen still
         * collecting it would re-list (and warm the cache) before the block it is meant to slow.
         * Returns the class now in place, read back, so a swap that did not take is visible.
         */
        fun arm(repository: InstalledAppsRepository, delayMs: Long): String {
            val type = InstalledAppsRepository::class.java
            val sourceField = type.getDeclaredField(SOURCE_FIELD).apply { isAccessible = true }
            val current = sourceField.get(repository) as InstalledAppsSource
            val base = (current as? SlowInstalledAppsSource)?.real ?: current
            sourceField.set(repository, if (delayMs > 0) SlowInstalledAppsSource(base, delayMs) else base)
            type.getDeclaredField(CACHE_FIELD).apply { isAccessible = true }.set(repository, null)
            return sourceField.get(repository).javaClass.simpleName
        }
    }
}

/** One log line per block-screen created / resumed / first drawn. Installed once per process. */
internal object OverlayFrameLog {
    private val installed = AtomicBoolean(false)
    private const val OVERLAY = "BlockOverlayActivity"

    fun install(app: Application) {
        if (!installed.compareAndSet(false, true)) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity.javaClass.simpleName == OVERLAY) Log.i(RedirectLookupDebugReceiver.TAG, "overlay created")
            }

            override fun onActivityResumed(activity: Activity) {
                if (activity.javaClass.simpleName != OVERLAY) return
                Log.i(RedirectLookupDebugReceiver.TAG, "overlay resumed")
                val observer = activity.window.decorView.viewTreeObserver
                observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        activity.window.decorView.viewTreeObserver.removeOnPreDrawListener(this)
                        Log.i(RedirectLookupDebugReceiver.TAG, "overlay first-draw")
                        return true
                    }
                })
            }

            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}

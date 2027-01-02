package com.astraedus.nudge.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.astraedus.nudge.domain.events.HostWindowAttribution
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.util.InputMethods
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What this device says about two kinds of package the event classifier has to recognise: the
 * keyboards (whose windows are transient, issues #5 and #76) and the home screens ("the user went
 * home"). Both are resolved from the platform instead of hardcoded, and cached so the accessibility
 * hot path reads a field and makes no binder call.
 */
internal class DevicePackages(
    private val context: Context,
    private val log: NudgeLog,
    private val scope: CoroutineScope
) {

    /**
     * Package of the currently-selected default keyboard (IME), read from
     * [Settings.Secure.DEFAULT_INPUT_METHOD]. Cached so the hot accessibility path can recognise
     * ANY keyboard's window events as transient (issue #5) without a hardcoded list. Kept fresh via
     * [imeSettingObserver] so switching keyboards is picked up.
     */
    @Volatile var currentImePackage: String? = null
        private set

    /**
     * Every keyboard to treat as transient right now: [NudgeAccessibilityService.IME_PACKAGES] plus
     * the default and every ENABLED input method (issue #76). Read off the main thread (it is a
     * binder call) on connect and whenever the keyboard settings change, and read on the hot path
     * as a set lookup.
     */
    @Volatile var inputMethodPackages: Set<String> = NudgeAccessibilityService.IME_PACKAGES
        private set

    /**
     * Packages that count as the HOME SCREEN, resolved from PackageManager (`CATEGORY_HOME`) rather
     * than hardcoded, because the default launcher is user-choosable and OEM-specific. Cached like
     * the other hot-path flags so `onAccessibilityEvent` answers "did the user go home?" with a set
     * lookup and no binder call; refreshed lazily by [refreshLauncherPackagesIfStale].
     *
     * Empty until resolved (and on any failure), which degrades to the pre-fix behaviour: nothing is
     * treated as home, so nothing is cleared.
     */
    @Volatile var launcherPackages: Set<String> = emptySet()
        private set

    /**
     * Which of [HostWindowAttribution]'s target apps (the Gemini shell, issue #277) are installed
     * and enabled, so the hot path attributes a host window with a set lookup. Read together with
     * [launcherPackages], on the same throttle; empty until the first read, which keeps every host
     * window the host's, exactly as before the fix.
     */
    @Volatile var installedHostedTargets: Set<String> = emptySet()
        private set

    /** Main-thread only: when [launcherPackages] was last read from PackageManager. */
    private var lastLauncherResolveTime: Long = 0L

    /** Refreshes [currentImePackage] whenever the default keyboard changes. */
    private val imeSettingObserver by lazy {
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refreshCurrentImePackage()
            }
        }
    }

    /** Start following the default-keyboard and enabled-keyboards settings. */
    fun observeKeyboardSettings() {
        try {
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD),
                false,
                imeSettingObserver
            )
            // The ENABLED list too (issue #76): every enabled keyboard is transient, not only the
            // default. One observer for both; `unregisterContentObserver` drops both registrations.
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS),
                false,
                imeSettingObserver
            )
        } catch (e: Exception) {
            log.w("failed to observe default IME setting", e)
        }
    }

    /** Throws if the observer was never registered; the caller runs it as a contained teardown step. */
    fun stopObservingKeyboardSettings() {
        context.contentResolver.unregisterContentObserver(imeSettingObserver)
    }

    fun refreshCurrentImePackage() {
        currentImePackage = try {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD
            )?.substringBefore('/')?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
        // Every ENABLED keyboard too (issue #76). `getEnabledInputMethodList` is a binder call, so
        // it is read off the main thread; until it lands the static floor plus the default
        // keyboard above still apply, and a failed read keeps whatever was last known.
        scope.launch {
            try {
                inputMethodPackages =
                    NudgeAccessibilityService.IME_PACKAGES + InputMethods.enabledPackages(context)
            } catch (e: Exception) {
                log.w("failed to read enabled input methods", e)
            }
        }
    }

    /**
     * Re-read the home-screen packages if the cached set is older than [LAUNCHER_REFRESH_MS].
     *
     * Called from `onAccessibilityEvent` on every `TYPE_WINDOW_STATE_CHANGED`, because the
     * classifier needs the launcher set to answer "is this Home?" and now runs BEFORE the branch
     * that used to own this call. The per-event cost is one `Long` comparison; the throttle means
     * the worst case is still one small `queryIntentActivities` every five minutes.
     */
    fun refreshLauncherPackagesIfStale(now: Long) {
        if (now - lastLauncherResolveTime < LAUNCHER_REFRESH_MS) return
        lastLauncherResolveTime = now
        launcherPackages = homeScreenPackages(context, log)
        installedHostedTargets = installedEnabled(HostWindowAttribution.HOSTED_APPS.map { it.targetPackage })
    }

    /** The [packages] that are installed and enabled; a failed read keeps the last answer. */
    private fun installedEnabled(packages: List<String>): Set<String> = try {
        packages.filterTo(mutableSetOf()) { pkg ->
            try {
                context.packageManager.getApplicationInfo(pkg, 0).enabled
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    } catch (e: Exception) {
        log.w("failed to read hosted app packages", e)
        installedHostedTargets
    }

    private companion object {
        /**
         * How long a resolved launcher set is trusted before it is re-read from PackageManager.
         *
         * The default home app can change (the user picks a new launcher, or installs one), and the
         * set is only consulted when a system package is already in front, so a lazy throttled
         * refresh costs one small binder query every few minutes at worst. A stale set degrades to
         * the OLD behaviour (passthrough simply isn't cleared) — never to a false "user left".
         */
        const val LAUNCHER_REFRESH_MS = 5 * 60_000L
    }
}

/** Android's own shell: the notification shade, quick settings, the lock screen. */
internal const val SYSTEM_UI_PACKAGE = "com.android.systemui"

/**
 * Ask PackageManager which packages can act as the home screen: the CURRENT default first (the one
 * Home actually goes to), plus every installed home-capable app so switching launchers is covered
 * between refreshes. `QUERY_ALL_PACKAGES` in the manifest makes the query complete on API 30+.
 *
 * Two readers, one answer: the accessibility service ("did the user go home?", [DevicePackages])
 * and Screen Time, which leaves the home screen out (#253).
 *
 * Fails soft to an empty set: an unresolvable launcher means "we cannot tell when the user goes
 * home", which is exactly how the service behaved before, not a licence to guess.
 */
internal fun homeScreenPackages(context: Context, log: NudgeLog): Set<String> = try {
    val packageManager = context.packageManager
    val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val candidates = mutableListOf<String?>()
    candidates += packageManager
        .resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName
    packageManager
        .queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        .mapTo(candidates) { it.activityInfo?.packageName }
    NudgeAccessibilityService.sanitizeLauncherPackages(candidates, context.packageName).also {
        log.d("launcher packages resolved packages=$it")
    }
} catch (e: Exception) {
    log.w("failed to resolve launcher packages", e)
    emptySet()
}

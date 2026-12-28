package com.astraedus.nudge.service

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.astraedus.nudge.domain.logging.NudgeLog
import com.astraedus.nudge.domain.nudge.PhoneNudge
import com.astraedus.nudge.domain.nudge.PhoneNudgePolicy
import com.astraedus.nudge.ui.overlay.PhoneNudgeActivity

/**
 * The Android half of the whole-phone pause (issue #123): the timer, the camera callback, the
 * platform facts the policy asks for and the pause screen launch. [PhoneNudge] is the pure state
 * machine and [PhoneNudgePolicy] the pure "may we interrupt" rule.
 *
 * A Handler, not an alarm or WorkManager: the pause only matters while the screen is on, and a
 * Handler dies with the process, which is the same failure direction the bounce check-in takes.
 *
 * The accessibility service owns one of these and tells it about screen-off, unlock, a screen saver
 * starting or ending, and "Nudge was switched off"; what the service knows that this class cannot read for itself comes in as the
 * constructor's lambdas.
 */
internal class PhoneNudgeController(
    private val context: Context,
    private val log: NudgeLog,
    /** The app the launch guard holds as in front, or null. */
    private val foregroundPackage: () -> String?,
    /** Packages present only as a picture-in-picture window. */
    private val pipOnlyPackages: () -> Set<String>,
    private val isBlockOverlayActive: () -> Boolean,
    private val isPipExplainerActive: () -> Boolean,
    private val isKeyguardLocked: () -> Boolean,
    /** An app of a running timed session is in front: that session has reminders of its own (#261). */
    private val trustedAppInFront: () -> Boolean
) {

    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val timerFired: Runnable by lazy {
        Runnable {
            log.d("phone nudge timer fired")
            session.onTimerFired(canInterrupt = canInterrupt() && !trustedAppInFront())
        }
    }
    private val session: PhoneNudge by lazy {
        PhoneNudge(
            clock = { android.os.SystemClock.elapsedRealtime() },
            onPause = ::showPause,
            schedule = { delayMs ->
                log.d("phone nudge armed in ${delayMs}ms")
                handler.removeCallbacks(timerFired)
                handler.postDelayed(timerFired, delayMs)
            },
            cancelSchedule = { handler.removeCallbacks(timerFired) }
        )
    }

    @Volatile private var cameraInUse = false
    private val navigationCategoryCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    val isActive: Boolean get() = session.isActive

    fun setConfig(config: PhoneNudge.Config) = session.setConfig(config)

    fun onScreenOff() = session.onScreenOff()

    fun onUnlocked() = session.onUnlocked()

    /** A screen-on with the keyguard down, or an app window: ignored while a screen saver shows. */
    fun onScreenOn() = session.onScreenOn()

    /** A screen saver started: the screen-on time ends here, as at a screen-off (#253). */
    fun onDreamingStarted() {
        log.d("phone nudge dreaming started")
        session.onDreamingStarted()
    }

    /**
     * The screen saver ended. Onto an awake, unlocked screen the user is back; onto the lock screen
     * the unlock carries on from there, as for a locked screen-on.
     */
    fun onDreamingStopped() {
        val interactive =
            (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
        val locked = isKeyguardLocked()
        log.d("phone nudge dreaming stopped interactive=$interactive locked=$locked")
        session.onDreamingStopped(awakeAndUnlocked = interactive && !locked)
    }

    fun reset() = session.reset()

    /** Teardown: drop the pending timer and the session. */
    fun stop() {
        handler.removeCallbacks(timerFired)
        session.reset()
    }

    fun registerCameraCallback() {
        try {
            (context.getSystemService(Context.CAMERA_SERVICE) as
                android.hardware.camera2.CameraManager).registerAvailabilityCallback(
                cameraAvailabilityCallback,
                Handler(Looper.getMainLooper())
            )
        } catch (e: Exception) {
            log.w("failed to register camera availability callback", e)
        }
    }

    fun unregisterCameraCallback() {
        try {
            (context.getSystemService(Context.CAMERA_SERVICE) as
                android.hardware.camera2.CameraManager).unregisterAvailabilityCallback(
                cameraAvailabilityCallback
            )
        } catch (_: Exception) {
        }
    }

    /**
     * The platform facts the pause policy needs (#136 review). Called only when a timer fires, so
     * the binder reads (audio mode, keyguard, package category) stay off the event path. Also what a timed
     * session's reminder asks (#261): the same moments are bad ones for both.
     */
    fun canInterrupt(): Boolean {
        val audio =
            context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val inCall = audio.mode == android.media.AudioManager.MODE_IN_CALL ||
            audio.mode == android.media.AudioManager.MODE_IN_COMMUNICATION ||
            audio.mode == android.media.AudioManager.MODE_RINGTONE
        val uiMode =
            context.getSystemService(Context.UI_MODE_SERVICE) as android.app.UiModeManager
        val carMode = uiMode.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_CAR
        val power =
            context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val foreground = foregroundPackage()
        val facts = PhoneNudgePolicy.Facts(
            inCall = inCall,
            // In front OR in PiP: driving with Maps over Spotify is the case that matters most.
            navigationActive = (pipOnlyPackages() + listOfNotNull(foreground)).any { pkg ->
                PhoneNudgePolicy.isNavigationPackage(pkg, isNavigationCategory(pkg))
            },
            carMode = carMode,
            // The guard's sticky foreground plus the PiP explainer, which returns before the
            // signal path and so never reaches it (#136 review).
            ownUiInFront = foreground == context.packageName || isPipExplainerActive(),
            blockOverlayActive = isBlockOverlayActive(),
            deviceLocked = isKeyguardLocked(),
            screenInteractive = power.isInteractive,
            cameraInUse = cameraInUse
        )
        val canInterrupt = PhoneNudgePolicy.canInterrupt(facts)
        if (!canInterrupt) log.d("phone nudge deferred $facts")
        return canInterrupt
    }

    private fun isNavigationCategory(packageName: String?): Boolean {
        if (packageName == null) return false
        navigationCategoryCache[packageName]?.let { return it }
        val result = try {
            context.packageManager.getApplicationInfo(packageName, 0).category ==
                android.content.pm.ApplicationInfo.CATEGORY_MAPS
        } catch (_: Exception) {
            false
        }
        navigationCategoryCache[packageName] = result
        return result
    }

    /** Camera availability for the pause policy. No CAMERA permission is needed for this callback. */
    private val cameraAvailabilityCallback:
        android.hardware.camera2.CameraManager.AvailabilityCallback by lazy {
        object : android.hardware.camera2.CameraManager.AvailabilityCallback() {
            private val unavailable =
                java.util.Collections.synchronizedSet(mutableSetOf<String>())

            override fun onCameraAvailable(cameraId: String) {
                unavailable.remove(cameraId)
                cameraInUse = unavailable.isNotEmpty()
            }

            override fun onCameraUnavailable(cameraId: String) {
                unavailable.add(cameraId)
                cameraInUse = true
            }
        }
    }

    /**
     * Shows the pause. Not a block: no `UsageEvent`, no passthrough, no launch gate. The policy has
     * already said it may interrupt; the overlay check is a belt-and-braces for a race.
     */
    private fun showPause(pause: PhoneNudge.Pause) {
        if (isBlockOverlayActive()) {
            log.i("phone nudge skipped reason=overlay_active")
            return
        }
        log.i("phone nudge pause minutes=${pause.minutes} seconds=${pause.seconds}")
        try {
            context.startActivity(
                Intent(context, PhoneNudgeActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(PhoneNudgeActivity.EXTRA_MINUTES, pause.minutes)
                    putExtra(PhoneNudgeActivity.EXTRA_PAUSE_SECONDS, pause.seconds)
                }
            )
        } catch (t: Throwable) {
            log.e("phone nudge launch failed", t)
        }
    }
}

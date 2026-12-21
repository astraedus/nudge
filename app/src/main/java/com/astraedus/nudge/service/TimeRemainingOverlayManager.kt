package com.astraedus.nudge.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.astraedus.nudge.R
import com.astraedus.nudge.ui.text.resolve
import com.astraedus.nudge.util.NudgeLogger
import com.astraedus.nudge.domain.logging.NudgeLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import com.astraedus.nudge.domain.text.compactDuration
import com.astraedus.nudge.domain.text.DurationPrecision

@Singleton
class TimeRemainingOverlayManager @Inject constructor(
    @ApplicationContext private val appContext: Context,
    logger: NudgeLogger
) : TimeRemainingOverlayManagerApi {

    private val logger: NudgeLog = logger.tagged("TimeRemainingOverlay")
    private var overlayView: View? = null
    private var windowManager: WindowManager? = null
    private var timeText: TextView? = null
    @Volatile
    private var isShowing = false
    private val density = appContext.resources.displayMetrics.density

    @Volatile
    private var serviceContext: Context? = null

    fun setServiceContext(ctx: Context) {
        serviceContext = ctx
    }

    fun clearServiceContext() {
        hide()
        serviceContext = null
    }

    override fun show() {
        if (isShowing) return
        val ctx = serviceContext ?: return

        try {
            windowManager = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            overlayView = createOverlayView(ctx)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = (16 * density).toInt()
                y = (48 * density).toInt()
            }

            windowManager?.addView(overlayView, params)
            isShowing = true
            logger.i("time remaining overlay shown")
        } catch (e: Exception) {
            logger.w("time remaining overlay show failed", e)
            resetViewState()
        }
    }

    override fun updateTimeRemaining(remainingMs: Long?, limitMinutes: Int?) {
        if (remainingMs == null || limitMinutes == null || limitMinutes <= 0 || remainingMs <= 0) {
            hide()
            return
        }
        if (!isShowing) show()

        val tv = timeText ?: return
        tv.text = tv.context.getString(
            R.string.service_time_remaining_left,
            compactDuration(remainingMs, DurationPrecision.SECONDS_UNDER_A_MINUTE).resolve(tv.context)
        )

        val limitMs = limitMinutes.toLong() * 60L * 1000L
        val pct = if (limitMs > 0) remainingMs.toFloat() / limitMs else 1f
        val textColor = when {
            pct > 0.50f -> Color.argb(240, 100, 220, 100)   // Green
            pct > 0.25f -> Color.argb(240, 255, 165, 0)     // Orange
            else -> Color.argb(255, 255, 80, 80)             // Red
        }
        tv.setTextColor(textColor)

        // Background gets more opaque as time runs low
        val bg = overlayView?.background as? GradientDrawable
        val bgAlpha = when {
            pct > 0.50f -> 140
            pct > 0.25f -> 170
            else -> 200
        }
        bg?.setColor(Color.argb(bgAlpha, 0, 0, 0))
    }

    override fun hide() {
        if (!isShowing) return
        try {
            windowManager?.removeView(overlayView)
        } catch (e: Exception) {
            logger.w("time remaining overlay hide failed", e)
        }
        resetViewState()
    }

    override fun isVisible(): Boolean = isShowing

    private fun resetViewState() {
        overlayView = null
        timeText = null
        windowManager = null
        isShowing = false
    }

    private fun createOverlayView(ctx: Context): View {
        val d = ctx.resources.displayMetrics.density

        // AwarenessOverlayWindow.Label, not a bare TextView: the accessibility class name it
        // reports is how the classifier knows this window is drawn OVER the app the user is still
        // in and carries no claim about what is in front (issue #41).
        val tv = AwarenessOverlayWindow.Label(ctx).apply {
            text = ""
            setTextColor(Color.argb(240, 100, 220, 100))
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20 * d
                setColor(Color.argb(140, 0, 0, 0))
            }
            alpha = 0.9f
        }
        timeText = tv
        return tv
    }
}

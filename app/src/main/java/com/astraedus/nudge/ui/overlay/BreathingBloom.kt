package com.astraedus.nudge.ui.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/**
 * The breathing exercise's picture: colour that opens out from [center] until it fills the whole
 * screen on the breath in, and draws back to a small disc on the breath out. Drawn edge to edge,
 * under the system bars, behind everything else on the screen.
 *
 * [fullness] and [center] are read while DRAWING, so a frame of the animation redraws this canvas
 * and recomposes nothing.
 *
 * The colours are the theme's own container colour over its background, so the screen's text keeps
 * the contrast it has on either. [overCamera] skips the background wash and thins the layers, so
 * the camera (the "camera on block screens" setting) still shows through.
 */
@Composable
internal fun BreathingBloom(
    fullness: () -> Float,
    center: () -> Offset,
    restRadius: () -> Float,
    overCamera: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val base = scheme.background
    val dark = base.luminance() < 0.5f
    // The light container is nearly as pale as the light background, so on its own the breath
    // barely showed (measured on a Pixel: 6 levels of brightness). A little primary makes it
    // readable as a breath and still leaves the primary-coloured text above it 4.5:1.
    val tint = if (dark) scheme.primaryContainer else mix(scheme.primaryContainer, scheme.primary, 0.14f)
    // Always lighter than what it falls on: the light theme's primary is a dark colour.
    val glow = if (dark) scheme.primary else Color.White
    Canvas(modifier) {
        val middle = center()
        val rest = restRadius()
        if (rest <= 0f) return@Canvas // not laid out yet
        if (!overCamera) {
            drawRect(Brush.verticalGradient(listOf(base, mix(base, tint, if (dark) 0.35f else 0.12f))))
        }
        // Far enough to cover the corner furthest from the middle, whatever the screen's shape.
        val reach = hypot(
            max(middle.x, size.width - middle.x),
            max(middle.y, size.height - middle.y)
        ) * 1.05f
        val full = fullness().coerceIn(0f, 1f)
        BLOOM_LAYERS.forEach { layer ->
            // The outer layers open a little later than the inner ones, so it unfolds like petals
            // instead of zooming like one disc.
            val radius = lerp(rest * layer.rest, reach * layer.reach, full.pow(layer.lag))
            val alpha = if (overCamera) layer.alpha * 0.5f else layer.alpha
            drawCircle(
                // Thinner in the middle than at the rim, which is what makes the layers read as
                // overlapping petals and not as one flat disc.
                brush = Brush.radialGradient(
                    0f to tint.copy(alpha = alpha * 0.5f),
                    0.7f to tint.copy(alpha = alpha * 0.75f),
                    1f to tint.copy(alpha = alpha),
                    center = middle,
                    radius = radius
                ),
                radius = radius,
                center = middle
            )
        }
        // A soft light behind the words that swells with the breath.
        val glowRadius = lerp(rest, reach * 0.7f, full)
        drawCircle(
            brush = Brush.radialGradient(
                0f to glow.copy(alpha = lerp(0.10f, if (overCamera) 0.14f else 0.30f, full)),
                1f to glow.copy(alpha = 0f),
                center = middle,
                radius = glowRadius
            ),
            radius = glowRadius,
            center = middle
        )
    }
}

/**
 * One disc of the bloom. [rest] is its radius with empty lungs, as a share of the progress ring's;
 * [reach] its radius with full lungs, as a share of the distance to the furthest corner.
 */
private class BloomLayer(val rest: Float, val reach: Float, val lag: Float, val alpha: Float)

private val BLOOM_LAYERS = listOf(
    BloomLayer(rest = 0.92f, reach = 1.00f, lag = 1.6f, alpha = 0.70f),
    BloomLayer(rest = 0.80f, reach = 0.76f, lag = 1.4f, alpha = 0.45f),
    BloomLayer(rest = 0.68f, reach = 0.55f, lag = 1.2f, alpha = 0.50f),
    BloomLayer(rest = 0.56f, reach = 0.37f, lag = 1.0f, alpha = 0.55f)
)

/** [amount] of [b] painted over [a]. Both opaque. */
private fun mix(a: Color, b: Color, amount: Float): Color = Color(
    red = lerp(a.red, b.red, amount),
    green = lerp(a.green, b.green, amount),
    blue = lerp(a.blue, b.blue, amount)
)

/** How much of the wait is done, as a thin ring around the words. [progress] is read while drawing. */
@Composable
internal fun BreathingProgressRing(progress: () -> Float, modifier: Modifier = Modifier) {
    val done = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f)
    Canvas(modifier) {
        val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
        val inset = stroke.width / 2f
        val topLeft = Offset(inset, inset)
        val arc = Size(size.width - stroke.width, size.height - stroke.width)
        drawArc(track, 0f, 360f, useCenter = false, topLeft = topLeft, size = arc, style = stroke)
        val sweep = 360f * progress().coerceIn(0f, 1f)
        if (sweep > 0f) {
            drawArc(done, -90f, sweep, useCenter = false, topLeft = topLeft, size = arc, style = stroke)
        }
    }
}

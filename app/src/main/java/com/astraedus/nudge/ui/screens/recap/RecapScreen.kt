package com.astraedus.nudge.ui.screens.recap

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.astraedus.nudge.R
import com.astraedus.nudge.ui.feedback.FeedbackSheet
import com.astraedus.nudge.ui.text.asString
import com.astraedus.nudge.ui.text.resolve
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The year recap: full-screen cards, one fact each, tapped through like a story.
 *
 * It has its own fixed dark palette, on purpose. It is a once-a-year moment and should look like
 * one in light theme, dark theme and with dynamic colour, and the picture it shares has to match
 * the screen it came from. Everything moving is drawn with Compose's own animation and `Canvas`:
 * no animation library and no image assets, so it adds nothing to the APK but this code.
 *
 * Reads only. It writes no rule, no setting and no stamp.
 */
@Composable
fun RecapScreen(
    onNavigateBack: () -> Unit,
    viewModel: RecapViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showFeedback by rememberSaveable { mutableStateOf(false) }

    BackHandler(onBack = onNavigateBack)

    RecapContent(
        state = state,
        is24Hour = DateFormat.is24HourFormat(context),
        onClose = onNavigateBack,
        onShare = {
            RecapShare.share(
                context = context,
                summary = state.summary,
                topAppLabel = state.topApps.firstOrNull()?.label?.resolve(context),
                is24Hour = DateFormat.is24HourFormat(context)
            )
        },
        onFeedback = { showFeedback = true }
    )

    if (showFeedback) FeedbackSheet(onDismiss = { showFeedback = false })
}

/**
 * The recap from plain state. [initialPage] and [animate] exist for the screenshot gallery, which
 * needs one settled card per picture; the app always starts at the first card with motion on.
 */
@Composable
fun RecapContent(
    state: RecapUiState,
    is24Hour: Boolean,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onFeedback: () -> Unit,
    initialPage: Int = 0,
    animate: Boolean = true
) {
    if (state.isLoading) {
        Box(Modifier.fillMaxSize().background(RecapColors.Night), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = RecapColors.Mint)
        }
        return
    }

    val pages = remember(state) { RecapPages.build(state, ZoneId.systemDefault()) }
    var index by rememberSaveable { mutableIntStateOf(initialPage.coerceIn(0, pages.lastIndex)) }
    var forward by remember { mutableStateOf(true) }
    val last = index == pages.lastIndex
    val nextCardLabel = stringResource(R.string.recap_next_card_action)

    fun go(delta: Int) {
        val next = (index + delta).coerceIn(0, pages.lastIndex)
        if (next != index) {
            forward = delta > 0
            index = next
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(RecapColors.Night)
            // Left third goes back, the rest goes on: the story gesture people already know. The
            // last card has real buttons, which take their own taps before this sees them.
            .pointerInput(pages.size) {
                detectTapGestures { offset -> go(if (offset.x < size.width / 3f) -1 else 1) }
            }
            .semantics {
                if (!last) onClick(label = nextCardLabel) { go(1); true }
            }
    ) {
        AnimatedContent(
            targetState = index,
            transitionSpec = {
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(320)) { it / 6 * dir } + fadeIn(tween(320))) togetherWith
                    (slideOutHorizontally(tween(220)) { -it / 6 * dir } + fadeOut(tween(220)))
            },
            label = "recapPage"
        ) { page ->
            // 0 to 1 once per card: numbers count up and charts grow on it.
            val enter = remember { Animatable(if (animate) 0f else 1f) }
            LaunchedEffect(Unit) { enter.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }
            RecapCard(
                page = pages[page],
                progress = enter.value,
                is24Hour = is24Hour,
                animate = animate,
                onShare = onShare,
                onFeedback = onFeedback,
                onClose = onClose
            )
        }

        Column(Modifier.windowInsetsPadding(WindowInsets.systemBars).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pages.indices.forEach { i ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (i <= index) RecapColors.Cream else RecapColors.Cream.copy(alpha = 0.25f))
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.recap_close_description), tint = RecapColors.Cream)
                }
            }
        }

        if (index == 0) {
            Text(
                stringResource(R.string.recap_tap_to_continue),
                color = RecapColors.Cream.copy(alpha = 0.7f),
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .padding(bottom = 28.dp)
            )
        }
    }
}

/** The recap's own colours. Fixed in every theme; see [RecapScreen]. */
internal object RecapColors {
    val Night = Color(0xFF0B2621)
    val Deep = Color(0xFF0F3A32)
    val Teal = Color(0xFF1B6B5A)
    val Mint = Color(0xFF8BD6C1)
    val Cream = Color(0xFFF6F1E4)
    val Gold = Color(0xFFF2C66B)
    val Berry = Color(0xFFF08A7C)
    val BerryDeep = Color(0xFF3B1D22)
    val BerryNight = Color(0xFF1C0F12)
    val Indigo = Color(0xFF1D2347)
    val IndigoNight = Color(0xFF0D1025)
    val Dawn = Color(0xFF3D3014)
    val DawnNight = Color(0xFF171207)
}

private enum class Mood(val top: Color, val bottom: Color, val accent: Color) {
    GREEN(RecapColors.Deep, RecapColors.Night, RecapColors.Mint),
    BRIGHT(RecapColors.Teal, RecapColors.Deep, RecapColors.Cream),
    BERRY(RecapColors.BerryDeep, RecapColors.BerryNight, RecapColors.Berry),
    NIGHT(RecapColors.Indigo, RecapColors.IndigoNight, RecapColors.Berry),
    DAWN(RecapColors.Dawn, RecapColors.DawnNight, RecapColors.Gold),
    GOLD(RecapColors.Deep, RecapColors.Night, RecapColors.Gold)
}

@Composable
private fun RecapCard(
    page: RecapPage,
    progress: Float,
    is24Hour: Boolean,
    animate: Boolean,
    onShare: () -> Unit,
    onFeedback: () -> Unit,
    onClose: () -> Unit
) {
    val locale = Locale.getDefault()
    when (page) {
        is RecapPage.Intro -> CardFrame(Mood.GREEN, backdrop = { Snow(animate) }) {
            Eyebrow(stringResource(R.string.recap_intro_eyebrow), Mood.GREEN.accent)
            Text(
                page.year.toString(),
                color = RecapColors.Cream,
                fontSize = 104.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-3).sp
            )
            Headline(stringResource(R.string.recap_intro_headline))
            page.since?.let { Body(it.asString()) }
        }

        is RecapPage.Total -> CardFrame(Mood.BRIGHT) {
            Eyebrow(stringResource(R.string.recap_total_eyebrow), Mood.BRIGHT.accent)
            BigNumber(page.attempts, progress, RecapColors.Cream)
            Headline(stringResource(R.string.recap_times_nudge_stepped_in))
            Body(pluralStringResource(R.plurals.recap_total_days, page.activeDays, RecapPages.count(page.activeDays)))
        }

        is RecapPage.WalkAways -> CardFrame(Mood.GREEN) {
            Eyebrow(stringResource(R.string.recap_walk_aways_eyebrow), Mood.GREEN.accent)
            BigNumber(page.walkAways, progress, RecapColors.Mint)
            Headline(stringResource(R.string.recap_walk_aways_headline))
            Spacer(Modifier.height(28.dp))
            RateRing(page.rate, progress, RecapColors.Mint)
            Spacer(Modifier.height(12.dp))
            Body(stringResource(R.string.recap_walk_aways_rate, RecapPages.percent(page.rate)))
        }

        is RecapPage.TopApp -> CardFrame(Mood.BERRY) {
            Eyebrow(stringResource(R.string.recap_top_app_eyebrow), Mood.BERRY.accent)
            Body(stringResource(R.string.recap_top_app_lead_in))
            Text(
                page.top.label.asString(),
                color = RecapColors.Berry,
                fontSize = 52.sp,
                lineHeight = 56.sp,
                fontWeight = FontWeight.Black,
                maxLines = 2
            )
            Headline(stringResource(R.string.recap_top_app_times, RecapPages.count((page.top.attempts * progress).roundToInt())))
            if (page.others.isNotEmpty()) {
                Spacer(Modifier.height(28.dp))
                page.others.forEachIndexed { i, app ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text("${i + 2}", color = RecapColors.Cream.copy(alpha = 0.5f), fontSize = 18.sp, modifier = Modifier.padding(end = 14.dp))
                        Text(app.label.asString(), color = RecapColors.Cream, fontSize = 18.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        Text(RecapPages.count(app.attempts), color = RecapColors.Cream.copy(alpha = 0.7f), fontSize = 18.sp)
                    }
                }
            }
        }

        is RecapPage.WeakHour -> CardFrame(Mood.NIGHT) {
            Eyebrow(stringResource(R.string.recap_weak_hour_eyebrow), Mood.NIGHT.accent)
            Text(RecapPages.hourLabel(page.hour.hour, is24Hour).asString(), color = RecapColors.Berry, fontSize = 76.sp, fontWeight = FontWeight.Black)
            Headline(stringResource(R.string.recap_weak_hour_headline))
            Spacer(Modifier.height(32.dp))
            HourBars(page.hours.map { it.wentThrough }, page.hour.hour, progress, RecapColors.Berry, is24Hour)
        }

        is RecapPage.StrongHour -> CardFrame(Mood.DAWN) {
            Eyebrow(stringResource(R.string.recap_strong_hour_eyebrow), Mood.DAWN.accent)
            Text(RecapPages.hourLabel(page.hour.hour, is24Hour).asString(), color = RecapColors.Gold, fontSize = 76.sp, fontWeight = FontWeight.Black)
            Headline(stringResource(R.string.recap_strong_hour_headline, RecapPages.percent(page.hour.rate)))
            Spacer(Modifier.height(32.dp))
            // Rate, not count, so the named hour is the tall bar: it was picked on rate. Hours with too
            // few block screens to have a rate worth drawing stay flat.
            HourBars(
                page.hours.map { if (it.attempts >= RecapCalculator.MIN_HOUR_SAMPLE) RecapPages.percent(it.rate) else 0 },
                page.hour.hour, progress, RecapColors.Gold, is24Hour
            )
        }

        is RecapPage.RoughDay -> CardFrame(Mood.BERRY) {
            Eyebrow(stringResource(R.string.recap_rough_day_eyebrow), Mood.BERRY.accent)
            Text(page.date.asString(), color = RecapColors.Cream, fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(20.dp))
            BigNumber(page.attempts, progress, RecapColors.Berry)
            Headline(stringResource(R.string.recap_times_nudge_stepped_in))
            Body(stringResource(R.string.recap_rough_day_note))
        }

        is RecapPage.Months -> CardFrame(Mood.GREEN) {
            Eyebrow(stringResource(R.string.recap_months_eyebrow), Mood.GREEN.accent)
            Headline(stringResource(R.string.recap_months_headline))
            Spacer(Modifier.height(32.dp))
            MonthBars(page.months, progress, locale)
            page.trend?.let {
                Spacer(Modifier.height(28.dp))
                Body(it.asString())
            }
        }

        is RecapPage.Type -> CardFrame(Mood.GOLD, backdrop = { Confetti(animate) }) {
            Eyebrow(stringResource(R.string.recap_type_eyebrow, page.year), Mood.GOLD.accent)
            Text(
                stringResource(page.persona.titleRes),
                color = RecapColors.Gold,
                fontSize = 56.sp,
                lineHeight = 60.sp,
                fontWeight = FontWeight.Black
            )
            Spacer(Modifier.height(12.dp))
            Headline(stringResource(page.persona.lineRes))
        }

        is RecapPage.NotEnough -> CardFrame(Mood.GREEN) {
            Eyebrow(stringResource(R.string.recap_not_enough_eyebrow), Mood.GREEN.accent)
            BigNumber(page.attempts, progress, RecapColors.Cream)
            Headline(pluralStringResource(R.plurals.recap_not_enough_times, page.attempts))
            Body(stringResource(R.string.recap_not_enough_body))
        }

        is RecapPage.End -> CardFrame(Mood.GREEN, backdrop = { Snow(animate) }) {
            Headline(stringResource(R.string.recap_end_headline, page.year))
            Body(stringResource(R.string.recap_end_body))
            Spacer(Modifier.height(36.dp))
            if (page.canShare) {
                Button(
                    onClick = onShare,
                    colors = ButtonDefaults.buttonColors(containerColor = RecapColors.Mint, contentColor = RecapColors.Night),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text(stringResource(R.string.recap_end_share), fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
                Spacer(Modifier.height(12.dp))
            }
            OutlinedButton(
                onClick = onFeedback,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = RecapColors.Cream),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text(stringResource(R.string.recap_end_send_feedback), fontSize = 16.sp) }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.common_done), color = RecapColors.Cream.copy(alpha = 0.8f), fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun CardFrame(
    mood: Mood,
    backdrop: @Composable () -> Unit = {},
    content: @Composable () -> Unit
) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(mood.top, mood.bottom)))) {
        backdrop()
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 28.dp)
                .padding(top = 72.dp, bottom = 64.dp),
            verticalArrangement = Arrangement.Center
        ) { content() }
    }
}

@Composable
private fun Eyebrow(text: String, color: Color) {
    Text(
        text.uppercase(),
        color = color,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.sp,
        modifier = Modifier.padding(bottom = 14.dp)
    )
}

@Composable
private fun Headline(text: String) {
    Text(text, color = RecapColors.Cream, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Body(text: String) {
    Text(
        text,
        color = RecapColors.Cream.copy(alpha = 0.78f),
        fontSize = 17.sp,
        lineHeight = 24.sp,
        modifier = Modifier.padding(top = 8.dp)
    )
}

/** Counts up to [value] as the card settles. The font steps down so six digits still fit. */
@Composable
private fun BigNumber(value: Int, progress: Float, color: Color) {
    val shown = (value * progress).roundToInt()
    val size = when {
        value >= 100_000 -> 68.sp
        value >= 10_000 -> 80.sp
        else -> 96.sp
    }
    Text(
        RecapPages.count(shown),
        color = color,
        fontSize = size,
        fontWeight = FontWeight.Black,
        letterSpacing = (-2).sp,
        maxLines = 1
    )
}

@Composable
private fun RateRing(rate: Float, progress: Float, color: Color) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(132.dp)) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(color.copy(alpha = 0.18f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(
                color, -90f, 360f * rate * progress, false, Offset(inset, inset), arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Text(
            "${(RecapPages.percent(rate) * progress).roundToInt()}%",
            color = RecapColors.Cream,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/** 24 bars, midnight to midnight, with the named hour in the accent colour. */
@Composable
private fun HourBars(values: List<Int>, highlight: Int, progress: Float, accent: Color, is24Hour: Boolean) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val description = stringResource(R.string.recap_hours_chart_description, RecapPages.hourLabel(highlight, is24Hour).asString())
    Canvas(Modifier.fillMaxWidth().height(150.dp).clearAndSetSemantics { contentDescription = description }) {
        val gap = 3.dp.toPx()
        val barWidth = (size.width - gap * (values.size - 1)) / values.size
        val floor = 3.dp.toPx()
        values.forEachIndexed { i, v ->
            val h = floor + (size.height - floor) * (v.toFloat() / max) * progress
            drawRoundRect(
                color = if (i == highlight) accent else RecapColors.Cream.copy(alpha = 0.22f),
                topLeft = Offset(i * (barWidth + gap), size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(0, 6, 12, 18, 23).forEach {
            Text(RecapPages.hourLabel(it, is24Hour).asString(), color = RecapColors.Cream.copy(alpha = 0.6f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun MonthBars(months: List<RecapMonth>, progress: Float, locale: Locale) {
    val max = (months.maxOfOrNull { it.attempts } ?: 0).coerceAtLeast(1)
    val chartDescription = stringResource(R.string.recap_months_chart_description)
    Row(
        Modifier.fillMaxWidth().height(170.dp).clearAndSetSemantics { contentDescription = chartDescription },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        months.forEach { m ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((6 + 130 * (m.attempts.toFloat() / max) * progress).dp)
                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                        .background(Brush.verticalGradient(listOf(RecapColors.Mint, RecapColors.Teal)))
                )
                Text(
                    RecapPages.monthInitial(m.month, locale),
                    color = RecapColors.Cream.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

private class Flake(val x: Float, val y: Float, val radius: Float, val speed: Int, val alpha: Float, val hue: Int)

/**
 * How visible a particle is at [fraction] of the card's height: full at the top and bottom, faint
 * through the middle, where the words are. Motion stays; it just never competes with a number.
 */
private fun clearOfText(fraction: Float): Float {
    val fromCentre = kotlin.math.abs(fraction - 0.5f) * 2f
    return (0.12f + 0.88f * fromCentre * fromCentre).coerceIn(0f, 1f)
}

private fun flakes(count: Int, seed: Int): List<Flake> {
    val random = Random(seed)
    return List(count) {
        Flake(
            x = random.nextFloat(),
            y = random.nextFloat(),
            radius = 1.2f + random.nextFloat() * 2.6f,
            // Whole laps per cycle, so the wrap at the end of the loop is seamless.
            speed = 1 + random.nextInt(3),
            alpha = 0.25f + random.nextFloat() * 0.55f,
            hue = random.nextInt(4)
        )
    }
}

@Composable
private fun drift(animate: Boolean, millis: Int): Float {
    if (!animate) return 0f
    val transition = rememberInfiniteTransition(label = "drift")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(millis, easing = LinearEasing), RepeatMode.Restart),
        label = "driftT"
    )
    return t
}

/** Slow snow behind the first and last cards. Decoration only: hidden from screen readers. */
@Composable
private fun Snow(animate: Boolean) {
    val items = remember { flakes(count = 46, seed = 2026) }
    val t = drift(animate, millis = 24_000)
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        items.forEach { f ->
            val fraction = (f.y + t * f.speed) % 1f
            val y = fraction * size.height
            val sway = kotlin.math.sin((t * f.speed + f.x) * 6.283f) * 10.dp.toPx()
            drawCircle(
                RecapColors.Cream.copy(alpha = f.alpha * clearOfText(fraction)),
                f.radius.dp.toPx(),
                Offset(f.x * size.width + sway, y)
            )
        }
    }
}

/** Paper confetti behind the "type" card. */
@Composable
private fun Confetti(animate: Boolean) {
    val items = remember { flakes(count = 60, seed = 12) }
    val palette = listOf(RecapColors.Gold, RecapColors.Mint, RecapColors.Berry, RecapColors.Cream)
    val t = drift(animate, millis = 14_000)
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        items.forEach { f ->
            val fraction = (f.y + t * f.speed) % 1f
            val centre = Offset(f.x * size.width, fraction * size.height)
            val w = (f.radius * 3.2f).dp.toPx()
            rotate(degrees = (f.x * 360f) + t * 360f * f.speed, pivot = centre) {
                drawRect(
                    color = palette[f.hue].copy(alpha = (0.35f + f.alpha * 0.5f) * clearOfText(fraction)),
                    topLeft = Offset(centre.x - w / 2f, centre.y - w / 4f),
                    size = Size(w, w / 2f)
                )
            }
        }
    }
}

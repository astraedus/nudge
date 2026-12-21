package com.astraedus.nudge.ui.guide

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.ui.components.ProportionalBar
import com.astraedus.nudge.ui.components.blockModeLabel

/**
 * The drawing on a tour page: a small, still mock-up of the real screen the page talks about.
 *
 * They are pictures, not controls. `clearAndSetSemantics` hides every word and switch inside from
 * TalkBack and from the UI harnesses, which find things by their text: a mock "Instagram" row here
 * must never be the node a QA script taps, and a screen reader should hear the page's title and
 * sentence, not a list of fake switches.
 */
@Composable
fun TourPictureBox(picture: TourPicture, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
            .padding(16.dp)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center
    ) {
        when (picture) {
            TourPicture.PICK_APPS -> PickAppsPicture()
            TourPicture.MODES -> ModesPicture()
            TourPicture.WAIT_OR_LEAVE -> WaitOrLeavePicture()
            TourPicture.LIMITS -> LimitsPicture()
            TourPicture.FEEDS -> FeedsPicture()
        }
    }
}

/** The white card every picture is drawn on, so they all read as "a piece of the app". */
@Composable
private fun PictureCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        content()
    }
}

// Flat stand-in colours for app icons. Fictional tiles, not the apps' real artwork.
private val TileRose = Color(0xFFC13584)
private val TileRed = Color(0xFFE53935)
private val TileBlue = Color(0xFF4285F4)

@Composable
private fun AppTile(color: Color) {
    Box(
        Modifier
            .size(32.dp)
            .background(color, RoundedCornerShape(9.dp))
    )
}

@Composable
private fun PickAppsPicture() {
    PictureCard {
        Column {
            AppSwitchRow(TileRose, "Instagram", on = true)
            AppSwitchRow(TileRed, "YouTube", on = true)
            AppSwitchRow(TileBlue, stringResource(R.string.tour_picture_app_maps), on = false)
        }
    }
}

@Composable
private fun AppSwitchRow(tile: Color, name: String, on: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppTile(tile)
        Spacer(Modifier.width(12.dp))
        Text(
            name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        // onCheckedChange = null: drawn, not interactive.
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable
private fun ModesPicture() {
    PictureCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            // Names come from the one place the app names its modes, so this cannot drift from the
            // picker the page is describing.
            ModeRow(Icons.Outlined.Timer, blockModeLabel(BlockMode.DELAY), stringResource(R.string.tour_picture_mode_delay))
            ModeRow(Icons.Outlined.TouchApp, blockModeLabel(BlockMode.HOLD), stringResource(R.string.tour_picture_mode_hold))
            ModeRow(Icons.Outlined.Air, blockModeLabel(BlockMode.BREATHING), stringResource(R.string.tour_picture_mode_breathing))
            ModeRow(Icons.Outlined.Face, blockModeLabel(BlockMode.MIRROR), stringResource(R.string.tour_picture_mode_mirror))
            ModeRow(Icons.Outlined.Block, blockModeLabel(BlockMode.HARD_BLOCK), stringResource(R.string.tour_picture_mode_hard_block))
        }
    }
}

@Composable
private fun ModeRow(icon: ImageVector, name: String, meaning: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(12.dp))
        Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(12.dp))
        Text(
            meaning,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // Wraps on a narrow phone at a large font instead of cutting the words off.
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun WaitOrLeavePicture() {
    PictureCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Instagram",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            CountdownRing(text = "15")
            Spacer(Modifier.height(16.dp))
            // The real button's words (DelayContent), drawn as a pill.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.tour_picture_changed_my_mind),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}

/** A countdown ring two thirds of the way round, the number in the middle. */
@Composable
private fun CountdownRing(text: String) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val progress = MaterialTheme.colorScheme.primary
    Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(88.dp)) {
            val stroke = 6.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = track,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke)
            )
            drawArc(
                color = progress,
                startAngle = -90f,
                sweepAngle = 240f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Text(
            text,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun LimitsPicture() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PictureCard {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                PictureHeading(
                    Icons.Outlined.Timer,
                    pluralStringResource(R.plurals.tour_picture_minutes_a_day, 30, 30)
                )
                Spacer(Modifier.height(12.dp))
                // 18 of 30 minutes used. The same bar the real screens draw.
                ProportionalBar(fraction = 0.6f, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(
                        R.string.tour_picture_left_today,
                        stringResource(R.string.duration_compact_minutes, 12)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        PictureCard {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                PictureHeading(
                    Icons.Outlined.CalendarMonth,
                    stringResource(R.string.tour_picture_time_range, "9:00", "17:00")
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayLetters.forEachIndexed { index, day ->
                        DayDot(stringResource(day), on = index < 5)
                    }
                }
            }
        }
    }
}

/** One letter per day, Monday first, as the picture's day circles show them. */
private val DayLetters = listOf(
    R.string.tour_picture_day_mon,
    R.string.tour_picture_day_tue,
    R.string.tour_picture_day_wed,
    R.string.tour_picture_day_thu,
    R.string.tour_picture_day_fri,
    R.string.tour_picture_day_sat,
    R.string.tour_picture_day_sun
)

@Composable
private fun PictureHeading(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DayDot(day: String, on: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(28.dp)
            .background(if (on) colors.primary else Color.Transparent, CircleShape)
            .border(1.dp, if (on) colors.primary else colors.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            day,
            style = MaterialTheme.typography.labelMedium,
            color = if (on) colors.onPrimary else colors.onSurfaceVariant
        )
    }
}

@Composable
private fun FeedsPicture() {
    PictureCard {
        Column {
            FeedRow(TileRed, "YouTube Shorts", open = false)
            FeedRow(TileRose, "Instagram Reels", open = false)
            FeedRow(null, stringResource(R.string.tour_picture_rest_of_app), open = true)
        }
    }
}

@Composable
private fun FeedRow(tile: Color?, name: String, open: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (tile != null) {
            AppTile(tile)
        } else {
            Box(
                Modifier
                    .size(32.dp)
                    .border(1.dp, colors.outlineVariant, RoundedCornerShape(9.dp))
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .background(
                    if (open) colors.primaryContainer else colors.errorContainer,
                    CircleShape
                )
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Text(
                stringResource(if (open) R.string.tour_picture_status_open else R.string.tour_picture_status_blocked),
                style = MaterialTheme.typography.labelMedium,
                color = if (open) colors.onPrimaryContainer else colors.onErrorContainer
            )
        }
    }
}

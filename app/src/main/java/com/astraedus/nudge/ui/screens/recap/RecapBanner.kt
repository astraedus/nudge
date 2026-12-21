package com.astraedus.nudge.ui.screens.recap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astraedus.nudge.R
import java.time.Instant
import java.time.ZoneId

/**
 * The way into the recap: one row in the recap's own colours, so it reads as the same thing it
 * opens. Home shows it for the season only ([RecapSeason]); Usage Stats shows it all year.
 */
@Composable
fun RecapBanner(year: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(RecapColors.Teal, RecapColors.Deep)))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = RecapColors.Gold)
        Text(
            stringResource(R.string.recap_banner_title, year),
            color = RecapColors.Cream,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp)
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = RecapColors.Cream)
    }
}

/** When Home offers the recap: 1 December to 15 January. The rest of the year it lives in Stats. */
object RecapSeason {

    const val LAST_JANUARY_DAY = 15

    /** The recap year to offer on Home at [nowMs], or null out of season. */
    fun yearOnHome(nowMs: Long, zone: ZoneId): Int? {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return when {
            today.monthValue == 12 -> today.year
            today.monthValue == 1 && today.dayOfMonth <= LAST_JANUARY_DAY -> today.year - 1
            else -> null
        }
    }
}

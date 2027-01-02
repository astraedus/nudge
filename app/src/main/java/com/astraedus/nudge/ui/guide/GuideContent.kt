package com.astraedus.nudge.ui.guide

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MoreTime
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.ui.graphics.vector.ImageVector
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.model.BlockMode
import com.astraedus.nudge.ui.components.blockModeLabelRes

/**
 * One page of the tour: a picture ([TourPicture]), a title and one or two short sentences. The
 * words are string resources, read in the phone's language where the page is drawn.
 */
data class TourPage(val picture: TourPicture, @StringRes val title: Int, @StringRes val body: Int)

/** Which drawing a [TourPage] shows. The drawings themselves live in `TourPictures.kt`. */
enum class TourPicture { PICK_APPS, MODES, WAIT_OR_LEAVE, LIMITS, FEEDS }

/** One line of a topic. [lead] is the name of the thing the line explains, when it has one. */
data class GuidePoint(@StringRes val lead: Int?, @StringRes val text: Int)

/** One topic in Settings > How Nudge works: a title in the list, its [points] on tap. */
data class GuideTopic(val icon: ImageVector, @StringRes val title: Int, val points: List<GuidePoint>)

/**
 * Every line of the tour and the guide, in one place. The English (and, under `values-<lang>/`,
 * its translations) lives in `res/values/strings.xml`; this file says which line goes where.
 *
 * This is the app explaining its own rules, so each line has to stay true. A line that names a
 * control quotes the label on screen ("Block the whole app", "Block several apps"), and
 * `GuideContentTest` checks those quotes against the screens that draw them. When a behaviour
 * described here changes, change the line in the same PR.
 *
 * Keep it short: a title, then what it does. No feature gets a sentence about why it is good.
 */
object GuideContent {

    val tour: List<TourPage> = listOf(
        TourPage(TourPicture.PICK_APPS, R.string.tour_pick_apps_title, R.string.tour_pick_apps_body),
        TourPage(TourPicture.MODES, R.string.tour_modes_title, R.string.tour_modes_body),
        TourPage(TourPicture.WAIT_OR_LEAVE, R.string.tour_wait_title, R.string.tour_wait_body),
        TourPage(TourPicture.LIMITS, R.string.tour_limits_title, R.string.tour_limits_body),
        TourPage(TourPicture.FEEDS, R.string.tour_feeds_title, R.string.tour_feeds_body)
    )

    val topics: List<GuideTopic> = listOf(
        GuideTopic(
            Icons.Outlined.HourglassEmpty,
            R.string.guide_topic_block_modes,
            // The leads are the picker's own labels, so the guide cannot call a mode something else.
            listOf(
                GuidePoint(blockModeLabelRes(BlockMode.DELAY), R.string.guide_block_modes_delay),
                GuidePoint(blockModeLabelRes(BlockMode.HOLD), R.string.guide_block_modes_hold),
                GuidePoint(blockModeLabelRes(BlockMode.BREATHING), R.string.guide_block_modes_breathing),
                GuidePoint(blockModeLabelRes(BlockMode.MIRROR), R.string.guide_block_modes_mirror),
                GuidePoint(blockModeLabelRes(BlockMode.HARD_BLOCK), R.string.guide_block_modes_hard_block)
            )
        ),
        GuideTopic(
            Icons.Outlined.MeetingRoom,
            R.string.guide_topic_after_wait,
            listOf(
                GuidePoint(null, R.string.guide_after_wait_ask),
                GuidePoint(null, R.string.guide_after_wait_stays_open),
                GuidePoint(null, R.string.guide_after_wait_home_ends),
                GuidePoint(null, R.string.guide_after_wait_short_trips),
                GuidePoint(R.string.guide_after_wait_keep_pass_lead, R.string.guide_after_wait_keep_pass)
            )
        ),
        GuideTopic(
            Icons.Outlined.Timer,
            R.string.guide_topic_daily_limits,
            listOf(
                GuidePoint(null, R.string.guide_daily_limits_minutes),
                GuidePoint(null, R.string.guide_daily_limits_mode_applies),
                GuidePoint(null, R.string.guide_daily_limits_surfaces)
            )
        ),
        GuideTopic(
            Icons.Outlined.CalendarMonth,
            R.string.guide_topic_schedules,
            listOf(
                GuidePoint(R.string.guide_schedules_days_times_lead, R.string.guide_schedules_days_times),
                GuidePoint(R.string.guide_schedules_add_time_lead, R.string.guide_schedules_add_time),
                GuidePoint(R.string.guide_schedules_first_unlock_lead, R.string.guide_schedules_first_unlock),
                GuidePoint(null, R.string.guide_schedules_single_app)
            )
        ),
        GuideTopic(
            Icons.Outlined.SmartDisplay,
            R.string.guide_topic_feeds,
            listOf(
                GuidePoint(null, R.string.guide_feeds_open_app),
                GuidePoint(R.string.guide_feeds_feature_rules_lead, R.string.guide_feeds_feature_rules),
                GuidePoint(R.string.guide_feeds_whole_app_lead, R.string.guide_feeds_whole_app),
                GuidePoint(R.string.config_screen_title, R.string.guide_feeds_screen)
            )
        ),
        GuideTopic(
            Icons.Outlined.Language,
            R.string.guide_topic_websites,
            listOf(
                GuidePoint(R.string.guide_websites_web_too_lead, R.string.guide_websites_web_too),
                GuidePoint(null, R.string.guide_websites_other_sites),
                GuidePoint(R.string.guide_websites_restricted_lead, R.string.guide_websites_restricted)
            )
        ),
        GuideTopic(
            Icons.Outlined.Folder,
            R.string.guide_topic_several_apps,
            listOf(
                GuidePoint(null, R.string.guide_several_apps_how),
                GuidePoint(R.string.guide_several_apps_group_lead, R.string.guide_several_apps_group),
                GuidePoint(R.string.guide_several_apps_all_lead, R.string.guide_several_apps_all)
            )
        ),
        GuideTopic(
            Icons.Outlined.MoreTime,
            R.string.guide_topic_daily_pass,
            listOf(
                GuidePoint(null, R.string.guide_daily_pass_button),
                GuidePoint(null, R.string.guide_daily_pass_one_a_day),
                GuidePoint(null, R.string.guide_daily_pass_turn_off)
            )
        ),
        GuideTopic(
            Icons.Outlined.LockOpen,
            R.string.guide_topic_trust,
            listOf(
                GuidePoint(null, R.string.guide_trust_start),
                GuidePoint(null, R.string.guide_trust_how),
                GuidePoint(null, R.string.guide_trust_open),
                GuidePoint(null, R.string.guide_trust_remind),
                GuidePoint(R.string.guide_trust_receipts_lead, R.string.guide_trust_receipts),
                GuidePoint(null, R.string.guide_trust_turn_off)
            )
        ),
        GuideTopic(
            Icons.Outlined.Lock,
            R.string.guide_topic_strict_mode,
            listOf(
                GuidePoint(null, R.string.guide_strict_mode_code),
                GuidePoint(null, R.string.guide_strict_mode_stricter),
                GuidePoint(null, R.string.guide_strict_mode_where)
            )
        ),
        GuideTopic(
            Icons.Outlined.PowerSettingsNew,
            R.string.guide_topic_nuke_mode,
            listOf(
                GuidePoint(null, R.string.guide_nuke_mode_list),
                GuidePoint(null, R.string.guide_nuke_mode_key),
                GuidePoint(null, R.string.guide_nuke_mode_emergency),
                GuidePoint(null, R.string.guide_nuke_mode_setup)
            )
        ),
        GuideTopic(
            Icons.Outlined.Extension,
            R.string.guide_topic_more_tools,
            listOf(
                GuidePoint(R.string.guide_more_tools_redirect_lead, R.string.guide_more_tools_redirect),
                GuidePoint(R.string.guide_more_tools_auto_kick_lead, R.string.guide_more_tools_auto_kick),
                GuidePoint(R.string.guide_more_tools_counter_lead, R.string.guide_more_tools_counter),
                GuidePoint(R.string.guide_more_tools_grayscale_lead, R.string.guide_more_tools_grayscale),
                GuidePoint(R.string.guide_more_tools_widgets_lead, R.string.guide_more_tools_widgets),
                GuidePoint(R.string.guide_more_tools_backup_lead, R.string.guide_more_tools_backup)
            )
        )
    )
}

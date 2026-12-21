package com.astraedus.nudge.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import com.astraedus.nudge.R
import com.astraedus.nudge.domain.packages.AppCategory

/**
 * A category's name on a chip: "Social & Communication", "Music & Audio". Nudge's own titles, in one
 * style (Title Case, joined by "&"). Android's `ApplicationInfo.getCategoryTitle` was used first, and
 * it named seven categories "X & Y" and one "Music and audio", so one chip read differently from the
 * other seven. The titles are the app's own string resources, so they are translated as a set.
 *
 * UNDEFINED is never offered as a chip; it is named for exhaustiveness only.
 */
internal fun categoryTitleRes(category: AppCategory): Int = when (category) {
    AppCategory.SOCIAL -> R.string.component_category_social
    AppCategory.VIDEO -> R.string.component_category_video
    AppCategory.GAME -> R.string.component_category_game
    AppCategory.NEWS -> R.string.component_category_news
    AppCategory.AUDIO -> R.string.component_category_audio
    AppCategory.IMAGE -> R.string.component_category_image
    AppCategory.MAPS -> R.string.component_category_maps
    AppCategory.PRODUCTIVITY -> R.string.component_category_productivity
    AppCategory.UNDEFINED -> R.string.component_category_other
}

@Composable
@ReadOnlyComposable
fun categoryTitle(category: AppCategory): String = stringResource(categoryTitleRes(category))

/**
 * The tag on a member row: the first part of the category title ("Social", "Music"). The full title
 * ellipsised on every row on the bench ("Social & Communica…"). A resource of its own, because a
 * translation cannot be split at " & ".
 */
internal fun shortCategoryTitleRes(category: AppCategory): Int = when (category) {
    AppCategory.SOCIAL -> R.string.component_category_social_short
    AppCategory.VIDEO -> R.string.component_category_video_short
    AppCategory.NEWS -> R.string.component_category_news_short
    AppCategory.AUDIO -> R.string.component_category_audio_short
    AppCategory.IMAGE -> R.string.component_category_image_short
    AppCategory.MAPS -> R.string.component_category_maps_short
    AppCategory.GAME, AppCategory.PRODUCTIVITY, AppCategory.UNDEFINED -> categoryTitleRes(category)
}

@Composable
@ReadOnlyComposable
fun shortCategoryTitle(category: AppCategory): String = stringResource(shortCategoryTitleRes(category))

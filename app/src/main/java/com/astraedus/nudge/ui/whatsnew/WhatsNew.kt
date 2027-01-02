package com.astraedus.nudge.ui.whatsnew

import androidx.annotation.StringRes
import com.astraedus.nudge.R

/**
 * One thing a release added: what it is, and where to find it or what it does. [opensGuide] puts a
 * button to Settings > How Nudge works under the note, for an item that is about the guide.
 */
data class WhatsNewItem(
    @StringRes val title: Int,
    @StringRes val detail: Int,
    val opensGuide: Boolean = false
)

/** The note for one release. [versionCode] is the build that first carried [items]. */
data class ReleaseNote(val versionCode: Int, val versionName: String, val items: List<WhatsNewItem>)

/**
 * The in-app "What's new" notes: what the sheet on Home shows once after an update, and what
 * Settings > About > "What's new" lists at any time.
 *
 * **Adding a release:** put a [ReleaseNote] at the TOP of [releases] with the new `versionCode`.
 * Only for a release that adds or changes something a user would look for. A bug-fix release gets
 * no entry, and then no sheet appears for it: nobody opens an app blocker to read that a crash is
 * gone. Keep each item to a short title and one plain sentence (`WhatsNewTest` holds the lengths),
 * both string resources in `res/values/strings.xml` (`whats_new_<version>_*`).
 * This is separate from `CHANGELOG.md` (the full record) and the store notes under `fastlane/`.
 */
object WhatsNew {

    /** How many releases the after-update sheet shows at most, newest first. */
    const val MAX_UNSEEN_RELEASES = 3

    /** Newest first. */
    val releases: List<ReleaseNote> = listOf(
        ReleaseNote(
            versionCode = 106,
            versionName = "1.44.0",
            items = listOf(
                WhatsNewItem(R.string.config_screen_title, R.string.whats_new_1_44_screen_detail)
            )
        ),
        ReleaseNote(
            versionCode = 105,
            versionName = "1.43.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_43_power_title,
                    R.string.whats_new_1_43_power_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_43_start_title,
                    R.string.whats_new_1_43_start_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 104,
            versionName = "1.42.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_42_override_title,
                    R.string.whats_new_1_42_override_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_42_switch_title,
                    R.string.whats_new_1_42_switch_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 102,
            versionName = "1.41.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_41_trust_title,
                    R.string.whats_new_1_41_trust_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_41_receipts_title,
                    R.string.whats_new_1_41_receipts_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 100,
            versionName = "1.40.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_40_ask_title,
                    R.string.whats_new_1_40_ask_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_40_breathing_title,
                    R.string.whats_new_1_40_breathing_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_40_screen_time_title,
                    R.string.whats_new_1_40_screen_time_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_40_schedules_title,
                    R.string.whats_new_1_40_schedules_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 97,
            versionName = "1.39.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_39_history_title,
                    R.string.whats_new_1_39_history_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 96,
            versionName = "1.38.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_38_languages_title,
                    R.string.whats_new_1_38_languages_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 95,
            versionName = "1.37.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_37_recap_title,
                    R.string.whats_new_1_37_recap_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_37_feedback_title,
                    R.string.whats_new_1_37_feedback_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 93,
            versionName = "1.36.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_36_times_title,
                    R.string.whats_new_1_36_times_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 91,
            versionName = "1.35.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_35_guide_title,
                    R.string.whats_new_1_35_guide_detail,
                    opensGuide = true
                ),
                WhatsNewItem(
                    R.string.whats_new_1_35_whats_new_title,
                    R.string.whats_new_1_35_whats_new_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 88,
            versionName = "1.34.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_34_limits_title,
                    R.string.whats_new_1_34_limits_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_34_reels_title,
                    R.string.whats_new_1_34_reels_detail
                )
            )
        ),
        ReleaseNote(
            versionCode = 86,
            versionName = "1.33.0",
            items = listOf(
                WhatsNewItem(
                    R.string.whats_new_1_33_usage_title,
                    R.string.whats_new_1_33_usage_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_33_redirect_title,
                    R.string.whats_new_1_33_redirect_detail
                ),
                WhatsNewItem(
                    R.string.whats_new_1_33_nuke_title,
                    R.string.whats_new_1_33_nuke_detail
                )
            )
        )
    )

    /**
     * The notes to show after an update, newest first, empty when there is nothing to say.
     *
     * [seenVersion] is `NudgePreferences.whatsNewSeenVersion`: 0 for an install that finished setup
     * before this note existed. Such an install gets only the newest note that applies, not the
     * whole back catalogue as if it were all new today.
     *
     * A note newer than [currentVersion] is never shown: it describes a build that is not running.
     */
    fun unseen(
        seenVersion: Int,
        currentVersion: Int,
        notes: List<ReleaseNote> = releases
    ): List<ReleaseNote> {
        val applicable = notes.filter { it.versionCode in (seenVersion + 1)..currentVersion }
        return applicable.take(if (seenVersion == 0) 1 else MAX_UNSEEN_RELEASES)
    }
}

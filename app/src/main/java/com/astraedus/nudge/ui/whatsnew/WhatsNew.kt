package com.astraedus.nudge.ui.whatsnew

/**
 * One thing a release added: what it is, and where to find it or what it does. [opensGuide] puts a
 * button to Settings > How Nudge works under the note, for an item that is about the guide.
 */
data class WhatsNewItem(val title: String, val detail: String, val opensGuide: Boolean = false)

/** The note for one release. [versionCode] is the build that first carried [items]. */
data class ReleaseNote(val versionCode: Int, val versionName: String, val items: List<WhatsNewItem>)

/**
 * The in-app "What's new" notes: what the sheet on Home shows once after an update, and what
 * Settings > About > "What's new" lists at any time.
 *
 * **Adding a release:** put a [ReleaseNote] at the TOP of [releases] with the new `versionCode`.
 * Only for a release that adds or changes something a user would look for. A bug-fix release gets
 * no entry, and then no sheet appears for it: nobody opens an app blocker to read that a crash is
 * gone. Keep each item to a short title and one plain sentence (`WhatsNewTest` holds the lengths).
 * This is separate from `CHANGELOG.md` (the full record) and the store notes under `fastlane/`.
 */
object WhatsNew {

    /** How many releases the after-update sheet shows at most, newest first. */
    const val MAX_UNSEEN_RELEASES = 3

    /** Newest first. */
    val releases: List<ReleaseNote> = listOf(
        ReleaseNote(
            versionCode = 95,
            versionName = "1.37.0",
            items = listOf(
                WhatsNewItem(
                    "Your year recap",
                    "Your year with Nudge, card by card. On Home until mid-January, and in Usage Stats."
                ),
                WhatsNewItem(
                    "Send feedback",
                    "Settings → About → Send feedback. By email or on GitHub."
                )
            )
        ),
        ReleaseNote(
            versionCode = 93,
            versionName = "1.36.0",
            items = listOf(
                WhatsNewItem(
                    "More than one time per rule",
                    "Groups and All apps: Days and times → Add another time. Each time has its own days."
                )
            )
        ),
        ReleaseNote(
            versionCode = 91,
            versionName = "1.35.0",
            items = listOf(
                WhatsNewItem(
                    "A guide to Nudge",
                    "Settings → How Nudge works. A short tour, and how each rule behaves.",
                    opensGuide = true
                ),
                WhatsNewItem(
                    "What's new",
                    "This note, after an update that adds something. Also under Settings → About."
                )
            )
        ),
        ReleaseNote(
            versionCode = 88,
            versionName = "1.34.0",
            items = listOf(
                WhatsNewItem(
                    "Limits count only what they block",
                    "A daily limit on Reels counts Reels time, and blocks only Reels when it runs out."
                ),
                WhatsNewItem(
                    "Reels rules leave Instagram's Home alone",
                    "They cover the Reels tab and the full-screen Reels player."
                )
            )
        ),
        ReleaseNote(
            versionCode = 86,
            versionName = "1.33.0",
            items = listOf(
                WhatsNewItem(
                    "Today's usage on the wait screen",
                    "The countdown shows how long you have used the app today."
                ),
                WhatsNewItem(
                    "Up to four redirect apps",
                    "Better places to go, one tap away on every block screen."
                ),
                WhatsNewItem(
                    "Longer Nuke locks",
                    "Lock your Nuke code for a custom length, up to 7 days."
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

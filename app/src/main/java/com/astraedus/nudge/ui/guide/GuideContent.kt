package com.astraedus.nudge.ui.guide

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MoreTime
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.ui.graphics.vector.ImageVector

/** One page of the tour: a picture ([TourPicture]), a title and one or two short sentences. */
data class TourPage(val picture: TourPicture, val title: String, val body: String)

/** Which drawing a [TourPage] shows. The drawings themselves live in `TourPictures.kt`. */
enum class TourPicture { PICK_APPS, MODES, WAIT_OR_LEAVE, LIMITS, FEEDS }

/** One line of a topic. [lead] is the name of the thing the line explains, when it has one. */
data class GuidePoint(val lead: String?, val text: String)

/** One topic in Settings > How Nudge works: a title in the list, its [points] on tap. */
data class GuideTopic(val icon: ImageVector, val title: String, val points: List<GuidePoint>)

/**
 * Every word of the tour and the guide, in one place.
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
        TourPage(
            TourPicture.PICK_APPS,
            "Pick the apps that pull you in",
            "On the Home screen, tap Active Apps and switch on the ones you want to slow down."
        ),
        TourPage(
            TourPicture.MODES,
            "Choose what happens when you open one",
            "Tap an app to change it. Each app can have its own."
        ),
        TourPage(
            TourPicture.WAIT_OR_LEAVE,
            "Wait, or walk away",
            "When the wait ends, the app opens. Leave it, and the next time you open it you wait again."
        ),
        TourPage(
            TourPicture.LIMITS,
            "Add a limit or a schedule",
            "Allow some minutes a day, or block only at certain hours."
        ),
        TourPage(
            TourPicture.FEEDS,
            "Block the feed, keep the app",
            "Shorts, Reels and TikTok's For You can be blocked without blocking the whole app."
        )
    )

    val topics: List<GuideTopic> = listOf(
        GuideTopic(
            Icons.Outlined.HourglassEmpty,
            "Block modes",
            listOf(
                GuidePoint("Delay", "A countdown, then the app opens."),
                GuidePoint("Hold", "Keep a finger on the screen for the whole wait. Let go and it starts over."),
                GuidePoint("Breathing", "A breathing exercise for the length of the wait."),
                GuidePoint("Mirror", "The countdown over your front camera. Nothing is recorded."),
                GuidePoint("Hard Block", "The app does not open.")
            )
        ),
        GuideTopic(
            Icons.Outlined.MeetingRoom,
            "After the wait",
            listOf(
                GuidePoint(null, "The app stays open until you leave it."),
                GuidePoint(null, "Going to the home screen ends that. The next open waits again."),
                GuidePoint(
                    null,
                    "Switching to another app or locking the phone does not, if you are back within 2 minutes."
                ),
                GuidePoint(
                    "Keep the pass on short trips",
                    "A switch in an app's rule. It gives trips to the home screen the same 2 minutes."
                )
            )
        ),
        GuideTopic(
            Icons.Outlined.Timer,
            "Daily limits",
            listOf(
                GuidePoint(null, "Give an app some minutes a day. When they run out, it is blocked until midnight."),
                GuidePoint(null, "Until then, its block mode still applies every time you open it."),
                GuidePoint(null, "A limit on Reels, Shorts or a website counts only the time you spend there.")
            )
        ),
        GuideTopic(
            Icons.Outlined.CalendarMonth,
            "Schedules",
            listOf(
                GuidePoint("Days and times", "Block only on the days and hours you pick. Overnight works too."),
                GuidePoint("Add another time", "On a group or All apps rule, add up to three more days and times. The rule blocks in any of them."),
                GuidePoint("After first unlock", "Block for a set time after you first unlock your phone each day."),
                GuidePoint(null, "On a single app, a schedule replaces its usual setting during those hours.")
            )
        ),
        GuideTopic(
            Icons.Outlined.SmartDisplay,
            "Shorts, Reels and feeds",
            listOf(
                GuidePoint(null, "Open YouTube, Instagram or TikTok in Manage Apps."),
                GuidePoint("Feature Rules", "Pick what happens when you open Shorts, Reels or For You."),
                GuidePoint("Block the whole app", "Turn this off to leave the rest of the app open.")
            )
        ),
        GuideTopic(
            Icons.Outlined.Language,
            "Websites",
            listOf(
                GuidePoint("Block on web too", "A switch in an app's rule. It also blocks the app's website."),
                GuidePoint(null, "To block any other site, open your browser in Manage Apps and list its address there."),
                GuidePoint("Block restricted websites", "A switch in Settings that blocks adult sites and searches.")
            )
        ),
        GuideTopic(
            Icons.Outlined.Folder,
            "Several apps at once",
            listOf(
                GuidePoint(null, "In Manage Apps, tap Block several apps."),
                GuidePoint("A group of apps", "One rule for the apps you pick."),
                GuidePoint(
                    "All apps except a few",
                    "Everything is blocked except the apps you allow. Essential apps always stay open."
                )
            )
        ),
        GuideTopic(
            Icons.Outlined.MoreTime,
            "Daily 2-minute pass",
            listOf(
                GuidePoint(null, "A button on the block screen that opens the app for 2 minutes."),
                GuidePoint(null, "You get one every 24 hours, shared by all your apps."),
                GuidePoint(null, "Turn it off in Settings if you would rather not have it.")
            )
        ),
        GuideTopic(
            Icons.Outlined.Lock,
            "Strict Mode",
            listOf(
                GuidePoint(
                    null,
                    "While it is on, anything that weakens your blocking asks you to type a random code first: " +
                        "turning Nudge off, removing a rule, shortening a wait."
                ),
                GuidePoint(null, "Making things stricter never asks."),
                GuidePoint(null, "Turn it on in Settings, under Lock my settings.")
            )
        ),
        GuideTopic(
            Icons.Outlined.PowerSettingsNew,
            "Nuke Mode",
            listOf(
                GuidePoint(null, "A separate list of apps. While Nuke is on they do not open: no wait, no pass."),
                GuidePoint(null, "You turn it off by scanning a QR code or barcode. Keep it somewhere inconvenient."),
                GuidePoint(null, "A long emergency code you type always works."),
                GuidePoint(null, "Set it up from the Nuke card on the Home screen.")
            )
        ),
        GuideTopic(
            Icons.Outlined.Extension,
            "More tools",
            listOf(
                GuidePoint("Redirect apps", "Up to four better apps, one tap away on every block screen. In Settings."),
                GuidePoint("Auto-kick", "Sends you to the home screen after a number of scrolls or minutes. In an app's rule."),
                GuidePoint("Interaction counter", "Shows how many Shorts or Reels you have scrolled. In an app's rule."),
                GuidePoint("Grayscale", "Black and white while the app is open. Needs a one-time setup from Settings."),
                GuidePoint("Widgets", "Today's numbers, your most blocked apps, and a protection switch."),
                GuidePoint("Backup", "Save your rules and history to a file from Settings.")
            )
        )
    )
}

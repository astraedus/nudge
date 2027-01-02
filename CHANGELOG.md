# Changelog

All notable changes to Nudge are documented here. Format follows [Keep a Changelog](https://keepachangelog.com/).

## [Unreleased]

## [1.44.0] - 2027-01-03

### Added
- **Block one screen** ([#189](https://github.com/astraedus/nudge/issues/189)). In Manage Apps, choose an app, turn off whole-app blocking and tap **Block one screen**. Visit the screen, switch back through Recents and pick it from the list. Pages that share one Android activity cannot be blocked separately.
- **Vanadium** ([#275](https://github.com/astraedus/nudge/issues/275)) is now recognised for website and keyword blocking on GrapheneOS.

### Fixed
- **Gemini and the Google app could not be blocked** ([#277](https://github.com/astraedus/nudge/issues/277)). Nudge mistook the whole Google app for a keyboard, because Google voice typing lives inside it, and ignored every Google app window. The Gemini app is a shortcut whose screen runs inside the Google app, so a rule on Gemini never fired either. A keyboard is now recognised by its window, not by its app, and the Gemini screen counts as Gemini when the Gemini app is installed. The same applies to any app that also ships a keyboard.
- **The ring on the Delay screen moved in jumps, one per second** ([#272](https://github.com/astraedus/nudge/pull/272)). It now empties evenly over the whole wait. The wait is as long as before.

### Changed
- Languages still being translated on Weblate are left out of the app until they are complete ([#276](https://github.com/astraedus/nudge/pull/276)). The shipped languages are unchanged.

## [1.43.0] - 2026-12-29

### Changed
- **A power button at the top of Home** replaces the on/off switch. While Nudge is on, it opens a small sheet: **Override**, which opens apps for a while and then blocks again by itself, or **Turn off Nudge**, which works as before (Nuke and Strict Mode still ask first). While Nudge is off, one press turns it back on. Override is no longer the last row of Home.

### Added
- **Choose how Override starts** ([#261](https://github.com/astraedus/nudge/issues/261)). On the Override page: Hold, Delay, Breathing or Instant, with 5, 15, 30 or 60 seconds or your own number up to 300. A 30 second hold stays the default. With Strict Mode on, choosing an easier start asks for the code.

## [1.42.0] - 2026-12-29

### Changed
- **"Trust me, bro" is now called Override** ([#261](https://github.com/astraedus/nudge/issues/261)). Same feature: open blocked apps for a while, for a reason. In the other languages: Ausnahme, Exception, Excepción, Exceção, Исключение, Виняток.
- **You start it by holding a button for 30 seconds.** Letting go starts over. This replaces the code that Strict Mode asked for.
- **It moved from the top of Home to the last row.** The card at the top only shows while a session is running, or has ended and is waiting for "Done?".

### Added
- **Override can be turned off** in Settings, under Escape Hatch. It is on by default. Turning it off ends a session that is running and takes it off Home. Turning it back on asks for the full code, also when Strict Mode is off. The setting is not in the backup file.

## [1.41.1] - 2026-12-28

### Fixed
- **Phone nudge counted a screen saver as time on the phone** ([#253](https://github.com/astraedus/nudge/issues/253)). With "screen saver while charging" on, the session kept running all night, so the morning pause could say "426 minutes". A screen saver now ends the session the way the screen going off does.

## [1.41.0] - 2026-12-28

### Added
- **"Trust me, bro": open blocked apps for a while, for a reason** ([#261](https://github.com/astraedus/nudge/issues/261)). From the card on Home, pick the apps, type what it's for and choose how long: 30 minutes, 1 hour, 2 hours or any length up to 3 days. Until then those apps open without a wait or a block, and the time does not use up their daily limits (it still counts as screen time). Then the rules come back by themselves, also if you are still in the app. Blocks on parts of an app, like Reels, stay on unless you switch them off for the session. Apps on a running Nuke stay blocked, and Strict Mode asks for a code first, at three quarters of the usual length.
- **A reminder of why you're there.** Every 25 minutes spent in those apps (you choose how often) a sheet shows your reason, the time left and what you have noted so far. A session of 8 hours or more shows it when you open one of the apps instead.
- **Receipts.** When a session ends Nudge asks "Done?": add notes and, if you like, a photo. Receipts lists every session with its reason, the time you used, your notes and the photo. Photos are kept in Nudge's private storage, are never in the backup file, and can be deleted one by one; Settings → "Photos on receipts" turns the offer off.

### Fixed
- **A daily limit could now and then miss that it was used up while you stayed in the app.** Nudge sometimes left the time you were spending right then out of today's total, so the limit looked unspent. "Time remaining", the time-based auto-kick and today's numbers in Usage Stats read the same total and are fixed with it.

## [1.40.1] - 2026-12-26

### Fixed
- **Nuke's "Save as profile" and custom-length boxes could close the app as they opened** on some phones, or when the phone was turned with the box open. The box now waits until it is on screen before putting the cursor in the field.

## [1.40.0] - 2026-12-25

### Changed
- **A new breathing screen** ([#213](https://github.com/astraedus/nudge/issues/213)). A soft bloom fills the whole screen and opens and closes with each breath, with the words, the seconds left and a progress ring in the middle and the way out at the bottom. Breaths are paced to fit the wait, so it always ends on an out-breath. Light and dark, all seven languages.
- **Every wait ends with a choice** ([#213](https://github.com/astraedus/nudge/issues/213), asked for by RahulB-era for the breathing screen). After a Delay, Hold, Breathing or Mirror wait the app no longer opens by itself: the screen asks "Still want it?" and you tap Continue or "I changed my mind". A new setting, "Ask before opening", is on by default; turn it off to have the app open by itself as before. With Strict Mode on, turning it off asks for the code. It is part of the backup file.
- **The home screen and System UI no longer count as screen time** ([#253](https://github.com/astraedus/nudge/issues/253), asked for by Miltora). Launchers and System UI are left out of the total, the app list, the hourly chart and History, including days already saved. Totals will be a little lower than before. Limits and blocking are unchanged.
- **Strict Mode: shortening a rule's schedule asks for the code** ([#242](https://github.com/astraedus/nudge/issues/242), asked for by sndy049). Dropping a day, starting later, ending earlier or removing a time window on an app or group rule used to be free, so a rule could be switched off for today by unticking today. Blocking for longer stays free, and nothing changes while Strict Mode is off.

### Fixed
- **A breathing wait now lasts as long as you set.** It was only checked every four seconds, so a 5 second wait took 8 and the number jumped.
- **Block screens fill the whole display on Android 14 and older.** The status bar kept a grey strip and the navigation bar a black one.
- **No white flash before a block screen in dark mode.**
- **Strict Mode: three ways to loosen an app's rule without the code** ([#242](https://github.com/astraedus/nudge/issues/242), sndy049 asked for a wider check). With Strict Mode on, the app editor let you turn off or soften a Shorts or Reels block, drop or swap a website on a rule's list, and shrink a whole-app daily limit to one feature by adding a Shorts or Reels rule, all without typing anything. Each now asks for the code first. Making a rule stricter stays free, and nothing changes while Strict Mode is off.

## [1.39.2] - 2026-12-24

### Fixed
- **A screen saver no longer counts as screen time** ([#253](https://github.com/astraedus/nudge/issues/253), reported by Miltora). With "screen saver while charging" on, Usage Stats showed hours of System UI and launcher time every night while the phone sat on the charger. Android starts a screen saver after reporting the screen as off and then opens an activity for it, and Nudge started counting from that activity. Now nothing counts between the screen going off and coming back on, and the screen saver's own activity is never counted. Daily limits use the same count, so an app left open under a screen saver no longer uses up its limit overnight. Leaving System UI and launchers out of Screen Time altogether is a separate question and is not in this release.

## [1.39.1] - 2026-12-21

### Fixed
- **Strict Mode: lowering the difficulty now asks for the code** ([#242](https://github.com/astraedus/nudge/issues/242), reported by sndy049). With Strict Mode on, the Settings chips let you drop from Hard (48 characters) to Easy (12) without typing anything, which made the next unlock four times shorter. Lowering it now asks for a code at the current difficulty first; raising it stays free, and nothing changes while Strict Mode is off. A backup import making the same change was already challenged; the two now share one rule.

## [1.39.0] - 2026-12-21

### Added
- **History: screen time, blocks and walk-aways over 30 days, 6 months or a year.** Usage Stats → History (the row under the week chart). Two bar charts share one range switch: screen time, and block screens with the walked-away part drawn inside each bar. Tap a bar to see that day, week or month on its own. Below them, the apps with the most screen time in the range; tap one for its detail page.
- **Nudge now saves each day's screen time per app.** Android only keeps about a week of detailed usage, so until now nothing older could be shown. From this release each finished day is written to Nudge's own database (`daily_app_usage`, about ten thousand small rows a year), by the 15-minute background check and whenever History is opened. Blocks and walk-aways were already saved for good, so those charts go back as far as your install. Screen time starts with the days Android still held at the update; the screen says from which date.
- A "What's new" note for this release.

### Internal
- DB 18 → 19: one new table, nothing existing touched. `UsageArchivePlan` (pure) decides which days are written: finished days only, never one already stored, and on a first run not the oldest day Android returned, which may be a fragment.
- The saved screen time is not in the backup file yet.

## [1.38.0] - 2026-12-21

Not tagged or published on its own: 1.39.0 was merged before it was cut, so these changes first shipped in 1.39.0.

### Added
- **Six more languages: German, French, Spanish, Brazilian Portuguese, Russian and Ukrainian.** Nudge follows the phone's language, and Android 13+ offers a per-app choice under Settings → Apps → Nudge → Language. There is no in-app language picker. The Play / F-Droid listing is translated too (`fastlane/metadata/android/{de-DE,fr-FR,es-ES,pt-BR,ru-RU,uk}/`).
- A "What's new" note for this release.

### Fixed
- Plural slips in English: "1 seconds", "1 minutes", "1 blocks", "All 1 entries were invalid" and similar now read correctly.
- The block screen showed stored feature keys in a rule name ("REELS, SHORTS - Delay", "TIKTOK_FEED - Delay"); it now shows "Reels, Shorts - Delay" and "Feed - Delay".
- TalkBack read "blocked by Nudge" twice on a covered tab.

### Internal
- Every user-visible word (1,123 strings, 53 plurals) moved out of Kotlin into `res/values/strings.xml`. Pure code returns `domain/text/UiText` and the UI edge resolves it; tests read the real English through `testing/EnglishStrings`. Rules: CLAUDE.md, "Adding or changing a string".
- `tools/i18n/check_strings.py` (placeholders, plural forms, escaping, `R.string` references; runs in CI before Gradle) and `find_hardcoded_copy.py`.
- Chart hour labels take both the 12-hour and the 0-23 hour so a translation can use the 24-hour clock; English is unchanged.
- Lint `MissingTranslation` is a warning, so a contributor can add an English string; a missing translation shows English.

## [1.37.0] - 2026-12-21

### Added
- **Your year recap.** A set of full-screen cards about your year with Nudge, tapped through one at a time: how many times Nudge stepped in, how many times you walked away, the app you reached for most, your weak hour and your strong hour, your roughest day, how the months compared, and a one-line "type" for the year. The last card can share a picture of it through the Android share sheet. It is on Home from 1 December to 15 January and in Usage Stats all year. In January it covers the year that just ended. Someone with fewer than 20 block screens gets a short "not enough yet" version.
- **Send feedback.** Settings → About → Send feedback (also on the recap's last card): a text box, then "Send by email" or "Post on GitHub". Nudge hands the message to your mail app or browser with the app and Android version attached. It still has no internet permission and sends nothing itself.
- A "What's new" note for this release.

### Changed
- The Settings row "Source Code & Feedback" is now "Source code"; feedback has its own row.

### Internal
- `ui/screens/recap/`: `RecapCalculator` (pure, reuses `InsightsCalculator.classify`), `RecapPages` (which cards, and every sentence), `RecapScreen` (Compose animation and `Canvas` only, no new dependency, no assets), `RecapShare` (a 1080 x 1350 bitmap through the one FileProvider). The recap reads `usage_events` once and writes nothing. No screen-time figure: Nudge keeps 35 days of it. `ui/feedback/`: `Feedback` (pure link builders) and `FeedbackSheet`. Preview renders of every card are in `ReadmeShots`.

## [1.36.1] - 2026-12-20

### Fixed
- **Nudge no longer crashes every time it opens when its settings file is damaged.** If the phone lost power or ran out of space while Nudge was saving a setting, the settings file could be left broken, and Nudge then closed at every start until its data was cleared (one Play crash report, 1.35.1, Android 10). Nudge now replaces a damaged settings file with the default settings and carries on. Your rules, groups and history are kept (they are stored separately), and setup is not shown again, so blocking keeps running.

### Internal
- `NudgePreferences.CorruptionHandler` (`ReplaceFileCorruptionHandler`) on the `nudge_prefs` DataStore: defaults, with `onboarding_complete` and the What's new stamp kept. `NudgePreferencesCorruptionTest` runs a real DataStore over a zero-filled file and requires every DataStore builder in the app to pass a `corruptionHandler` (kaizen K024, #241).

## [1.36.0] - 2026-12-18

### Added
- **A group or All apps rule can block at several times (#187).** Under "Days and times", "Add another time" adds another set of days and times, up to four in all, for example weekdays 9:00-16:00 and 20:00-22:00, and weekends 10:00-12:00. The rule blocks during any of them. Each added time has its own days and a button to remove it. The rule's summary names every time ("Mon–Fri 9:00–16:00, 20:00–22:00; Sat, Sun 10:00–12:00"). A rule with one time looks and works exactly as before.
- A "What's new" note for this release (Home, once after the update; Settings → About → What's new).
- Backups carry the extra times. An older version of Nudge restores such a rule with its first time only.

### Internal
- Room 17 -> 18: nullable `BlockRule.extraScheduleWindows`. One codec (`ScheduleWindows`) and one union (`ScheduleEvaluator.isScheduledAt`) behind every schedule reader. Strict Mode judges an All apps rule's schedule on the union of its windows: adding one is free, losing a covered minute challenges; group rules stay free (F6). New device-QA case `group-two-windows` (group1).

## [1.35.1] - 2026-12-15

### Fixed
- **The tour pages can be read with the phone on its side.** In landscape the words slid under the page dots and could not be read. Now the picture sits on the left and the words on the right (found while testing 1.35.0).
- **Fixed a rare crash with the keyboard open in a text box** on some Android 16 phones (one Play crash report, 1.34.1). The bug was inside Jetpack Compose, the Android UI library Nudge is built with, and was fixed there in Compose 1.7.5. Nudge now uses Compose 1.7.8.

### Internal
- Compose BOM 2024.09.03 -> 2025.02.00 (Compose 1.7.3 -> 1.7.8, material3 1.3.0 -> 1.3.1). Three screenshot goldens were re-recorded on CI: only the anti-aliasing on the card corners changed.

## [1.35.0] - 2026-12-15

### Added
- **A guide: Settings → How Nudge works.** One row per topic (block modes, what happens after the wait, daily limits, schedules, Shorts/Reels/feeds, websites, blocking several apps at once, the daily 2-minute pass, Strict Mode, Nuke Mode, more tools). A row is only a title; tapping it opens a few plain sentences. The guide changes no setting and no rule.
- **A five-page tour** at the end of first-run setup, after "Get Started", and replayable from the guide. Each page is a small drawing, a title and a sentence. "Skip" is on every page; at the end of setup the last page's button opens the app list. The welcome, permissions and ready pages are unchanged.
- **"What's new".** After an update that adds something, a short note opens once on the Home screen, and closes with "Got it", a swipe or back. Bug-fix updates show nothing, and a new install is not shown notes for the version it installed. The notes are also under Settings → About → What's new. Which notes an install has seen is kept on the device and is not part of a backup.

### Internal
- Notes live in `ui/whatsnew/WhatsNew.kt`; a release that adds something gets an entry there (`docs/releasing.md`). `GuideContentTest` fails when a control the guide names is renamed on its screen, and when the setup scripts stop matching the tour's first title or its Skip button.

## [1.34.2] - 2026-12-14

### Fixed
- **Turning your phone no longer restarts the countdown on the block screen (#231).** Turning the phone sideways rebuilt the block screen, and the rebuilt screen started its wait again from the beginning, so a 30-second wait could take much longer on a phone that turns its screen. The block screen now stays put when the phone turns, and the countdown carries on from where it was. The same applies to the screen that asks you to take a break from your phone (its pause no longer starts over) and to the Strict Mode guard screen (its code no longer changes when the phone turns). Thanks to raklyon for the report.
- **Fixed a crash on the Home screen on some Android 16 phones.** The Home screen reads your screen time from Android every 30 seconds. On newer Android a large answer arrives in pieces, and when Android failed to hand over one of those pieces the error was not caught, so Nudge closed (Play crash reports, 1.34.1, Android 16). Every screen-time read on the Home, Stats, app detail and Willpower screens and in the widgets now shows no usage for that one read instead, and the next read fills it back in. Blocking is unchanged: the reading daily limits use handles a failed read exactly as before, and never takes it to mean "nothing used today".

## [1.34.1] - 2026-12-05

### Fixed
- **Fixed Nudge freezing for a moment and sometimes crashing right after the phone starts.** When the day's first unlock was recorded, Nudge looked at which app was in front, and that question goes to Android's own system process. On a slow phone straight after a restart Android can take seconds to answer, and Nudge asked on its main thread, so everything else Nudge had to do waited, including starting the "Nudge is active" status service, which Android gives only a few seconds to start. It missed that deadline, Android reported Nudge as not responding and then closed it (one Play report, Infinix HOT 30i, Android 12, 1.33.1). Nudge now asks that question in the background and only acts on the answer on the main thread, in every place that looks at the app in front without a new screen event (first unlock, Nuke turning on, a schedule starting or ending, reconnecting after Android restarts the service), plus the website check in browsers. If you switch apps while the answer is on its way, the new app's own check wins, as before. Reproduced by a new emulator case that makes the answer slow on purpose.

## [1.34.0] - 2026-12-04

### Changed
- **A Reels rule no longer covers Instagram's Home feed.** It now covers only the Reels tab and the full-screen Reels player (opened from anywhere); Home, even with reels playing in the feed, is left alone. (#190)
- **Daily limits count only the time on what they target.** A limit on an app with "Block the whole app" off and Reels turned on counts only Reels time, and when it runs out only Reels is blocked; a website's limit counts time on that website and blocks only it; an app's limit now adds the time on its websites. Limits on a whole app work as before. The "time left" line and the countdown screens say what the limit is for, for example "12m left today on Instagram Reels". (#190)

## [1.33.1] - 2026-12-03

### Fixed
- **Fixed a crash that could happen the first time you set Nudge up.** Nudge's always-on status service (the "Nudge is active" notification) could be asked to start and, a moment later, to stop, before it had finished starting: on the first launch the background check started it while the setup screen, which does not want it yet, stopped it. Android treats stopping a service in that window as a broken promise and closes the app. A stop that arrives while a start is still on its way now waits for the service to finish starting and then stops it cleanly. The accessibility service and the restart-after-reboot path also now ask the same question as the app ("is Nudge on AND set up?"), so the status notification no longer flashes up during setup when you grant accessibility access. Found by the emulator test lane (1 run in 28), now reproduced on every run by a new emulator case.

## [1.33.0] - 2026-12-02

### Added
- **Countdown screens: how long you have used the app today.** The Delay, Hold, Breathing and Mirror screens now show one line under the app name, such as "You've used Instagram for 1h 12m today", counted since midnight from the same reading your daily limits use. It is not shown under a minute, without Usage Access, on a hard block or a Nuke block, or on a website block (Nudge only knows app time, not time on one site). There is no setting for it. (#202)
- **Nuke: lock your code for a custom length, up to 7 days.** "Lock code for" now ends with "Custom", where you type hours and minutes (from 1 minute to 7 days), for example 12 or 24 hours for a day offline. It is remembered like the presets and shows as "12 hours", "1 h 30 min" or "2 days". Past a day the card counts down in days ("Code locked · 2 days 3 h left"). Everything else about the lock is unchanged: it counts phone-on time, a reboot never ends it early, nothing unlocks by itself when it runs out, and the emergency code still works at any time. (#198)
- **Up to four redirect apps instead of one.** The picker now has a checkbox per app: tick up to four, and every block screen shows them as one row of bubbles, in the order you picked them. One tap still takes you to that app instead. Long-press any bubble to change the list. Settings → Personalize → "Redirect apps" shows your choice ("Wikipedia", or "Wikipedia +2") and opens the same picker. A redirect app you already chose is kept as the first one, with nothing to set up again. An app you uninstall or block later is skipped. (#197)

## [1.32.1] - 2026-12-01

### Fixed
- **Block screen: no longer freezes the app on a slow phone while it looks up your redirect app.** The block screen read the redirect app on the main thread before its first frame, and when that lookup had to list every installed app (a rule's group picks apps by category, and the app list was not cached yet) it could hold the screen past Android's 5-second limit, which froze Nudge and showed "Nudge isn't responding" (two Play reports, moto g32, Android 13, 1.31.0 and 1.31.2). The lookup now runs in the background; the first frame waits for it at most 300 ms, which normally covers it, and on a phone too slow for that the bubble fills in a moment later. A pick or removal you make in the meantime is kept.

## [1.32.0] - 2026-12-01

### Added
- **Settings → About: "Support the developer".** A row that opens the developer's Ko-fi page (ko-fi.com/antiraedus) in your browser, the same link SoulSync has. It is a voluntary tip and unlocks nothing; every feature stays free. The link is handed to your browser, so Nudge still has no internet permission. The Source Code row now uses the same helper, so a phone with no browser shows a message instead of crashing.

## [1.31.4] - 2026-11-27

### Fixed
- **No more crash of the background status service on some Android 14 phones.** Nudge keeps a small always-on service (the "Nudge is active" notification) that holds its process up. Android 12 and later can refuse to let that service come to the foreground when the phone decides Nudge is in the background, and it can refuse at the moment the service itself asks, after the start was already accepted. Nudge did not expect that second refusal, so the whole app crashed, blocking included, and the phone could restart the service straight into the same refusal. Now a refused service logs it and stops quietly, blocking carries on, and Nudge starts the service again the next time it is allowed to (opening Nudge, a restart, the on/off switch, or the background check). Reported by Google Play's crash reports on 1.31.3.

## [1.31.3] - 2026-11-24

### Fixed
- **Browsers: when a daily limit on a browser's own rule runs out, only that rule's websites are blocked, not the whole browser.** A rule set on Chrome (or any browser) from its App config is websites-only: Chrome opens normally and only the listed sites are blocked. But the daily-limit clock, which notices a spent budget while you are still in the app, re-checked the browser as an app with that rule, so within about 30 seconds of the limit running out it hard-blocked all of Chrome on any site, and again every time you reopened it. The clock now asks the same question opening the browser asks: a browser that a group or All apps rule blocks as a whole is still blocked whole when that rule's limit runs out; otherwise only the page on screen is checked, and only the rule's own sites are blocked. Because the clock now often blocks nothing on a browser, it also no longer drops a finished delay on every tick; the delay is dropped only when a block actually goes up. The limit is still spent by all of the browser's time, not only time on the listed sites. Apps are unchanged. (#192, refs #190)

## [1.31.2] - 2026-11-23

### Fixed
- **Instagram: a Reels rule now fires only on the full-screen Reels player you are watching.** The player check counted any node carrying a reel-player id, and Android also hands back nodes that are not on screen (a page beside the current one, a player left behind another screen) and says nothing about size. So a Reels rule could fire on a screen where no reel was being watched. A match now counts only if it is visible and at least 80% of the window's height; the inline video on the recorded Home feed is 63-65%, the Reels-tab player 93%. Reels opened from the Reels tab, a DM, a link or a profile are still caught. Where Instagram's tab state is readable, a Reels rule still covers the Home feed, as documented; that part of the report is a design question and is unchanged. (Refs #190)

## [1.31.1] - 2026-11-21

### Fixed
- **Nuke: tap anywhere on an app's row to add it or take it off.** The app list's rows only reacted to the small checkbox; tapping the icon or name did nothing. The whole row is now the one tap target (and TalkBack reads one checkbox per app). Taking an app off while Nuke is on still asks for your code, as before. (#188)
- **The unlock and emergency-code dialogs keep their buttons above the keyboard.** In the Strict Mode unlock and Nuke's "Emergency: end Nuke" dialog, the keyboard covered "Unlock" / "End it" and "I changed my mind" while you typed, so you had to close the keyboard to finish. The dialog now fits above the keyboard, the code field and its character counter stay in view while you type, and the rest of the dialog scrolls. The challenge itself is unchanged: no paste, dashes optional, same code lengths. (#188)

## [1.31.0] - 2026-11-17

### Added
- **Nuke profiles.** Save your Nuke list under a name ("Save as profile" next to "Apps to nuke") and switch between saved lists with one tap while Nuke is off, with Undo. Profiles show as chips; tap the one in use to rename or delete it. A profile is only a saved copy of the list: editing or deleting one never changes a Nuke that is running, switching is refused while Nuke is on, and your essential apps stay unblockable whatever a profile holds. Up to 10 profiles, names up to 30 characters. Profiles stay on this phone and are not part of backups. (#183)
- **Timed Nuke.** "Lock code for" before you start (None, 15, 30 or 45 minutes, 1 or 2 hours). Until it has run, your key does not end Nuke or take apps off, change or remove the key, or turn Nudge off; the card says "Code locked" and how long is left. Adding apps still works, and the 64-character emergency code works at any time. When the lock runs out nothing unlocks by itself: scan your key as usual. The timer counts phone-on time and ignores the date, time and time-zone settings, and a restart keeps the time already counted. (#184)

## [1.30.1] - 2026-11-12

### Fixed
- **"Bro. wtf." now counts only apps you opened.** A share sheet, a photo or account picker, a passkey prompt or the home screen no longer counts as an app, so opening two apps can't read "bounced through 4 apps". Opening a sheet over a blocked app is not leaving it either, so the block screen coming back doesn't count as a second wall. An app Nudge hasn't looked up yet counts as soon as the lookup lands. (#181)
- With debug logging on, a check-in now writes which apps it counted, and which windows it left out and why, to the `NudgeA11yTrace` log. Package names only, never a website. (#181)

## [1.30.0] - 2026-11-10

### Added
- **Show the camera on block screens.** A new switch in Settings, off by default. When it is on, every block screen (hard block, daily limit reached, schedules, Nuke, Delay, Hold, Breathing, and the screen that keeps you out after being kicked out of an app) shows your front camera behind its usual message and buttons, so you see yourself instead of a plain screen. Nothing else about the block changes: same waits, same exits, same Strict Mode. Turning it on asks for the camera. Without the camera (denied, missing, or in use by another app) block screens stay plain. Nothing is recorded, saved or analysed. The setting is included in backups.

## [1.29.0] - 2026-11-09

### Added
- **Mirror block mode.** Instead of a block screen, the wait shows your own face from the front camera, with the countdown and "Still want it?" over it. It works like Delay: same wait times, same "I changed my mind", redirect bubble and daily pass, and the same strength under Strict Mode. Picking Mirror asks for the camera. Without the camera (denied, missing, or in use by another app), Mirror shows the normal Delay countdown for the same wait instead. The preview is never recorded, saved or analysed. The block-mode picker is now a row of chips so five modes fit.

## [1.28.1] - 2026-11-09

### Fixed
- **A schedule now starts over an app you already have open.** An app opened at 9:55 under a 10:00 to 11:00 rule used to stay usable past 10:00 until you left it. At 10:00 the block now arrives exactly as it would on a fresh open, and a Delay schedule shows its countdown over the app. A pass you already earned under a Delay rule still lasts its sitting. Nudge waits on one timer to the next start or end, not a clock that ticks every minute, and rules with nothing on a clock have no timer at all. (#169)
- **A block screen now closes when its block ends.** At a schedule's end, or at midnight for a spent daily limit, the screen closes and you are back in the app, unless another rule covers it, which then shows its own block. "Use for 2 minutes" no longer spends the day's pass on a block that has already ended. (#170)
- "Until" on a block that crosses a daylight-saving change no longer names a time an hour off.
- **A group's daily limit now blocks while you are still in the app.** Before, a group or All apps rule's limit was only checked the next time you opened a member app, so an app left open could run past it. The limit is still per app, as the group editor says. (#146)

## [1.28.0] - 2026-11-07

### Added
- **After first unlock.** A third choice under "When", next to "All the time" and "Days and times": a rule can block for a set time (15 min, 30 min, 1 h, or 5 to 240 minutes) after your first unlock of the day, on the days you pick. Morning Lock is one such rule: all apps except Spotify and Maps, hard block, 30 minutes after first unlock. A rule saved after you have already unlocked says "Starts at your next first unlock". The block screen and the Home lock card say "Until 8:42 AM". The day starts at 4:00 AM by default, and that hour is one setting shown where these rules are made. Backups carry these rules, and an older Nudge skips them. Thanks to @danieltsam. (#155, #107)

### Changed
- With Strict Mode on, App config now asks for the challenge when you switch off or soften a scheduled override, including a hard-blocking one that used to cost nothing. Shortening a days-and-times window stays free.

## [1.27.0] - 2026-11-06

### Added
- **Phone nudge.** An opt-in pause when you've been on your phone for a while in one sitting, across
  every app: a full-screen "20 minutes. What were you going to do?" with a countdown, then "I'm done, go Home"
  or "Keep going". The pause grows each time (5s at 20 minutes, 10s at 40, 20s at 60, then 30s), and
  the threshold and first pause are configurable. Off by default. (#123)

## [1.26.1] - 2026-11-02

### Fixed
- The on/off switch at the top of the dashboard no longer runs off the edge of the screen.

## [1.26.0] - 2026-11-02

### Added
- Groups can include whole categories. The group editor shows a chip for each kind of app (Social & Communication, Movies & Video, Games, Music & Audio, News & Magazines and more), each with how many of your apps it brings in. Check one and its apps join the group, including apps you install later, which are blocked the first time you open them. A category you have no apps in yet can be checked too, so you can block games before you install one. Your essentials never join.
- Take one app out of a checked category with its ✕: it moves to "Removed by you" at the bottom of the list and stays out. "Add back" puts it back in, and so does picking it again under "Add apps".
- Apps in a group because of their category show the category's name next to them, and Manage Apps counts them in the group.
- A browser never joins a group through its category. Chrome calls itself Social and Firefox calls itself Productivity, and a browser in a blocking group is blocked on every site, so checking Social would have shut off your whole browser. To block a browser with a group, add it under "Add apps" as before.
- An All apps block screen's "Open an allowed app" also offers the apps a category group lets through, not only the ones you picked by hand.

### Changed
- With Strict Mode on, unchecking a category that brings apps into a blocking group, or removing one of its apps, asks for the challenge. A category with no apps on your phone can be unchecked freely.
- Backups keep a group's categories and the apps you removed from it. An older Nudge restoring the same backup gets the group's apps as a plain list.

## [1.25.0] - 2026-11-02

### Added
- "All apps except a few": "Block several apps" on Manage Apps now also offers a rule that blocks every app except the ones you choose. Pick the apps that stay open (Spotify, Maps), or whole groups (Work), then how it blocks and when: all the time, or on chosen days and times. The editor says how many apps it blocks. Your essentials (phone, messages, clock, launcher, keyboard, Settings and Nudge itself) are never blocked by it, whatever the list says; "Always allowed" shows exactly which apps those are on your phone. An app you allow can still be blocked by its own rule or a group's. Saving Hard block, all the time asks first ("Block 84 apps all the time?"), and so does switching such a rule on from Manage Apps.
- All apps rules show on Manage Apps in their own section, with a switch. An app's settings say "Also covered by" the All apps rule that blocks it, and a group's editor lists the All apps rules that leave it open.
- While an All apps rule is blocking, the dashboard shows a card saying so and until when. It goes away when the rule's time is up.
- An All apps block screen shows the apps you allowed, so one tap takes you to one of them instead.
- Any block screen for a rule that ends at a set time says when: "Until 8:42 AM". A spent daily limit says midnight when the limit resets before the rule's window ends.
- With Strict Mode on, letting more apps or groups through an All apps rule, adding an app to a group it lets through, softening it, shortening its days and times, turning it off or deleting it asks for the challenge. Making it stricter never does.
- Backups include All apps rules. The groups they let through are matched by name on the phone you restore to.

### Fixed
- Opening an app for the first time after installing it (Google Docs, for one) could get past an All apps Hard block: the app's own start-up screen covered the block screen and closed it. Nudge now checks the block screen actually came up, and puts it back if the blocked app is in front instead.
- Firefox, and any other browser that fills in passwords, was treated as an essential app, so Nuke Mode and groups could not block it. Browsers are now never essential.

### Changed
- Importing a backup that reduces protection under Strict Mode now asks "Import a backup that reduces protection". A backup that adds apps to a group an All apps rule lets through counts as reducing it.
- Breathing now shows its wait time in the group editor and the All apps editor alike.
- On the group editor, Hard Block now says "Completely blocks these apps", not "the app".
- The rule line at the bottom of a block screen is easier to read.

## [1.24.0] - 2026-11-02

### Added
- Groups you can build: "Block several apps" on Manage Apps makes a named group (say, Social) and blocks all its apps with one rule: one mode, one wait, an optional daily limit for each app, all the time or on chosen days and times. Groups show on Manage Apps as "Social · 9 apps" with what they do and a switch. Tap one to change its apps or how it blocks, or to delete it. Leaving a group with unsaved changes asks before discarding them.
- An app that is in a blocking group shows "Also covered by Social" on its own settings, so it is clear why it is still blocked when its own switch is off. Tap the line to open the group.
- With Strict Mode on, removing an app from a blocking group, softening the group's block, turning it off or deleting it asks for the challenge. Adding apps or making the block stricter never does.
- A browser in a blocking group (Chrome in Social, say) is now blocked as an app, on any site, so it is no longer the way around the group. Finishing a website's countdown does not open a browser its group blocks. A browser's own rules still apply only to the websites they name.

### Removed
- The old, unreachable groups screen.
- The Active Rules screen. Everything it showed is now on Manage Apps, and backup is in Settings.

### Changed
- Manage Apps and Active Rules are now one list. Manage Apps shows your groups, then "Block several apps", then "Apps with rules", each with what its rules do in one line ("Delay 30s · Hard Block Sat, Sun": a schedule follows the rule it belongs to), then every other app. An app with no rule of its own that a blocking group covers says so ("In Social"), so it no longer looks unblocked. On a phone with nothing set up yet it is just the one row and "Apps". A rule for an app that is no longer on the home screen is still listed, so it can be found and turned off. Search finds groups by name as well as apps. An app you switch on stays where it is in the list until you next open the screen, so a quick second tap cannot land on the app that would have slid into its place. Groups, apps and the app's own settings all describe a rule in the same words.
- The dashboard's Active Apps card opens Manage Apps, and its number is now the apps a rule that is on covers, including every app in a blocking group, each app counted once.
- App icons in app lists are drawn at the screen's real resolution, so they are sharper.
- Nuke Mode now also never blocks your default messaging app, your clock and alarms, emergency and personal-safety apps, any accessibility service you have turned on (such as a screen reader), or your password manager's autofill. The Nuke screen says so: "Your phone, messages, clock, launcher, keyboard and Settings are never on this list." The dashboard's Nuke card now counts the same apps as the Nuke screen, so the two never disagree.
- Block checks read your rules from memory instead of the database on every app switch; a rule edit still applies on the next app you open, with no restart.

### Fixed
- Pressing Home to leave YouTube could bring YouTube back by itself a few seconds later. As YouTube closes its video player it sends one more event, and that event sometimes arrived just after Home. Nudge read it as YouTube opening again, put the wait screen over the home screen, and reopened YouTube when the countdown ended. That event says nothing about which app is open, and Nudge now ignores it, for every app. This was there in 1.23.2 too, and showed up on some presses but not others.
- Opening Google Camera when it was not already running, under a Delay rule, could skip the block screen entirely. Camera bounces through its permission check while it starts, which pushed the block screen behind it before it was ever drawn, and Nudge then refused to show it again as a duplicate. A block screen that its own app hides before it is drawn is now brought back, and the tap still counts once. This applies to any app that starts through another screen this way, not just Camera. (#143)
- On Manage Apps, an app with more than one rule (a schedule, or a Reels block) showed its switch as whichever rule happened to be last. It now shows on when any of the app's rules is on.
- The block mode picker on an app's settings showed "Hard Block" cut to "Hard" and off-centre. It now reads "Hard", centred with the others.

## [1.23.2] - 2026-11-01

### Fixed
- Opening a Delay-blocked app that reopens straight onto Shorts or Reels no longer counts as two blocks. (#131)

## [1.23.1] - 2026-11-01

Thanks to @Ewoc2026 and @Jyriwee for the Pixel 9a captures that pinned #119, and to @danieltsam for #117.

### Fixed
- With Strict Mode on, the switch on the Manage Apps screen turned a block off without asking for the challenge. It now asks for the same typed code as Active Rules; turning a block on is still free.
- Release builds logged every debug line under a merged class name (`ResultKt`, `TuplesKt`), so a logcat filter by class found nothing. Each logging class now carries a fixed tag (`NudgeA11yService`, `NudgeMonitor`, `BlockOverlay`, `TabCoverOverlay`, `BlockEngine`, ...); `Nudge` is the fallback and `NudgeA11yTrace` / `ProtectionWatchdog` are unchanged. (#120)
- The content filter no longer blocks ordinary places and words that merely contain a short built-in keyword: Milford (Connecticut, Milford Sound, Milford Haven), milfoil, XXXL sizing and the like. The short keywords now only match as a separate word (`/milf/`, `milf-videos` and searches still block). A site written as one run with the keyword inside it is no longer caught by the keyword layer alone; the curated site list covers those. Reported by @danieltsam. (#117)
- A Delay that finished could leave you on the home screen instead of in the app you waited for, and the wait was wasted. It happened when the app was reopened from Recents: Nudge saw its window while it was still animating to full size, took it for a floating window and pressed Back, which closed the app. A window is now treated as floating only once it has held a floating size for 750ms (2.5s at most while it is being moved), so a window that is still opening is blocked like any full-screen app. Floating windows (#71) are still covered, a moment later. As a backstop, if a finished Delay ever lands on the home screen within 1.5s, Nudge opens the app and keeps the pass. (#119)

## [1.23.0] - 2026-10-31

Community release: thanks to @mrdivax, @danieltsam and @ErenDikkulah, who reported, argued for and built most of it.

### Added
- **Keep the pass on short trips** (per app, off by default; Delay, Hold and Breathing rules). With it on for an app, a quick trip to the home screen or through the launcher no longer ends the pass: come back within 2 minutes and the app opens without waiting again. With it off, nothing changes. Turning it on is a Strict Mode weakening. Built by @mrdivax from his own device captures, made per-app at Anti's call. (#110, #111)
- **Blocked words & sites** (Settings → Content Filter), the mirror of the allow list: your own words, phrases and sites the content filter always blocks. Adding one is free; removing one takes the Strict Mode challenge. Backed up with your settings. By @danieltsam. (#105)
- The "Bro. wtf." check-in now counts blocked websites, not just apps: three different blocked sites
  in the same five-minute streak fire it, with the same 30-minute cooldown. Hopping between blocked
  sites inside one browser used to count as one wall in one app, so the check-in could not fire at
  any threshold. The app rule (2 walls + 4 apps) is unchanged. By @danieltsam. (#106, #108)

### Changed
- Backups now carry the "Bro. wtf." check-in switch. By @danieltsam. (#115)

### Fixed
- The Grayscale setup guide showed the wrong package name in its ADB command, so the permission grant failed. It now shows the app's real package, `dev.astraedus.nudge`. Reported by @ErenDikkulah. (#114)

## [1.22.4] - 2026-10-30

### Changed
- Release builds are now shrunk and optimised by R8 (asked for in the F-Droid review), so the APK is smaller. Class names are kept (`-dontobfuscate`): Nudge recognises its own windows by class name, and readable stack traces matter more than obfuscation for an open-source app. Nothing changes in how Nudge works. (#93)

## [1.22.3] - 2026-10-24

### Changed
- The APK attached to GitHub releases no longer carries Google's encrypted dependency-metadata block, so Nudge can be listed on F-Droid. The app itself is unchanged. (#93)

## [1.22.2] - 2026-10-23

### Fixed
- The block screen can no longer be dragged into a floating window or split screen to use the
  blocked app behind it. Nudge's block, Strict Mode and picture-in-picture screens now refuse
  multi-window, and on phones that allow it anyway the block screen snaps back to full screen
  (its countdown starts again). Blocked apps in floating windows are still covered as in 1.22.0. (#71)

## [1.22.1] - 2026-10-16

### Changed
- Docs: the README now describes when Instagram Explore and Home-feed detection apply (where Instagram's active tab is readable) and when only the full-screen Reels viewer is detected. (#18)
- Under Strict Mode, switching off "Block restricted websites" or "Strict keyword matching" now takes
  the unlock challenge, like the other protection-weakening switches. Switching them on is still free.

## [1.22.0] - 2026-10-15

### Added
- **Usage reminder** (per app, under Auto-kick). After N minutes in an app in one sitting, Nudge
  posts one gentle notification ("You've been on Instagram for 20 min") and does nothing else: no
  kick, no cooldown. A rule can have a reminder, an auto-kick, or both; if both are due, the kick
  wins. Its own "Usage reminders" notification channel. Apps only for now. (#77)
- **Allowed words & sites** (Settings → Content Filter, while strict keyword matching is on). Add a
  word, phrase or site that strict matching keeps catching by mistake. It only excuses strict
  keyword hits, never the curated site list or high-signal keywords. Adding an entry takes the
  Strict Mode challenge; removing one is always free. Backed up with your settings.

### Changed
- The way out of a block screen is now the biggest, easiest thing on it. "I changed my mind" (delay,
  hold, breathing), "Go Back" (hard block) and "Go home" (Nuke) are one large filled button sitting
  directly under the centre of the screen, above the redirect-app bubble and the daily pass. On the
  delay and hold screens the headline moved above the countdown / hold target so the target and the
  button stay together in the middle of the screen. The countdown ring is not tappable; on a hold the
  centre is still the press-and-hold that lets you in. Layout only, nothing about when or how a block
  ends has changed.

### Fixed
- **Leaving a website block no longer traps the browser.** "Go Back", "I changed my mind" and the
  back gesture on a website or content-filter block now open a blank page in the same browser
  instead of just going home. Before, Chrome and Brave restored the blocked tab on the next launch
  and the block came straight back, every time. If the browser comes back still on the blocked
  page it is blocked again at once, and a browser that ignores the blank page falls back to going
  home. (#78)
- **Opening the keyboard no longer re-blocks the app you are in.** A panel that appears with the
  keyboard (autofill suggestions, a clipboard, writing tools) was read as you leaving the app, so
  closing the keyboard a couple of minutes later counted as coming back from a break. Nudge now
  checks the actual window list, every enabled keyboard is ignored (Samsung Keyboard included), and
  anything it cannot prove stays a normal app switch. (#76)
- **Floating (freeform) windows are blocked instead of looping.** A blocked app opened in a pop-up
  window sat above the block screen, which relaunched underneath it on every touch. It now gets a
  cover with a "Close window" button, and the loop is gone. (#71)
- Strict keyword matching no longer flags "cnc", "bbc" or "sph" on their own. (#78)
- Restoring a backup now keeps each rule's Tab Vanish and Following-steer settings instead of
  resetting them to the defaults.
- The README no longer claims Instagram Home feed / Explore detection, which the app does not do.

## [1.21.0] - 2026-10-05

### Added
- **"Bro. wtf." bounce check-in** (Settings → Check-ins, off by default). Hit a Nudge wall, hop
  through a few other apps, hit a wall again, and Nudge sends one notification: *"Bro. wtf. You've
  bounced through N apps in M minutes. Wanna take a break?"* A wall is any block screen (every mode,
  Nuke, the cooldown screen, a daily limit, a website block) or an auto-kick. The first wall starts a
  5-minute window that slides with every new wall; two walls plus four different apps inside it
  fires, then it stays quiet for 30 minutes. A tap opens Nudge. It runs only on the window events
  the accessibility service already receives (no timers, alarms, background work or wakelocks), and
  does nothing at all while switched off. Its own "Bounce check-ins" notification channel; if
  notifications are off the Settings row says so and takes you to the fix. Design:
  `docs/architecture/bounce-check-in.md`.

## [1.20.0] - 2026-10-05

### Added
- **Redirect app.** Every block screen (hard block, daily limit, delay, cooldown, hold, breathing and
  Nuke) now carries one bubble for a single app you would rather be using, like a to-do list or
  Wikipedia. Empty, it reads "Pick a better app" and opens a searchable picker; set, one tap takes you
  to that app instead of the blocked one, and a long-press (with a haptic tick) changes or removes it.
  Also in Settings under Personalize. A tap is an ordinary walk-away: the same single walk-away
  record, the same issue #26 departure window, no pass granted. Apps with an enabled rule, apps on the
  Nuke list, Nudge itself and the app you are blocked in are never offered, and a choice that is later
  uninstalled or blocked shows the empty bubble instead of looping you into another block. While the
  picker is open the countdown, breathing and hold timers pause. Design:
  `docs/architecture/block-overlay-lifecycle.md`, "The redirect app".

### Fixed
- Block screens scroll when they are taller than the phone instead of cutting off their top and bottom
  (including the "I changed my mind" button) on small screens. Scrolling only switches on when the
  screen actually overflows, so a hold is never cancelled by a thumb drifting a few pixels.

## [1.19.0] - 2026-09-30

### Added
- **Nuke Mode.** A second list of apps, separate from your rules, that simply do not open while Nuke
  is on: no delay, no breathing, no daily 2-minute pass, and it overrides every rule and limit those
  apps have. You turn it on and off by scanning a code you keep somewhere inconvenient: a QR Nudge
  generates for you (save, print or send it, then scan it back once to prove you kept it), or any QR
  or barcode you already own. There is also a plain "Nuke now" button, because turning protection on
  is always free. With no code to hand, the only way out is typing a fresh 64-character code by
  hand. While Nuke is on, taking an app off the list, changing or removing the code, and turning
  Nudge's master switch off (in the app or from the Protection widget) all need the code too, and
  the Settings screens that switch Nudge off are guarded the way Strict Mode guards them. The phone,
  launcher, keyboard, Settings and Nudge itself can never be nuked. Nuke state survives reboots and
  never leaves the phone in a backup; importing a backup cannot change it. Only a SHA-256 of the
  code is stored. Design and limits: `docs/architecture/nuke-mode.md`.
- Reusable QR/barcode scanner and generator (`ui/qr/`, CameraX + zxing core, no Play services).
  Adds the CAMERA permission, requested only when you scan; the camera is not required to install.
  A build gate now fails any build whose merged manifest gains a permission not on the allowlist.

### Changed
- `scripts/device-qa.sh` refuses to swap the bench's signing key (debug vs release) unless
  `ALLOW_CERT_SWITCH=1`, and says so in plain English instead of a raw adb error.

## [1.18.4] - 2026-09-29

### Changed
- `HomeViewModel`, `BackupViewModel`, `StatsViewModel` and `WillpowerViewModel` now take their
  off-main dispatcher as an injected `@IoDispatcher` (`di/DispatcherModule`) instead of naming
  `Dispatchers.IO` directly. No behavior change — this closes a test-only flake
  ([#53](https://github.com/astraedus/nudge/issues/53)) where a background worker outliving its
  test could fail an unrelated test later in the same CI run.

### Fixed
- **A daily time limit now stops you the moment it runs out, not the next time you open the app.**
  Set "30 minutes of Instagram a day" and stay past the 30 minutes without ever switching away, and
  Nudge used to sit there: the budget was only re-read on the next app entry, so the 30-second clock
  that would have noticed it running out mid-session never ran at all for a plain daily limit
  (measured: 150 seconds of continuous foreground time on a 1-minute budget produced exactly one
  evaluation, at t=0). A daily limit now arms that clock on its own — the enforcement itself already
  lived on the tick path, only the gate deciding who gets a clock excluded it — so the block lands
  within about 30 seconds of the budget crossing zero, the same overshoot the time-based auto-kick
  already has. A delay, hold or breathing pass completed just before the budget runs out is cleared
  at the same moment, so it cannot be used to outlive the limit.
- **A daily-limit block now writes a row.** It logged nothing before, so it never showed up in the
  "Blocked" tile or the insight pages even though it had stopped you. The cause was structural: that
  path was a second implementation of "block this app", separate from the one every other block goes
  through. The clock now REPORTS the spent budget and the service re-evaluates the rules
  (`enforceExhaustedBudget`), so the launch gate, the one-row-per-arrival invariant and the row
  itself are the ordinary block path's. It also means a limit you have just raised, or a rule you
  have just switched off, can no longer be enforced from a stale 10-second cache snapshot, and a
  budget that turns out not to be spent produces nothing rather than a spurious countdown.
  **This changes what those numbers mean going forward**: a week that spans this upgrade is not
  directly comparable to one before it, because the earlier half is missing daily-limit blocks the
  later half will include. The auto-kick cooldown's DELAY overlay still logs nothing — that half of
  the gap stays open.
- **After the accessibility service restarted, nothing was timed again until you switched apps.**
  The foreground clock is only started by a window event, and someone sitting still produces none —
  so a rebind (memory pressure, an OS-initiated restart) cancelled the clock and it never came back
  for that sitting: the time-based auto-kick stopped, the time-remaining overlay froze, and the new
  mid-session daily limit stopped being enforced. Nothing was logged and nothing looked broken; you
  simply stopped being stopped. Reconnecting now restarts the clock for whatever app is already in
  front. Found by the new device case, which triggered it accidentally in under four seconds.
- **Turning auto-kick off while keeping a daily limit could leave the auto-kick cooldown running
  anyway.** The cooldown's authority used to be "this package has an entry in the counter cache", and
  a daily limit alone now puts a package there (see above) — so a user with no auto-kick configured
  at all could still get ejected by a cooldown left over from before. The cooldown now checks whether
  anything still configures an auto-kick, not just whether the package is tracked.
- **Walking from an app with the interaction counter or time-remaining overlay showing into a
  tracked app that wants neither could leave the previous app's overlay floating on screen.** Latent
  since the time-based auto-kick shipped, and far more reachable now that a plain daily limit puts a
  package in the cache too. Both awareness overlays are hidden explicitly for a tracked app that asks
  for neither.

## [1.18.3] - 2026-09-27

### Changed
- Release notes on Google Play, IzzyOnDroid and F-Droid now come from per-version store notes
  written by hand (`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`) rather than
  being flattened out of this file. This changelog is the developer-facing record; the store gets
  a short, plain-text account of what was fixed and what you will notice.

### Fixed
- **Nudge was waking your phone up all night for nothing.** A user ran Nudge past
  BetterBatteryStats and sent us the number: over 10 hours and 24 minutes, Nudge had taken the
  notification-posting wakelock **267 times** — once every couple of minutes, every one of them
  while the phone was trying to be asleep — holding the CPU awake about five minutes in total and
  repeatedly knocking the phone out of Deep Doze
  ([#63](https://github.com/astraedus/nudge/issues/63)). He also spotted the giveaway: swipe the
  permanent "Nudge is active" notification away and it is back within seconds, saying exactly the
  same thing. Both had the same cause. Nudge re-posted that notification every thirty seconds,
  whether or not a single word of it had changed, and Android has no way to know a notification is
  identical to the one already there — it does the full wake-up-and-post either way. There were two
  quieter versions of the same mistake underneath: restarting an already-running service re-posted
  it too, and an internal setting was announcing itself as "changed" every time any *other* setting
  was written, which triggered exactly that. Now the notification is posted only when its words
  actually change, and Nudge notices a problem by being told about it rather than by waking up to
  ask. An untouched Nudge sitting in your pocket overnight should now cost nothing measurable at
  all. One deliberate change of behaviour comes with it: on Android 14 and newer, where you are
  allowed to swipe the ongoing notification away, it now stays away. Blocking keeps working exactly
  as before — the notification is not what enforces anything — and it comes back the moment Nudge
  has something new to tell you, such as blocking having stopped.
- **Opening Instagram to Following no longer overrides you after the screen blinks.** Switch back to
  the normal Home feed on purpose, read for half a minute without touching anything, let the display
  time out, tap it back on — and Nudge used to do its two taps again and pull you straight off the
  feed you had just chosen ([#56](https://github.com/astraedus/nudge/issues/56)). Android turns the
  display off when you stop *touching* the phone, not when you stop *looking* at it, and the steer
  was reading that as you coming back for a new visit. It now asks the same question the rest of the
  app already asks — *have you actually been away?* — so a blink changes nothing, while going to the
  home screen, switching to another app for a couple of minutes, or putting the phone down properly
  all count as leaving, and the next time you open Instagram it takes you to Following again.
- **Pressing Home and reopening a blocked app sometimes let you straight back in, with no block at
  all.** Intermittent, and two separate causes behind one symptom
  ([#58](https://github.com/astraedus/nudge/issues/58)). First: Android does not always tell Nudge
  the home screen has appeared in the way it expects. On the runs that failed, the launcher showed
  up only as a background content update and never as "a new screen is in front", so Nudge never
  registered that you had left the app — and if you never left, the delay you had already completed
  was still good. Nudge now also accepts the quieter signal, but only after checking that the home
  screen really is the window in front, so a ticking clock widget behind a fullscreen app still
  cannot revoke a delay you earned. Second: the block for the reopen was sometimes computed a few
  milliseconds after the screen had shifted, and Nudge threw it away rather than show it over the
  wrong app — which is right, except that nothing then finished the job when the app settled. A
  block dropped for that reason is now remembered and re-decided the moment the app is genuinely in
  front again, once, and only for that app.
- **A block screen could be stuck on an answer that was no longer true — most visibly, "Daily limit
  reached" after you had just raised the limit.** Raise a daily limit you had already used up, open
  the app, and the old hard block came back even though Nudge had worked out you had seventeen
  minutes left ([#50](https://github.com/astraedus/nudge/issues/50)). The previous block screen had
  not fully gone away, and Nudge was refusing the new one as a duplicate of it — on the grounds that
  it was for the same app, which was the only thing it was checking. It now checks what the block
  actually IS, so a different decision replaces a stale screen instead of being swallowed by it,
  while a genuine duplicate for one app entry is still refused exactly as before.
- **A hold you had already completed could be demanded again, minutes later, while you were still
  sitting in the app.** Screen on, never left, nothing tapped that would explain it — and then the
  block screen, asking for the full sixty seconds over again
  ([#64](https://github.com/astraedus/nudge/issues/64)). The cause was how Nudge decides you have
  left an app. Opening a link in a Chrome tab from Reddit, sending a file from Files, raising a share
  sheet or a permission dialog all start a two-minute clock, which is correct — it is what keeps a
  quick trip out to a photo picker from costing you a second delay. Coming back was supposed to stop
  that clock, but the only thing Nudge accepted as "you are back" was a change of screen inside the
  app. Just *using* it — scrolling, reading, typing — counted for nothing, so the clock quietly kept
  running while you sat there, and the next time you opened a post or a folder it was read as you
  returning from a two-minute absence. Nudge now counts your taps and swipes inside an app as proof
  you are in it, which is what its own on-screen counter had been doing all along. Leaving properly
  still costs a fresh block: an absence that really has run past the window ends the session no
  matter which way the evidence arrives.

## [1.18.2] - 2026-09-25

### Fixed
- **Blocking could switch itself off completely, silently, and nothing told you.** With the wrong
  timing — an app update installing over the top, a force stop, Android reclaiming memory and
  starting Nudge again, or the accessibility permission being turned off and straight back on —
  Nudge's blocking service could fall over while shutting down, because it had never finished
  starting up. Android writes a service off as crashed when that happens and never brings it back,
  so every rule you had set quietly stopped doing anything at all: no block screens, no delays, no
  daily limits, and nothing on screen to say so
  ([#57](https://github.com/astraedus/nudge/issues/57)). It presented as "the block screen just did
  not appear", and it had been shipping since at least 1.18.0. Two things changed. The shutdown no
  longer reaches for anything that might not exist yet. And no part of a shutdown can take the
  service down with it any more — each step stands on its own, so one going wrong can neither
  crash the service nor skip the steps after it, which is what used to leave the leftovers of a
  block hanging around as well. Nudge's own "blocking has stopped" alert did already catch this on
  its next check, so if you ever saw that notification and could not work out why, this was why.

## [1.18.1] - 2026-09-25

### Fixed
- **A delay or a hold you have already done survives your screen going dark.** A user who had asked for Hold mode wrote in to say it was asking again a minute or two after he had held his sixty seconds, while he was still in the app, reading client messages ([#54](https://github.com/astraedus/nudge/issues/54)). He had not gone anywhere: Android turns the display off when you stop *touching* it, not when you stop *looking* at it, and thirty seconds of reading is enough. Nudge treated that as putting the phone down and took your pass away, so unlocking straight back into the app you never left cost the whole wait again. A screen going off now starts the same two-minute clock that already covers switching to another app and coming back — blank the screen and pick it straight back up and you are still where you were; put the phone down properly and come back later and it asks again, exactly as before. Going to the home screen or your recent apps still ends it at once, because that is you leaving on purpose. This was never specific to Hold: a countdown has had it since the day the pass was introduced, and nobody reported it because paying fifteen seconds again is annoying where paying sixty seconds of holding is broken.
- **And a screen that blinks while a block is up no longer counts as a second block.** The same fix, on the other side: if the display timed out while you were sitting in front of a nudge screen you had not finished, you met the same screen again when you came back — which is right, you had not done it yet — but Nudge wrote it down in your history as a second, separate time it had stopped you. One arrival is still one entry.

## [1.18.0] - 2026-09-22

### Added
- **The Reels tab disappears while Reels is blocked.** Blocking Reels used to mean meeting a block screen after you tapped the tab — the tab was still sitting there in Instagram's bottom bar, still inviting the tap, and you still had to decide again every time you looked at it. Now, while your rule is hard-blocking Reels, Nudge covers that tab over: the icon is not there, and tapping where it used to be does nothing at all. The rest of Instagram is untouched, and everything else Nudge already did still happens — a reel opened from Explore, from a message or from someone's profile still meets the block screen, because the tab was never the only way in. It is on by default for Instagram rules, and there is a switch to turn it off in the rule editor.
- **And it goes away by itself when your daily timer runs out.** If you have given Instagram a daily limit rather than blocking it outright, the tab is there while you still have time, and the moment your time is spent it is gone — the same rule, the same moment, one more thing that stops asking you.
- **Open Instagram to Following instead of Home (experimental, off by default).** Instagram's home feed is mostly posts it chose for you. Switch this on for an Instagram rule and Nudge does the two taps for you when you open the app: you land on Following, which is only people you actually follow, in the order they posted. You can go back to the normal feed whenever you want, and Nudge will not drag you out of it again until your next visit. It is marked experimental on purpose — it works by finding Instagram's own menu, so if Instagram rearranges things it quietly stops working rather than doing anything strange.

### Changed
- Backups now carry both of the above, so restoring onto a new phone brings your Reels-tab setting and your Following preference with it. Backups written by older versions restore exactly as they always did.

## [1.17.3] - 2026-09-21

### Added
- **Hold: a third block mode.** Instead of watching the countdown, you keep your finger on the screen for the whole time; let go and it starts over. Pick it in the rule editor next to Hard Block, Delay and Breathing, and set how long the same way you set a delay ([#35](https://github.com/astraedus/nudge/issues/35), asked for by a user who wrote in and left the same request as a review). It is the same wait, priced differently: a countdown is something a thumb can sit through while you are somewhere else, and a hold is time you have to keep choosing. Letting go is always free, "I changed my mind" and the back gesture work the whole way through, and it works with TalkBack too.
- **You can save a backup to your own phone now, not just send it somewhere.** Nudge only ever offered to *share* a backup, and "save to this device" is not something Android's share sheet can do — on a real phone the whole list was Drive, Gmail, Telegram and the like, every one of them sending your file off to a cloud or another device. For an app with no internet permission at all, that was a strange place to end up. "Save backup" now opens your phone's own file picker, you choose a folder, and the file lands there — named for the day you took it, so a folder of them reads in order. Sharing is still there, right underneath it, for when sending it somewhere is what you actually want. If the file cannot be written for any reason, Nudge says so rather than leaving you thinking you have a backup you do not.
- **Backup and restore are in Settings.** They used to live only in the menu on the Active Rules screen, which you can only get to by tapping a card on the dashboard — findable if you already knew, invisible if you did not. There is now a Backup section in Settings with all three: save, share and restore. Same backup, same restore, two places to find them.

### Fixed
- **A backup now includes rules you have switched off** ([#43](https://github.com/astraedus/nudge/issues/43)). If you had turned a rule off — parked for later, or paused while you think about it — it was left out of the file entirely, so restoring onto a new or wiped phone came back without it and without any sign it had ever been there. Every rule is in the backup now, and comes back exactly as you left it: the ones you had on are on, the ones you had off are off. Backups written by older versions still restore the way they always did, with their rules switched on.
- **A daily limit you have already passed keeps stopping you, even while Nudge's own counter is on screen.** If you were sitting in an app with the interaction counter or the time-left pill showing, Nudge could mistake its own little overlay for you having switched over to Nudge ([#41](https://github.com/astraedus/nudge/issues/41)). From then on, until you next opened another app, the block for that app was quietly skipped: you were past your limit, and nothing stopped you. Those overlays are drawn ON TOP of the app you are in, so they are no longer treated as you going anywhere.
- **Opening Nudge itself clears the counter and the time-left pill again.** They were meant to disappear the moment you switched over to Nudge, and for several releases they did not, so one could linger over Nudge's own screens until something else moved ([#33](https://github.com/astraedus/nudge/issues/33)).
- **A database or system error can no longer take blocking down with it.** Almost everything Nudge does in the background — working out whether to block, writing an entry to your history, reading a setting — ran somewhere that a single unexpected failure would end the whole app, and the blocking service with it, until Android restarted it. Failures there are now written to the log and shut in, and blocking carries on.

## [1.17.2] - 2026-09-20

### Fixed
- **One trip into a blocked app is one intervention, however many times the nudge screen has to come back.** A user reported 2500 interventions on a single day against a usual couple of hundred ([#36](https://github.com/astraedus/nudge/issues/36)). Nothing was wrong with the blocking; the counting had no idea what it was counting. Nudge recorded an entry every time it put the nudge screen up, and there are several ways the screen can be taken down and put straight back with nobody touching the phone — the screen going off, an app whose own window pushes back to the front, the "I changed my mind" exit not landing on a slow phone. Each round cost you another entry, a second or two apart, for as long as it went on. Nudge now counts what you actually ran into: one entry per app you arrive in, per kind of block, until you genuinely leave — the home screen, another app, Nudge itself, or the screen going off. Coming back later counts again, the second blocked website in the same browser counts separately, and a Reels block after an app block is still its own entry. **Nothing about blocking changed**: when Nudge decides not to count, it still shows you the block.
- **Walking away no longer counts as two blocks.** The Blocked number on the dashboard (and on the Today widget, and on the weekly chart under it) went up by two every time you turned around at a nudge screen, so a phone that had been stopped 181 times was reading 210. Nudge writes a second line in its history when you tap "I changed my mind" — that is how it knows you walked away — and the dashboard was counting that line as another block on top of the one it belonged to. The insight screens behind the tiles always got this right, which is why the two never quite agreed. Every "Blocked" number in the app now means the same thing: how many times Nudge actually stood in your way, walking away counted once, as a walk-away. Nothing in your history was lost or changed — the numbers over it were being added up wrong, and today they read lower and true.
- **A block that was shown twice for one arrival can no longer be counted twice.** When a second block was delivered to a nudge screen that was already up, Nudge forgot it was on screen — so a few seconds later the app underneath looked like it had got past it, and the whole thing went round again. That loop is closed, and a nudge screen closing is no longer allowed to clear the state of the one that replaced it.
- **"I changed my mind" on a phone where going home does not land.** If Android accepted the request and did nothing, Nudge closed the screen itself after 1.2 seconds, which brought the app you had just left back to the front. On a slow phone that arrived just outside the window Nudge uses to recognise its own exit, and the block came back. That window is now measured from the moment it happens rather than from your tap.

### Changed
- If Nudge is ever asked to show the same block five or more times in a minute with no sign of you leaving, it now writes one line to the log saying so, with what it believed was in front of you. The count is safe from these loops now, which also means they no longer announce themselves — so they say so directly instead.

## [1.17.1] - 2026-09-14

### Fixed
- **"I changed my mind" works on the first tap.** Tapping it could bounce you straight back into the nudge screen instead of the home screen, so you had to tap it twice ([#26](https://github.com/astraedus/nudge/issues/26)). Nudge asked Android to go home and then closed itself in the same breath, and on a lot of phones closing won that race: the app you had just walked away from came back to the front for a moment, Nudge saw it there and blocked it again. Nudge now waits for the home screen to actually arrive before closing, and it knows for the length of that transition that you are on your way out, so the app resurfacing behind it cannot restart the block. Turning around a few seconds later, on purpose, still costs you a fresh delay.
- **The nudge screen no longer appears over the wrong app, or over Nudge itself.** Deciding whether to block takes a moment (Nudge has to look up your rules, and for a website read the address bar), and if you left in that moment the screen appeared anyway, on top of whatever you had moved to ([#31](https://github.com/astraedus/nudge/issues/31)). Every block now checks that you are still in the app it is for, right before it shows anything, and says so in the log when it decides not to. Pulling down the notification shade, opening the keyboard or answering a permission prompt do not count as leaving, so nothing that used to be blocked stops being blocked.
- **A block that is not shown is no longer counted.** In the case above, the block was recorded in your stats even though you never saw it, which quietly inflated the Blocked number on the dashboard.
- **Opening a blocked app counts as one block, not two.** Roughly half the time, opening a blocked app was recorded twice, so your Blocked count ran high (a measured run of ten openings recorded twenty-five blocks where twenty was correct). You never saw anything wrong on screen: the nudge screen takes a moment to appear, and in that moment the app you opened was still starting up behind it, which Nudge mistook for you having got past the block, so it checked again and wrote a second entry. Blocking itself always worked; it was only the counting. Every number built on it (the dashboard tile, the weekly chart, the apps that pull hardest, the Willpower page) was reading high and will be accurate from now on. Entries already recorded are left alone.

## [1.17.0] - 2026-09-12

### Added
- **Home-screen widgets.** Three of them, added the usual way from your launcher's widget picker. **Today at a glance** shows your screen time with the number blocked and the number you walked away from, at two sizes. **Blocked most this week** is the leaderboard on your home screen, and tapping a row opens that app. **Protection** is a status dot and a switch, so you can see at a glance that Nudge is still on — and turn it back on from the home screen if it is not. Every widget updates within seconds of a real block rather than waiting for Android's half-hourly tick, and tapping one opens the matching screen in the app instead of dropping you on the dashboard.
- **The Protection widget tells you when blocking has actually stopped.** Android can kill Nudge's accessibility service on its own, and when that happens the app looks switched on while enforcing nothing. The widget turns red and says so on your home screen, without you opening anything. It updates in place within seconds, including right after a block.
- **Strict Mode holds on the Protection widget too.** Switching protection ON from the widget is free, as it always has been. Switching it OFF while Strict Mode is on does not happen on the home screen: the widget opens Nudge and asks you for the phrase, exactly like the switch inside the app. A one-tap way around the commitment lock would have been a hole straight through the point of it.
- **The apps that pulled hardest, on the dashboard.** The five apps that pulled hardest over the last seven days — icon, name, and how many times Nudge stepped in — sitting under the chart that covers the same week. Tap a row to open that app's detail screen, or the header to see the full picture.

### Fixed
- **Nudge no longer crashes on Android 8 and 9.** Three places in the app called Android features that only exist on Android 9 and 10, which is fine on a newer phone and an instant crash on an older one. The worst of them ran on every single screen change, so on those devices blocking did not work at all. All three are now version-checked, and the build will refuse to ship if a fourth ever appears.

### Changed
- **Things you can tap now look like things you can tap.** Every button and card in Nudge had been silently stripped of its touch feedback, so nothing on screen gave any sign it was interactive. That is fixed everywhere in the app at once.
- **The dashboard tiles now say where they go.** The Blocked and Walked Away tiles have always opened two whole screens of charts — when Nudge gets blocked most, which apps pull hardest, how often you turn around and at what times of day you are strongest — and nothing on the tile said so, so most people never found them. Each tile that goes somewhere now carries an arrow and a line naming the destination, and screen readers announce it.
- **Usage Stats links to both insight screens directly**, near the top, with a line each explaining what is behind them. They were previously reachable only from a home-screen tile, which meant that if you did not happen to tap the right tile, they did not exist as far as you were concerned.

## [1.16.0] - 2026-09-11

### Fixed
- **You are no longer sent back to the delay screen for something your app opened.** Picking a photo, sharing, answering a permission prompt, opening a link in a custom tab, or adjusting the volume on phones whose volume panel is its own app all used to count as "leaving", so coming back cost you the delay you had already waited out ([#28](https://github.com/astraedus/nudge/issues/28)). Nudge now understands a sitting: a completed delay stays valid until you press Home, the screen goes off, or you have genuinely been in a different app for five minutes. Blocked apps you open from a picker or a share sheet are still blocked straight away. The same fix applies to websites you had waited for.
- **The interaction counter counts what you did, not how many events your phone produced.** One slow scroll between two posts used to count five or six, scrolling a comments sheet counted continuously, and a phone left untouched on a feed still ticked up, which could trigger auto-kick for doing nothing. The counter now counts items you actually moved past and taps you actually made, and a session counts one kind of thing (reels or taps), never a mix.
- **Locking the phone now ends a completed delay.** Completing a delay, locking the phone, and unlocking hours later straight back into the app used to skip the delay entirely.

### Changed
- Every accessibility event is now classified once, at the top of the service, into a fixed set of meanings, and a single component decides when a sitting ends. This is what makes the whole family of "a window from some other app was read as you leaving" bugs (#5, #7, #19, #28) unavailable to write again. Real device event streams are committed as replayable test fixtures, and there is a capture script so the next report can be turned into a test before it is turned into a fix. See `docs/architecture/accessibility-event-pipeline.md`.
- Taps inside Instagram, YouTube and TikTok now count; apps that do not report taps or scrolls read zero instead of a made-up number. YouTube Shorts swipes are still not counted (the app reports no scroll events for them); this is now measured and filed rather than guessed at.

## [1.15.4] - 2026-09-07

### Fixed
- **Nudge now tells you when it has stopped blocking.** Android can stop the accessibility service on its own — when it needs memory, after a backup, or at a phone maker's discretion — and it does not always start it again. Until now Nudge had no idea: it kept reporting "Nudge is active" while enforcing nothing, and there was no way for you to find out except by noticing that an app you had blocked opened normally. Nudge now checks, in the background, whether it is genuinely still running rather than merely still switched on — the two are not the same, and Android's own Settings screen will keep showing Nudge as enabled long after it has stopped. If blocking is down, you get a notification saying so, with the steps to start it again.
- **Nudge's Settings screen no longer shows a green tick over a service that has stopped** — and, worse, no longer tells you to switch off a service that is working. It read the permission once when the screen opened and never looked again, so it could sit on a stale answer indefinitely. Turning the service back on now clears the warning within a couple of seconds, without leaving the screen.
- **Nudge is no longer backed up to Google Drive.** Nudge has never asked for internet access and its data has always been meant to stay on your phone, but Android's automatic backup was uploading the database anyway, on a schedule nobody chose. That is now switched off. Running the backup also killed the app for a few seconds each time, which is long enough for the "Nudge is active" notification to be telling you something untrue; that window is gone with it. To move your rules to a new phone, use Settings, Export rules, and import the file on the other side.
- **An auto-kick cooldown can no longer outlive the rule that created it.** Deleting a rule, or turning its auto-kick off, while the cooldown timer was still running left the cooldown behind: Nudge would keep sending you out of an app that nothing was set to block, for as long as the timer had left, and none of it appeared in your stats. Cooldowns are now dropped as soon as no rule wants them, on websites as well as apps.
- **The background service now follows the on/off switch, and starts when it should.** It only ever started after a reboot — so a fresh install had nothing running until you next restarted your phone, and every app update left it stopped until you did. It now starts when you open Nudge, when you switch blocking on, and after Nudge updates itself. Once running it also never stopped, so its "Nudge is active" notification stayed up after you switched Nudge off; it now goes away with the switch.

## [1.15.3] - 2026-09-05

### Fixed
- **The back gesture on a block screen still sends you home on Android 16.** On the newest Android, pressing back or swiping back on a block, delay or breathing screen would have handed you straight into the app you were being blocked from, with no delay and no walk-away recorded. Back turns you around, the way it always has. The same fix covers the Strict Mode screen, where back would have dropped you back onto the settings page it was protecting.

### Changed
- Nudge now targets Android 16 and is built against it, so it behaves correctly on the newest phones. The block screens sit inside the safe area on devices that draw content under the status and navigation bars.

## [1.15.2] - 2026-09-01

### Fixed
- **Blocked websites are no longer a one-shot delay.** Waiting out the delay on a blocked site used to buy you the site for as long as you stayed on it, with nothing watching and nothing counting. Now a blocked site has a session of its own: if the rule has Auto-kick's time trigger switched on, the minutes you spend on that site are measured and it sends you home the same way it does inside the app, with the same cooldown before you can go back. Each site gets its own timer and its own cooldown, so being kicked off one site never locks the rest of your browsing.
- **Turning around at a website's delay now actually turns you around.** Nudge marked the site as "passed" the moment it showed you the countdown, so tapping "I changed my mind" — or simply tabbing away before the timer finished — let the site straight through anyway. The pass is earned by finishing the exercise now, exactly like it always has been for apps.
- **Waiting out a website's delay no longer unlocks the app behind it.** Sitting through the countdown for instagram.com in your browser was granting a free pass to the Instagram app.
- **You'll no longer be blocked again in the middle of a page you already waited for.** If Nudge couldn't read a real address out of the browser's address bar for a moment — a page title, a search box, a half-typed URL — it decided you had navigated away and re-armed the block under you. It now leaves things alone when it can't tell where you are, and waits for the next reliable reading.
- **The escape hatch works on websites.** Using the 2-minute daily pass on a blocked site opened the pass on the wrong app, so the site blocked you again seconds later.
- **Auto-kick's timer now actually goes off.** "Send me home after N minutes" could sit well past its threshold and do nothing, in an app or on a website. Three things were wrong: a notification arriving (or any system pop-up) silently stopped the timer for the rest of the session, a single hiccup inside the timer ended it permanently, and the reading it measured against could jump by hours after a dropped Android event, which is also why a cooldown occasionally appeared out of nowhere. The timer now survives notifications and hiccups, and every screen-time number in Nudge is finally read the same way.

### Changed
- The rule editor is now explicit about what a Daily Time Limit covers when "Block on web too" is on: the budget counts time in the app, and once it runs out the websites are hard-blocked as well, but time on the sites doesn't count towards it yet — Auto-kick's time trigger is what limits the sites. Auto-kick says the same thing from its side: the time trigger covers the websites, the scrolls/taps trigger is app-only.

## [1.15.1] - 2026-08-31

### Fixed
- **Screen time no longer counts hours you never spent.** Today's total could reach seventeen hours by lunchtime. Nudge works out how long each app was open from Android's usage events, and when an app's "left this app" event never arrived — a crashed or killed app, an event the system simply didn't send — that app carried on counting, right through to the present moment. Several apps could be counting at once, each billed for the same minutes, so a day's bars added up to more time than the day contained. Now only one app is ever on screen at a time: the moment you open the next app is the moment the last one stopped. The screen turning off, the phone locking, and the phone shutting down all end the session too, so a phone asleep in your pocket accrues nothing. A session Nudge can only see the *start* of is capped instead of being billed to the present, so one missing event can no longer be worth a whole day.
- **The same correction reaches every screen-time number**, not just the weekly bars: the hourly heatmap, each app's detail page, and the "time reclaimed" estimate on the Willpower page were all computed the same way and were all inflated in the same direction.
- Your history is recalculated from Android's own records every time you open the stats, never stored, so the past week's charts correct themselves the moment you update — nothing to wipe, and no wrong numbers left behind.

## [1.15.0] - 2026-08-27

### Added
- **Backups now carry your settings too.** Exporting takes your custom block messages and your protection settings — the content filter, Strict Mode and its difficulty, the daily pass — along with your rules and history, so restoring gives you back the Nudge you actually set up rather than a blank one. Old backup files still import exactly as before, and new files still open in older versions of Nudge. Restoring settings that would weaken your protection asks for the Strict Mode unlock first, so a backup file can't be a way around your own commitment.
- **Your last 7 days, right on the dashboard.** Two small charts on the home screen — screen time per day, and blocks vs. walk-aways — with the week's total. Tap them to jump into the full stats page. The Screen Time tile is tappable now too.

### Fixed
- **Tapping a day in the weekly charts now actually shows you that day.** Selecting a bar used to highlight it and change nothing else; now the screen-time total, the hourly breakdown, the per-app list and the blocked/walked-away numbers all follow the day you picked, the header says which day you're looking at, and a "Back to today" chip appears whenever you've wandered off today. Same fix on each app's detail page.
- **The weekly bars and the day view can no longer disagree.** They were computed from two different Android sources, so a bar could look tall while its own day view read "0s". Both now come from one reading of the same usage data — the bar for a day and the numbers behind it are literally the same value. As a bonus, a session that runs across midnight is now counted in both days it touched instead of vanishing from both.
- **Leaving an app by pressing Home now re-arms its delay.** Completing a delay used to grant that app a pass that only ended if you opened some other app first — Home → reopen skipped the delay entirely, forever. Going home now ends the pass (pulling down the notification shade or opening the keyboard inside the app does not — those never meant you left).
- The dashboard's idea of "today" now rolls over correctly at midnight everywhere on the screen, and weekly windows land on true local midnight even across a daylight-saving change.

## [1.14.0] - 2026-08-20

### Added
- **Backups now carry your history, not just your rules.** Exporting takes your whole record — every block and every walk-away — along with your rules, so moving to a new phone (or restoring after a reset) keeps your streaks, your stats, and both insight pages intact instead of starting you back at zero. Importing merges: restoring on a phone that already has history adds only what's missing, restoring the same file twice changes nothing, and nothing is ever overwritten or doubled. Old backup files still import exactly as before, and new files still open in older versions of Nudge (they just ignore the history). One honest limit: Screen Time comes from Android itself, so that number stays with each device.

## [1.13.0] - 2026-08-20

### Added
- **Tap "Blocked" or "Walked Away" on the dashboard to see the story behind the numbers.** Two new pages, built from the block history Nudge already keeps on your phone:
  - **Walked Away → your willpower, visualized.** A ring showing how often you walk away instead of pushing through, an estimate of the time those walk-aways reclaimed, a 24-hour clock revealing when your resolve is strongest and weakest, a per-app leaderboard of what you resist vs. what still wins, and a week-over-week trend showing whether you're getting stronger.
  - **Blocked → know your temptation patterns.** Totals with a two-week sparkline, blocks by hour of day with your "danger hour" highlighted, worst days of the week, your most-blocked apps with how each is blocked, and a week-by-hour heatmap — your temptation fingerprint.
  - Both pages switch between the last 7 and 30 days. Everything is computed on your phone from data that never leaves it, like everything else in Nudge.
- The new pages also count more honestly than the dashboard tiles did: walking away used to be recorded in a way that inflated the raw blocked count, and the insight pages correct for that.

### Fixed
- **"I changed my mind" now reliably takes you home.** Tapping it raced the block screen's own dismissal, so you could land back inside the app you had just decided to walk away from. It now uses the same reliable go-home action as the rest of Nudge, records your walk-away exactly once — under a countdown, a breathing exercise, a hard block, or a cooldown — and a rare storage hiccup during that moment can no longer crash the app.

## [1.12.0] - 2026-08-20

### Fixed
- **Apps can no longer slip a video past a block by shrinking it into a floating window** ([#19](https://github.com/astraedus/nudge/issues/19), found by [@polubarev](https://github.com/polubarev)). When Nudge blocked YouTube, YouTube could drop the Short into a picture-in-picture bubble that floats above everything — including a full-screen block. Android gives no app a way to switch that off for another app, so Nudge now spots it happening and, once per app, shows you what is going on with a one-tap link to the setting that stops it (Special app access → Picture-in-picture). It won't ask twice.
- **Your blocked count no longer inflates on its own.** A video playing in one of those floating windows looked, to Nudge, exactly like you re-opening the app — so it re-blocked and counted a block over and over while you sat there watching. Those events are now recognised for what they are, and the picture-in-picture screen itself records nothing: it is neither a block you hit nor a walk-away.
- **Website blocking works with "Block the whole app" off** ([#21](https://github.com/astraedus/nudge/issues/21)). Websites were blocked using the app's own block mode, so a rule set to leave the app open, the setting that blocks just Shorts or Reels, quietly stopped blocking the websites too. "Block on web too" was simply greyed out to hide it. Now a rule's websites have their own block mode: leave the app open and still hard-block, delay or breathe on the site. Existing rules are untouched, and any rule that was silently blocking nothing on the web is repaired to a delay you can change in the editor.

## [1.11.0] - 2026-08-19

### Added
- **"Block only the parts you choose"** (contributed by [@polubarev](https://github.com/polubarev)): a new "Block the whole app" switch lets a rule block just an app's features — YouTube Shorts, Instagram Reels — without blocking the app itself. Switch it off and the rule keeps carrying your daily limit, counters and overlays while leaving the app itself alone. Requested by a user who wanted Shorts/Reels-only blocking and got both apps blocked entirely. Strict Mode treats switching whole-app blocking off as a weakening, so it's challenge-gated.

### Fixed
- **Daily time limits now actually count your time** ([#14](https://github.com/astraedus/nudge/issues/14), fixed by @polubarev). The daily budget was read from a data column nothing ever wrote, so for most rules the limit could never trigger — it only worked if the rule also showed the time-remaining overlay. Every rule with a daily limit now counts real screen time.
- **Reels opened from DMs are now blocked** (@polubarev). Instagram's reel player is detected directly rather than by which tab is selected, so a reel opened from a DM no longer plays freely under a hard block.
- **Wrong timers on back-to-back blocks** ([#15](https://github.com/astraedus/nudge/issues/15), fixed by @polubarev). Switching between two blocked apps no longer shows the new app's name over the old app's countdown with a frozen progress ring — each block gets its own fresh screen. This also closes a real bypass: a nearly-finished countdown could previously grant entry to a freshly blocked app after about a second.
- **Backups can't be destroyed by the new mode** (found in review): importing a backup containing a "whole app off" rule no longer silently discards every rule in the file.
- The "Block on web too" toggle now explains itself and disables when whole-app blocking is off, instead of appearing to protect you while enforcing nothing.
- Daily-limit checks no longer scan device usage on every app switch when no rule has a daily limit — smoother on older phones.
- **"Block restricted websites" no longer over-blocks.** The filter shipped with a huge third-party blocklist that turned out to be badly wrong about ordinary sites: a US state government portal, several universities and an international standards body were all on it — and, because blocking a domain also blocks everything under it, entries for major hosting and blogging platforms quietly blocked *every* site hosted on them. It has been replaced with a hand-curated list — a few hundred entries instead of a few hundred thousand, each one individually justifiable. If a site you use was being blocked for no good reason, this is why.
- **Ordinary words are no longer matched inside web addresses.** The filter also looked for a list of words anywhere in a URL, and a few of them are perfectly normal English — the name of a car model, a music genre, and a dessert. Searching for any of those got you a block screen. Those words are gone; the unambiguous ones stay, so genuinely explicit addresses and searches are still caught.
- Government, university and military domains can now never appear in the filter's list — enforced by a test, along with a size ceiling so a bulk list can't be dropped back in.

### Changed
- The app is about 4.5MB smaller.

## [1.10.0] - 2026-07-27

### Added
- **Auto-close by time** (requested in [#6](https://github.com/astraedus/nudge/issues/6)): a rule can now send you home after N minutes in an app, not just after N scrolls or taps. It works while you watch passively — no interaction counter needed. Set either trigger or both; whichever fires first wins, and both share the same cooldown ("use an app 30 minutes, then lock it for 15" is now a real configuration).
- **Free-form cooldowns**: auto-kick cooldowns are now entered as minutes (up to 24h) instead of a 0–5 minute slider. Existing cooldowns are preserved exactly — values that aren't a whole number of minutes display rounded up but are never rewritten unless you actually edit the field.

### Changed
- **The daily 2-minute pass is now controlled by its own Settings toggle alone.** Strict Mode no longer hides it from block screens — if you left the escape hatch on, it stays available. The toggle is also no longer greyed out while Strict Mode is on: turning it back ON now requires the unlock challenge (it re-opens a one-tap bypass), while turning it OFF is always free, like every other action that strengthens your protection.
- **Strict Mode now recognises the auto-kick settings as protection**: raising or removing either kick threshold, or shortening the cooldown, requires the unlock challenge.
- Auto-close now uses the accessibility "go home" action (with the old home-intent as fallback), which lands reliably from inside apps that previously stayed in the foreground.
- Rules that only use the time-based kick no longer switch on the floating interaction counter.

### Fixed
- Editing a rule in the rule editor no longer wipes its "Block on web too" domains.
- The daily time limit now blocks on time during passive use (e.g. video playback) instead of waiting for your next tap.

## [1.9.4] - 2026-07-27

### Fixed
- **The delay can no longer be bypassed by tabbing out and waiting** (reported in [#8](https://github.com/astraedus/nudge/issues/8)): the countdown used to keep running invisibly after you pressed Home mid-delay — wait a few seconds on the launcher and the app would open with no delay at all, and a stale overlay could linger with the timer still counting. The countdown now only runs while the block screen is actually in front of you: leaving it (Home, switching apps, screen off) abandons the attempt entirely, and coming back always starts a fresh, full delay. Breathing exercises count only the time you actually spend watching them too.
- **Re-entering an app via Recents or a notification now reliably starts the timer/block** (reported in [#7](https://github.com/astraedus/nudge/issues/7)): Android sometimes delivers no app-switch event for those re-entries, so Nudge occasionally missed them — no delay, no counter, no time-remaining overlay. Nudge now detects these returns through a verified fallback (it confirms the app really is in the foreground before acting, so the [#5](https://github.com/astraedus/nudge/issues/5) keyboard fix can't regress).

## [1.9.3] - 2026-07-27

### Fixed
- **Typing or using a paste popup no longer re-triggers the delay** (reported in [#5](https://github.com/astraedus/nudge/issues/5)): after you'd waited out a delay and were using a blocked app, opening the keyboard, or dismissing a paste / long-press popup, could make Nudge think you were re-opening the app and show the delay again. Nudge now recognises any keyboard (matched against your active keyboard, so third-party keyboards like FUTO are covered too — not just a hardcoded few) and the system pop-up/toast windows as *not* an app switch, so your pass-through survives them. Genuinely switching to a different app still re-asserts the block as before.

## [1.9.2] - 2026-07-19

### Fixed
- **Reddit is no longer blocked by the content filter**: The optional "Block restricted websites" filter was wrongly treating reddit.com (and its media domains) as restricted, so plain Reddit browsing got blocked. Reddit, and other mainstream mixed-content platforms (X/Twitter, Imgur, Discord, Tumblr, Wikipedia), are now on a permanent never-block allowlist so a future blocklist update can't re-introduce them. Genuinely explicit URLs are still caught by keyword matching regardless of the site.
- **Turning Nudge off now actually turns everything off**: Toggling the master switch off on the home screen previously left some enforcement running — an app already in an auto-kick cooldown or over its time limit could still kick you out. The switch now suppresses *all* blocking, cooldowns, counters, and overlays instantly; with Nudge off it behaves as if uninstalled. (Strict Mode still guards turning the switch off.)

### Changed
- **Daily pass is now one 2-minute pass across all apps** (was one 1-minute pass per app). Using the escape pass on any block screen gives you 2 minutes in that app and then locks the pass for every app for 24 hours. On other block screens the pass shows as a greyed-out "Daily pass used" control so you can see it exists but is spent for the day. Still hidden while Strict Mode is on, still optional in Settings → Escape Hatch.

## [1.9.1] - 2026-07-13

### Fixed
- **Block screens can no longer be bypassed by leaving and re-opening the app**: Previously, if you hit a delay/breathing/hard-block screen and then switched to Home (or Recents) and re-opened the blocked app, Nudge would sometimes let you straight in without re-showing the block. The block overlay lives in its own task, so re-entering the app could orphan it while Nudge still thought it was on screen. Nudge now detects when a blocked app returns to the foreground and re-asserts the block. Completing a delay still grants normal passthrough, so this adds no extra nagging once you've genuinely waited it out.

## [1.9.0] - 2026-07-05

### Added
- **Daily 1-minute pass (emergency escape hatch)**: On any block screen (delay, breathing, or hard block) a subtle **"Use for 1 minute · once a day"** button now lets you into a blocked app for a single 60-second window. When the minute is up, Nudge sends you back to the home screen and normal blocking resumes. Each blocked app gets its own pass, and after you use one it's locked for a full 24 hours — the button is replaced by a muted "Daily pass used · next in Xh" note. Built for the genuine "I need this app for one thing right now" moment without giving up your protection for the day.
- **Respects Strict Mode & fully optional**: The pass never appears while **Strict Mode** is on (a commitment lock shouldn't have a one-tap escape). You can also turn it off entirely for everyone in **Settings → Escape Hatch → "Daily 1-minute pass"** (on by default). Everything stays on-device.

## [1.8.0] - 2026-07-02

### Added
- **Stronger content filter matching**: The optional **Settings → Content Filter → "Block restricted websites"** filter now recognises many more sites out of the box, and catches flagged terms inside search queries (including image searches) rather than only whole domains — so restricted results are blocked at the search stage across supported browsers, Firefox included.
- **Strict keyword matching**: A new opt-in sub-toggle (**Settings → Content Filter → "Strict keyword matching"**, off by default) also blocks ambiguous shorthand terms when they appear as whole words in a search query — while leaving normal websites reachable (e.g. searching a flagged term is blocked, but visiting a legitimate site that merely shares the name is not). Everything stays on-device; no browsing data leaves the phone.

## [1.7.0] - 2026-06-25

### Added
- **Strict Mode (commitment lock)**: A new **Settings → Commitment Lock → "Lock my settings"** switch turns Nudge into a real commitment device. While Strict Mode is on, any action that *weakens* your protection requires typing a randomly generated unlock code first — turning Nudge off, disabling or deleting a rule, shortening a delay, softening a block mode, or even turning Strict Mode itself back off. Strengthening your protection (adding apps, longer delays, harder modes) is never gated. Pick a difficulty (Easy 12 / Medium 24 / Hard 48 characters); the code can't be pasted.
- **Escape-route guarding**: Strict Mode also closes the obvious bypasses. While locked, opening Nudge's **Accessibility settings page** (to switch the service off) or its **App Info page** (Force stop / Uninstall) brings up the same unlock challenge over the system screen. Solve it and you get a 60-second window to make your change; back out and you're returned home. The accessibility *list* page is deliberately left alone so you can still browse your other services.

## [1.6.0] - 2026-06-20

### Added
- **Edit your own block messages**: The motivational messages shown on the block, delay, and breathing overlays are now fully customizable. A new **Settings → Personalize → "Edit block messages"** screen lets you rewrite the delay title, delay subtitle, and hard-block message — one message per line (a random one is shown each time a block fires, as before). Leave a field empty (or tap "Reset to defaults") to fall back to the built-in messages. Stored locally on-device like everything else.

### Fixed
- **Web blocking now works in Firefox**: Domain blocking ("Block on web too") previously did nothing in Firefox — modern Firefox switched to a Compose-based toolbar that exposes the URL differently (as a bare test tag, with the address in the accessibility content description rather than the text). Nudge now reads the Firefox address bar via a tree traversal and correctly blocks matching domains. Chrome and other Chromium browsers are unaffected.

## [1.5.8] - 2026-06-16

### Fixed
- **Faster screen navigation**: Opening Active Rules, Manage Apps, app config, and stats screens no longer stutters. Loading installed-app names and icons (a heavy PackageManager operation) was running on the main/UI thread and recomputing on every navigation. It now runs off the main thread (`Dispatchers.IO`) and is cached in the installed-apps repository, so the first visit pays the cost once and every later visit is instant. Active Rules also no longer re-fetches the app list on every rule change.

## [1.5.7] - 2026-06-05

### Fixed
- **Web domain HARD_BLOCK now re-blocks on return**: Previously, visiting a hard-blocked domain (e.g. instagram.com) in Chrome would show the block overlay once, but returning to Chrome after dismissing it would silently let the user through. The `lastBlockedDomain` passthrough was incorrectly set for HARD_BLOCK mode, which has no "completed" state. Now only DELAY and BREATHING modes set the passthrough (after the user completes the exercise), while HARD_BLOCK always re-evaluates the domain.

## [1.5.6] - 2026-05-26

### Fixed
- **Google Play policy compliance**: Added prominent disclosure dialog for Accessibility Service usage, shown before requesting the permission. Dialog explains what data is accessed (foreground app names only), why it's needed (to trigger block rules), and how it's used (locally, never sent anywhere). Two-button consent (I Understand / Not Now) as required by Google Play policy.

## [1.5.5] - 2026-05-22

### Added
- **Day-by-day navigation on stats screens**: Browse previous days' usage data with back/forward arrows on both the overall Usage Stats screen and per-app detail screen. Forward arrow disabled when viewing today. Weekly chart and hourly pattern shift to the selected date's window.

## [1.5.4] - 2026-05-21

### Added
- **Interactive charts**: Tap any bar/cell in the weekly chart, blocked trend chart, or hourly heatmap to see exact numbers. Selected elements highlight while others dim. Tap again to deselect.
- **Per-app detail screen**: Tap any app in the Usage Stats "App Usage" list to see a deep-dive view with weekly screen time, hourly usage pattern, nudge effectiveness trend, blocked/walked-away counts (today + all time), and block mode breakdown.

### Fixed
- **App names showing as package names in stats**: Usage Stats now shows human-readable app names (e.g. "Settings" instead of "com.android.settings") for all apps including system apps. Previously only launcher-category apps had proper names.

## [1.5.3] - 2026-05-20

### Fixed
- **Rules no longer deleted when toggled off**: Disabling a rule from Manage Apps previously deleted it permanently, losing all configuration. Now it disables the rule (preserving settings) so it can be re-enabled later. Disabled rules appear dimmed in Active Rules.
- **Removed stray APK from git repo**: Release APKs now only live in GitHub Releases, not committed to the repo.

## [1.5.2] - 2026-05-20

### Changed
- **Active Rules collapsed to one card per app**: Previously showed separate cards for each internal rule (whole-app, feature overrides, schedule) with individual enable/disable toggles. Now shows one card per app with icon, name, summary text (e.g. "Delay 15s · Reels: Hard Block"), and a single app-level toggle. Tapping navigates to the unified config screen.
- **Home screen "Active Rules" renamed to "Active Apps"**: Count now reflects distinct apps being blocked, not internal rule count.
- **Home screen shows Today + All Time stats**: Blocked and Walked Away counts now displayed in two sections ("Today" and "All Time") instead of just today's numbers. Resolves confusion where stats appeared to "reset" on app update -- they were always per-day.

### Fixed
- **Stale migration test**: `NudgeDatabaseMigrationTest` now covers all migrations through DB version 7.

## [1.5.1] - 2026-05-18

### Fixed
- **Screen time showing "0s"**: Switched from `queryUsageStats(INTERVAL_DAILY)` to event-based `queryEvents()` for both total and per-app screen time. The daily interval query returns stale pre-aggregated buckets on Android 12+ that often read zero. Event-based calculation (ACTIVITY_RESUMED/PAUSED pairs) gives accurate real-time data.
- **Screen time permission handling**: Home screen and stats page now show "--" with "Tap to enable" when Usage Access permission is missing (tappable to open Settings), and "< 1m" for sub-minute values instead of the confusing "0s".
- **Tap counter resets on app close/reopen**: Session counter now persists for 5 minutes after leaving an app. Previously, closing Discord and reopening it reset the tap count to 0, letting users game auto-kick. Counter only resets after being away > 5 minutes or after auto-kick cooldown expires.
- **Counter overlay showing "0" on app entry**: The floating counter no longer appears with a "0" count when first entering an app. It now only shows after the first interaction.
- **Time remaining overlay showing "0s left"**: Overlay now hides instead of displaying "0s left" when daily time runs out.

## [1.4.3] - 2026-05-17

### Changed
- **Refactored NudgeAccessibilityService** (583 -> 401 lines): Extracted `PassthroughManager` (@Singleton, 41 lines), `TimeRemainingHandler` (93 lines), and `InteractionHandler` (99 lines). Service is now a thin event router. Passthrough state moved from static companion fields to injectable singleton -- testable and no global mutable state. BlockOverlayActivity uses injected PassthroughManager via Hilt.

### Fixed
- **Daily limit enforcement during passthrough**: When "time remaining" shows 0s, the app now hard-blocks immediately by clearing passthrough and launching the block overlay.

## [1.4.2] - 2026-05-17

### Changed
- **Time remaining is now a separate corner overlay**: Moved from a text line inside the centered counter pill to its own standalone floating pill in the top-right corner. Shows independently of the interaction counter -- works even when the counter is disabled. 15sp bold text, pill-shaped dark background, color-coded (green/orange/red). Background opacity increases as time runs low.

## [1.4.1] - 2026-05-17

### Fixed
- **YouTube Shorts detected from home feed**: Tapping a Short from the YouTube home page now correctly triggers Shorts-specific rules. Previously only worked when navigating via the Shorts tab. Uses resource ID detection (`reel_recycler`, `reel_player_page_container`) as fallback when tab-based detection fails.
- **Time remaining overlay now shows after delay passthrough**: The floating time-remaining overlay was never visible because the passthrough early-return blocked the overlay code. Moved awareness overlay logic before passthrough check so counter and timer show even after delay completes.

## [1.4.0] - 2026-05-17

### Added
- **Unified App Config screen**: Replaces the per-rule editor with a single configuration page per app. All settings for an app live on one screen: master enable toggle, daily time limit, interaction counter, grayscale, block mode with delay duration, auto-kick, per-feature overrides (Reels/Explore/Shorts/Feed), and scheduled time-based overrides. No more confusing rule conflicts.
- **Per-feature override cards**: For Instagram, YouTube, and TikTok -- each detected feature (Reels, Explore, Shorts, Feed) gets its own card with mode selection (Inherit/Block/Delay/Breathing), delay duration, and auto-kick settings independent of the app-level defaults.
- **Scheduled override**: Apply a different block mode during specific time windows (e.g. hard block 6am-9am, delay otherwise). Supports day-of-week selection and independent feature overrides within the schedule.
- **"Remove All Rules" action**: One-tap removal of all rules for an app with confirmation dialog.
- **`deleteByPackageName` DAO method**: Bulk delete for clean-slate save in the unified config.

### Changed
- Navigation from Manage Apps and Active Rules now routes to the unified config screen instead of the per-rule editor.

## [1.3.4] - 2026-05-16

### Fixed
- **Time remaining now visible**: The floating time-remaining overlay now appears immediately when opening an app with `showTimeRemaining` enabled, instead of only after scroll/tap interactions. Previously the overlay was coupled to the interaction counter and never showed unless you scrolled reels or tapped.
- **App name + daily budget on nudge screens**: Delay, breathing, and hard-block overlay screens now show the human-readable app name (e.g. "Instagram") and color-coded daily time remaining ("42m left today") when a daily limit is configured. Color coding: primary (>50%), tertiary (25-50%), error (<25%).
- **Hard block shows "Daily limit reached"**: When a hard block triggers because the daily time budget is exhausted, the overlay now says "Daily limit reached" instead of the generic "App Blocked".

## [1.3.1] - 2026-05-16

### Fixed
- **Removed ripple flash** -- no more white shine when tapping buttons and cards.
- **Smoother app list scrolling** -- icon bitmap conversion now cached instead of recalculated every frame.
- **Counter overlay allocations** -- overlay background no longer creates new objects on every scroll tick during Reels/Shorts.
- **Onboarding buttons clipped** -- Next/Get Started buttons were hidden behind the navigation bar on gesture-nav devices.

### Improved
- Flow collection stops when app is backgrounded (lifecycle-aware).
- All UI state classes marked `@Immutable` so Compose can skip unchanged recompositions.
- Constant lists in rule editor memoized to reduce garbage collection pressure.
- Tag-triggered GitHub Actions release pipeline replaces local release script.

## [1.3.0] - 2026-05-16

### Added
- **Time remaining overlay**: Per-rule opt-in (`showTimeRemaining` toggle in rule editor). Displays remaining daily time as a color-coded overlay line below the interaction counter. Green (>50% remaining), orange (25-50%), red (<25%). Uses Android UsageStatsManager for actual foreground time. Requires a daily limit to be set on the rule.
- **Auto-kick cooldown**: Configurable 0-300 second cooldown after auto-kick (default 60s). Returning to the app during cooldown forces a DELAY overlay for the remaining cooldown time. Session counter preserved during cooldown -- user doesn't get a fresh slate. New `autoKickCooldownSeconds` field in rule editor with slider.
- **Rule name on block overlays**: All three overlay screens (Hard Block, Delay, Breathing) now show which rule triggered the block at the bottom of the screen. Auto-generated descriptive labels from rule properties (e.g. "Reels - Delay (5 min/day)", "Hard Block", "Breathing (scheduled)").
- **Instagram home feed detection**: InAppDetector now detects Instagram's home feed and treats scrolling there as reels-equivalent. Home feed scrolls count toward the interaction counter and auto-kick threshold.
- **Export/Import rules**: Export active blocking rules to JSON (share intent), import rules from JSON file picker. Handles groups, duplicate detection, version validation. Three-dot overflow menu in Active Rules screen. FileProvider for secure file sharing. 19 unit tests.
- **Enhanced usage visualizations**: Stats screen redesigned with four custom Compose Canvas charts: 7-day bar chart (screen time per day), blocked vs walked-away trend chart, hourly usage heatmap (24-cell color-coded row), and streak counter (consecutive days with nudge interactions). All lightweight custom Canvas -- no external charting library. 12 unit tests.
- **Dynamic version display**: Settings screen now shows `BuildConfig.VERSION_NAME` instead of hardcoded string.
- **Release build script**: `scripts/release.sh` for version bumping (patch/minor/major), building, and optional device install.
- 52 new unit tests across export/import validation, stats calculations, and existing features.

### Changed
- Room database version 5 -> 6. Migration adds `showTimeRemaining` (BOOLEAN, default 0) and `autoKickCooldownSeconds` (INTEGER, default 60) to `block_rules`.
- `CounterOverlayManager` now supports a fourth line (time remaining) below the daily total.
- `CounterCacheRefresher` carries `showTimeRemaining`, `dailyLimitMinutes`, `autoKickCooldownSeconds` per package.
- `InteractionTracker` now tracks per-package cooldown state (in-memory).
- `BlockDecision.Block` and `ActiveRule` carry `ruleName` for overlay display.
- `BlockEngine` threads rule names through all decision paths.
- `RuleEvaluator.buildRuleName()` constructs descriptive labels from rule properties.
- Accessibility service config: added `flagReportViewIds` for resource-ID-based tab detection.

### Known Issues
- Instagram home feed detection (resource-ID-based tab detection via `findAccessibilityNodeInfosByViewId`) does not reliably detect the active tab from the AccessibilityService API. Needs tree-walk approach. Text-based fallback also fails because `findAccessibilityNodeInfosByText` returns node copies that don't expose children's `selected` state. **Status: in progress.**

### Files Changed
- `data/db/entity/BlockRule.kt` -- 2 new fields
- `data/db/NudgeDatabase.kt` -- version bump + MIGRATION_5_6
- `data/repository/UsageRepository.kt` -- `getDailyForegroundTimeMs()` via UsageStatsManager
- `di/DatabaseModule.kt` -- register migration
- `di/RepositoryModule.kt` -- pass ApplicationContext
- `domain/model/ActiveRule.kt` -- `ruleName` field
- `domain/model/BlockDecision.kt` -- `ruleName` field
- `domain/engine/BlockEngine.kt` -- threads ruleName
- `domain/engine/RuleEvaluator.kt` -- `buildRuleName()`
- `service/CounterOverlayManager.kt` -- time remaining display
- `service/CounterCacheRefresher.kt` -- new cache fields
- `service/InteractionTracker.kt` -- cooldown tracking
- `service/InAppDetector.kt` -- home feed + resource-ID detection
- `service/NudgeAccessibilityService.kt` -- cooldown enforcement, time remaining updates
- `ui/overlay/BlockOverlayActivity.kt` -- EXTRA_RULE_NAME
- `ui/overlay/HardBlockContent.kt` -- ruleName param + display
- `ui/overlay/DelayContent.kt` -- ruleName param + display
- `ui/overlay/BreathingContent.kt` -- ruleName param + display
- `ui/screens/rules/RuleEditorViewModel.kt` -- new state fields
- `ui/screens/rules/RuleEditorScreen.kt` -- new toggles/sliders
- `res/xml/accessibility_service_config.xml` -- flagReportViewIds

## [1.1.4] - 2026-05-16
- Version bump for F-Droid metadata fix

## [1.1.3] - 2026-05-15
- Fix: clarify rule scope copy
- Fix: keep counter overlay stable during reels

## [1.1.2] - 2026-05-15
- Fix: clear counter overlay when leaving app

## [1.1.1] - 2026-05-15
- Initial accessibility counter overlay

## [1.1.0] - 2026-05-15
- Schedule-based rules, in-app feature blocking, grayscale mode, interaction counter, auto-kick

## [1.0.0] - 2026-05-15
- Initial release: delay-to-open, breathing exercises, hard block, daily time budgets

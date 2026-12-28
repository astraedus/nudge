<p align="center">
  <img src="store-listing/feature-graphic.png" alt="Nudge — Break the scroll. Take back your time." width="100%">
</p>

<p align="center">
  <a href="https://github.com/astraedus/nudge/releases/latest"><img src="https://img.shields.io/github/v/release/astraedus/nudge?style=flat-square&color=1b6b5a" alt="Release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/astraedus/nudge?style=flat-square&color=1b6b5a" alt="License: GPL-3.0"></a>
  <img src="https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Platform: Android 8.0+">
  <img src="https://img.shields.io/badge/internet-none-2e8b57?style=flat-square" alt="Zero Internet Permission">
</p>

<p align="center">
  <b>A privacy-first, open-source app blocker for Android.</b><br>
  Made by <a href="https://github.com/Antimatter543">@Antimatter543</a>. Always free.
</p>

---

<p align="center">
  <img src="store-listing/readme/01-dashboard.png" width="24%" alt="Dashboard: screen time, blocks and walk-aways">
  <img src="store-listing/readme/02-delay.png" width="24%" alt="Delay: a countdown before the app opens">
  <img src="store-listing/readme/03-breathing.png" width="24%" alt="Breathing exercise before the app opens">
  <img src="store-listing/readme/04-redirect.png" width="24%" alt="Block screen with better apps to go to instead">
</p>

<p align="center">

![Nudge Demo](https://github.com/user-attachments/assets/5eb45dd8-f2ee-4f99-9302-16fc8744ab80)

</p>

---
<p align="center">
  <b>Get it:</b>
  <a href="https://play.google.com/store/apps/details?id=dev.astraedus.nudge">Google Play</a> ·
  <a href="https://f-droid.org/packages/dev.astraedus.nudge/">F-Droid</a> ·
  <a href="https://github.com/astraedus/nudge/releases/latest">APK</a> ·
  <a href="https://chromewebstore.google.com/detail/denpijflplakglohdedgbominfahlklj">Chrome extension</a> ·
  <a href="https://raeduslabs.com/nudge/">Website</a>
</p>

<a href="https://www.saashub.com/nudge-adhd-app-blocker?utm_source=badge"><img src="https://cdn-b.saashub.com/img/badges/approved-color.png?v=1" alt="Nudge - ADHD App Blocker | Featured on SaaSHub" width="150"></a>

## Why
This app is the product of a disdain for subscription services for things that should be free, a disdain for all infinite scrolling short content and about 2 doses of ritalin built over a weekend.

There are two things I dislike:

1) Spending money on apps that should and could easily be free

2) Letting trillion dollar companies have unfettered access to my increasingly-fragmented attention so that I may become a better consumer for their products



So! I decided to build a free, open-source app-blocker over a weekend because why not?? It's hard to balance no-media (your friends??) vs allowing media (and thus, being assaulted by engineered mechanisms that exploit human psychology). 


App blockers ask for Accessibility Service permissions. It can see everything on your screen. **Everything.**

Most app blockers are closed-source. Some have been [acquired by data intelligence companies](https://sensortower.com/blog/actiondash-stayfree-acquisition-announcement). Their privacy policies are... Interesting. These apps can be good! But it's also trusting a closed project with root-level visibility into your digital life. I don't like that. I also **hate** spending money on apps that should be free.

In another realm, billions of dollars have been spent engineering the perfect attention trap. Every scroll, notification, and autoplay video is designed to fragment your focus and keep you consuming. Instagram Reels, YouTube Shorts, TikTok are all retention machines built on decades of behavioral psychology research. I personally use this app because it puts **intention** at the forefront of your mind. It doesn't necessarily block an app, but instead can ask you to wait 15 seconds before it opens. That's it. 
And that is enough to completely break subconscious behaviours by forcing your conscious self to acknowledge it. 

This is the perfect counteractment to my ADHD ass: Other app blockers, I would simply disable. This one? Disabling this means **I cannot wait 15 seconds to use a feature/app**. That hurts my ego. And so. I leave it there. And just say. Ah. I'll do something else.
Perfect.

Nudge is open source, requests zero internet permissions, and keeps all your data on your device. You can read every line of code. Always. On principle.

## Features

### Core blocking

- **Delay-to-open** -- Before opening a blocked app, you wait through a breathing exercise or countdown timer, then choose: Continue, or "I changed my mind" (a setting can open the app by itself instead). Not a hard lock -- a moment of friction that breaks the autopilot habit loop. This is the feature no other open-source blocker has.
- **Hold to open** -- The same wait as Delay, but the clock only runs while you keep a finger on the screen. Let go and it starts over.
- **Hard blocking** -- Completely block apps you don't want to access at all.
- **Mirror mode** -- Instead of a block screen, the wait shows you your own face through the front camera. Same wait times and exits as Delay. Preview only, never recorded or saved; without the camera it falls back to the normal countdown.
- **Camera on block screens** -- An optional switch in Settings puts your front camera behind every block screen, so you see yourself instead of a plain screen when you get kept out.
- **Daily time budgets** -- Allow 30 minutes of Instagram per day, then block. You choose the limit. A limit counts only the time on what it targets: a Reels limit counts Reels time and blocks only Reels, a website's limit counts time on that website.
- **Website blocking** -- Rules for sites in your browser, with the same block modes and daily limits, plus a bundled content filter with strict keyword matching that you can tune with your own allowed and blocked words.
- **App groups** -- Create a "Social Media" group, configure once, apply to all.
- **Redirect apps** -- Pick up to four apps you would rather be using (a to-do list, Wikipedia). They sit as bubbles on every block screen, one tap away.
- **Usage line** -- The countdown screens say how long you have used the app today ("You've used Instagram for 1h 12m today").
- **Override** -- Need a blocked app for something real? Pick the apps, say what it's for and for how long (up to 3 days), hold the button for 30 seconds (or choose a delay, breathing or no wait), and they open. Nudge reminds you why you're there, your rules come back by themselves when the time is up, and Receipts keeps what each session was for, your notes and an optional photo. Using it out of habit? Turn it off in Settings; turning it back on takes a code.
- **Daily two-minute pass** -- A once-a-day "Use for 2 minutes" button on a block screen, for the moment you really need the app. It never appears while Strict Mode is on.

### In-app feature blocking

Block addictive feeds without blocking the whole app:
- **YouTube Shorts** -- block the Shorts feed, keep everything else
- **Instagram Reels** -- block the Reels player wherever it opens (Reels tab, a reel from a DM or the feed, a profile, Explore), keep DMs and posts. Where Nudge can read Instagram's active tab, Explore rules work and the Reels tab is detected; the Home feed is not treated as Reels. On some newer devices and builds it can't, and only the full-screen Reels viewer is detected ([#18](https://github.com/astraedus/nudge/issues/18))
- **TikTok For You** -- block the algorithm, keep the app
- **Tab Vanish** -- while a Reels rule is hard-blocking, Nudge covers Instagram's Reels tab, so there is nothing to tap

Uses Accessibility Service to detect in-app navigation to these screens.

### Smart features

- **Schedule rules** -- Block apps on specific days and times (e.g. block social media 9-5 on weekdays), overnight across midnight, or for a set time after your first unlock of the day.
- **Nuke Mode** -- A separate list of apps that do not open at all while it is on: no delay, no daily pass. You turn it off by scanning a QR code or barcode you keep somewhere inconvenient. Save lists as named profiles, and lock the code away for a set time, up to 7 days. A typed emergency code always works.
- **Strict Mode** -- Anything that weakens your protection (turning Nudge off, deleting a rule, shortening a delay) needs a random unlock code first. Adding protection is never gated.
- **Phone nudge and usage reminders** -- Optional. A full-screen pause after a long stretch on your phone, and a gentle per-app notification after N minutes in one sitting.
- **Bounce check-in** -- Optional. If you hit a few blocks in a row and hop between apps, one notification asks if you want a break.
- **Home-screen widgets** -- Today at a glance, most-blocked apps this week, and a Protection switch that shows when blocking has stopped.
- **Interaction counter** -- Floating overlay showing reels/shorts scrolled per session. Escalating colors warn you as the count rises.
- **Auto-kick** -- Automatically sends you home after N scrolls. Configurable threshold with cooldown.
- **Grayscale mode** -- Force your screen to grayscale to make apps less appealing.
- **Motivational messages** -- Rotating messages on overlay screens to reinforce your intent.
- **"Walked Away" tracking** -- Every time you choose to leave instead of waiting, Nudge counts it.
- **Export/Import** -- Back up your rules, settings and history to a file on your phone, and share configurations.

### Dashboard

2x2 stats at a glance: **Screen Time**, **Active Apps**, **Blocked** (times blocked today), **Walked Away** (times you chose to leave). Weekly charts, hourly heatmaps, and streak tracking.

### Privacy

- **Zero internet permission** -- Declared in the manifest. Verifiable. Not a promise -- a guarantee.
- All data stored locally (Room DB + DataStore). Nothing leaves your device.
- No analytics, no telemetry, no crash reporting, no third-party SDKs.
- Open source under GPL-3.0. Read the [privacy policy](PRIVACY.md).

<p align="center">
  <img src="store-listing/readme/05-privacy.png" width="45%" alt="Privacy: no internet permission, no account, no analytics">
</p>

## Install

**Android:** Nudge is on the [Google Play Store](https://play.google.com/store/apps/details?id=dev.astraedus.nudge). No account, no sign-in, no internet permission.

**F-Droid:** Nudge is also on [F-Droid](https://f-droid.org/packages/dev.astraedus.nudge/), built by F-Droid from this source. A new release reaches F-Droid a few days after it lands here.

<a href="https://f-droid.org/packages/dev.astraedus.nudge/"><img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="80"></a>

**Chrome:** The [Nudge extension](https://chromewebstore.google.com/detail/denpijflplakglohdedgbominfahlklj) does the same job on desktop: it blocks websites and YouTube Shorts and sets daily limits. Its code is in [`extension/`](extension/).

### Download APK
Prefer installing outside Play? Download the latest APK from [**Releases**](https://github.com/astraedus/nudge/releases) and sideload it.

### Build from source
```bash
git clone https://github.com/astraedus/nudge.git
cd nudge
export ANDROID_HOME=$HOME/Android/Sdk  # or your SDK path
./gradlew assembleDebug
# APK at app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Requires: JDK 17+ and the Android SDK with platform 36.

## How the blocking works

```
AccessibilityService detects foreground app change
  -> BlockEngine evaluates rules for that app
  -> If in-app rules exist: InAppDetector inspects navigation state
     (checks resource IDs to identify Shorts/Reels; Instagram Reels is recognised
     by the reel player's own container, not by which bottom tab is selected)
  -> Decision: ALLOW | HARD_BLOCK | DELAY | BREATHING
  -> If blocked: full-screen overlay appears
  -> User can wait through the timer, or go back home
  -> After the wait, on "Continue": passthrough until user leaves the app
```

The delay/breathing modes are the core idea. They don't lock you out -- they insert a moment of intentional friction. Research shows this small pause is enough to break the automatic habit loop that drives most mindless phone usage.

## Permissions

Nudge requires three permissions. Here's exactly what each does and why:

| Permission | Why | What it sees |
|-----------|-----|-------------|
| **Accessibility Service** | Detects foreground app + in-app navigation (Shorts, Reels) | Package name of the foreground app, plus UI element IDs and selection state for in-app feature detection. Does **not** read arbitrary text, keystrokes, or notification content. See [privacy policy](PRIVACY.md) for details. |
| **Display Over Other Apps** | Shows the block/delay overlay on top of blocked apps | Nothing. It's a display permission. |
| **Usage Stats** | Tracks your daily screen time per app for time budgets | App usage durations. Stored locally in a Room database on your device. |

No internet permission. No contacts. No location. No storage. The camera is used only for things you turn on or tap: scanning a Nuke code, Mirror mode and the block-screen camera (live preview only, nothing recorded or saved), and a photo when a timed session ends, which stays in Nudge's private storage until you delete it.

**Banking and UPI apps.** Some banking and payment apps refuse to open while any accessibility service is turned on, whichever app it belongs to. If one of yours does, turn Nudge off in Android Settings → Accessibility before you pay, then turn it back on. Blocking stops while it is off.

## Tech stack

- Kotlin + Jetpack Compose + Material 3
- Hilt (dependency injection), Room (local database), DataStore (preferences)
- Coroutines + Flow for reactive data
- Clean Architecture: `domain/` has zero Android imports -- fully unit-testable on JVM
- Min SDK 26 (Android 8.0), Target SDK 36

## Running tests

```bash
./gradlew test                    # Unit tests (JVM, no device needed)
./gradlew connectedAndroidTest    # Instrumented tests (needs connected device)
```

## Roadmap

- [x] App blocking (hard block, delay, hold, breathing, mirror)
- [x] Per-app daily time budgets & app groups
- [x] In-app blocking (Reels, Shorts, TikTok For You)
- [ ] Reliable Instagram Home feed / Explore detection on every device (tab state is unreadable on some newer devices and builds, [#18](https://github.com/astraedus/nudge/issues/18))
- [x] Schedule-based rules (day-of-week + time-of-day)
- [x] Interaction counter & auto-kick
- [x] Usage stats dashboard with charts
- [x] Export/import rules
- [x] Grayscale mode
- [x] QR code unlock (physical friction): Nuke Mode
- [ ] NFC tag unlock
- [x] Widget support

## Contributing

Issues and PRs welcome. If Instagram or YouTube changes their UI and breaks in-app detection rules, that's especially useful to report.

### Translations

Nudge is in English, German, French, Spanish, Brazilian Portuguese, Russian and Ukrainian. We wrote the first versions ourselves, so a native speaker will find things to fix.

You can correct a translation or add a new language on [Hosted Weblate](https://hosted.weblate.org/engage/nudge/), in the browser, without touching code. Weblate sends the changes here as a pull request.

<a href="https://hosted.weblate.org/engage/nudge/"><img src="https://hosted.weblate.org/widget/nudge/android/multi-auto.svg" alt="Translation status"></a>

## Support

Nudge is free and stays free. If it helps you, you can leave a tip on [Ko-fi](https://ko-fi.com/antiraedus). It is optional and unlocks nothing.

## License

[GPL-3.0](LICENSE). The code stays open. Fork it, improve it, share it.

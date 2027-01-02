# Nudge — Open-Source Android App Blocker

Privacy-first app blocker with delay-to-open (breathing exercises before opening distracting apps), per-app daily time budgets, app groups, schedule-based rules (days and times, or a first-unlock + N minutes window), "all apps except a few" rules (everything but the apps and groups you allow, never your essentials), in-app feature blocking (YouTube Shorts, Instagram Reels, TikTok), Tab Vanish (covering Instagram's Reels tab outright while it is blocked), grayscale mode, Nuke Mode (a second, separate list of apps that simply do not open while Nuke is on: toggled by scanning a QR/barcode key the user keeps somewhere inconvenient, with a typed 64-character emergency exit and no daily pass; the list can be saved as named profiles to switch between while Nuke is off, and an optional timer keeps the key from ending it for a preset 15 minutes to 2 hours, or a custom length up to 7 days, of phone time, the emergency code always excepted), and redirect apps (up to four user-chosen better apps, offered as bubbles on every block screen, that a tap walks you away into). Zero internet permission. All data local.

## Features go through Anti; bug fixes do not (Anti, 2026-11-13)

- **Bug fixes** (ours, or a community PR/issue): judge it, fix it, merge, release. No ask needed.
- **Anything feature-like** (a new feature, setting, screen or option, a deliberate behaviour change, a feature-request issue, a community PR or spec that adds one, or our own idea): **never build or merge it without Anti's yes.** Send him a Telegram the same session (`~/bin/astra-telegram-send.py`): "Potential feature request for Nudge", one line on what it adds, and the PR/issue links. Log it in `~/ops/WAITING.md` and leave it open.
- Reviewing, running CI and telling the contributor the owner is deciding are fine. Unsure whether it is a bug or a feature: treat it as a feature.

- GitHub: https://github.com/astraedus/nudge
- F-Droid MR: https://gitlab.com/fdroid/fdroiddata/-/merge_requests/38398
- Current version and full release history: see `CHANGELOG.md`

### Issue closure on merge

For every PR to main, including CLI and agent PRs, put `Closes #123` in the **PR body** for each
issue the change completes. Repeat the keyword for each issue. For partial work or a required
reporter confirmation, use `Refs #123 - what remains` instead. Write `No issue` for unrelated work.
For a stack, put closing links on the final PR into main.

Before merging, compare GitHub’s linked closing issues with the work completed. Correct missing
or unintended links and check the issue states after merge. Avoid closing keywords in commits
for issues that should stay open. Closure means the change reached main. Verify distribution
separately before telling anyone which release contains it.

## Build

```bash
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew assembleDebug                    # Build debug APK
./gradlew assembleRelease                  # Build release APK (needs keystore.properties)
./gradlew test                             # Unit tests (JVM)
./gradlew lintDebug                        # Android Lint -- CI gate, see below
./gradlew connectedAndroidTest             # Instrumented tests (needs device)
adb install -r app/build/outputs/apk/debug/app-debug.apk  # Install on device
```

**`lintDebug` is a CI gate (v1.17.0) and the ONLY check that can see an API-level mistake.** `minSdk = 26`, so a call to an API 28/29 method compiles, passes every JVM test, works on the bench Pixel 3 (API 31) and throws `NoSuchMethodError` on a real Android 8/9 phone. Any `android.*` API above 26 goes behind a `Build.VERSION.SDK_INT` check, and behind ONE shared helper if it has two callers (`util/UsageAccess.kt` is the worked example). Never add a `lint-baseline.xml` for errors. Why, and what shipped before the gate existed: `docs/TESTING.md`.

Test device: Pixel 3 on ADB at `192.168.1.68:5555` (Android 12, API 31).

**Gradle version: stay on 8.x.** Do NOT upgrade to Gradle 9.x -- it removed `JvmVendorSpec.IBM_SEMERU` which the React Native / Android Gradle plugins still reference. Gradle 8.13 is the latest compatible version, and we are on it (AGP 8.13.2, compile/target SDK 36).

## Releasing

Two paths: fast (tag + `gh release create` with the local release APK) or CI-only (tag and push; Actions builds APK + AAB and releases). The Play AAB upload is local (`gplay`), never in CI, because the repo is public. Release builds are signed with the `nudge-release.keystore` upload key, R8 is ON with `-dontobfuscate` on purpose, and always use `assembleRelease` for distribution.

Full procedure, CI notes, Play upload script and signing details: `docs/releasing.md` (read before cutting a release).

## Architecture

Clean Architecture in a single module with package boundaries:

```
com.astraedus.nudge/
├── data/           # Room DB, DAOs, repositories, DataStore preferences
├── domain/         # Pure Kotlin models, BlockEngine, use cases (NO Android deps)
├── service/        # AccessibilityService, ForegroundService, GrayscaleManager
├── ui/             # Jetpack Compose screens, navigation, overlay, theme
└── di/             # Hilt modules
```

**Dependency direction**: `ui` -> `domain` <- `data`, `service` -> `domain`. Domain has no Android imports. Enforced by `LayerDependencyTest`, a ratchet: today's exceptions are listed in it by file, and the list may only shrink.

### Core flow

```
AccessibilityService: TYPE_WINDOW_STATE_CHANGED
  (or a state-verified TYPE_WINDOW_CONTENT_CHANGED — see "Content-change app-switch fallback"
   in docs/architecture/foreground-detection.md)
  -> BlockEngine.evaluate(packageName, time, usage)
  -> BlockDecision: ALLOW | HARD_BLOCK | DELAY | HOLD | BREATHING | MIRROR
  -> Launch BlockOverlayActivity if not ALLOW
```

## Stack

- Kotlin, Jetpack Compose, Material 3
- Hilt (DI), Room (DB), DataStore (preferences)
- Coroutines + Flow
- Min SDK 26, Target SDK 36, Compile SDK 36

## Key conventions

- Domain layer is pure Kotlin — no `android.*` imports. Fully unit-testable on JVM.
- Single Activity architecture (MainActivity) + Compose Navigation.
- BlockOverlayActivity is a separate activity with `singleInstance` launch mode, `excludeFromRecents`, empty `taskAffinity`.
- AccessibilityService handles foreground app detection AND every enforcement decision, so if it stops, blocking stops completely. `NudgeMonitorService` holds process priority and the ongoing notification, and re-evaluates `ServiceHealth` so that notification stops claiming Nudge is active when it is not — **posting only when its copy changes** (an unconditional re-post is #63, 267 wakelocks a night); it reads no rules, evaluates nothing, and must NEVER start an Activity (pinned by `MonitorServiceContractTest`, because "a service put its UI over another app" is a bug report this repo has already received once). Both that poll and `ProtectionWatchdogWorker` reach one shared `ProtectionCheck`, which owns the single alert that tells the user blocking has stopped. See `docs/architecture/service-lifecycle-and-watchdog.md`.
- All entities use Room `@Entity` annotations. DAOs return `Flow<>` for reactive queries.
- ViewModels use `@HiltViewModel` and inject use cases/repositories.
- No internet permission. No analytics. No telemetry. `allowBackup="false"` + `res/xml/data_extraction_rules.xml` / `backup_rules.xml` excluding every domain on both transports: Auto Backup would otherwise upload the database to Google Drive, and running a backup force-kills the process. Export/import is the only backup path.

## Guide, tour and "What's new" (1.35.0)

Explanation only: none of it reads or writes a rule or a setting other than its own seen-stamp.

- `ui/guide/GuideContent.kt` says which words make up the tour (5 pages) and the guide (Settings → How Nudge works, topics that open in a sheet); the words themselves are the `tour_*` and `guide_*` strings in `res/values/strings.xml`. **Change how a rule behaves or rename a control, and the matching topic changes in the same PR**; `GuideContentTest` scans the screens for each label the guide quotes.
- The first-run tour is a second stage INSIDE the Onboarding destination (`OnboardingScreen` → `TourScreen`), and setup is marked complete only when the tour ends or is skipped. Do not push a screen at the moment setup completes: `startDestination` flips and NavHost rebuilds the back stack. `NudgeNavGraph`'s `afterOnboardingRoute` waits for the flip (same pattern as the widget deep link).
- The setup walks (`scripts/emulator-smoke.sh`, `.maestro/nudge-setup.yaml`) wait for the tour's first title and tap "Skip".
- `ui/whatsnew/WhatsNew.kt`: one `ReleaseNote` per release that adds something (see `docs/releasing.md`). Shown once on Home via `NudgePreferences.whatsNewSeenAfterSetup` (null until setup is done, so a new install never sees it; setup stamps the running build). Tour pictures clear their semantics so no script or screen reader finds their mock text.

## Usage history (1.39.0)

Usage Stats → History (`ui/screens/stats/UsageHistory*.kt`, route `usage_history`): screen time, block screens and walk-aways over 30 days (30 daily bars), 6 months (26 seven-day bars ending today) or a year (12 calendar months).

- **Storage.** Android keeps about a week of usage events, so Nudge writes each finished day down: table `daily_app_usage` (dayStart, packageName, ms), DB 18->19. Rows are written once (`INSERT OR IGNORE`) and never updated or pruned.
- **What gets written** is decided by `domain/usage/UsageArchivePlan` (pure): finished days only, only days newer than the newest stored day, and when the window does not join onto stored history (first run, or a gap over a week) the oldest day with usage is dropped because the platform may have cut it mid-day.
- **When.** `UsageHistoryRepository.archiveFinishedDays()` runs from `ProtectionWatchdogWorker` (wrapped in `runCatching`, it can never fail the watchdog) and when History opens. It is one `MAX` query unless yesterday is missing. Never on the accessibility path.
- **One source.** The platform read is `ScreenTimeProvider.getWeeklyUsage`, the same series the week chart draws. History = stored rows with the live week laid over them (live wins, an empty live day never erases a stored one).
- **Counts** use `InsightsCalculator.classify` and `attempts = max(shown, walkAways)` per bar, like the insight pages and the recap.
- Block history reaches back to install; screen time only to the update. `UsageHistory.screenIsPartial` drives the "Screen time is saved from <date>" line.
- **Not in the backup file yet** (see `docs/architecture/export-import.md`).
- `HistoryBarChart` holds no selection state; one selected bar in the view model drives both charts.
- Tests: `UsageArchivePlanTest`, `UsageHistoryRepositoryTest`, `UsageHistoryCalculatorTest`, the 18->19 case in `NudgeDatabaseMigrationTest`, three `ScreenGalleryTest` goldens.

## Year recap and Send feedback (1.37.0)

Both are read-only extras: neither writes a rule, a setting or a row.

- `ui/screens/recap/`: `RecapCalculator` (pure; rows classified by `InsightsCalculator.classify`, so a number cannot disagree with Willpower), `RecapPages` (which cards a person gets and which sentence goes on each; the sentences are the `recap_*` strings in `res/values/strings.xml`), `RecapScreen` (Compose animation + `Canvas` only: **no animation library and no image assets, keep it that way**, the APK must not grow), `RecapShare` (1080 x 1350 bitmap drawn with `android.graphics`, shared through the existing FileProvider), `RecapBanner` + `RecapSeason` (Home shows the banner 1 Dec to 15 Jan, by date, with no preference key; Usage Stats shows it all year).
- The window is the calendar year in the phone's zone; opened in January it is the year that just ended. Under 20 block screens the recap is the short "not enough yet" version with no share.
- No screen-time or "time saved" figure: daily screen-time totals are only saved from 1.39.0 (`daily_app_usage`), so no full year exists yet, and an estimate would be an invented number. A screen-time card becomes possible for the 2027 recap.
- `ui/feedback/`: `Feedback` builds a `mailto:` and a GitHub new-issue link; `FeedbackSheet` hands one to the mail app or browser. Nudge still has no internet permission. Entry points: Settings → About → Send feedback, and the recap's last card.
- Look at the cards without a device: `./gradlew :app:recordPaparazziDebug --tests '*ReadmeShots*' --max-workers=2` writes `app/build/readme-shots/recap*.png`.

## Adding or changing a string

The app ships in English (`res/values/`), German, French, Spanish, Brazilian Portuguese, Russian and Ukrainian (`res/values-{de,fr,es,pt-rBR,ru,uk}/`). Community translation is planned on Weblate.

- **Every word a person reads comes from `res/values/strings.xml`**: screens, dialogs, overlays, notifications and channel names, widgets, toasts, content descriptions. One `strings.xml` per language, no `<string-array>` (Weblate cannot edit it: name each string and build the list in Kotlin), a descriptive key, and an XML comment wherever the English alone is ambiguous (a one-word button, any `%1$s`).
- **Pure code never resolves text.** Domain, view models and copy builders return a `domain/text/UiText` (`text(R.string.x, arg)`, `plural(R.plurals.x, n)`, `raw(userText)`); a composable calls `asString()`, a service or notifier `resolve(context)` (`ui/text/UiTextResolver.kt`). Tests assert the structure, or the real English through `testing/EnglishStrings` (no Robolectric).
- **Whole sentences with positional args** (`%1$s`, `%2$d`), never concatenated fragments: word order differs per language. A count that changes the words is a `<plurals>` (Russian and Ukrainian need one/few/many/other, French/Spanish/Portuguese one/many/other).
- **Add or change a string = add or change all six translations in the same PR.** Lint's `MissingTranslation` is only a warning (a gap shows English), but `i18n/StringResourcesTest` fails on a translation with different placeholders, missing plural forms, or a key the English no longer has. Fast local check without Gradle: `python3 tools/i18n/check_strings.py` (and `tools/i18n/find_hardcoded_copy.py` lists literals that look like copy).
- **Never translated:** log messages, DataStore/Room keys, package names, intent actions, URLs, test tags; anything the accessibility pipeline matches in other apps' UI (Instagram's "Following", tab ids, Settings' "Force stop", everything under `domain/surfaces` and the a11y capture fixtures); `app_name` (the service finds its own row in Settings by that label); the feedback email subject `Nudge feedback` and the diagnostic footer (an inbox filter matches them). "Nudge" stays "Nudge" in every language.
- Store listing translations: `fastlane/metadata/android/{de-DE,fr-FR,es-ES,pt-BR,ru-RU,uk}/` (title ≤ 30, short ≤ 80, full ≤ 4000; `StringResourcesTest` checks the limits). Release notes stay en-US only.
- Per-app language (Android 13+ Settings → Apps → Nudge → Language) comes from `generateLocaleConfig` + `res/resources.properties`; there is no in-app language picker.
- **In-progress languages (Weblate):** only the languages in `shippedLanguages` (`app/build.gradle.kts`, applied as `androidResources.localeFilters`) are built into the app. Any other `values-<lang>/` is a translation in progress: merge Weblate's PRs for it freely (the test still checks its keys and placeholders); it reaches no phone until it is added to `shippedLanguages` + `StringResourcesTest.requiredQuantities`/`listingFolder` + a store listing + `check_strings.py`.

## Block modes

A finished wait asks and opens on Continue only ("Ask before opening", on by default).

- `HARD_BLOCK` — cannot open the app at all
- `DELAY` — configurable countdown (5/15/30/60s) before app opens
- `HOLD` — the same duration, but the clock only runs while a finger is held on the screen; letting go puts it back to zero ([#35](https://github.com/astraedus/nudge/issues/35))
- `BREATHING` — guided breathing exercise before app opens (the signature feature)
- `MIRROR` — the DELAY countdown over your front-camera preview (`Preview` use case only, never stored); any camera problem falls back to the DELAY body for the same wait, never a bypass. See "MIRROR" in `docs/architecture/block-overlay-lifecycle.md`

**Camera on block screens** (opt-in Settings switch, default off, `cameraOnBlockScreens`): not a mode but a background. `CameraBackdrop` wraps the overlay's `when (mode)` and draws `FrontCameraPreview` under a scrim behind every body except MIRROR; bodies colour their Surface with `overlaySurfaceColor()`. Only the picture changes, never behaviour, and any camera problem is the plain screen. Branch map, contrast rule and lifecycle: "Camera on block screens" in `docs/architecture/block-overlay-lifecycle.md`.

## Database

Room DB version 20. Migrations: 19->20 (`trust_sessions`, `trust_notes`, timed sessions #261), 18->19 (`daily_app_usage`, long-range screen time); 1->2 (schedule/inapp/grayscale), 2->3 (userChangedMind), 3->4 (showCounter), 4->5 (autoKickAfter), 5->6 (showTimeRemaining, autoKickCooldownSeconds), 6->7 (webDomains), 7->8 (autoKickAfterMinutes), **8->9 (DROPS the dead `usage_events.durationMs` column, issue #22)**, 9->10 (`BlockRule.webBlockMode`, issue [#21](https://github.com/astraedus/nudge/issues/21); also repairs the rows that bug created), 10->11 (`BlockRule.tabVanish` / `followingSteer`, the Tab Vanish cover and the Instagram Following steer — see `docs/architecture/rules-and-features.md`), 11->12 (`BlockRule.remindAfterMinutes`, the usage reminder, issue [#77](https://github.com/astraedus/nudge/issues/77)), 12->13 (`BlockRule.keepPassOnShortTrips`, keep the pass on short trips, issue [#110](https://github.com/astraedus/nudge/issues/110); see `docs/architecture/accessibility-event-pipeline.md`), 13->14 (`BlockRule.allApps` / `exceptPackages` / `exceptGroupIds`, the "All apps except a few" rule target; see `docs/architecture/rules-and-features.md`), 14->15 (`app_groups.categories` + `app_group_members.excluded`, category groups and "Removed by you"; see "Category groups" in `docs/architecture/rules-and-features.md`), 15->16 (`BlockRule.firstUnlockMinutes` / `armedAt`, the "first unlock + N minutes" schedule; see "First unlock" in `docs/architecture/rules-and-features.md`), 16->17 (`surface_usage`, per-day time on in-app features and websites for daily limits that count only those, issue [#190](https://github.com/astraedus/nudge/issues/190); not in backups; see "Daily limits count only what they target" in `docs/architecture/counter-overlay-and-autokick.md`), 17->18 (`BlockRule.extraScheduleWindows`, windows 2-4 of a group or All apps rule's days and times, issue [#187](https://github.com/astraedus/nudge/issues/187); see "Several days-and-times windows" in `docs/architecture/rules-and-features.md`).

`NudgeDatabaseMigrationTest` is a **JVM** test (a `SupportSQLiteDatabase` `Proxy` records the `execSQL` calls), not an instrumented one — so migrations are gated by `./gradlew test` with no device. It also asserts every version gap from 1 to the current version has a registered migration, which is what catches "bumped the version, forgot `DatabaseModule.addMigrations`".

8->9 is the only migration that is not an `ALTER TABLE … ADD COLUMN`; the create/copy/drop/rename recreate, and the two constraints on anyone touching it, are in `docs/architecture/export-import.md`.

## Subsystem deep-dives (read BEFORE touching that area)

Each doc is the full, unabridged history of that subsystem: why it is shaped the way it is, which bugs
produced which invariant, and what the tests are pinning. They are NOT loaded automatically; open the
one that matches what you are about to edit. Nothing here is optional reading if you are changing that code.

| Doc | Scope | Read before |
|---|---|---|
| `docs/architecture/rules-and-features.md` | Schedules, in-app feature blocking (Shorts/Reels/TikTok), grayscale, editable overlay messages, rule editor | editing rule models, `InAppDetector`, `NudgeMessages`, the rule editor, Settings |
| `docs/architecture/counter-overlay-and-autokick.md` | Interaction counter, time-remaining overlay, both auto-kick triggers, cooldown, duration inputs, the usage reminder (#77) | editing `service/` overlay code, `InteractionTracker`, `CounterCacheRefresher`, `AutoKick*`, `UseReminder*`, `DurationInput` |
| `docs/architecture/accessibility-event-pipeline.md` | The event pipeline end to end: the pure `AccessibilityEventRecord`, the one `EventClassifier`, the `SittingTracker` that owns "has the user left", the `InteractionCounter` that owns "what did they do", and the device-capture workflow that turns a bug report into a failing test | touching `onAccessibilityEvent`, `EventClassifier`, `SittingTracker`, `InteractionCounter`, `InteractionHandler`, `PassthroughManager`, or investigating ANY report about spurious re-blocks or a wrong counter |
| `docs/architecture/foreground-detection.md` | What "the user is in app P" means: transient windows, the Home/launcher path, the content-change fallback, picture-in-picture, passthrough clearing. **The history and the reasons; the model itself now lives in `accessibility-event-pipeline.md`** | touching the event dispatch in `NudgeAccessibilityService`, `PassthroughManager`, or adding ANY early return to the hot path |
| `docs/architecture/block-overlay-lifecycle.md` | Overlay lifecycle invariant (#8), the walk-away path, the redirect-app bubble + picker, the daily 2-minute pass, the HOLD mode (#35), and how a block mode is added without leaving a silent gap | editing `ui/overlay/`, `ui/redirect/`, `RedirectAppPolicy`, `RecordWalkAwayUseCase`, `HoldProgress`/`HoldTarget`, `EmergencyPass*`, or adding a `BlockMode` |
| `docs/architecture/bounce-check-in.md` | The opt-in "Bro. wtf." notification: what a wall is, the 5-min sliding streak, the 2-walls + 4-apps and 3-sites rules, the shared 30-min cooldown, the three feed sites and why only there, zero-cost-when-off, the notification channel and the Settings row | editing `domain/bounce/`, `service/BounceCheckIn*`, any `bounceCheckIn` line in `NudgeAccessibilityService`, `AutoKickExecutor.onKicked`, or the Settings "Check-ins" row |
| `docs/architecture/phone-nudge.md` | The whole-phone pause (#123): the unlock-to-screen-off session, the 2-min grace, all screen-on time counted, the 20-min threshold and 5/10/20/30 escalation, the Handler (not an alarm), the pause screen, and why it is not a block | editing `domain/nudge/`, any `phoneNudge` line in `NudgeAccessibilityService`, `PhoneNudgeActivity`, or the Settings row |
| `docs/architecture/service-lifecycle-and-watchdog.md` | What keeps enforcement alive and what notices when it dies: FGS start paths, the `MY_PACKAGE_REPLACED` receiver, the WorkManager watchdog + protection alert, live permission state | editing `NudgeMonitorService`, `BootReceiver`, `ProtectionWatchdogWorker`, `ProtectionStatus`, `NudgeApp`, `MainActivity`, or the Settings permission rows |
| `docs/architecture/strict-mode.md` | Commitment lock, OS escape-route guard, global master toggle gating | editing `domain/lock/`, `ui/lock/`, or any gate in `onAccessibilityEvent` |
| `docs/architecture/web-domain-blocking.md` | Per-rule website blocking, multi-browser URL-bar reads, independent `webBlockMode` (#21) | editing `WebDomainMatcher`, `WebDomainDetector`, `WebBlockMode`, or the browser paths |
| `docs/architecture/content-filter.md` | Bundled blocklist + keyword layer, the curation policy, the 274k-blob incident | touching `content_filter_domains.txt`, `ContentFilterRepository`, `ContentFilterMatcher`, or the keyword lists |
| `docs/architecture/export-import.md` | Backup format (rules/groups/history/settings), per-entry failure policy, the import Strict-Mode gate, the save/share/import entry points, the DB 8→9 recreate | editing `data/export/`, `ui/backup/`, `ExportRulesUseCase`, `ImportRulesUseCase`, `applyImportedSettings`, `MIGRATION_8_9`, or adding a screen that offers backup |
| `docs/architecture/stats-and-charts.md` | Dashboard tiles + mini charts, stats screen, day selection, the one screen-time source, insight pages, and the discoverability rules that keep a tappable tile legible | editing `ui/screens/stats/`, `ui/screens/home/`, `HomeChartsBuilder`, `InsightsCalculator`, `ScreenTimeProvider`, chart geometry, or any dashboard tile |
| `docs/architecture/widgets.md` | Home-screen widgets (Jetpack Glance): the three widgets, the one-shot read model, update triggers off the accessibility hot path, deep links, and why the Protection widget can never weaken Strict Mode | editing `ui/widget/`, `MainActivity`'s deep-link handling, `NudgeNavGraph`'s signature, or the widget receivers in `AndroidManifest.xml` |
| `docs/architecture/qr.md` | Reusable QR/barcode component: the pinned `ScanQrContract` / `QrCodeGenerator` / `QrShare` API, CameraX + zxing core (FOSS) choice, the rotation fallback, 1D double-read confirmation, camera permission flow, and the merged-manifest permission allowlist gate | editing `ui/qr/`, adding a camera/scan feature, adding a dependency, or touching `<uses-permission>` |
| `docs/architecture/rule-snapshot.md` | Where block evaluation reads its rules from: the in-memory `RuleSnapshotSource`, the fail-closed cold start (a direct read, never an empty snapshot), freshness on edit, and the `PackageFacts` port (category + launchable per package) | editing `RuleSnapshot*`, the rule reads in `EvaluateBlockUseCase`, `AppGroupDao` Flow queries, `PackageFacts` / `AndroidPackageFacts`, or `di/EngineModule.kt` |
| `docs/architecture/trust-sessions.md` | Timed sessions, "Override" on screen ("Trust me, bro" until 1.42.0), and Receipts (#261): the rules Anti approved, who owns what, the clock invariant, the photo | editing `domain/trust/`, `ui/trust/`, `TrustSession*`, or any `trust` line in `NudgeAccessibilityService`, or the Override switch in Settings |
| `docs/architecture/nuke-mode.md` | Nuke Mode: the separate list, the hash-only key, the engine's top step, every hot-path site it touches, why it has no daily pass, the weakening gates (list, key, master toggle, widget, import), the safety floor (the one essentials list), the escape-route guard reuse, and the honest limits of the threat model | editing `domain/nuke/`, `ui/nuke/`, `ui/screens/nuke/`, `EssentialApps`, `NukeBlockContent`, any Nuke line in `NudgeAccessibilityService`, or any gate on the master toggle |
| `docs/TESTING.md` | Testing philosophy, principles, coverage targets | deciding what a change owes in tests |
| `docs/testing-strategy.md` | WHICH LAYER a test goes at: the six layers, the bug class each catches, the fixture-honesty and capture-first rules, what not to do, and why Robolectric/emulator are deferred | fixing ANY bug, or deciding where a new test belongs |
| `docs/releasing.md` | Release paths (fast/CI), tag workflow, Play AAB upload script, Release Signing, R8 `-dontobfuscate` | cutting a release, or touching signing/R8/CI release workflow |
| `docs/play-store.md` | Play a11y prominent-disclosure policy, store listing assets | touching onboarding, the Settings permission flow, or the listing |
| `docs/BACKLOG.md` | Known issues, in-progress work, future ideas | picking up work, or after finding a new defect |
| `tasks/lessons.md` | Mistakes already made in THIS repo | starting any non-trivial change |

## Testing (never regress)

**Every new feature MUST ship with tests, and CI (`ci.yml`, the full `testDebugUnitTest` + lint) must be green before merge.** Locally run only the scoped tests for what you touched (`./gradlew :app:testDebugUnitTest --tests '<pattern>' --max-workers=2`; keep the `:app:`, because an unqualified task also runs `:qa-driver:testDebugUnitTest`, which matches nothing and fails "No tests found for given includes"); the full suite runs on CI, never on the laptop. If tests fail,
the feature isn't done. When fixing a bug, write the test that reproduces it FIRST. Regression = blocker.
The domain layer is pure Kotlin with no Android deps, so it is fast to JVM-test and carries the highest bar.

- `app/src/test/`, JVM unit tests (domain, data, use cases)
- `app/src/androidTest/`, instrumented tests (Room migrations, accessibility service behavior)

Full principles + coverage targets: `docs/TESTING.md`.

### Which LAYER the test goes at — read `docs/testing-strategy.md` before fixing any bug

Only 3 of the last 18 defects were reachable by a pure JVM unit test, and 75% of the suite is pure
JVM unit tests: #36 shipped under 49 green tests aimed at the gate next door. The strategy doc has
the six layers (L1 pure unit · L2 recorded-event replay · L3 pure lifecycle decision · L4 data/asset
gates · L5 lint · L6 bench device), a symptom-to-layer routing table, and why Robolectric and an
emulator suite are deliberately deferred. Four **musts** for any agent working here:

- **(a) Name the layer** in every bug-fix PR body: *"Layer L1–L6: the test at that layer, or why that layer is not worth building for this bug."* Never answer an ordering bug with another source-grep contract test.
- **(b) Fixture honesty:** never hand-type a value production reads from `BuildConfig`, the manifest, `build.gradle.kts`, a production `const` or an enum — derive it. (`applicationId` is `dev.astraedus.nudge`, `namespace` is `com.astraedus.nudge`; retyping the wrong one left #33 dead in production for months.)
- **(c) Capture before theorising:** any accessibility-service issue gets a committed `scripts/a11y-capture.sh` capture with its `# EXPECTED (test oracle):` header **before** the fix is designed.
- **(d) Reversed-order counterfactual:** a fix that closes a race by ordering asserts in the same PR that the reversed order still fails.

Per layer: **`./gradlew test` runs L1–L4** — every layer we fund is JVM, no device and no emulator;
`./gradlew lintDebug` is L5; L6 is `device-tester` on the bench Pixel. A sibling lane owns the pure
lifecycle class (branch `test/overlay-lifecycle-pure`) — read it before adding lifecycle tests.

## Post-feature checklist

After any feature addition or significant change:
1. Write tests covering the new behavior (unit + integration as appropriate)
2. Run the scoped tests locally; open the PR and let `ci.yml` run ALL tests (plus `screenshots.yml`). Merge only on green
3. After merge, main's Release workflow refreshes the `main-latest` APK (release-signed); the gate installs it with `APK=main`, never a local debug build (the bench carries the release key)
4. How we test and why, across repos: `~/.claude/context/testing-playbook.md`; this repo's layers: `docs/TESTING.md`
5. **QA on device** — run `scripts/device-qa.sh all` (scripted gate, `scripts/device-qa.sh list` names the cases; PASS/FAIL table, nonzero exit; screenshots to `~/Pictures/screenshots/nudge/qa-<ts>/`). **`all` outlasts a 10-minute tool call**, so an agent without a background shell runs the same cases as six bounded chunks, in this order: `scripts/device-qa.sh group1 && APK=installed scripts/device-qa.sh group2 && APK=installed scripts/device-qa.sh group3 && APK=installed scripts/device-qa.sh group4 && APK=installed scripts/device-qa.sh group5 && APK=installed scripts/device-qa.sh group6` (each under 10 min; PASS = all six exit 0; `group6` = Nuke profiles + timer, whose scan steps SKIP on a release APK; `group1` carries `setup` and opens the `crash-check` baseline the others reuse; `--help` shows which cases are in which). PASS required before push. `device-tester` only for exploratory cases the script does not cover. **Never rebuild it as a Maestro suite** — `UiAutomation` suppresses all other accessibility services, and Nudge is one; why, and the ADB+logcat oracle that replaces it: `docs/TESTING.md` → "L6 — Release-gate device QA". The bench carries the RELEASE key: an install that would change it (e.g. `APK=debug`) refuses unless `ALLOW_CERT_SWITCH=1`; put it back with `APK=main ALLOW_CERT_SWITCH=1 scripts/device-qa.sh setup`.
   **The typed successor is `scripts/qa-driver.sh`** (`:qa-driver` instrumented tests against the debug-signed `qa` build type, whose adb-only control receiver lives in `app/src/qa/` and nowhere else). Its UiAutomation sets `FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES`, which keeps Nudge bound (proved, with a control, by its `spike` cases). Not the release gate yet; the rules that keep the qa receiver out of release are merge gates: `docs/TESTING.md` → "L6b".
6. If QA passes: bump `versionCode` + `versionName` (patch) in `app/build.gradle.kts`
7. Update CHANGELOG.md with version + date + changes (the DEV-facing record)
8. **Write the user-facing store notes** — `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`: what was fixed and what you'll notice, plain text, ≤ 500 bytes, `• ` per line, no markdown/issue numbers/URLs. Check with `scripts/check-store-notes.sh` (CI fails the build without it). See **Releasing → Store release notes**.
9. Update this CLAUDE.md (architecture docs, feature descriptions) if applicable
10. Commit all changes, tag, push: `git push origin main --tags`
11. Create GitHub release (fast path): `gh release create vX.Y.Z nudge-vX.Y.Z.apk --title "vX.Y.Z" --generate-notes`
12. **Publish to Google Play** — the standing default so Play never drifts behind GitHub again. After CI attaches the AAB, run `scripts/publish-to-play.sh X.Y.Z` — that ships to **100% of production** in one step, no follow-up owed. Stage (`STATUS=inProgress ROLLOUT=0.2 …`) only for a genuinely risky release, and file the promote step as a dated task if you do. Play credentials stay on the laptop — never in CI. See the **Releasing → Google Play** section for the security rationale.
13. Update store listing copy if user-facing

**This is the standard ship flow. Every change that touches user-facing behavior gets a device QA gate before push.**

**SHIP AUTONOMOUSLY — do NOT ask for permission once the device-QA gate passes.** This is a documented, reversible, owned release flow (own-the-last-mile rule). When QA is green: bump the version, update CHANGELOG/docs, commit, build `assembleRelease`, tag, `git push origin main --tags`, and `gh release create` — end to end, no confirmation step. Asking "should I push?" on a verified change is the exact anti-pattern this repo's flow exists to prevent. The ONLY things that still warrant a pause are the universal ones: money, real-world identity, known-contact email, ban-risk platform actions, or destructive/irreversible deletion — none of which a Nudge release involves.

## Google Play compliance and store listing

The AccessibilityService **prominent disclosure** dialog is a Play policy gate this app has already been
rejected on, read `docs/play-store.md` before touching onboarding or the Settings permission flow.
Listing assets live in `store-listing/`.
Store text source = `fastlane/metadata/android/en-US/*.txt` (F-Droid reads the same files).
**The live en-US title and short description are newer than the repo's** ("Nudge - ADHD App Blocker"), so never push the repo folder as it is: `gplay metadata pull --package dev.astraedus.nudge --dir <tmp>`, copy in only the files you changed, then `gplay metadata push --package dev.astraedus.nudge --dir <tmp> --locales <all>` with `--dry-run`, then `--confirm`; verify with `gplay metadata pull` + diff (a trailing-newline-only diff is normal).

## Backlog

Known issues, in-progress work and future ideas: `docs/BACKLOG.md`.
Mistakes already made in this repo: `tasks/lessons.md`.

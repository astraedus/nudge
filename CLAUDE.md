# Nudge — Open-Source Android App Blocker

Privacy-first app blocker with delay-to-open (breathing exercises before opening distracting apps), per-app daily time budgets, app groups, schedule-based rules (days and times, or a first-unlock + N minutes window), "all apps except a few" rules (everything but the apps and groups you allow, never your essentials), in-app feature blocking (YouTube Shorts, Instagram Reels, TikTok), Tab Vanish (covering Instagram's Reels tab outright while it is blocked), grayscale mode, Nuke Mode (a second, separate list of apps that simply do not open while Nuke is on: toggled by scanning a QR/barcode key the user keeps somewhere inconvenient, with a typed 64-character emergency exit and no daily pass; the list can be saved as named profiles to switch between while Nuke is off, and an optional timer keeps the key from ending it for a preset 15 minutes to 2 hours, or a custom length up to 7 days, of phone time, the emergency code always excepted), and redirect apps (up to four user-chosen better apps, offered as bubbles on every block screen, that a tap walks you away into). Zero internet permission. All data local.

## Features go through Anti; bug fixes do not (Anti, 2026-11-13)

- **Bug fixes** (ours, or a community PR/issue): judge it, fix it, merge, release. No ask needed.
- **Anything feature-like** (a new feature, setting, screen or option, a deliberate behaviour change, a feature-request issue, a community PR or spec that adds one, or our own idea): **never build or merge it without Anti's yes.** Send him a Telegram the same session (`~/bin/astra-telegram-send.py`): "Potential feature request for Nudge", one line on what it adds, and the PR/issue links. Log it in `~/ops/WAITING.md` and leave it open.
- Reviewing, running CI and telling the contributor the owner is deciding are fine. Unsure whether it is a bug or a feature: treat it as a feature.

- GitHub: https://github.com/astraedus/nudge
- F-Droid MR: https://gitlab.com/fdroid/fdroiddata/-/merge_requests/38398
- Current version and full release history: see `CHANGELOG.md`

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

Two paths: fast (instant) or CI (verified).

**Fast path** -- release is live in seconds, CI verifies in the background:
```bash
# 1. Bump version in app/build.gradle.kts (versionCode + versionName)
# 2. Make sure main's CI (Release workflow) is green on the commit you tag; never run the full suite locally
# 3. Commit, tag, push
git add app/build.gradle.kts
git commit -m "chore: bump version to 1.4.0"
git tag v1.4.0
git push origin main --tags
# 4. Create release immediately with local release APK
cp app/build/outputs/apk/release/app-release.apk nudge-v1.4.0.apk
gh release create v1.4.0 nudge-v1.4.0.apk --title "v1.4.0" --generate-notes
```

**CI-only path** -- just tag and push, wait ~4 min for GitHub Actions:
```bash
git tag v1.4.0
git push origin main --tags
# GitHub Action builds release APK, tests, creates release automatically
```

CI runs on every tag push (`.github/workflows/release.yml`). Builds `assembleRelease` (APK) **and `bundleRelease` (AAB)** using secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`); both are attached to the GitHub Release (APK for direct download + F-Droid; AAB for Google Play). Also exposes `workflow_dispatch` so a Play-ready AAB can be rebuilt from `main` without re-tagging. If a release already exists (fast path), CI updates it.

**Android CI on pull requests (since 2026-11-02):** `.github/workflows/ci.yml` runs `testDebugUnitTest lintDebug` (plus the store-notes and cert-guard script tests) on every app PR, so `gh pr checks --watch` is the lane gate. Locally, run scoped tests only, never the full suite on the laptop. ci.yml is `pull_request` (never `pull_request_target`) with a read-only token, no secrets and a read-only Gradle cache, so a fork's PR can't reach the keystore; keep it that way. **Every action in every workflow is pinned to a full commit SHA** (release.yml holds the upload keystore, extension-publish.yml the Chrome Web Store keys), and a new action gets a SHA too, never a tag. CI runs the debug unit-test variant only (`testDebugUnitTest`, #156): `test` ran the same JVM tests twice.

**Screenshot tests (Paparazzi, JVM layoutlib):** `.github/workflows/screenshots.yml` verifies a small golden-image gallery (`app/src/test/.../ui/gallery/`) on every app PR and uploads `paparazzi-diffs` when a frame changes. A UI change that moves a gallery screen fails it; re-record the goldens ON CI (the `record-screenshots` label), never on the laptop, and say in the PR body what changed. Paparazzi is pinned to 2.0.0-alpha02 with Kotlin excluded from its classpath entry, for reasons that must be re-checked before any Kotlin/AGP/compileSdk bump: `docs/screenshot-tests.md`.

**Every push to `main`** (added 2026-07-05) also auto-builds the signed APK (tests-gated by `./gradlew test`) and publishes/refreshes a rolling **`main-latest` PRERELEASE** (`…/releases/tag/main-latest`, always the newest main) — an installable dev build per merge, asset `nudge-main.apk`. NOT a versioned release; `v*` tags remain the real releases. Watch: `gh run list --repo astraedus/nudge --branch main`.

### Google Play release (catch Play up after a GitHub release)

GitHub releases are automatic; **Google Play is a separate, deliberate step** that runs **from the laptop, not CI**:

```bash
# Default: live to 100% of production users. This is the standing default.
scripts/publish-to-play.sh 1.7.0
# Opt in to a staged, halt-able rollout — only for genuinely risky releases,
# and you then OWE the promote step (see below).
STATUS=inProgress ROLLOUT=0.2 scripts/publish-to-play.sh 1.7.0
# Upload as a production DRAFT (no users affected) to eyeball it first.
STATUS=draft scripts/publish-to-play.sh 1.7.0
```

**Previous release still IN_REVIEW?** Do not stack a second production release on it. Arm the poller instead (added 2026-09-14): `systemd-run --user --unit=nudge-play-<new> ~/bin/astra-play-when-published.sh <new> <prev>` polls the track every 30 min and runs `publish-to-play.sh <new>` at 100% the moment `<prev>` reads PUBLISHED (7-day cap, Telegram either way, log `~/ops/runtime/nudge-play.log`). The unit does not survive a reboot; re-arm it.

**Full rollout is the default (Anti, 2026-07-30: "for google play it's just easier that way").** A staged rollout is a second owed step days later, and the promotion can't be done by this script — so twice running (v1.9.4, v1.10.0) the tail step was forgotten or cost time, for ~no signal at our install base. Stage only when a release is genuinely risky, and file the promote as a dated task when you do.

**Promoting a staged/draft release later** — `publish-to-play.sh` CANNOT do it (`gplay release` re-uploads the AAB; Play rejects an existing versionCode), and **`gplay rollout complete` is also broken** — it sets `status=completed` but leaves `userFraction`, which Play rejects with `COMPLETED release must not have fraction`. Use the edit cycle:

```bash
EDIT=$(gplay edits create --package dev.astraedus.nudge | jq -r '.id')
gplay tracks get --package dev.astraedus.nudge --edit "$EDIT" --track production \
  | jq '[ .releases[] | select(.name=="X.Y.Z") | (.status="completed" | del(.userFraction)) ]' > /tmp/rel.json
gplay tracks update --package dev.astraedus.nudge --edit "$EDIT" --track production --releases @/tmp/rel.json
gplay edits validate --package dev.astraedus.nudge --edit "$EDIT"
gplay edits commit   --package dev.astraedus.nudge --edit "$EDIT"
gplay status --package dev.astraedus.nudge --pretty   # verify
```
Submit ONLY the release being promoted — the superseded one drops off the track automatically.

The script pulls the CI-built AAB from the GitHub Release (or `SOURCE=run` for a `workflow_dispatch` artifact), runs `gplay preflight` (offline secret/compliance scan), then `gplay release` to the chosen track with the store notes below.

### Store release notes (user-facing) — write them before tagging

**`CHANGELOG.md` is the DEV-facing record. The store notes are a separate artefact**, written by hand at `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` — the fastlane path IzzyOnDroid and F-Droid already read, so one file serves all three stores. Plain text, ≤ 500 bytes, one item per line starting with `• `: what was fixed and what the user will notice. No markdown, no issue numbers, no URLs, no "What's new" header (Play adds its own). Derived notes are how v1.18.1 shipped LIVE with a raw `[#54](https://…)` in it.

`publish-to-play.sh` resolves the versionCode from the tag, uses that file **verbatim** after validating it, and only falls back to CHANGELOG extraction — loudly — if the file is missing. Preview before shipping: `NOTES_ONLY=1 scripts/publish-to-play.sh X.Y.Z` (touches nothing). `scripts/check-store-notes.sh` is the same validator and runs in CI on every tag **and** every push to main, so a bumped versionCode with no notes fails the build before the tag is cut.

**Why local, not CI (open-source security):** the repo is PUBLIC, so we never put the Google Play API credential in GitHub Actions — a malicious PR or compromised action could exfiltrate it. CI only ever holds the **upload key** (`KEYSTORE_BASE64`), and because Nudge is enrolled in **Play App Signing** (mandatory for apps first published after Aug 2021), Google holds the real app-signing key — a leaked upload key can be rotated in Play Console without bricking installed users. The powerful `gplay` admin service-account key stays on the laptop (chmod 600, gitignored). To go fully tag-triggered later, create a **dedicated, least-privilege** Play service account (Nudge-only, "release manager" — never the account admin key) and store it as a GitHub secret; only then is CI-side Play upload acceptable. Ref: `~/ops/references/play-console-cli.md`.

> Play track state is queryable: `gplay status --package dev.astraedus.nudge --pretty`. As of the AAB-pipeline addition, Play production was on 1.5.6 (versionCode 27) while the repo was at 1.7.0 (versionCode 31) — i.e. Play had drifted 4 versions behind because the push was manual. This script closes that gap.

## Release Signing

Keystore: `nudge-release.keystore` (PKCS12, alias `nudge`, 2048-bit RSA, 10000-day validity).
Config: `keystore.properties` (gitignored). CI uses GitHub secrets.
**Always use `assembleRelease`** for distribution. Debug APKs use machine-specific keys and cause "App not installed" when users try to update from a different build.

**R8 is ON for release since 1.22.4** (F-Droid review asked for it): `isMinifyEnabled = true` (APK 16.3 MB to 4.3 MB), `shrinkResources` off, and **`-dontobfuscate` on purpose** (`app/proguard-rules.pro`). Never remove that line: the "is this our own window" check reads the namespace off `BuildConfig`'s class name, manifest activities keep theirs, and renaming would bring #33 back. A debug build does not run R8, so any change that adds reflection (class names from strings, `Class.forName`, a serialization library) needs a release-APK device-QA run, plus a `-keep` rule only where something is actually reflected. **Log tags are string literals** (`logger.tagged("Name")`, never inferred from the stack: R8 merges classes, #120); see `docs/TESTING.md`.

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

**Dependency direction**: `ui` -> `domain` <- `data`, `service` -> `domain`. Domain has no Android imports. Enforced by `LayerDependencyTest`, a ratchet: today's exceptions are listed in it by file, and the lists may only shrink.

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

## Block modes

- `HARD_BLOCK` — cannot open the app at all
- `DELAY` — configurable countdown (5/15/30/60s) before app opens
- `HOLD` — the same duration, but the clock only runs while a finger is held on the screen; letting go puts it back to zero ([#35](https://github.com/astraedus/nudge/issues/35))
- `BREATHING` — guided breathing exercise before app opens (the signature feature)
- `MIRROR` — the DELAY countdown over your front-camera preview (`Preview` use case only, never stored); any camera problem falls back to the DELAY body for the same wait, never a bypass. See "MIRROR" in `docs/architecture/block-overlay-lifecycle.md`

**Camera on block screens** (opt-in Settings switch, default off, `cameraOnBlockScreens`): not a mode but a background. `CameraBackdrop` wraps the overlay's `when (mode)` and draws `FrontCameraPreview` under a scrim behind every body except MIRROR; bodies colour their Surface with `overlaySurfaceColor()`. Only the picture changes, never behaviour, and any camera problem is the plain screen. Branch map, contrast rule and lifecycle: "Camera on block screens" in `docs/architecture/block-overlay-lifecycle.md`.

## Database

Room DB version 17. Migrations: 1->2 (schedule/inapp/grayscale), 2->3 (userChangedMind), 3->4 (showCounter), 4->5 (autoKickAfter), 5->6 (showTimeRemaining, autoKickCooldownSeconds), 6->7 (webDomains), 7->8 (autoKickAfterMinutes), **8->9 (DROPS the dead `usage_events.durationMs` column, issue #22)**, 9->10 (`BlockRule.webBlockMode`, issue [#21](https://github.com/astraedus/nudge/issues/21); also repairs the rows that bug created), 10->11 (`BlockRule.tabVanish` / `followingSteer`, the Tab Vanish cover and the Instagram Following steer — see `docs/architecture/rules-and-features.md`), 11->12 (`BlockRule.remindAfterMinutes`, the usage reminder, issue [#77](https://github.com/astraedus/nudge/issues/77)), 12->13 (`BlockRule.keepPassOnShortTrips`, keep the pass on short trips, issue [#110](https://github.com/astraedus/nudge/issues/110); see `docs/architecture/accessibility-event-pipeline.md`), 13->14 (`BlockRule.allApps` / `exceptPackages` / `exceptGroupIds`, the "All apps except a few" rule target; see `docs/architecture/rules-and-features.md`), 14->15 (`app_groups.categories` + `app_group_members.excluded`, category groups and "Removed by you"; see "Category groups" in `docs/architecture/rules-and-features.md`), 15->16 (`BlockRule.firstUnlockMinutes` / `armedAt`, the "first unlock + N minutes" schedule; see "First unlock" in `docs/architecture/rules-and-features.md`), 16->17 (`surface_usage`, per-day time on in-app features and websites for daily limits that count only those, issue [#190](https://github.com/astraedus/nudge/issues/190); not in backups; see "Daily limits count only what they target" in `docs/architecture/counter-overlay-and-autokick.md`).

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
| `docs/architecture/nuke-mode.md` | Nuke Mode: the separate list, the hash-only key, the engine's top step, every hot-path site it touches, why it has no daily pass, the weakening gates (list, key, master toggle, widget, import), the safety floor (the one essentials list), the escape-route guard reuse, and the honest limits of the threat model | editing `domain/nuke/`, `ui/nuke/`, `ui/screens/nuke/`, `EssentialApps`, `NukeBlockContent`, any Nuke line in `NudgeAccessibilityService`, or any gate on the master toggle |
| `docs/TESTING.md` | Testing philosophy, principles, coverage targets | deciding what a change owes in tests |
| `docs/testing-strategy.md` | WHICH LAYER a test goes at: the six layers, the bug class each catches, the fixture-honesty and capture-first rules, what not to do, and why Robolectric/emulator are deferred | fixing ANY bug, or deciding where a new test belongs |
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

## Backlog

Known issues, in-progress work and future ideas: `docs/BACKLOG.md`.
Mistakes already made in this repo: `tasks/lessons.md`.

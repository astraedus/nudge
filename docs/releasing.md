# Releasing and release signing

Moved verbatim from CLAUDE.md on 2026-12-05 (system audit A4). Read before cutting a release or touching signing.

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

### In-app "What's new" note: only when the release adds something

A release that adds or changes something a user would look for gets a `ReleaseNote` at the top of `WhatsNew.releases` (`app/src/main/java/com/astraedus/nudge/ui/whatsnew/WhatsNew.kt`) with the new `versionCode`: a short title and one plain sentence per item, as `whats_new_<version>_*` strings in `res/values/strings.xml` (e.g. `whats_new_1_37_recap_title`) with all six translations (CLAUDE.md, "Adding or changing a string"). It opens once on Home after the update and is listed under Settings → About → What's new. A bug-fix release gets no entry and shows nothing. `WhatsNewTest` holds the lengths and fails on a note whose `versionCode` is above the build's. If the release changes how a rule behaves, update the matching topic in `ui/guide/GuideContent.kt` (and its `guide_*` strings) too.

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


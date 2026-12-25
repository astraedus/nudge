#!/usr/bin/env bash
# device-qa.sh — Nudge's SCRIPTED release-gate device QA.
#
# Replaces the 60–100 minute LLM tap-walk that gated every release with a deterministic run
# that finishes in minutes, prints a PASS/FAIL table, and exits nonzero on any failure.
#
#   scripts/device-qa.sh            # every case (same as `all`), ~30 minutes
#   scripts/device-qa.sh all
#   scripts/device-qa.sh delay-block
#   scripts/device-qa.sh list
#   scripts/device-qa.sh group1 && APK=installed scripts/device-qa.sh group2 \
#     && APK=installed scripts/device-qa.sh group3 \
#     && APK=installed scripts/device-qa.sh group4 \
#     && APK=installed scripts/device-qa.sh group5 \
#     && APK=installed scripts/device-qa.sh group6    # `all` in six bounded chunks (below)
#
# ── WHY MOST OF THIS IS NOT MAESTRO (the central design fact) ─────────────────
# Maestro — and every other UiAutomator-based driver — connects a `UiAutomation` session, and
# Android SUPPRESSES ALL OTHER ACCESSIBILITY SERVICES while one is connected (opting out needs
# `FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES`, which Maestro does not pass). Nudge IS an
# accessibility service, so a Maestro flow silently DISABLES THE FEATURE UNDER TEST. Measured:
# during a Maestro session `Bound services:{}`, YouTube opens instantly, zero evaluation lines;
# the moment it exits, the same launch is blocked for 5s. See the long comment above `ui_dump`.
#
# So blocking behaviour is driven with plain ADB, and asserted against two non-invasive
# oracles — the foreground activity (`dumpsys activity activities`) and the service's own
# decision log (`block package=… reason=delay_rule delaySeconds=5`) — with `uiautomator dump`
# used only to read on-screen copy and to LOCATE tap targets at runtime (never fixed
# coordinates). `.maestro/nudge-setup.yaml` is the one Maestro flow kept, because it drives
# only Nudge's own UI (onboarding, Settings, backup import) where nothing needs to be blocked.
#
# ── Which APK is under test (APK=) ────────────────────────────────────────────
#   APK=main       (default) download `nudge-main.apk` from the rolling `main-latest`
#                  GitHub prerelease and install it. This is what CI built from main.
#   APK=release    download the APK asset of the `v<versionName>` release matching THIS working
#                  tree, and refuse to start if that release does not exist yet (CI may still be
#                  building it). NOT "the newest v* tag": while a tag is building, the newest
#                  release is the PREVIOUS version, which would silently downgrade the bench.
#   APK=installed  install nothing; drive whatever build is already on the device.
#                  This is the RELEASE-GATE mode: it validates the exact artefact a
#                  human/CI put on the bench.
#   APK=debug      build + install `assembleDebug` locally. Debug is signed with the DEBUG
#                  key, so over the bench's release build it needs ALLOW_CERT_SWITCH=1
#                  (below), and it leaves the bench unable to take any CI/release APK until
#                  switched back. The ONLY mode in which the `refusal-alert` case can
#                  run: its trigger receiver lives in `app/src/debug/` and does not
#                  exist in a release APK at all (see
#                  docs/architecture/service-lifecycle-and-watchdog.md).
#   APK=/path/to/app.apk  install that file.
#
# ── Signing key: the bench carries the RELEASE key (scripts/cert-guard.sh) ─────
#   Before installing, the installed APK's signer is compared with the incoming one. If they
#   differ the run REFUSES and changes nothing: Android cannot update across keys, so the only
#   way through is an uninstall that wipes the bench (2026-09-29: a silent APK=debug switch
#   broke every later CI install for the next lane).
#   ALLOW_CERT_SWITCH=1            opt in: uninstall, install, and say loudly that bench state
#                                  was wiped. Deliberate switch, and the way back:
#                                    APK=debug ALLOW_CERT_SWITCH=1 scripts/device-qa.sh refusal-alert
#                                    APK=main  ALLOW_CERT_SWITCH=1 scripts/device-qa.sh setup
#
# ── Running the gate in bounded chunks: group1 · group2 · group3 · group4 · group5 · group6 ─
# `all` takes ~30 minutes (setup 107s · delay-block 14s · home-reopen 140s · walkaway-count 55s ·
# daily-limit-refresh 177s · daily-limit-midsession 258s · notif-idle 338s, measured; the three
# clock cases group-limit-midsession, schedule-start-open-app and schedule-end-overlay are each an
# unmeasured ~3.5-4.5 min of real-clock waiting, and bounce-non-apps (#181) an unmeasured ~3-3.5 min
# of two backup imports and a dozen app switches; plus ~45s of lock /
# connect / install / grants per invocation), which no 10-minute foreground call can finish — and a
# run cut off mid-way restores the bench but proves nothing. A group is a slice of `all` sized to
# fit one such call (the longest, group3 with bounce-non-apps, is an estimated ~8.75 minutes, the
# first number to re-measure). Membership: GROUP*_CASES below, and `--help` prints it.
#
#   scripts/device-qa.sh group1
#   APK=installed scripts/device-qa.sh group2
#   APK=installed scripts/device-qa.sh group3
#   APK=installed scripts/device-qa.sh group4
#   APK=installed scripts/device-qa.sh group5
#   APK=installed scripts/device-qa.sh group6   # nuke-profiles + nuke-timer, ~5 min (see below)
#
# Run them IN THAT ORDER: group1 carries `setup`, which every later case assumes. Give every later
# group APK=installed so the series tests the ONE build group1 put on the bench (APK=main would
# re-download whatever main-latest has become and reinstall it between chunks). The series passes
# only if all six exit 0. group3 (#146, plus #181's bounce-non-apps) and group4 (#169/#170) are the
# clock chunks, added when group2 had no room left; group5 is the old group3 unchanged, so `crash-check` still runs last. No case
# asserts anything different from `all`:
#   · `crash-check` still means "no app crash since the SERIES started". group1 records the
#     dropbox count in ~/.cache/nudge-qa/crash-baseline and every later group reuses it (when it is
#     under 3h old; otherwise they warn and take a fresh one) instead of re-baselining — a per-chunk
#     baseline would let a crash during group1 pass a crash-check that only watches group5.
#   · like `all`, a group skips the ~40s restore of the 1-minute Calculator limit after the
#     daily-limit cases (the next `setup` re-imports it), so a lone group2 leaves the limit wherever
#     the last case ended.
#   · the six groups are asserted at startup to concatenate to ALL_CASES, so a case added to
#     `all` cannot silently drop out of the chunked gate.
#
# ── Other knobs ───────────────────────────────────────────────────────────────
#   ADB_SERIAL=192.168.1.68:5555   bench Pixel 3 (auto-reconnects)
#   NUKE_TIMER_WAIT=1              nuke-timer (group6) also waits out the real 15-minute timer and scans the
#                                  key to end Nuke. OPT-IN: it cannot fit one 10-minute chunk, so run
#                                  `NUKE_TIMER_WAIT=1 APK=installed scripts/device-qa.sh nuke-timer` on its own.
#   NUKE_APP_A_PKG/_LABEL, NUKE_APP_B_PKG/_LABEL   the two ordinary apps group6 ticks (default Keep Notes
#                                  and Calendar; the label is what the Nuke list shows)
#   NUKE_QA_KEY=qa-nuke-key-183    payload group6 pairs and scans via debug.nudge.fakescan
#   NOTIF_IDLE_SECS=300            idle window for the notif-idle case (#63)
#   HOME_REOPEN_TRIALS=5           repeats inside the home-reopen case (#58)
#   LIMIT_BURN_SECS=70             foreground time spent exhausting the 1-minute daily limit
#   LIMIT_WAIT_SECS=45             how long to wait, after re-entry, for the limit to fire
#   MIDSESSION_WAIT_SECS=240       ceiling on the mid-session sit (the case derives its own wait)
#   BOUNDARY_PKG=com.google.android.keep   the ordinary app the schedule-boundary cases (#169, #170)
#                                  put a Hard block on. NOT Calculator: its 1-minute daily limit is
#                                  spent by then, which would block it for the wrong reason. NOT
#                                  Contacts either: group-limit-midsession puts a limit on it.
#   BOUNDARY_LEAD_MIN=3            minutes between seeding and the schedule STARTING (the import
#                                  through the UI takes ~40s of that)
#   BOUNDARY_WAIT_SLACK_SECS=90    how long past the real boundary the cases wait for the app to react
#   BOUNCE_APP_CANDIDATES="<pkg> …" the ordinary apps bounce-non-apps (#181) may bounce through; it
#                                  takes the first three that are installed, launchable and ruleless
#   QA_LOCK_OWNER=<name>           reuse a Pixel lock the caller already holds. ONLY works when
#                                  this script runs in the caller's own process tree:
#                                  `device-lock.sh` keys a holder on owner AND pid, and under
#                                  `nohup … &` the anchor pid differs, so the caller's own lock
#                                  is reported as "held by another agent" and the run dies at
#                                  step one. Backgrounded runs should simply let the script
#                                  take its own lock (it releases what it took, and leaves a
#                                  caller's lock alone).
#   EXPECT_VERSION_CODE=<n>        default: parsed from app/build.gradle.kts
#   SKIP_VERSION_CHECK=1           accept whatever versionCode is installed
#   KEEP_SCREENSHOTS_IN_REPO=1     don't move Maestro's PNGs out of the repo root
#
# ── What it owns and restores (trap, on every exit path) ──────────────────────
#   screen_off_timeout · svc power stayon · enabled_accessibility_services ·
#   accessibility_enabled · SYSTEM_ALERT_WINDOW + GET_USAGE_STATS appops ·
#   the shared Pixel device lock (only if this run acquired it) · logcat + sampler pids.
#
# ── group6: Nuke profiles + timer (DEBUG build for the scan steps) ─────────────
#   nuke-profiles  save two profiles, switch between them (any build); on a DEBUG build also pair a key
#                  with `setprop debug.nudge.fakescan`, Nuke now, delete the selected profile while Nuke
#                  is on, and check the app only in that profile is still blocked.
#   nuke-timer     the timer dropdown lists six options (any build); on a DEBUG build also start a
#                  15-minute timer and check scanning the key is refused while it runs.
#   On the release-signed APK the scan steps are SKIPPED with the reason (status SKIP, exit stays 0),
#   never failed: BuildConfig.DEBUG is false there so the property does nothing. The property is
#   cleared on every exit. nuke-timer leaves Nuke ON for the rest of its 15 minutes unless the build
#   is a `qa` build (then it ends via the `reset` command: that also clears rules/groups/history); on a
#   plain debug build the operator ends it by scanning the key after the timer (or NUKE_TIMER_WAIT=1).
#
# Everything is idempotent and re-runnable: `setup` starts from `pm clear`, so no case
# depends on state a previous run left behind.

set -uo pipefail

# ─── Configuration ────────────────────────────────────────────────────────────
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_ID="dev.astraedus.nudge"
NAMESPACE="com.astraedus.nudge"
A11Y_COMPONENT="${APP_ID}/${NAMESPACE}.service.NudgeAccessibilityService"
WATCHDOG_RECEIVER="${APP_ID}/${NAMESPACE}.service.WatchdogDebugReceiver"
WATCHDOG_ACTION="${APP_ID}.debug.RUN_WATCHDOG"
LAUNCHER_PKG="com.google.android.apps.nexuslauncher"
YOUTUBE_PKG="com.google.android.youtube"
LIMIT_PKG="com.google.android.calculator"
# `group-limit-midsession` (#146): the member app of the group it creates through the UI. It must be
# an app with NO direct rule in `.maestro/fixtures/rules.json` (that file has direct rules on
# YouTube and Calculator only), so the only thing that can give it a daily clock is the GROUP rule;
# a package with its own rule would pass this case on the direct-rule path the app already had
# (test-device-qa.sh greps the fixture for this package so a later fixture edit fails the harness).
# Contacts, NOT the stock Clock: the bench's Nudge app picker does not list com.google.android.deskclock
# at all (searching "lock" matches nothing, 2026-11-08), so the case could not add it to the group.
# Contacts is installed, listed, and has no rule of its own. The launcher label is what the group
# picker's list shows, so package and label are config rather than literals.
GROUP_LIMIT_PKG="${GROUP_LIMIT_PKG:-com.google.android.contacts}"
GROUP_LIMIT_LABEL="${GROUP_LIMIT_LABEL:-Contacts}"
# The throwaway group's name. A fixed name is what lets a run find and delete the group an aborted
# run left behind. The row Manage Apps draws for it reads "<name> · 1 app" (RuleSummary.groupTitle).
QA_GROUP_NAME="${QA_GROUP_NAME:-QA group 146}"
QA_GROUP_TITLE="${QA_GROUP_NAME} · 1 app"

ADB_SERIAL="${ADB_SERIAL:-192.168.1.68:5555}"
APK="${APK:-main}"
ALLOW_CERT_SWITCH="${ALLOW_CERT_SWITCH:-0}"
# shellcheck source=scripts/cert-guard.sh
. "${REPO_ROOT}/scripts/cert-guard.sh"
NOTIF_IDLE_SECS="${NOTIF_IDLE_SECS:-300}"
HOME_REOPEN_TRIALS="${HOME_REOPEN_TRIALS:-5}"
# Real foreground time spent in Calculator to exhaust its 1-minute budget. 70s, not 60: the
# budget is compared against a `queryEvents` span, and the launch itself is not free.
LIMIT_BURN_SECS="${LIMIT_BURN_SECS:-70}"
# How long to wait, after re-entering, for the engine to notice. One window-state event is all
# it takes, so this is generous slack rather than a duty cycle.
LIMIT_WAIT_SECS="${LIMIT_WAIT_SECS:-45}"
# Ceiling on the mid-session sit. The case computes its own wait from the budget it actually has
# left plus one 30-second clock tick; this only stops a mis-derived limit from parking the run.
MIDSESSION_WAIT_SECS="${MIDSESSION_WAIT_SECS:-240}"
# Google Keep: on the bench (its captures are in docs/architecture/accessibility-event-pipeline.md)
# and carrying no fixture rule. The case fails loud if it is missing, never skips.
BOUNDARY_PKG="${BOUNDARY_PKG:-com.google.android.keep}"
BOUNDARY_LEAD_MIN="${BOUNDARY_LEAD_MIN:-3}"
BOUNDARY_WAIT_SLACK_SECS="${BOUNDARY_WAIT_SLACK_SECS:-90}"
# bounce-non-apps (#181): ordinary stock Google apps, in preference order. The case takes the first
# BOUNCE_REAL_APPS of them that are installed, have a launcher entry ON THE DEVICE and carry no rule
# (and are none of the packages other cases own), so a missing one is skipped rather than fatal.
BOUNCE_APP_CANDIDATES="${BOUNCE_APP_CANDIDATES:-com.google.android.calendar com.google.android.apps.photos com.google.android.apps.maps com.google.android.gm com.google.android.apps.messaging com.android.vending com.google.android.dialer}"
MAESTRO_BIN="${MAESTRO_BIN:-${HOME}/.maestro/bin/maestro}"
GH_REPO="${GH_REPO:-astraedus/nudge}"

RUN_TS="$(date +%Y%m%d-%H%M%S)"
ALBUM="${HOME}/Pictures/screenshots/nudge/qa-${RUN_TS}"
# Work dir is deliberately NOT under /tmp. On this laptop /tmp is a 3.6G tmpfs that other
# lanes fill with screenshot and build scratch, and Maestro died mid-run with
# `java.io.IOException: No space left on device` at 265M free. ~/.cache is on the 229G
# root filesystem, and Maestro's own JVM temp dir is pointed here too.
QA_CACHE_DIR="${HOME}/.cache/nudge-qa"
mkdir -p "$QA_CACHE_DIR"
WORK="$(mktemp -d "${QA_CACHE_DIR}/run-${RUN_TS}-XXXX")"
LOGCAT_FILE="${WORK}/logcat.txt"
SAMPLER_FILE="${WORK}/load.txt"
FIXTURE_DEVICE_PATH="/sdcard/Download/nudge-qa-rules.json"
# The schedule-boundary cases write their own rule file at run time (the minutes depend on the
# clock), under a name of its own so the picker cannot offer `setup`'s fixture instead.
BOUNDARY_FIXTURE_DEVICE_PATH="/sdcard/Download/nudge-qa-boundary.json"
# group-two-windows (#187): the group its file defines. A fixed name, so a re-run merges into the
# same group instead of adding another.
TWO_WINDOWS_GROUP="QA two windows 187"
# Device epoch at which the LAST boundary rule seeded on the bench stops covering its app. The import
# MERGES and nothing here deletes a rule, so each boundary case waits for this before seeding its own
# (case independence); it is a file, not a variable, so back-to-back single-case runs agree too.
BOUNDARY_LAST_END_FILE="${QA_CACHE_DIR}/boundary-last-end-epoch"

export PATH="${HOME}/.maestro/bin:${PATH}"
export MAESTRO_CLI_NO_ANALYTICS=true
export MAESTRO_OPTS="${MAESTRO_OPTS:-} -Djava.io.tmpdir=${WORK}"

# ─── Case registry — order is the run order for `all` ──────────────────────────
ALL_CASES=(
  setup
  delay-block
  home-reopen
  walkaway-count
  group-two-windows
  daily-limit-refresh
  daily-limit-midsession
  group-limit-midsession
  bounce-non-apps
  schedule-start-open-app
  schedule-end-overlay
  notif-idle
  crash-check
  refusal-alert
  nuke-profiles
  nuke-row-tap
  challenge-ime
  nuke-timer
)

# The chunked gate (header: "Running the gate in bounded chunks"): `all`, cut so each slice fits one
# 10-minute call. Explicit lists, not index slices of ALL_CASES, so that adding a case forces a
# decision about which chunk has the time for it; check_groups() fails the run when the six stop
# concatenating to ALL_CASES. The schedule-boundary cases wait on the REAL clock for a minute
# boundary (~3.5-4 min each, plus up to ~1 min for schedule-end-overlay to wait out schedule-start-open-app's
# 1-minute window, so group4 stays under ~10 min), so they get a chunk of their own: group-limit-midsession (~4.5 min)
# and the two of them would not fit one call. bounce-non-apps (#181, ~3-3.5 min) shares group3 with
# group-limit-midsession: group5 already holds notif-idle's 338s, and group3 had the most room.
# group-two-windows (#187, ~1.5 min: one import, one open) rides in group1, the chunk with the most
# room (~6 min measured). Its 3-minute window is long over by the time group4's boundary cases run,
# and boundary_wait_clear() would hold them if it were not.
GROUP1_CASES=(setup delay-block home-reopen walkaway-count group-two-windows)
GROUP2_CASES=(daily-limit-refresh daily-limit-midsession)
GROUP3_CASES=(group-limit-midsession bounce-non-apps)
GROUP4_CASES=(schedule-start-open-app schedule-end-overlay)
GROUP5_CASES=(notif-idle crash-check refusal-alert)
# group6 (Nuke profiles + timer, plus the 1.31.1 nuke-row-tap and challenge-ime; bench 2026-11-21:
# release ~13 min, debug ~18 min): appended after the other five so none of their lists or timings
# move. nuke-timer runs LAST: on a plain debug build it leaves Nuke on under its 15-minute lock
# (by design, see case_nuke_timer), and every Nuke case after it then failed its precondition.
GROUP6_CASES=(nuke-profiles nuke-row-tap challenge-ime nuke-timer)

# ─── Output helpers ───────────────────────────────────────────────────────────
info() { printf '[qa] %s\n' "$*"; }
warn() { printf '[qa] WARN: %s\n' "$*" >&2; }
fail() { printf '[qa] ERROR: %s\n' "$*" >&2; }
die()  { fail "$*"; exit 2; }

adbs() { adb -s "$ADB_SERIAL" "$@"; }
ash()  { adb -s "$ADB_SERIAL" shell "$@"; }

# ─── Results table ────────────────────────────────────────────────────────────
RESULT_NAMES=()
RESULT_STATUS=()
RESULT_SECS=()
RESULT_NOTE=()

record() { # name status secs note
  RESULT_NAMES+=("$1"); RESULT_STATUS+=("$2"); RESULT_SECS+=("$3"); RESULT_NOTE+=("${4:-}")
}

# ─── Saved device state (restored by the trap) ────────────────────────────────
SAVED_TIMEOUT=""
SAVED_A11Y_SERVICES=""
SAVED_A11Y_ENABLED=""
SAVED_OP_OVERLAY=""
SAVED_OP_USAGE=""
# YouTube's own picture-in-picture appop, switched off only for the duration of home-reopen
# (see youtube_pip_off). Restored by cleanup too, so a run killed mid-case does not leave the
# bench's YouTube unable to PiP.
SAVED_YT_PIP=""
YT_PIP_CHANGED=0
STATE_SAVED=0
LOCK_HELD=0
# Overridable so a caller that ALREADY holds the Pixel lock can hand it down instead of
# being locked out by itself: `~/bin/device-lock.sh` keys a holder on owner+pid, and every
# agent in one Claude session shares the pid.
RUNNING_ALL=0
DEVICE_LOCK_BIN="${DEVICE_LOCK_BIN:-${HOME}/bin/device-lock.sh}"  # overridable for the lock tests
QA_RERUN_ARGS=""
LOCK_OWNER="${QA_LOCK_OWNER:-device-qa-${RUN_TS}}"
LOGCAT_PID=""
SAMPLER_PID=""

stop_logcat() {
  [[ -n "$LOGCAT_PID" ]] && kill "$LOGCAT_PID" 2>/dev/null
  LOGCAT_PID=""
}

cleanup() {
  local code=$?
  stop_logcat
  [[ -n "$SAMPLER_PID" ]] && kill "$SAMPLER_PID" 2>/dev/null
  # group6: never leave the debug scan override set on the bench, even on an interrupted run.
  if [[ "${NUKE_FAKESCAN_SET:-0}" -eq 1 ]]; then
    adb -s "$ADB_SERIAL" shell setprop debug.nudge.fakescan "''" >/dev/null 2>&1
  fi
  if [[ "$STATE_SAVED" -eq 1 ]]; then
    info "Restoring device state …"
    ash svc power stayon false >/dev/null 2>&1
    [[ -n "$SAVED_TIMEOUT" && "$SAVED_TIMEOUT" != "null" ]] &&
      ash settings put system screen_off_timeout "$SAVED_TIMEOUT" >/dev/null 2>&1
    if [[ -n "$SAVED_A11Y_SERVICES" && "$SAVED_A11Y_SERVICES" != "null" ]]; then
      ash settings put secure enabled_accessibility_services "$SAVED_A11Y_SERVICES" >/dev/null 2>&1
    fi
    [[ -n "$SAVED_A11Y_ENABLED" && "$SAVED_A11Y_ENABLED" != "null" ]] &&
      ash settings put secure accessibility_enabled "$SAVED_A11Y_ENABLED" >/dev/null 2>&1
    [[ -n "$SAVED_OP_OVERLAY" ]] &&
      ash appops set "$APP_ID" SYSTEM_ALERT_WINDOW "$SAVED_OP_OVERLAY" >/dev/null 2>&1
    [[ -n "$SAVED_OP_USAGE" ]] &&
      ash appops set "$APP_ID" GET_USAGE_STATS "$SAVED_OP_USAGE" >/dev/null 2>&1
  fi
  youtube_pip_restore
  if [[ "$LOCK_HELD" -eq 1 ]]; then
    "$DEVICE_LOCK_BIN" release pixel --owner "$LOCK_OWNER" >/dev/null 2>&1 &&
      info "Device lock released."
  fi
  [[ "${LEFT_DEBUG_ON_BENCH:-0}" -eq 1 ]] && debug_left_on_bench_message >&2
  exit "$code"
}
trap cleanup EXIT INT TERM

# ─── Device access ────────────────────────────────────────────────────────────
take_lock() {
  local out status holder st=""
  out="$("$DEVICE_LOCK_BIN" acquire pixel --owner "$LOCK_OWNER" --ttl 3600 2>&1)"
  status=$?
  if [[ $status -ne 0 ]]; then
    # The lock keys a holder on owner+pid, and every agent in one Claude session shares the pid, so
    # a lock this SAME session took earlier under another label (a manual `acquire` before the run)
    # refuses us as "held". That cost two release units a run each (2026-12). `status` marks the
    # record "[this session]" only when the recorded holder pid IS our own Claude-session anchor
    # pid: the lock's own proof of identity. Then adopt the holder's owner and re-acquire
    # (re-entrant, and never released by us). Anything else (a different session, a dead or
    # unreadable record, no marker) keeps the refusal. Fail-safe: no proof, no adoption.
    # Residual risk: a sibling agent of this session also shares the pid and cannot be told apart.
    st="$("$DEVICE_LOCK_BIN" status pixel 2>&1)"
    holder=""
    if [[ "$st" == *"[this session]"* && "$st" =~ owner=([^[:space:]]+) ]]; then
      holder="${BASH_REMATCH[1]}"
    fi
    if [[ -n "$holder" && "$holder" != "$LOCK_OWNER" ]]; then
      info "Device lock is held by this session as '${holder}'; adopting that owner."
      LOCK_OWNER="$holder"
      out="$("$DEVICE_LOCK_BIN" acquire pixel --owner "$LOCK_OWNER" --ttl 3600 2>&1)"
      status=$?
    fi
  fi
  if [[ $status -ne 0 ]]; then
    local hint=""
    if [[ "$st" =~ owner=([^[:space:]]+) ]]; then
      hint=$'\n'"If that holder is yours, rerun: QA_LOCK_OWNER=${BASH_REMATCH[1]} scripts/device-qa.sh ${QA_RERUN_ARGS:-}"
    fi
    die "device lock held by another agent: ${out}${hint}"
  fi
  info "Device lock: ${out}"
  # Only release what we actually took. An `inherited` or `re-entrant` lock belongs to the
  # caller, and releasing it at our exit would hand the phone to a peer mid-run — the
  # caller is still using it (this is why QA_LOCK_OWNER exists).
  if [[ "$out" == *inherited* || "$out" == *re-entrant* ]]; then
    LOCK_HELD=0
    info "Lock belongs to the caller; this run will not release it."
  else
    LOCK_HELD=1
  fi
}

connect_device() {
  adb start-server >/dev/null 2>&1
  adb connect "$ADB_SERIAL" >/dev/null 2>&1
  if ! adbs get-state >/dev/null 2>&1; then
    # One heal attempt through the canonical ladder before giving up.
    "${HOME}/bin/astra-adb" reconnect >/dev/null 2>&1 || true
    adb connect "$ADB_SERIAL" >/dev/null 2>&1
  fi
  adbs get-state >/dev/null 2>&1 || die "device $ADB_SERIAL not reachable"
  info "Device online: $ADB_SERIAL ($(ash getprop ro.build.version.release | tr -d '\r') / API $(ash getprop ro.build.version.sdk | tr -d '\r'))"
}

save_state() {
  SAVED_TIMEOUT="$(ash settings get system screen_off_timeout | tr -d '\r')"
  SAVED_A11Y_SERVICES="$(ash settings get secure enabled_accessibility_services | tr -d '\r')"
  SAVED_A11Y_ENABLED="$(ash settings get secure accessibility_enabled | tr -d '\r')"
  SAVED_OP_OVERLAY="$(appop_mode SYSTEM_ALERT_WINDOW)"
  SAVED_OP_USAGE="$(appop_mode GET_USAGE_STATS)"
  STATE_SAVED=1
  info "Saved: screen_off_timeout=${SAVED_TIMEOUT} overlay=${SAVED_OP_OVERLAY} usage=${SAVED_OP_USAGE}"
}

appop_mode() { # op [package, default Nudge] -> allow|deny|ignore|default, or "" if never set
  ash appops get "${2:-$APP_ID}" "$1" 2>/dev/null | head -1 |
    sed -n 's/^[A-Z_]*: \([a-z]*\).*/\1/p'
}

# home-reopen presses Home on YouTube ten times a run, and YouTube enters picture-in-picture on
# Home whenever a video is playing (it can open straight onto an autoplaying Short). The PiP
# window brings up Nudge's PiP-escape explainer (once per package after setup's `pm clear`) in
# front of the launcher, so `wait_fg launcher` fails on a run where the app did exactly what it
# should. What YouTube happened to be playing is not the code under test, so the case turns
# YouTube's PiP off for its own duration. This case is about Home revoking a grant; PiP has its
# own classification (PipOnly) and its own tests.
youtube_pip_off() {
  SAVED_YT_PIP="$(appop_mode PICTURE_IN_PICTURE "$YOUTUBE_PKG")"
  ash appops set "$YOUTUBE_PKG" PICTURE_IN_PICTURE ignore >/dev/null 2>&1
  YT_PIP_CHANGED=1
}

youtube_pip_restore() {
  [[ "$YT_PIP_CHANGED" -eq 1 ]] || return 0
  # "" means the op was never set on the package (`appops get` prints "No operations."), and
  # `default` is what puts it back to exactly that.
  ash appops set "$YOUTUBE_PKG" PICTURE_IN_PICTURE "${SAVED_YT_PIP:-default}" >/dev/null 2>&1
  YT_PIP_CHANGED=0
}

# Is the phone actually awake and past the keyguard RIGHT NOW?
#
# Two separate facts and both are needed: `mWakefulness=Dozing` with `mDreamingLockscreen=false`
# is a dark screen nobody can drive, and an awake screen still showing the PIN pad drives nothing
# but the PIN pad. A missing `mDreamingLockscreen` line is read as "not locked", because the
# question this asks is "is the keyguard in the way", and absence of evidence for a keyguard is
# the right default on an OS version that does not print it.
# NOT `… | grep -q …`, and this is the whole reason this helper reads the way it does.
# This script runs under `set -o pipefail`. `grep -q` exits the moment it MATCHES, which SIGPIPEs
# the `dumpsys` still writing upstream, so the pipeline's status is 141 and a SUCCESSFUL match
# reads as a failure. Measured: this guard refused to start against a phone that was awake and
# unlocked, twice in a row. The rest of the file sidesteps it by ending in `>/dev/null` (which
# reads the stream to EOF) or by grepping a FILE; here the answer is simply not to pipe at all.
screen_is_usable() {
  local power window
  power="$(ash dumpsys power 2>/dev/null | tr -d '\r')"
  window="$(ash dumpsys window 2>/dev/null | tr -d '\r')"
  case "$power" in *"mWakefulness=Awake"*) ;; *) return 1 ;; esac
  case "$window" in *"mDreamingLockscreen=true"*) return 1 ;; esac
  return 0
}

# Wake the phone, dismiss the keyguard, and hold both. Returns 1 if it could not.
#
# The PIN lives in `~/bin/astra-pixel-unlock.sh` (private, never commit it) — the lock screen is never a
# reason to stop and wait for a human. Two attempts, because the helper's own wake can race a
# device that is mid-doze.
wake_and_unlock() {
  local i
  for i in 1 2; do
    "${HOME}/bin/astra-pixel-unlock.sh" >/dev/null 2>&1 ||
      warn "unlock helper reported a problem (attempt ${i})"
    ash settings put system screen_off_timeout 1800000 >/dev/null 2>&1
    ash svc power stayon true >/dev/null 2>&1
    sleep 2
    screen_is_usable && return 0
    warn "the screen is still asleep or behind the keyguard; retrying the unlock"
  done
  return 1
}

# The startup gate: refuse to run at all against a phone nobody can see.
#
# THE UNLOCK USED TO BE A `|| warn`, and that is how a whole run is wasted: on 2026-09-29 the phone
# was dozing on its lock screen, the run warned and carried on, and every case failed against a
# BLACK SCREEN — a full table of FAILs whose screenshots show nothing, which is indistinguishable
# from a real regression until someone opens the album. A gate that knows it might be blind must
# not start; dying here costs one line instead of twenty minutes and a false bug report.
pin_screen() {
  wake_and_unlock ||
    die "the phone will not wake/unlock, so every case would run against a black screen and FAIL for the wrong reason. Run ~/bin/astra-pixel-unlock.sh by hand and look at the device."
  info "Screen pinned (awake, unlocked, stayon, 30-minute timeout)."
}

# ─── Grants ───────────────────────────────────────────────────────────────────
# The OS-level route, not the UI one: onboarding's permission screens are a Play-policy
# surface and the `setup` flow still walks them, but a Maestro flow cannot drive the
# system accessibility Settings list reliably, so the grant itself is set here.

# Bound means Nudge is on the `Bound services:` line ITSELF. That line names a service by its
# label (`Service[label=Nudge - App Blocker, ...]`), never by class; the class name is on the
# `Enabled services:` line just below it. The old `grep -A3 'Bound services' | grep
# NudgeAccessibilityService` therefore matched the ENABLED line, so it said "bound" whenever the
# grant was on, including while a UiAutomation session had suppressed the service (the exact
# state it was meant to catch). Same rule as qa-driver's DeviceText.isNudgeBound.
a11y_is_bound() {
  ash dumpsys accessibility 2>/dev/null |
    tr -d '\r' | grep -m1 'Bound services:' | grep -q 'label=Nudge'
}

# Turns the accessibility grant OFF, and PROVES it went off. Returns 1 if it could not.
#
# `ash settings put secure enabled_accessibility_services ""` DOES NOT WORK and does not say so
# usefully: `adb shell` joins argv with spaces without re-quoting, so the empty token vanishes,
# `settings` receives three arguments and answers `Bad arguments` on stderr with exit 255 — and
# the key is left untouched. Measured. The value has to be quoted for the DEVICE's shell, i.e.
# passed as ONE string.
#
# This cost two false failures: `notif-idle` reported "the ongoing notification did NOT update
# after the accessibility grant was revoked — it is claiming Nudge is active while it is not",
# which reads exactly like issue #23, on a build where the grant had never been revoked at all
# (the logcat capture showed the service still logging happily throughout). Hence the
# verification: A FAULT-INJECTION TEST MUST CONFIRM THE FAULT TOOK EFFECT BEFORE ASSERTING ON
# THE REACTION, or it invents product bugs. "Could not inject the fault" and "the app ignored
# the fault" must never be reported by the same message.
revoke_a11y() {
  local out i
  out="$(ash "settings put secure enabled_accessibility_services ''" 2>&1)"
  if [[ -n "$out" ]]; then
    fail "could not clear enabled_accessibility_services: ${out}"
    return 1
  fi
  for ((i = 0; i < 10; i++)); do
    a11y_is_bound || return 0
    sleep 1
  done
  fail "FAULT NOT INJECTED: the accessibility service is still bound after clearing the setting — this is a harness problem, NOT an app problem"
  return 1
}

# Re-establish ONLY the accessibility grant, and prove it bound. Touches no appops.
#
# The narrow sibling of `ensure_grants`, and the distinction is load-bearing: `apply_grants` sets
# `SYSTEM_ALERT_WINDOW allow`, so calling the composite helper from `refusal-alert` UNDID the very
# denial that case injects — and since that permission is the foreground-service-start exemption,
# the start then succeeded and the snapshot came back completely healthy
# (`monitorRunning=true … notify=none dismiss=true`), i.e. no fault to report. A fault-injection
# test must not call a helper that restores more state than it needs.
ensure_a11y_bound() {
  local attempt i
  for attempt in 1 2 3; do
    ash settings put secure enabled_accessibility_services "$A11Y_COMPONENT" >/dev/null 2>&1
    ash settings put secure accessibility_enabled 1 >/dev/null 2>&1
    for ((i = 0; i < 15; i++)); do
      a11y_is_bound && break
      sleep 1
    done
    a11y_is_bound || continue
    sleep 4
    a11y_is_bound && return 0
  done
  return 1
}

apply_grants() {
  ash settings put secure enabled_accessibility_services "$A11Y_COMPONENT" >/dev/null 2>&1
  ash settings put secure accessibility_enabled 1 >/dev/null 2>&1
  ash appops set "$APP_ID" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1
  ash appops set "$APP_ID" GET_USAGE_STATS allow >/dev/null 2>&1
  ash pm grant "$APP_ID" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
}

# Applies the grants and proves they STUCK.
#
# The re-check is not belt-and-braces, it is the whole point. Measured on the bench:
# `pm clear` deletes `enabled_accessibility_services` outright, and a `settings put` issued
# straight afterwards binds the service — and is then silently PRUNED again the moment the
# app is first launched, because AccessibilityManagerService re-reads the setting against an
# installed-services snapshot our write had raced. Observed at 23:36:54 with MainActivity in
# front, ~11s after a confirmed-bound grant. A single apply-and-check therefore reports
# success for a device that is unprotected by the time the first case runs.
ensure_grants() {
  local attempt
  for attempt in 1 2 3; do
    apply_grants
    local i
    for i in $(seq 1 15); do
      a11y_is_bound && break
      sleep 1
    done
    if ! a11y_is_bound; then
      warn "attempt ${attempt}: accessibility service did not bind within 15s"
      continue
    fi
    # Give the OS the window in which it does the pruning, then look again.
    sleep 4
    if a11y_is_bound; then
      info "Accessibility service bound (stable after attempt ${attempt})."
      return 0
    fi
    warn "attempt ${attempt}: the grant was pruned after binding; re-applying"
  done
  fail "accessibility service would not stay bound after 3 attempts"
  return 1
}

# ─── APK resolution + install ─────────────────────────────────────────────────
expected_version_code() {
  if [[ -n "${EXPECT_VERSION_CODE:-}" ]]; then printf '%s' "$EXPECT_VERSION_CODE"; return; fi
  sed -n 's/.*versionCode *= *\([0-9]\+\).*/\1/p' "${REPO_ROOT}/app/build.gradle.kts" | head -1
}

installed_version_code() {
  ash dumpsys package "$APP_ID" 2>/dev/null | tr -d '\r' |
    sed -n 's/.*versionCode=\([0-9]\+\).*/\1/p' | head -1
}

installed_version_name() {
  ash dumpsys package "$APP_ID" 2>/dev/null | tr -d '\r' |
    sed -n 's/.*versionName=\(.*\)/\1/p' | head -1
}

install_apk() {
  case "$APK" in
    installed)
      info "APK=installed — driving the build already on the device."
      ;;
    main)
      info "Downloading nudge-main.apk from the main-latest prerelease …"
      gh release download main-latest --repo "$GH_REPO" --pattern 'nudge-main.apk' \
        --dir "$WORK" --clobber >/dev/null || die "gh release download (main-latest) failed"
      do_install "${WORK}/nudge-main.apk"
      ;;
    release)
      # THE RELEASE OF **THIS** VERSION, not "whatever the newest tag happens to be".
      #
      # `[0].tagName` was wrong and would silently downgrade the bench: while CI is still
      # building the tag you just pushed, the newest v* release is the PREVIOUS version, so
      # `APK=release` fetched v1.18.2 / versionCode 55 and then died on a versionCode check
      # against a working tree that says 56 — after installing it. A restore step that leaves
      # the device on the wrong build and calls it a failure is worse than refusing to start.
      local want_name tag
      want_name="$(sed -n 's/.*versionName *= *"\([^"]*\)".*/\1/p' \
                   "${REPO_ROOT}/app/build.gradle.kts" | head -1)"
      tag="v${want_name}"
      info "Resolving the release for this working tree: ${tag}"
      if ! gh release view "$tag" --repo "$GH_REPO" >/dev/null 2>&1; then
        die "release ${tag} does not exist yet on ${GH_REPO} (CI may still be building it). Wait for it, or use APK=main for the rolling main-latest build, which tracks this commit."
      fi
      gh release download "$tag" --repo "$GH_REPO" --pattern '*.apk' \
        --dir "$WORK" --clobber >/dev/null || die "gh release download ($tag) failed"
      do_install "$(find "$WORK" -maxdepth 1 -name '*.apk' | head -1)"
      ;;
    debug)
      # Refuse BEFORE a multi-minute gradle build when the answer is already known: the bench
      # carries a non-debug key and nobody opted in. The full signer comparison still runs in
      # do_install (two debug keys from different machines are also incompatible).
      read_installed_cert
      if [[ "$ALLOW_CERT_SWITCH" != "1" && -n "$INSTALLED_CERT_DN" ]] &&
         ! signer_is_debug "$INSTALLED_CERT_DN"; then
        fail "$(cert_refusal_message "$(signer_label "$INSTALLED_CERT_DN")" \
          "the DEBUG key (CN=Android Debug), from assembleDebug" "$(rerun_cmd)")"
        exit 2
      fi
      info "Building assembleDebug locally …"
      ( cd "$REPO_ROOT" && ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}" \
        ./gradlew --quiet assembleDebug ) || die "assembleDebug failed"
      do_install "${REPO_ROOT}/app/build/outputs/apk/debug/app-debug.apk"
      ;;
    *)
      [[ -f "$APK" ]] || die "APK=$APK is neither a mode (main|release|installed|debug) nor a file"
      do_install "$APK"
      ;;
  esac

  ash pm list packages 2>/dev/null | tr -d '\r' | grep -x "package:${APP_ID}" >/dev/null ||
    die "$APP_ID is not installed"

  local got want
  got="$(installed_version_code)"
  want="$(expected_version_code)"
  info "Installed: versionName=$(installed_version_name) versionCode=${got} (expected ${want})"
  if [[ "${SKIP_VERSION_CHECK:-0}" != "1" && -n "$want" && "$got" != "$want" ]]; then
    die "versionCode mismatch: device has ${got}, this checkout expects ${want}. Set SKIP_VERSION_CHECK=1 to override."
  fi
}

# ─── Signing-key guard (logic + messages in scripts/cert-guard.sh) ─────────────
# The installed signer, read once per run: pulling base.apk is a ~20MB copy over Wi-Fi, and
# both the APK=debug early refusal and do_install need it. Reset after every install.
INSTALLED_CERT_READ=0
INSTALLED_CERT_SHA=""   # digest · "none" = not installed · "" = installed but unreadable
INSTALLED_CERT_DN=""
# Set once a debug-signed APK is on the bench, so the EXIT trap can say how to put it back,
# on every exit path (a FAILing run leaves the debug build there just the same).
LEFT_DEBUG_ON_BENCH=0

rerun_cmd() { printf 'APK=%s scripts/device-qa.sh %s' "$APK" "${QA_TARGET:-all}"; }

read_installed_cert() {
  [[ "$INSTALLED_CERT_READ" -eq 1 ]] && return 0
  local pulled="${WORK}/installed-base.apk" rc=0
  rm -f "$pulled"
  pull_installed_apk "$ADB_SERIAL" "$APP_ID" "$pulled" || rc=$?
  case $rc in
    0) INSTALLED_CERT_SHA="$(apk_signer_sha256 "$pulled")"
       INSTALLED_CERT_DN="$(apk_signer_dn "$pulled")" ;;
    1) INSTALLED_CERT_SHA="none"; INSTALLED_CERT_DN="" ;;
    *) INSTALLED_CERT_SHA=""; INSTALLED_CERT_DN=""
       warn "could not pull the installed APK to read its signer" ;;
  esac
  INSTALLED_CERT_READ=1
}

# preflight_cert <apk>, compare signers, then refuse, or (opted in) uninstall loudly.
preflight_cert() {
  local apk="$1" incoming_sha incoming_dn decision from to
  read_installed_cert
  incoming_sha="$(apk_signer_sha256 "$apk")"
  incoming_dn="$(apk_signer_dn "$apk")"
  decision="$(cert_decision "$INSTALLED_CERT_SHA" "$incoming_sha" "$ALLOW_CERT_SWITCH")"
  from="$(signer_label "$INSTALLED_CERT_DN")"
  to="$(signer_label "$incoming_dn")"
  case "$decision" in
    fresh|same) info "Signing key: ${decision} (${to})" ;;
    unknown) warn "could not compare signing keys (is apksigner on PATH?); relying on adb's own check" ;;
    refuse) fail "$(cert_refusal_message "$from" "$to" "$(rerun_cmd)")"; exit 2 ;;
    switch)
      cert_switch_banner "$from" "$to" >&2
      ash pm uninstall "$APP_ID" >/dev/null 2>&1 || true
      ;;
  esac
}

do_install() {
  local apk="$1"
  [[ -f "$apk" ]] || die "APK not found: $apk"
  preflight_cert "$apk"
  info "Installing $(basename "$apk") …"
  local out
  out="$(adbs install -r -d "$apk" 2>&1)"
  if [[ "$out" == *INSTALL_FAILED_UPDATE_INCOMPATIBLE* ]]; then
    # The preflight could not read a signer (or the device disagrees with it). Same opt-in:
    # never uninstall across keys unless asked to.
    if [[ "$ALLOW_CERT_SWITCH" != "1" ]]; then
      fail "$(update_incompatible_message)"
      exit 2
    fi
    cert_switch_banner "the installed build's key" "$(signer_label "$(apk_signer_dn "$apk")")" >&2
    ash pm uninstall "$APP_ID" >/dev/null 2>&1 || true
    out="$(adbs install "$apk" 2>&1)"
  elif ! grep -q 'Success' <<<"$out"; then
    # Same key, so not a key switch (e.g. INSTALL_FAILED_VERSION_DOWNGRADE on a
    # non-debuggable build). Uninstalling still wipes bench state, so say so.
    warn "install -r failed: ${out}"
    warn "retrying after uninstall (same signing key), this WIPES the bench's Nudge state"
    ash pm uninstall "$APP_ID" >/dev/null 2>&1 || true
    out="$(adbs install "$apk" 2>&1)"
  fi
  grep -q 'Success' <<<"$out" || die "install failed: ${out}"
  INSTALLED_CERT_READ=0
  if signer_is_debug "$(apk_signer_dn "$apk")"; then LEFT_DEBUG_ON_BENCH=1; else LEFT_DEBUG_ON_BENCH=0; fi
  # `install -r` leaves the OLD code running in the current process; force-stop so the
  # next launch is unambiguously the build we just pushed.
  ash am force-stop "$APP_ID" >/dev/null 2>&1
}

# ─── Laptop load sampler ──────────────────────────────────────────────────────
# Anti's question was "does this make the laptop laggy", so we measure the real thing:
# instantaneous CPU% of the Maestro JVM from /proc deltas (ps's %cpu is a lifetime
# average and would under-report a peak by an order of magnitude) plus its peak RSS.
start_sampler() {
  cat >"${WORK}/sampler.sh" <<'SAMPLER'
#!/usr/bin/env bash
# args: outfile interval_secs
# Emits one line per sample: "<group> <cpu_pct_of_one_core> <rss_kib> <ncpu> <sysbusy_pct>"
#
# CPU% is computed from /proc/<pid>/stat DELTAS, not from `ps -o %cpu`: ps reports a LIFETIME
# average, which for a JVM that spikes then idles under-reports the peak by an order of
# magnitude — and the peak is precisely what "does this make the laptop laggy" is asking about.
# Groups are summed per sample, because the harness's cost is spread over the maestro JVM
# plus a fleet of short-lived adb clients, and either alone understates it.
out="$1"; iv="${2:-2}"
clk=$(getconf CLK_TCK); ncpu=$(nproc)
declare -A prev_t prev_w
prev_idle=0; prev_tot=0
group_of() { case "$1" in *maestro*|*java*) echo maestro ;; *adb*) echo adb ;; *) echo other ;; esac; }

while :; do
  # Whole-machine busy%, so the report can say what share of the laptop this run used.
  read -ra c < /proc/stat
  idle=$(( ${c[4]} + ${c[5]} )); tot=0
  for v in "${c[@]:1:8}"; do tot=$(( tot + v )); done
  sysbusy=0
  if (( prev_tot > 0 && tot > prev_tot )); then
    sysbusy=$(awk -v di=$(( idle - prev_idle )) -v dt=$(( tot - prev_tot )) \
      'BEGIN{printf "%.1f", (1 - di/dt) * 100}')
  fi
  prev_idle=$idle; prev_tot=$tot

  declare -A cpu_sum rss_sum
  cpu_sum=(); rss_sum=()
  for pid in $(pgrep -f '[m]aestro|[a]db' 2>/dev/null); do
    st="/proc/${pid}/stat"; [[ -r "$st" ]] || continue
    cmd="$(tr '\0' ' ' < "/proc/${pid}/cmdline" 2>/dev/null)"
    g="$(group_of "$cmd")"
    read -ra f < "$st" || continue
    ticks=$(( ${f[13]:-0} + ${f[14]:-0} ))   # utime + stime (1-indexed 14,15)
    now=$(date +%s%3N)
    if [[ -n "${prev_t[$pid]:-}" ]]; then
      dt=$(( now - prev_w[$pid] )); dticks=$(( ticks - prev_t[$pid] ))
      if (( dt > 0 )); then
        cpu_sum[$g]=$(awk -v a="${cpu_sum[$g]:-0}" -v d="$dticks" -v c="$clk" -v t="$dt" \
          'BEGIN{printf "%.1f", a + (d/c)/(t/1000)*100}')
      fi
    fi
    rss=$(awk '/^VmRSS:/{print $2}' "/proc/${pid}/status" 2>/dev/null)
    rss_sum[$g]=$(( ${rss_sum[$g]:-0} + ${rss:-0} ))
    prev_t[$pid]=$ticks; prev_w[$pid]=$now
  done
  for g in "${!rss_sum[@]}"; do
    echo "${g} ${cpu_sum[$g]:-0} ${rss_sum[$g]} ${ncpu} ${sysbusy}" >> "$out"
  done
  sleep "$iv"
done
SAMPLER
  chmod +x "${WORK}/sampler.sh"
  : >"$SAMPLER_FILE"
  nohup "${WORK}/sampler.sh" "$SAMPLER_FILE" 2 >/dev/null 2>&1 &
  SAMPLER_PID=$!
}

report_load() {
  if [[ ! -s "$SAMPLER_FILE" ]]; then
    echo "laptop load: not sampled"
    return
  fi
  awk '
    { g=$1
      if ($2+0 > pc[g]) pc[g]=$2+0
      if ($3+0 > pr[g]) pr[g]=$3+0
      s[g]+=$2+0; n[g]++
      ncpu=$4
      if ($5+0 > peaksys) peaksys=$5+0
      syssum+=$5+0; sysn++
    }
    END {
      printf "laptop load (%d cores, sampled every 2s):\n", ncpu
      for (g in pc)
        printf "  %-8s peak %6.1f%% of one core (%4.1f%% of the machine), mean %5.1f%%, peak RSS %5.0f MiB\n",
               g, pc[g], pc[g]/ncpu, s[g]/n[g], pr[g]/1024
      printf "  whole machine: peak %.1f%% busy, mean %.1f%% busy\n", peaksys, (sysn ? syssum/sysn : 0)
    }' "$SAMPLER_FILE"
}

# ─── Maestro ──────────────────────────────────────────────────────────────────
run_flow() { # flow-file [extra maestro args…]
  local flow="$1"; shift
  [[ -f "${REPO_ROOT}/${flow}" ]] || { fail "missing flow ${flow}"; return 1; }
  ( cd "$REPO_ROOT" && "$MAESTRO_BIN" --udid "$ADB_SERIAL" test "$@" "$flow" )
}

archive_screenshots() {
  mkdir -p "$ALBUM"
  [[ "${KEEP_SCREENSHOTS_IN_REPO:-0}" == "1" ]] && return 0
  # Maestro's takeScreenshot writes PNGs into the CWD. MOVE them out so they never
  # litter the working tree, then also copy Maestro's own failure screenshots.
  find "$REPO_ROOT" -maxdepth 1 -name '*.png' -exec mv -f {} "$ALBUM/" \; 2>/dev/null
  local last
  last="$(find "${HOME}/.maestro/tests" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort | tail -1)"
  [[ -n "$last" ]] && find "$last" -name '*.png' -exec cp -f {} "$ALBUM/" \; 2>/dev/null
  return 0
}

# ─── logcat capture ───────────────────────────────────────────────────────────
start_logcat() {
  stop_logcat
  ash logcat -c >/dev/null 2>&1 || true
  : >"$LOGCAT_FILE"
  nohup adb -s "$ADB_SERIAL" logcat -v time >>"$LOGCAT_FILE" 2>&1 &
  LOGCAT_PID=$!
  sleep 1
}

# ══════════════════════════════════════════════════════════════════════════════
# Element-located UI driving, and the logcat DECISION oracle
# ══════════════════════════════════════════════════════════════════════════════
#
# WHY THIS IS NOT MAESTRO — read before "modernising" any of it.
#
# Maestro (and every other UiAutomator-based driver) connects a `UiAutomation` session, and
# Android SUPPRESSES ALL OTHER ACCESSIBILITY SERVICES for as long as one is connected unless
# the client passes `FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES`, which Maestro's driver does
# not. Nudge IS an accessibility service. Measured on the bench, unambiguously:
#
#   during a Maestro session:  `Bound services:{}` · YouTube opens instantly ·
#                              ZERO evaluation lines in logcat · no block
#   after it exits:            service bound · YouTube blocked for 5s · 6 evaluation lines
#
# So a Maestro flow cannot observe Nudge blocking ANYTHING: it disables the feature under
# test. It fails as a flaky-looking assertion, which is presumably why this harness did not
# already exist. `.maestro/nudge-setup.yaml` is kept because it drives only Nudge's OWN UI
# (onboarding, Settings, the backup import) where no blocking is involved.
#
# A BARE `uiautomator dump` is a different matter and was measured too: the session is
# short-lived, `Bound services` stays populated across repeated dumps, and a block already on
# screen completes and grants passthrough normally. So reading the tree is safe; holding a
# driver session open is not.
#
# The oracle is therefore stronger than a text assertion would have been:
#   · `dumpsys activity activities` → which activity is in front (no a11y involved at all)
#   · logcat, e.g. `block package=… reason=delay_rule delaySeconds=5` from BlockEngine →
#     WHICH RULE fired, not merely that something appeared
#   · `uiautomator dump` → the on-screen copy, and the tap targets
# Taps are `input tap` at coordinates DERIVED AT RUNTIME from the dumped node's bounds —
# element-located, never hardcoded geometry.

ui_dump() { # prints the uiautomator XML of whatever is on screen
  ash uiautomator dump /sdcard/nudge-qa-dump.xml >/dev/null 2>&1
  ash cat /sdcard/nudge-qa-dump.xml 2>/dev/null | tr -d '\r'
}

# Writes the node-locator helper once. Python because an XML attribute soup is exactly what
# regex-in-shell gets wrong, and python3 is a hard dependency of this laptop anyway.
write_locator() {
  cat >"${WORK}/locate.py" <<'PYEOF'
"""Print "<cx> <cy>" for the first node whose text or content-desc EXACTLY equals the
needle, else nothing. Exact match on purpose: "Delay" must not select "Delay Duration",
and "5s" must not select "15s"."""
import re
import sys

xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
needle = sys.argv[2]
for attrs in re.findall(r"<node([^>]*)>", xml):
    def attr(name):
        m = re.search(r'\b%s="([^"]*)"' % name, attrs)
        return m.group(1) if m else ""
    if needle not in (attr("text"), attr("content-desc")):
        continue
    b = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", attr("bounds") or "")
    if not b:
        continue
    x1, y1, x2, y2 = (int(g) for g in b.groups())
    print((x1 + x2) // 2, (y1 + y2) // 2)
    break
PYEOF
}

UI_XML=""
ui_snapshot() { UI_XML="${WORK}/ui.xml"; ui_dump >"$UI_XML"; }

# Is this exact string on screen right now? (Uses the last snapshot.)
ui_has() { grep -qF "\"$1\"" "$UI_XML" 2>/dev/null; }

ui_wait_text() { # text timeout_secs
  local needle="$1" timeout="${2:-15}" i
  for ((i = 0; i < timeout; i++)); do
    ui_snapshot
    ui_has "$needle" && return 0
    sleep 1
  done
  return 1
}

ui_tap_text() { # text [timeout_secs] — locate and tap in ONE pass, retrying until timeout
  #
  # Locating and tapping must share ONE snapshot. The first version waited for the text with
  # `ui_wait_text` and then re-dumped inside the tap — two dumps, ~2-3s apart — and against a
  # 5-second delay overlay the target was routinely gone by the second one ("cannot tap 'I
  # changed my mind': not on screen" on a screen where it had just been seen). Tapping the
  # coordinates from the snapshot that found the node removes that race.
  local needle="$1" timeout="${2:-15}" xy i
  for ((i = 0; i < timeout; i++)); do
    ui_snapshot
    xy="$(python3 "${WORK}/locate.py" "$UI_XML" "$needle")"
    if [[ -n "$xy" ]]; then
      # shellcheck disable=SC2086
      ash input tap $xy >/dev/null 2>&1
      sleep 1
      return 0
    fi
    sleep 1
  done
  fail "cannot tap '${needle}': not on screen within ${timeout}s"
  return 1
}

# The end of a wait: with "Ask before opening" on (the default) nothing opens until Continue is
# tapped (#213). Not for a case that must not dump the screen; see bounce_settings_json.
continue_into() { # package timeout_secs
  ui_tap_text "Continue" "${2:-30}" && wait_fg "$1" 15
}

go_home() {
  ash input keyevent KEYCODE_HOME >/dev/null 2>&1
  sleep 2
}

wait_fg() { # package timeout_secs
  local want="$1" timeout="${2:-20}" i
  for ((i = 0; i < timeout; i++)); do
    [[ "$(foreground_package)" == "$want" ]] && return 0
    sleep 1
  done
  return 1
}

shot() { # name — a screenshot straight into the album, no Maestro involved
  ash screencap -p /sdcard/nudge-qa-shot.png >/dev/null 2>&1
  adbs pull /sdcard/nudge-qa-shot.png "${ALBUM}/$1.png" >/dev/null 2>&1
}

# For a read or wait that missed: the screen and the dump it was read from, side by side in the
# album, so the miss can be diagnosed after the run instead of re-driven. Never fails the caller.
qa_evidence() { # tag
  local f
  f="${1}-$(date +%H%M%S)"
  shot "$f"
  [[ -n "${UI_XML:-}" && -f "$UI_XML" ]] && cp "$UI_XML" "${ALBUM}/${f}.xml" 2>/dev/null
  warn "evidence: ${ALBUM}/${f}.png (+ .xml)"
  return 0
}

scroll_to_text() { # text max_swipes — swipe up until the text is on screen
  local needle="$1" tries="${2:-6}" i
  for ((i = 0; i < tries; i++)); do
    ui_snapshot
    ui_has "$needle" && return 0
    ash input swipe 540 1500 540 700 300 >/dev/null 2>&1
    sleep 1
  done
  ui_snapshot
  ui_has "$needle"
}

# Puts Nudge on its DASHBOARD, wherever it happened to be.
#
# Nudge is a single-activity Compose app, so a plain launch resumes whatever screen it last
# showed — which no case may assume (a step that depends on where its predecessor stopped is
# a latent order dependency). `nudge.nav_route` is the app's own widget deep-link extra
# (ui/widget/WidgetDeepLink.kt) and "home" is in its allowlist, so this is a supported entry
# point rather than a test-only back door.
nudge_route_home() {
  ash am start -n "${APP_ID}/${NAMESPACE}.MainActivity" \
    --es nudge.nav_route home >/dev/null 2>&1
  sleep 3
  # The deep link is not always enough: a resumed MainActivity already on `home`'s back stack
  # can consume the intent without popping the Compose stack, leaving a sub-screen in front.
  #
  # The predicate is "IS A BACK CONTROL PRESENT", not "can I see some dashboard content". Every
  # sub-screen's TopAppBar has `navigationIcon = IconButton { Icon(ArrowBack, "Back") }`; the
  # dashboard's (HomeScreen.kt) has no navigationIcon at all. Probing for dashboard CONTENT
  # instead is the bug this comment exists to prevent: "Quick Actions" and "Manage Apps" are
  # both BELOW THE FOLD, so on a freshly-cleared dashboard neither was found, four Back presses
  # fired, and the app was closed — which failed walkaway-count and daily-limit-refresh in the
  # first full run with "could not read the week summary".
  local i
  for ((i = 0; i < 4; i++)); do
    ui_snapshot
    ui_has "Back" || return 0     # no Back control => we are on the dashboard
    ash input keyevent KEYCODE_BACK >/dev/null 2>&1
    sleep 1
  done
  return 0
}

# Count matches in the logcat capture started by start_logcat.
# NOT `grep -c … || echo 0`: grep -c already prints 0 when there is no match AND exits 1, so
# the fallback appends a SECOND zero and every arithmetic comparison downstream dies with
# `((: 0\n0 > 0: syntax error`.
log_count() {
  local n
  n="$(grep -cF "$1" "$LOGCAT_FILE" 2>/dev/null)"
  printf '%s' "${n:-0}"
}

log_count_re() { # same, for a pattern that needs a regex
  local n
  n="$(grep -cE "$1" "$LOGCAT_FILE" 2>/dev/null)"
  printf '%s' "${n:-0}"
}

# Brings Nudge to the foreground, wherever it was. The lighter sibling of `nudge_route_home`,
# and NOT a duplicate of it: `refusal-alert` only needs MainActivity to become VISIBLE (that
# visibility is itself the legal foreground moment that lets the service restart), not to be on
# any particular screen — so it must not pay for the route deep-link and the Back-press probing.
#
# Deliberately does NOT force-stop Nudge first.
#
# `am force-stop dev.astraedus.nudge` leaves the accessibility service UNBOUND and Android
# does not rebind it — measured on the bench: after a force-stop, a YouTube launch produced
# no evaluation at all and `Bound services:{}` stayed empty until the grant was re-applied.
# So a force-stop here would silently disarm every later case. The dashboard's ViewModels
# re-collect on resume, so a plain launch already shows current data.
launch_nudge_home() {
  ash monkey -p "$APP_ID" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 3
}

# The dashboard's week summary renders ONE string, "<n> blocked · <m> walked away"
# (ui/screens/home/HomeScreen.kt), which is why it is the anchor rather than the
# "Blocked" stat tile: the tile's label and value are separate semantics nodes and a
# second tile carries the same label.
read_blocked_counts() { # -> "<blocked> <walkedaway>", empty if not found
  local dump i out
  for i in 1 2 3 4; do
    dump="$(ui_dump)"
    out="$(grep -o '[0-9]\+ blocked · [0-9]\+ walked away' <<<"$dump" | head -1)"
    if [[ -n "$out" ]]; then
      awk '{print $1, $4}' <<<"$out"
      return 0
    fi
    ash input swipe 540 1500 540 700 300 >/dev/null 2>&1
    sleep 1
  done
  return 1
}

has_watchdog_receiver() {
  ash dumpsys package "$APP_ID" 2>/dev/null | tr -d '\r' | grep 'WatchdogDebugReceiver' >/dev/null
}

nudge_notif_records() { # prints "<count> <mUpdateTimeMs of id=1>"
  # The count spans EVERY Nudge notification (one appearing or vanishing while idle is a finding in
  # itself). The timestamp must be the ONGOING one's: id 1, NudgeMonitorService's status
  # notification. Nudge posts others (id 2 protection alert, 3 bounce check-in, 4 usage reminder),
  # and `dumpsys` promises no order between them: on 2026-10-15 a lingering id=4 reminder was listed
  # BEFORE id=1, "first Nudge record" read the reminder's never-moving mUpdateTimeMs, and notif-idle
  # failed "did NOT update after the grant was revoked" on a build whose id=1 had updated.
  # The record's own header names its id (`pkg=… user=… id=1 `). Every header re-decides `want`, so
  # an id=1 record with no timestamp line cannot lend its neighbour's.
  local d count upd
  d="$(ash dumpsys notification --noredact 2>/dev/null | tr -d '\r')"
  count="$(grep -c "NotificationRecord.*pkg=${APP_ID} " <<<"$d")"
  upd="$(notif_update_ms_in "$d" 1)"
  echo "${count:-0} ${upd:-0}"
}

# mUpdateTimeMs of Nudge's notification <id> in a `dumpsys notification --noredact` text, or nothing.
# One parser for every id (see nudge_notif_records for why the header's own id decides, and why
# `id=1 ` keeps its trailing space: id=10 / id=11 are not id=1).
notif_update_ms_in() { # <dump text> <id>
  awk -v pkg="$APP_ID" -v id="$2" '
      /NotificationRecord\(/ { want = ($0 ~ ("pkg=" pkg " user=[^ ]* id=" id " ")) }
      want && /mUpdateTimeMs=/ { sub(/.*mUpdateTimeMs=/, ""); print $1; exit }
    ' <<<"$1"
}

nudge_notif_update_ms() { # <id> -> its mUpdateTimeMs, 0 when Nudge has no such notification
  local d upd
  d="$(ash dumpsys notification --noredact 2>/dev/null | tr -d '\r')"
  upd="$(notif_update_ms_in "$d" "$1")"
  echo "${upd:-0}"
}

# ═══════════════════════════════════════════════════════════════════════════════
# CASES
# ═══════════════════════════════════════════════════════════════════════════════

# Pushes <local file> to <device path> in /sdcard/Download so Nudge's Import-backup picker lists it
# FIRST. The picker sorts newest-first and `adb push` keeps the LOCAL mtime, so the committed
# fixture (mtime = whenever it was checked out) sank below the fold behind the other Download files
# and `setup` failed three nights running. Touching the DEVICE copy to "now" fixes the ordering at
# its source without moving or deleting anything else in Download. The path is one quoted string
# for the device shell (see device_clock).
push_to_download() { # local_file device_path
  adbs push "$1" "$2" >/dev/null 2>&1 || return 1
  ash "touch '$2'" >/dev/null 2>&1
  ash am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
    -d "file://$2" >/dev/null 2>&1
}

push_fixture() {
  push_to_download "${REPO_ROOT}/.maestro/fixtures/rules.json" "$FIXTURE_DEVICE_PATH" ||
    { fail "could not push the rule fixture to the device"; return 1; }
  info "fixture pushed: ${FIXTURE_DEVICE_PATH}"
}

case_setup() {
  push_fixture || return 1
  info "pm clear — every case starts from a first-run install."
  rm -f "$BOUNDARY_LAST_END_FILE"  # pm clear drops the boundary rules the record describes
  ash pm clear "$APP_ID" >/dev/null 2>&1
  sleep 2
  # `pm clear` RAISES THE KEYGUARD, and it does it with the screen still on, so nothing downstream
  # looks obviously broken — the Maestro flow below just asserts against a lock screen and reports
  # "Mindful app usage through gentle friction is not visible", which reads as an onboarding
  # regression. Measured on the bench, sampling every 5s across this line:
  #   14:40:07  wake=Awake stayOn=7 keyguard=false fg=com.google.android.calculator
  #   14:40:13  wake=Awake stayOn=7 keyguard=true  fg=
  # Clearing the data of the app that owns the running accessibility service is enough to do it.
  # So the unlock is re-asserted HERE rather than only once at startup.
  wake_and_unlock || { fail "pm clear left the phone behind the keyguard and it would not unlock"; return 1; }
  ensure_grants || return 1
  # Chrome too: a link opened from YouTube is a Chrome tab INSIDE YouTube's task, and it stays on
  # top of every later YouTube launch, so YouTube never comes to the front.
  ash am force-stop com.android.chrome >/dev/null 2>&1
  ash am force-stop "$YOUTUBE_PKG" >/dev/null 2>&1
  ash am force-stop "$LIMIT_PKG" >/dev/null 2>&1
  run_flow .maestro/nudge-setup.yaml || return 1
  # The first launch after `pm clear` is what prunes the accessibility grant (see
  # `ensure_grants`), and that launch happens INSIDE the flow above — so the grant is
  # re-established here, after it, rather than merely asserted. Blocking is dead without
  # it, and every later case would fail for the wrong reason.
  ensure_grants || return 1
  CASE_NOTE="onboarding walked, 2 fixture rules imported, debug logging on"
  return 0
}

foreground_package() {
  ash dumpsys activity activities 2>/dev/null | tr -d '\r' |
    sed -n 's/.*mResumedActivity.*u0 \([^/]*\)\/.*/\1/p' | head -1
}


# ── delay-block: a DELAY rule really gates the app, and really lets it through ──
#
# Always starts from HOME. A completed countdown GRANTS PASSTHROUGH, and that grant survives
# a force-stop-and-relaunch — the service logs `skip evaluation … reason=passthrough` and the
# app opens free. Only leaving to the launcher revokes it (that is issue #58's subject). A
# case that expects a block without going Home first asserts on its predecessor's leftovers.
case_delay_block() {
  local rc=0
  go_home
  wait_fg "$LAUNCHER_PKG" 10 || { fail "Home did not reach the launcher"; return 1; }
  start_logcat
  ash am force-stop "$YOUTUBE_PKG" >/dev/null 2>&1
  sleep 1
  ash monkey -p "$YOUTUBE_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1

  # The decision, from BlockEngine's own log line: this proves WHICH RULE fired, where an
  # on-screen text assertion would only prove that something appeared.
  local i=0 decided=0
  for ((i = 0; i < 20; i++)); do
    if (( $(log_count "block package=${YOUTUBE_PKG} reason=delay_rule delaySeconds=5") > 0 )); then
      decided=1; break
    fi
    sleep 1
  done
  if (( decided == 0 )); then
    fail "no 'reason=delay_rule delaySeconds=5' decision for ${YOUTUBE_PKG} — the app was not gated"
    stop_logcat; return 1
  fi
  info "BlockEngine: delay_rule delaySeconds=5"

  # And the overlay the user actually sees. "I changed my mind" is unique to the delay
  # screen; the hard-block screen says "Go Back" instead.
  if ui_wait_text "I changed my mind" 8; then
    shot 10-delay-overlay
    ui_has "YouTube" || { fail "the delay overlay does not name the app"; rc=1; }
  else
    fail "the delay overlay never showed 'I changed my mind'"
    rc=1
  fi

  # Wait the countdown out. The question is the completion signal; a wall-clock sleep would be the
  # wrong model, since DelayContent only ticks while it is on screen (#8). Then the app must stay
  # shut for as long as nobody answers.
  if ui_wait_text "Still want it?" 30; then
    shot 11-delay-asks
    sleep 5
    [[ "$(foreground_package)" != "$YOUTUBE_PKG" ]] || { fail "${YOUTUBE_PKG} opened without a tap on Continue"; rc=1; }
  else
    fail "the countdown never ended in 'Still want it?'"
    rc=1
  fi
  if continue_into "$YOUTUBE_PKG"; then
    shot 12-youtube-open
    info "Continue tapped, ${YOUTUBE_PKG} in front"
  else
    fail "Continue was tapped but ${YOUTUBE_PKG} never came to the front (got '$(foreground_package)')"
    rc=1
  fi
  stop_logcat
  cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-delay-block.txt" 2>/dev/null || true
  CASE_NOTE="delay_rule delaySeconds=5 fired; overlay shown; it asked, stayed shut, and opened on Continue"
  return $rc
}

# ── home-reopen (#58): a trip HOME must revoke the passthrough the countdown granted ──
#
# The bug was a RACE, so one green trial proves nothing — hence HOME_REOPEN_TRIALS (5) and
# the per-trial log assertions rather than a single end-of-run grep.
case_home_reopen() {
  local rc=0 trial blocks_before blocks_after
  youtube_pip_off
  start_logcat
  for ((trial = 1; trial <= HOME_REOPEN_TRIALS; trial++)); do
    info "trial ${trial}/${HOME_REOPEN_TRIALS}"
    go_home
    wait_fg "$LAUNCHER_PKG" 10 || { fail "trial ${trial}: Home did not reach the launcher"; rc=1; break; }

    # 1. open it and let the countdown through
    blocks_before="$(log_count "block package=${YOUTUBE_PKG} reason=delay_rule")"
    ash monkey -p "$YOUTUBE_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
    local i ok=0
    for ((i = 0; i < 20; i++)); do
      (( $(log_count "block package=${YOUTUBE_PKG} reason=delay_rule") > blocks_before )) && { ok=1; break; }
      sleep 1
    done
    (( ok )) || { fail "trial ${trial}: the first launch was not blocked"; rc=1; break; }
    continue_into "$YOUTUBE_PKG" || { fail "trial ${trial}: the countdown never let YouTube through"; rc=1; break; }

    # 2. use the app, then leave
    sleep 5
    local homes_before
    homes_before="$(log_count "sitting ended package=${YOUTUBE_PKG} cause=WENT_HOME")"
    go_home
    wait_fg "$LAUNCHER_PKG" 10 || { fail "trial ${trial}: Home did not reach the launcher"; rc=1; break; }
    # The revocation itself, per trial. Asserted HERE rather than counted at the end so a
    # failure names the trial that broke.
    local j revoked=0
    for ((j = 0; j < 10; j++)); do
      (( $(log_count "sitting ended package=${YOUTUBE_PKG} cause=WENT_HOME") > homes_before )) && { revoked=1; break; }
      sleep 1
    done
    (( revoked )) || { fail "trial ${trial}: no 'sitting ended … cause=WENT_HOME' — the grant was not revoked"; rc=1; break; }

    # 3. re-open it. THIS is the assertion the issue is about.
    blocks_after="$(log_count "block package=${YOUTUBE_PKG} reason=delay_rule")"
    ash monkey -p "$YOUTUBE_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
    ok=0
    for ((i = 0; i < 20; i++)); do
      (( $(log_count "block package=${YOUTUBE_PKG} reason=delay_rule") > blocks_after )) && { ok=1; break; }
      sleep 1
    done
    if (( ok == 0 )); then
      fail "trial ${trial}: re-opening ${YOUTUBE_PKG} after Home produced NO block decision — issue #58 regressed"
      shot "2${trial}-reopen-no-decision"
      rc=1; break
    fi
    # A DECISION IS NOT A BLOCK. `BlockEngine` logging `reason=delay_rule` only means the
    # verdict was reached; the overlay launch can still be refused afterwards with
    # `DROP_FOREGROUND_MOVED`, and then the user is sitting in the app unblocked with a
    # perfectly healthy-looking decision in the log. That ambiguity is what cost the v1.12.0
    # cycle, so the user-visible half is asserted separately.
    if ui_wait_text "I changed my mind" 10; then
      shot "2${trial}-trial-reblocked"
    else
      fail "trial ${trial}: the block was DECIDED but no overlay reached the screen — the launch was dropped and never redeemed"
      shot "2${trial}-reopen-overlay-missing"
      rc=1; break
    fi
    # LET THE RE-BLOCK FINISH BEFORE THE NEXT TRIAL'S HOME. No cleanup tap (tapping "I changed
    # my mind" raced the 5s countdown and only produced noise), so the overlay is counted down and
    # let through. The next trial opens with `go_home`, and if that press lands within
    # CompletionHandBack.WINDOW_MS (1.5s) of the app being let through, Nudge reads it as the
    # completion falling through to the launcher and correctly hands the user back to YouTube
    # (#126), so the harness's own Home is undone and `wait_fg launcher` fails. That happened
    # on the bench (Home 0.25s after completion). Waiting for YouTube to be in front and then
    # past the hand-back window makes every trial start from the same settled state.
    if ! continue_into "$YOUTUBE_PKG"; then
      fail "trial ${trial}: the re-block countdown never let ${YOUTUBE_PKG} through (got '$(foreground_package)')"
      rc=1; break
    fi
    sleep 3
  done

  sleep 2
  stop_logcat
  youtube_pip_restore
  cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-home-reopen.txt" 2>/dev/null || true

  local went_home dropped redeemed
  went_home="$(log_count "sitting ended package=${YOUTUBE_PKG} cause=WENT_HOME")"
  dropped="$(log_count_re "block overlay launch dropped target=${YOUTUBE_PKG}.*reason=DROP_FOREGROUND_MOVED")"
  redeemed="$(log_count "re-evaluating a dropped block target=${YOUTUBE_PKG}")"
  info "logcat totals: WENT_HOME=${went_home} DROP_FOREGROUND_MOVED=${dropped} redeemed=${redeemed}"
  if (( went_home < HOME_REOPEN_TRIALS )); then
    fail "only ${went_home}/${HOME_REOPEN_TRIALS} trials logged 'cause=WENT_HOME'"
    rc=1
  fi
  # dropped/redeemed are DIAGNOSTICS, not a gate, and `dropped <= redeemed` would be the wrong
  # invariant: a deferral is correctly DISCARDED when the user genuinely leaves, so a run that
  # presses Home as often as this one does will always show more drops than redemptions. The
  # thing that actually matters — did a dropped launch leave the user in the app unblocked — is
  # asserted per trial above, on the overlay reaching the screen.
  if (( dropped > redeemed )); then
    info "note: ${dropped} drops vs ${redeemed} redemptions. Expected here (every Home press discards a deferral); the per-trial overlay assertion is the gate."
  fi
  CASE_NOTE="${HOME_REOPEN_TRIALS} trials · WENT_HOME=${went_home} dropped=${dropped} redeemed=${redeemed}"
  return $rc
}

# ── walkaway-count: 3 declined launches must move BOTH dashboard counters by exactly +3 ──
#
# "Blocked" counts confrontations SHOWN and "Walked Away" the ones declined, so a decline
# moves both exactly once (HomeViewModel's KDoc: the raw `wasBlocked` count used to
# double-count a walk-away).
case_walkaway_count() {
  local rc=0 i
  nudge_route_home
  local before after b_before b_after w_before w_after
  before="$(read_blocked_counts)" || { fail "could not read the week summary on the dashboard"; return 1; }
  b_before="${before% *}"; w_before="${before#* }"
  info "before: blocked=${b_before} walkedAway=${w_before}"

  for ((i = 1; i <= 3; i++)); do
    go_home
    wait_fg "$LAUNCHER_PKG" 10 || { fail "decline ${i}: Home did not reach the launcher"; return 1; }
    ash monkey -p "$YOUTUBE_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
    # The tap succeeding is itself proof the overlay was there.
    if ! ui_tap_text "I changed my mind" 20; then
      fail "decline ${i}: no delay overlay to decline"
      shot "3${i}-walkaway-missing"
      return 1
    fi
    shot "3${i}-walkaway-declined"
    sleep 2
    # Declining must LEAVE the app, not just dismiss the overlay on top of it — the
    # "'I changed my mind' can leave the user inside the blocked app" report.
    if ! wait_fg "$LAUNCHER_PKG" 10; then
      fail "decline ${i}: the launcher is not in front (got '$(foreground_package)') — the decline did not leave the app"
      return 1
    fi
  done

  nudge_route_home
  after="$(read_blocked_counts)" || { fail "could not re-read the week summary"; return 1; }
  b_after="${after% *}"; w_after="${after#* }"
  info "after:  blocked=${b_after} walkedAway=${w_after}"
  shot 34-dashboard-after

  CASE_NOTE="blocked ${b_before}->${b_after}, walkedAway ${w_before}->${w_after}"
  local db=$(( b_after - b_before )) dw=$(( w_after - w_before ))
  (( db == 3 )) || { fail "Blocked moved by ${db}, expected +3"; rc=1; }
  (( dw == 3 )) || { fail "Walked away moved by ${dw}, expected +3"; rc=1; }
  return $rc
}

# ── daily-limit-refresh (#50): raising the limit must not leave the stale screen behind ──
#
# The fixture gives Calculator a 1-minute budget and mode NONE ("Not blocked"), so the app
# opens freely and the limit is the only gate.
#
# THE PRECONDITION IS EXPLICIT AND DELIBERATE: this case trips the limit by LEAVING AND
# RE-ENTERING, never by waiting in the app. That keeps it a test of
# [#50](https://github.com/astraedus/nudge/issues/50) — the stale "Daily limit reached" overlay
# surviving a raised limit — and NOT a test of enforcement timing. v1.18.4 added mid-session
# enforcement (the budget now also runs out while you sit there) and this case passed unchanged,
# which is the point of having drawn the line here; the timing itself is `daily-limit-midsession`.
case_daily_limit_refresh() {
  local rc=0
  go_home
  start_logcat
  ash am force-stop "$LIMIT_PKG" >/dev/null 2>&1
  sleep 1
  ash monkey -p "$LIMIT_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  shot 40-calculator-open

  # The budget is OS-owned usage (`queryEvents`), so it is NOT reset by `pm clear` and survives
  # between runs: on a second run the same day it is already spent. Check before paying for it —
  # this is the single biggest saving available in `all`, worth ~80s on every re-run.
  local i limited=0
  for ((i = 0; i < 8; i += 2)); do
    (( $(log_count "block package=${LIMIT_PKG} reason=time_budget_exceeded") > 0 )) && { limited=1; break; }
    sleep 2
  done

  if (( limited )); then
    info "today's Calculator budget was already spent — no burn needed"
  else
    info "burning the 1-minute budget with ${LIMIT_BURN_SECS}s of real foreground time …"
    sleep "$LIMIT_BURN_SECS"
    # Leaving closes the foreground span, and re-entering is the event that makes the engine
    # re-read usage and notice the budget is gone.
    go_home
    wait_fg "$LAUNCHER_PKG" 10 || { fail "Home did not reach the launcher"; stop_logcat; return 1; }
    ash monkey -p "$LIMIT_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
    for ((i = 0; i < LIMIT_WAIT_SECS; i += 3)); do
      (( $(log_count "block package=${LIMIT_PKG} reason=time_budget_exceeded") > 0 )) && { limited=1; break; }
      sleep 3
    done
  fi
  if (( limited == 0 )); then
    fail "re-entering ${LIMIT_PKG} after ${LIMIT_BURN_SECS}s of use did not trigger the 1-minute limit"
    grep -E "evaluate package=${LIMIT_PKG}" "$LOGCAT_FILE" 2>/dev/null | tail -3 >&2
    stop_logcat; return 1
  fi
  info "BlockEngine: time_budget_exceeded"

  # "Daily limit reached" is its OWN screen, not a plain hard block: the service passes that
  # as the rule name and HardBlockContent shows the line only when the remaining budget has
  # actually reached zero. So it is the right string to assert, and to assert the absence of.
  if ui_wait_text "Daily limit reached" 15; then
    shot 41-daily-limit-reached
  else
    fail "the limit fired but the 'Daily limit reached' screen never appeared"
    rc=1
  fi
  ui_tap_text "Go Back" || rc=1
  sleep 2

  # Raise the limit 1m -> 2h. Chip taps only: the "Daily Time Limit" switch is already ON
  # (the fixture set a limit), so its chips are on screen and no Compose Switch — which has
  # no text node of its own and cannot be reached by an element selector — is needed.
  nudge_route_home
  ui_wait_text "Manage Apps" 5 || scroll_to_text "Manage Apps" 6
  ui_tap_text "Manage Apps" || return 1
  ui_wait_text "Search apps and groups" 10 || { fail "the app list did not open"; return 1; }
  ui_tap_text "Search apps and groups" || return 1
  # A PREFIX, not the full name: the search field's own text is a node too, so typing
  # "Calculator" makes the field itself the first match for the app name.
  ash input text "Calcul" >/dev/null 2>&1
  sleep 2
  ash input keyevent KEYCODE_BACK >/dev/null 2>&1   # dismiss the IME; its suggestion strip
  sleep 1                                            # sits over the result list
  ui_tap_text "Calculator" || return 1
  ui_wait_text "Daily Time Limit" 10 || { fail "the app config screen did not open"; return 1; }
  ui_has "1m" || warn "the daily-limit chip does not read '1m' (fixture drift?)"
  ui_tap_text "2h" || return 1
  shot 42-limit-raised
  ui_tap_text "Save" || return 1
  sleep 2

  # Cold-launch Calculator. The stale screen must NOT be back.
  go_home
  ash am force-stop "$LIMIT_PKG" >/dev/null 2>&1
  sleep 1
  ash monkey -p "$LIMIT_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 5
  ui_snapshot
  shot 43-calculator-not-stale
  if ui_has "Daily limit reached"; then
    fail "after raising the limit to 2h, the stale 'Daily limit reached' screen came back — issue #50 regressed"
    rc=1
  fi
  local fg
  fg="$(foreground_package)"
  if [[ "$fg" != "$LIMIT_PKG" ]]; then
    fail "after raising the limit, ${LIMIT_PKG} is not in front (got '${fg}') — something re-blocked it"
    rc=1
  fi
  stop_logcat
  cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-daily-limit.txt" 2>/dev/null || true

  # Put the fixture back to 1 minute. Without this the case CONSUMES its own precondition —
  # a second run would sit at a 2-hour budget waiting for a limit that cannot fire, and fail
  # for a reason that has nothing to do with the build. Restoring here keeps the case
  # re-runnable on its own, not only as part of `all` (which re-imports via `setup`). The
  # Custom dialog is the only route back: the presets start at 15m.
  # Inside `all`, `setup` re-imports the fixture on the next run, so paying ~40s to restore it
  # here would be pure waste. Standalone, nothing else will.
  if [[ "${RUNNING_ALL:-0}" == "1" ]]; then
    info "part of 'all' — leaving the limit at 2h; the next run's setup re-imports the fixture."
  else
    restore_daily_limit || warn "could not restore the 1-minute Calculator limit — run 'setup' before re-running this case"
  fi
  CASE_NOTE="time_budget_exceeded fired, limit raised 1m->2h, cold launch clean (fg=${fg}), fixture restored"
  return $rc
}

# Sets Calculator's daily limit to $1 MINUTES through the app's own UI.
#
# The Custom dialog is the only route to an arbitrary value (the presets start at 15m), and both
# daily-limit cases need one: `daily-limit-refresh` puts the 1-minute fixture back, and
# `daily-limit-midsession` DERIVES its limit from the minutes Android has already recorded for
# Calculator today. Two copies of a seven-tap Compose flow is two things to re-find the next time
# that screen moves.
set_daily_limit_minutes() { # minutes
  local minutes="$1"
  nudge_route_home
  ui_wait_text "Manage Apps" 5 || scroll_to_text "Manage Apps" 6
  ui_tap_text "Manage Apps" 10 || return 1
  ui_tap_text "Search apps and groups" 10 || return 1
  ash input text "Calcul" >/dev/null 2>&1
  sleep 2
  ash input keyevent KEYCODE_BACK >/dev/null 2>&1
  sleep 1
  ui_tap_text "Calculator" 10 || return 1
  ui_wait_text "Daily Time Limit" 10 || return 1
  # Make the fifth chip read "Custom" first, whatever the limit is right now. It says "Custom" ONLY
  # while the limit is one of the four presets; with a custom value set it shows that value instead
  # ("1m", "1h 30m" — UnifiedAppConfigScreen.kt, `isCustomDaily`), so a bare tap on "Custom" finds
  # nothing (or the delay-duration section's own "Custom" chip). That is `daily-limit-midsession`
  # run alone after `setup` (the fixture limit is 1m) or after an aborted run, and it failed ~100s
  # in. "2h" is always there; a preset is a draft until "Save", and the dialog below overwrites it.
  ui_tap_text "2h" 8 || return 1
  ui_tap_text "Custom" 8 || return 1
  type_custom_minutes "Custom Daily Limit" "$minutes" || return 1
  ui_tap_text "Save" 8 || return 1
  sleep 2
  info "Calculator daily limit set to ${minutes}m."
}

# The "Custom ..." minutes dialog (CustomTimeDialog), once it has been opened: waits for its title,
# replaces the pre-filled value and confirms with "Set". App config titles it "Custom Daily Limit"
# and the group editor "Custom daily limit" (different call sites of the same shared dialog), so the
# title is a parameter; the rest of the flow is one thing to re-find when that dialog moves.
type_custom_minutes() { # dialog-title minutes
  local title="$1" minutes="$2" i
  ui_wait_text "$title" 8 || return 1
  # The field is pre-filled with the current value, so clear it before typing.
  ui_tap_text "Value (minutes)" 5 || true
  for ((i = 0; i < 6; i++)); do ash input keyevent KEYCODE_DEL >/dev/null 2>&1; done
  ash input text "$minutes" >/dev/null 2>&1
  sleep 1
  ui_tap_text "Set" 8
}

restore_daily_limit() { set_daily_limit_minutes 1; }

# Today's foreground total for Calculator in ms, read off the SERVICE'S OWN evaluation log
# (`limits package=… usedMs=[<limit>m:<ms>, …]`, BlockEngine, debug level — `setup` turns debug
# logging on). Since 1.34.0 (#190) each limit counts its own time, so the engine logs one
# `<limit>m:<ms>` pair per rule with a limit instead of one `dailyUsageMs`. Both cases that read this
# put exactly one limit on the package, so the first pair is the one they set.
#
# Not `dumpsys usagestats`: the number that matters is the one the block engine compares against
# the limit, and that is a `queryEvents` pairing walk through `ScreenTimeProvider`. Reading a
# different source would derive a limit the app does not agree with, which is the fixture-honesty
# rule one layer out.
#
# The package is matched up to the space after `package=<pkg>` so `com.google.android.calculator`
# can never pick up a longer name that merely starts with it. The LAST line wins: usage only grows
# during a case, and the newest evaluation is the one the clock compares against.
daily_usage_ms() { # package
  grep -o "limits package=${1} usedMs=\[[^]]*\]" "$LOGCAT_FILE" 2>/dev/null |
    tail -1 | grep -o ':[0-9]*' | head -1 | cut -c2-
}

calculator_daily_usage_ms() { daily_usage_ms "$LIMIT_PKG"; }

# ── daily-limit-midsession (v1.18.4): the budget blocks while you are still IN the app ──
#
# "Daily limits should definitely be enforced even mid session" (product call, 2026-09-29). Before
# v1.18.4 they were not: the 30-second foreground clock was gated on
# `autoKickAfterMinutes != null || (showTimeRemaining && dailyLimitMinutes != null)`, so a plain
# budget was re-read by nothing and 150 seconds of continuous foreground time produced exactly ONE
# evaluation, at t=0. You could sit past your limit forever as long as you never switched away.
#
# ## Why this case DERIVES its limit instead of using the fixture's 1 minute
# The budget is OS-owned usage (`queryEvents`), so it is not reset by `pm clear` and it does not
# reset between runs. This case needs the opposite precondition to `daily-limit-refresh`: it must
# open the app with budget REMAINING and watch it run out. On any second run of the day the
# fixture's 1 minute is long gone, and a fixed number cannot express "a bit more than whatever
# Android has already recorded". So it reads the engine's own logged usage (`limits … usedMs=`) and sets the limit to
# `usage + 2 minutes` — always 60-120 seconds of real budget, whatever the phone has been doing.
#
# ## Why the wait is one TICK longer than the budget, not "+20s"
# Enforcement is as cheap as it is because it rides the clock that already exists, and that clock
# ticks every `FOREGROUND_TICK_MS` (30s). So a block can legitimately land up to one tick after the
# budget crosses zero — the same overshoot the time-based auto-kick documents. The wait is
# `remaining + 45s`, and anything longer than that is a real failure rather than slack.
#
# ## The oracles, and why the UI tree is NOT read while sitting
# A bare `uiautomator dump` is safe (measured: `Bound services` survives it), but this case's whole
# subject is a 30-second clock inside the accessibility service, and polling a `UiAutomation`
# session against it is the one thing this harness refuses to do on principle. So the sit is watched
# entirely through non-invasive channels:
#   · logcat: `block package=… reason=daily_limit_reached source=foreground_clock` — the service
#     saying the budget ran out, on the clock path, which the engine's re-entry
#     `reason=time_budget_exceeded` deliberately does not share a substring with.
#   · `dumpsys activity activities`: sampled to prove we never left the app (a block that only
#     happens because something bounced us out is the OLD behaviour passing a new test).
# The tree is read ONCE, after the block, for the on-screen copy.
#
# ## The second half: enforcement keeps working, counting does not repeat
# The limit screen is pushed back behind the app WITHOUT going home, which is the same sitting
# (Nudge's own overlay is not a departure — `BlockLaunchGate.arrivalAfterSignal`). The user must meet
# the block again and the Blocked count must NOT move, which is issue #36's invariant on a path that
# is now driven by a timer. Total delta for the whole episode: exactly +1.
case_daily_limit_midsession() {
  local rc=0 i
  go_home
  start_logcat
  ash am force-stop "$LIMIT_PKG" >/dev/null 2>&1
  sleep 1

  # 1. Measure. One launch is enough to make the engine log today's total for this package.
  ash monkey -p "$LIMIT_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  local usage_ms=""
  for ((i = 0; i < 20; i++)); do
    usage_ms="$(calculator_daily_usage_ms)"
    [[ -n "$usage_ms" ]] && break
    sleep 1
  done
  if [[ -z "$usage_ms" ]]; then
    fail "no 'limits package=${LIMIT_PKG} usedMs=' line — is debug logging on? run 'setup'"
    stop_logcat; return 1
  fi
  info "Android has recorded ${usage_ms}ms of Calculator today"

  # The limit may already be spent, in which case we are looking at the limit screen. Leave it
  # before driving Nudge's UI.
  ui_snapshot
  if ui_has "Daily limit reached"; then
    info "today's budget is already spent — leaving the limit screen before raising it"
    ui_tap_text "Go Back" 10 || true
    sleep 2
  fi

  # 2. Derive and set: usage + 2 whole minutes, so entry has 60-120s of real budget left.
  local limit_min=$(( usage_ms / 60000 + 2 ))
  set_daily_limit_minutes "$limit_min" || { fail "could not set the derived ${limit_min}m limit"; stop_logcat; return 1; }

  # 3. Baseline the Blocked count BEFORE entering — reading the dashboard later would mean leaving
  #    the app, and this case may not leave it until the block has landed.
  nudge_route_home
  local before b_before w_before
  before="$(read_blocked_counts)" || { fail "could not read the week summary on the dashboard"; stop_logcat; return 1; }
  b_before="${before% *}"; w_before="${before#* }"
  info "before: blocked=${b_before} walkedAway=${w_before}"

  # 4. Open the app fresh, with budget left. A fresh logcat so the lines counted below cannot be
  #    leftovers from the measurement launch above.
  go_home
  ash am force-stop "$LIMIT_PKG" >/dev/null 2>&1
  # The counter cache is a 10-second snapshot refreshed off foreground events, and the clock reads
  # the LIMIT out of it. Entering immediately after a save can therefore be evaluated against the
  # previous limit. Home events plus the TTL settle it.
  sleep 12
  start_logcat
  ash monkey -p "$LIMIT_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  wait_fg "$LIMIT_PKG" 15 || { fail "${LIMIT_PKG} did not come to the foreground"; stop_logcat; return 1; }
  sleep 3
  shot 50-calculator-fresh-budget
  # NOT `ui_snapshot` — AND THIS IS THE CASE'S CENTRAL CONSTRAINT, not a style preference.
  #
  # A `uiautomator dump` DESTROYS this app's accessibility service for the duration of the dump.
  # Measured here, from this case's own capture:
  #   15:17:44.905  adbd … 'uiautomator dump …'
  #   15:17:45.634  app clock stopped key=…calculator reason=service_destroyed
  #   15:17:46.806  accessibility service connected
  # The file header's "a bare dump is safe" holds for READING A SCREEN AFTER A BLOCK, which is all
  # the other cases do with it. It does NOT hold for a case whose subject is a 30-second clock
  # INSIDE that service: the teardown cancels the clock, and (before the v1.18.4 rebind fix) nothing
  # restarted it for a user who was sitting still. This case killed the thing it was testing, twice,
  # and read the result as "the limit never fired".
  #
  # So the entry state is asserted from the two oracles that touch no accessibility session at all:
  # who is in front (`dumpsys activity activities`) and what the service itself said (logcat).
  local fg_now
  fg_now="$(foreground_package)"
  if [[ "$fg_now" != "$LIMIT_PKG" ]]; then
    fail "expected to be sitting in ${LIMIT_PKG} at entry, but '${fg_now}' is in front — a block overlay would be Nudge's own package"
    stop_logcat; return 1
  fi
  if (( $(log_count "block package=${LIMIT_PKG} reason=daily_limit_reached") > 0 )); then
    fail "entered with the limit already tripped (usage=${usage_ms}ms, derived limit=${limit_min}m) — this case needs budget REMAINING at entry"
    stop_logcat; return 1
  fi

  # How long the budget really has left, from the entry evaluation the engine just logged.
  local entry_usage remaining_s wait_s
  entry_usage="$(calculator_daily_usage_ms)"
  entry_usage="${entry_usage:-$usage_ms}"
  remaining_s=$(( (limit_min * 60000 - entry_usage) / 1000 ))
  (( remaining_s < 0 )) && remaining_s=0
  wait_s=$(( remaining_s + 45 ))
  (( wait_s > MIDSESSION_WAIT_SECS )) && wait_s="$MIDSESSION_WAIT_SECS"
  info "entered with ${remaining_s}s of budget left; waiting up to ${wait_s}s WITHOUT leaving the app"

  # 5. Sit still. No taps, no swipes, no UI dumps — the only thing that may happen is the clock.
  local limited=0 left_the_app="" fg
  for ((i = 0; i < wait_s; i += 5)); do
    if (( $(log_count "block package=${LIMIT_PKG} reason=daily_limit_reached") > 0 )); then
      limited=1
      info "the budget ran out after ~${i}s of sitting still"
      break
    fi
    fg="$(foreground_package)"
    # Nudge appearing is the block itself arriving; the LAUNCHER appearing would mean something
    # bounced us out, and a block after that would be the old re-entry behaviour in disguise.
    [[ "$fg" == "$LAUNCHER_PKG" ]] && left_the_app="$fg"
    sleep 5
  done

  if [[ -n "$left_the_app" ]]; then
    fail "the app was left during the sit (saw '${left_the_app}' in front) — this case only proves anything while we stay inside"
    rc=1
  fi
  if (( limited == 0 )); then
    fail "sat ${wait_s}s inside ${LIMIT_PKG} with a ${limit_min}m budget and the limit never fired mid-session"
    grep -E "evaluate package=${LIMIT_PKG}|clock (started|stopped|exited)|daily_limit_reached" \
      "$LOGCAT_FILE" 2>/dev/null | tail -12 >&2
    stop_logcat
    # THE CAPTURE IS THE WHOLE POINT OF FAILING HERE. Every later case calls `start_logcat`, which
    # TRUNCATES this file, so a failure that does not save it leaves nothing to read afterwards --
    # which is exactly what happened the first time this case failed, and it cost a device cycle.
    # "The clock never ticked", "it ticked and the budget had not crossed" and "it blocked and the
    # grep missed it" are three different bugs and only the capture tells them apart.
    cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-daily-limit-midsession-FAIL.txt" 2>/dev/null || true
    return 1
  fi

  # The block landed. Prove it reached the SCREEN without opening an accessibility session: the
  # overlay is its own activity, so the foreground moving from Calculator to Nudge is the arrival.
  local fg_blocked
  for ((i = 0; i < 10; i++)); do
    fg_blocked="$(foreground_package)"
    [[ "$fg_blocked" == "$APP_ID" ]] && break
    sleep 1
  done
  shot 51-daily-limit-midsession
  if [[ "$fg_blocked" != "$APP_ID" ]]; then
    fail "the limit fired but Nudge's overlay never came to the front (got '${fg_blocked}')"
    rc=1
  fi

  # 6. Push the app back in front WITHOUT going home: same sitting, so the block must be shown
  #    again and must NOT be counted again.
  ash monkey -p "$LIMIT_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 8
  shot 52-limit-screen-again
  local fg_again
  fg_again="$(foreground_package)"
  [[ "$fg_again" == "$APP_ID" ]] ||
    warn "re-fronting the app did not put the limit screen back (got '${fg_again}') — the count assertion below is the real gate"

  # 7. Leave for good and read the count. +1 for the whole episode: one arrival, one row, however
  #    many times the clock re-launched the screen.
  go_home
  nudge_route_home
  local after b_after w_after
  after="$(read_blocked_counts)" || { fail "could not re-read the week summary"; stop_logcat; return 1; }
  b_after="${after% *}"; w_after="${after#* }"
  info "after:  blocked=${b_after} walkedAway=${w_after}"
  shot 53-dashboard-after-midsession
  stop_logcat
  cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-daily-limit-midsession.txt" 2>/dev/null || true

  local db=$(( b_after - b_before )) dw=$(( w_after - w_before ))
  local relaunches
  relaunches="$(log_count "block package=${LIMIT_PKG} reason=daily_limit_reached")"
  (( db == 1 )) || {
    fail "Blocked moved by ${db}, expected exactly +1 (the mid-session block is one confrontation, whatever the clock did: ${relaunches} daily_limit_reached lines)"
    rc=1
  }
  (( dw == 0 )) || { fail "Walked away moved by ${dw}, expected 0 — nothing was declined in this case"; rc=1; }

  if [[ "${RUNNING_ALL:-0}" == "1" ]]; then
    info "part of 'all' — leaving the limit at ${limit_min}m; the next run's setup re-imports the fixture."
  else
    restore_daily_limit || warn "could not restore the 1-minute Calculator limit — run 'setup' before re-running the daily-limit cases"
  fi
  CASE_NOTE="usage=${usage_ms}ms, derived limit=${limit_min}m, fired mid-session after ~${remaining_s}s, ${relaunches} clock blocks, Blocked ${b_before}->${b_after}"
  return $rc
}

# ── group-limit-midsession (#146): a GROUP's daily limit blocks while you are still in the app ──
#
# Same subject as `daily-limit-midsession`, other rule shape. Until #146 the 30-second foreground
# clock only ran for a DIRECT rule on the app; a GROUP's daily limit was read once, at app open, so
# you could sit in a group member past the group's budget forever (bench repro: a Hard group, 3
# apps). The fix made the clock follow whatever rule covers the package, which is the thing this
# case proves on the device: a clock fires `daily_limit_reached` for an app that has NO rule of its
# own and is limited only through its group.
#
# ## Why the group is built through the UI, not the fixture
# `.maestro/fixtures/rules.json` is shared with Maestro's setup flow and with qa-driver; a group
# there would put a limit on the member app for every other case and every other harness. A group
# made here exists for this case only and is deleted on EVERY exit path (see `delete_qa_group`).
# Driving the real editor also covers the half of #146 the unit tests cannot: that the editor writes
# a group rule the engine reads back with its limit.
#
# ## Why the limit is set in a SECOND step, after measuring
# Same reason as `daily-limit-midsession` plus one: the engine logs `limits … usedMs=` only when a
# covering rule HAS a limit. So the group is created with a limit that cannot trip (the 2h preset),
# the member is launched once to make the engine report today's usage, and only then does the group
# get `usage + 2` minutes through the custom dialog. The 2h preset keeps the first save a plain chip
# tap; the second save is the same custom-dialog flow `set_daily_limit_minutes` uses.
#
# ## The budget is PER APP
# The editor's switch reads "Daily limit for each app": every member has its own budget, compared
# against that member's OWN foreground total, not a pooled one. So the usage measured here is the
# member's, and the group's other members (there are none) would not matter.
#
# ## The central constraint, again
# NO `uiautomator dump` while the member is in front: a dump tears down the accessibility service
# and with it the clock under test (the long comment in `daily-limit-midsession`, step 4). Every UI
# interaction below happens in Nudge's own screens, BEFORE the member is entered or AFTER the block.

# Taps the first text field on screen. The group editor has exactly one (Name), and its label is a
# separate Compose node whose uiautomator text is not guaranteed, so the field is found by CLASS;
# the label text is the fallback. Compose text fields report `android.widget.EditText`.
ui_tap_edittext() { # [timeout_secs]
  local timeout="${1:-10}" xy i
  for ((i = 0; i < timeout; i++)); do
    ui_snapshot
    xy="$(python3 - "$UI_XML" <<'PYEOF'
import re
import sys

xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
for attrs in re.findall(r"<node([^>]*)>", xml):
    if 'class="android.widget.EditText"' not in attrs:
        continue
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]', attrs)
    if b:
        x1, y1, x2, y2 = (int(g) for g in b.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PYEOF
)"
    if [[ -n "$xy" ]]; then
      # shellcheck disable=SC2086
      ash input tap $xy >/dev/null 2>&1
      sleep 1
      return 0
    fi
    sleep 1
  done
  return 1
}

# Taps the SWITCH on the row labelled $1. The group editor's `LabelledSwitch` is a Row whose label
# is plain text and whose Switch has no text, so `ui_tap_text` cannot reach it (and tapping the
# label does nothing). The label gives the row's y; the switch sits at the right edge, 16dp in from
# the screen edge and 52dp wide, i.e. its centre is ~110px in from the right on every density the
# bench uses. The screen width is read from `wm size` rather than assumed.
ui_tap_switch_of() { # label [timeout_secs]
  local needle="$1" timeout="${2:-10}" xy w i
  w="$(ash wm size 2>/dev/null | tr -d '\r' | grep -o '[0-9]\+x[0-9]\+' | tail -1 | cut -dx -f1)"
  w="${w:-1080}"
  for ((i = 0; i < timeout; i++)); do
    ui_snapshot
    xy="$(python3 "${WORK}/locate.py" "$UI_XML" "$needle")"
    if [[ -n "$xy" ]]; then
      ash input tap $(( w - 110 )) "${xy#* }" >/dev/null 2>&1
      sleep 1
      return 0
    fi
    sleep 1
  done
  fail "cannot tap the switch on '${needle}': not on screen within ${timeout}s"
  return 1
}

# Opens the QA group's editor from Manage Apps. Returns 0 with the editor open, 2 when there is no
# such group (not an error: the caller decides), 1 when navigation itself failed.
#
# Found by SEARCH, not by scrolling: a bench with many groups would push it off screen, and the
# search filters groups by name. The search text is typed with `%s` for spaces (`input text` has no
# other way to type one).
qa_group_open() {
  nudge_route_home
  ui_wait_text "Manage Apps" 5 || scroll_to_text "Manage Apps" 6
  ui_tap_text "Manage Apps" 10 || return 1
  ui_tap_text "Search apps and groups" 10 || return 1
  ash input text "${QA_GROUP_NAME// /%s}" >/dev/null 2>&1
  sleep 2
  ash input keyevent KEYCODE_BACK >/dev/null 2>&1
  sleep 1
  ui_wait_text "$QA_GROUP_TITLE" 5 || return 2
  ui_tap_text "$QA_GROUP_TITLE" 5 || return 1
  ui_wait_text "Save" 8 || return 1
}

# Creates the QA group: Hard block, the member app, and a daily limit that cannot trip (2h).
#
# Hard block is the mode of the bench repro. It is also the mode with the LEAST in the way: a Hard
# rule WITH a daily limit blocks only once the limit is spent (BlockEngine line ~104), so launching
# the member to measure is not itself blocked, while a Delay group would put a 15 s overlay in front
# of every launch below.
qa_group_create() {
  nudge_route_home
  ui_wait_text "Manage Apps" 5 || scroll_to_text "Manage Apps" 6
  ui_tap_text "Manage Apps" 10 || return 1
  ui_tap_text "Block several apps" 10 || return 1
  ui_tap_text "A group of apps" 10 || return 1
  ui_wait_text "New group" 8 || { fail "the new-group editor did not open"; return 1; }

  ui_tap_edittext 8 || ui_tap_text "Name" 8 || return 1
  ash input text "${QA_GROUP_NAME// /%s}" >/dev/null 2>&1
  sleep 1
  ash input keyevent KEYCODE_BACK >/dev/null 2>&1   # the keyboard only; the editor is still dirty
  sleep 1
  ui_snapshot
  ui_has "$QA_GROUP_NAME" || { fail "the group name did not land in the Name field"; return 1; }

  ui_tap_text "Add apps" 8 || return 1
  ui_wait_text "Search apps" 8 || return 1
  ui_tap_text "Search apps" 8 || return 1
  # One character short of the label on purpose. The picker's list is filtered by CONTAINS, and the
  # typed query is itself a node whose text is what was typed: with the full label the exact-text
  # locator would find the search field first and "select the app" by tapping the field.
  ash input text "${GROUP_LIMIT_LABEL%?}" >/dev/null 2>&1
  sleep 2
  ash input keyevent KEYCODE_BACK >/dev/null 2>&1
  sleep 1
  ui_tap_text "$GROUP_LIMIT_LABEL" 8 || return 1
  ui_wait_text "1 selected" 5 || { fail "the picker did not register ${GROUP_LIMIT_LABEL} as selected"; return 1; }
  ui_tap_text "Done" 8 || return 1

  scroll_to_text "Hard" 8 || { fail "no 'Hard' mode segment — is 'Block these apps' on?"; return 1; }
  ui_tap_text "Hard" 8 || return 1
  scroll_to_text "Daily limit for each app" 8 || return 1
  ui_tap_switch_of "Daily limit for each app" 8 || return 1
  ui_wait_text "2h" 5 || { fail "the daily limit chips did not appear after switching 'Daily limit for each app' on"; return 1; }
  ui_tap_text "2h" 8 || return 1
  ui_tap_text "Save" 8 || return 1
  ui_wait_text "$QA_GROUP_TITLE" 10 || { fail "saved, but '${QA_GROUP_TITLE}' is not listed on Manage Apps"; return 1; }
  info "QA group '${QA_GROUP_NAME}' created: ${GROUP_LIMIT_LABEL}, Hard block, 2h daily limit."
}

# Sets the QA group's daily limit to $1 minutes. Same custom-dialog flow as
# `set_daily_limit_minutes`, including the "tap 2h first" step: the fifth chip reads "Custom" only
# while the limit is one of the presets, so a leftover custom limit would otherwise hide it.
qa_group_set_limit() { # minutes
  local minutes="$1"
  qa_group_open || return 1
  scroll_to_text "Daily limit for each app" 8 || return 1
  ash input swipe 540 1500 540 1100 300 >/dev/null 2>&1   # bring the chips above the fold
  sleep 1
  ui_tap_text "2h" 8 || return 1
  ui_tap_text "Custom" 8 || return 1
  type_custom_minutes "Custom daily limit" "$minutes" || return 1
  ui_tap_text "Save" 8 || return 1
  ui_wait_text "$QA_GROUP_TITLE" 10 || { fail "saved, but '${QA_GROUP_TITLE}' is not listed on Manage Apps"; return 1; }
  info "QA group daily limit set to ${minutes}m."
}

# Deletes the QA group through its editor ("Delete group" -> "Delete"). Idempotent: no such group is
# a no-op (info when $1 is "pre", the up-front sweep for an aborted run's leftover; a warning when it
# is the final cleanup, because then the group should have existed). Returns 1 only when the group
# IS there and could not be deleted, which the caller must report: a group left on the bench puts a
# daily limit on ${GROUP_LIMIT_LABEL} (Contacts by default) for every later case run alone.
delete_qa_group() { # [pre]
  local when="${1:-}" rc=0
  qa_group_open || rc=$?
  if (( rc == 2 )); then
    if [[ "$when" == "pre" ]]; then
      info "no leftover '${QA_GROUP_NAME}' on the bench"
    else
      warn "cleanup found no '${QA_GROUP_NAME}' to delete (it was never created, or already gone)"
    fi
    return 0
  fi
  if (( rc != 0 )); then
    warn "could not open '${QA_GROUP_NAME}' to delete it — check Manage Apps for a leftover group"
    return 1
  fi
  scroll_to_text "Delete group" 10 || { warn "no 'Delete group' button in the editor"; return 1; }
  ui_tap_text "Delete group" 8 || return 1
  ui_tap_text "Delete" 8 || return 1
  sleep 2
  info "QA group '${QA_GROUP_NAME}' deleted."
}

# The case = body + cleanup. The cleanup must run after EVERY exit of the body, and the body has a
# dozen early returns once the group exists, so it is a separate function rather than a trap or a
# copy of the cleanup at each `return`.
case_group_limit_midsession() {
  local rc=0
  delete_qa_group pre || warn "a leftover QA group may still be on the bench"
  group_limit_midsession_body || rc=$?
  stop_logcat
  delete_qa_group || { fail "the QA group could not be deleted — remove '${QA_GROUP_NAME}' by hand before running anything else"; rc=1; }
  return $rc
}

group_limit_midsession_body() {
  local rc=0 i
  local clock_re="block package=${GROUP_LIMIT_PKG} reason=daily_limit_reached .*source=foreground_clock"

  # 1. Create the group (member + a limit that cannot trip), through the real editor.
  qa_group_create || { fail "could not create the QA group through the editor"; return 1; }

  # 2. Measure. One launch makes the engine log today's total for the member, because a covering
  #    rule with a limit now exists. Fresh logcat first so no earlier line can be mistaken for it.
  go_home
  start_logcat
  ash am force-stop "$GROUP_LIMIT_PKG" >/dev/null 2>&1
  sleep 1
  ash monkey -p "$GROUP_LIMIT_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  local usage_ms=""
  for ((i = 0; i < 20; i++)); do
    usage_ms="$(daily_usage_ms "$GROUP_LIMIT_PKG")"
    [[ -n "$usage_ms" ]] && break
    sleep 1
  done
  if [[ -z "$usage_ms" ]]; then
    fail "no 'limits package=${GROUP_LIMIT_PKG} usedMs=' line — is debug logging on (run 'setup'), and did the group's limit save?"
    return 1
  fi
  info "Android has recorded ${usage_ms}ms of ${GROUP_LIMIT_LABEL} today"

  # 3. Derive and set: usage + 2 whole minutes, so entry has 60-120s of real budget left. The 2h
  #    preset the group was created with is the ceiling: past it the group would already be tripping.
  local limit_min=$(( usage_ms / 60000 + 2 ))
  if (( limit_min >= 120 )); then
    fail "${GROUP_LIMIT_LABEL} has already run ${usage_ms}ms today — a derived limit of ${limit_min}m is not below the 2h the group started with"
    return 1
  fi
  qa_group_set_limit "$limit_min" || { fail "could not set the derived ${limit_min}m group limit"; return 1; }

  # 4. Baseline the Blocked count BEFORE entering (reading the dashboard later means leaving the app).
  nudge_route_home
  local before b_before w_before
  before="$(read_blocked_counts)" || { fail "could not read the week summary on the dashboard"; return 1; }
  b_before="${before% *}"; w_before="${before#* }"
  info "before: blocked=${b_before} walkedAway=${w_before}"

  # 5. Open the member fresh, with budget left. A fresh logcat so the lines counted below cannot be
  #    leftovers from the measurement launch. The 12 s is the counter cache TTL (see the same wait in
  #    `daily-limit-midsession`): the clock reads the LIMIT out of a 10-second snapshot, and for a
  #    group that snapshot also carries the group rule just saved.
  go_home
  ash am force-stop "$GROUP_LIMIT_PKG" >/dev/null 2>&1
  sleep 12
  start_logcat
  ash monkey -p "$GROUP_LIMIT_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  wait_fg "$GROUP_LIMIT_PKG" 15 || { fail "${GROUP_LIMIT_PKG} did not come to the foreground"; return 1; }
  sleep 3
  shot 54-group-member-fresh-budget
  # NOT `ui_snapshot` from here until the block lands: see "The central constraint" above.
  local fg_now
  fg_now="$(foreground_package)"
  if [[ "$fg_now" != "$GROUP_LIMIT_PKG" ]]; then
    fail "expected to be sitting in ${GROUP_LIMIT_PKG} at entry, but '${fg_now}' is in front — a Hard block on entry means the group blocked it outright"
    return 1
  fi
  if (( $(log_count_re "$clock_re") > 0 )) || (( $(log_count "block package=${GROUP_LIMIT_PKG} reason=daily_limit_reached") > 0 )); then
    fail "entered with the limit already tripped (usage=${usage_ms}ms, derived limit=${limit_min}m) — this case needs budget REMAINING at entry"
    return 1
  fi

  local entry_usage remaining_s wait_s
  entry_usage="$(daily_usage_ms "$GROUP_LIMIT_PKG")"
  entry_usage="${entry_usage:-$usage_ms}"
  remaining_s=$(( (limit_min * 60000 - entry_usage) / 1000 ))
  (( remaining_s < 0 )) && remaining_s=0
  wait_s=$(( remaining_s + 45 ))
  (( wait_s > MIDSESSION_WAIT_SECS )) && wait_s="$MIDSESSION_WAIT_SECS"
  info "entered with ${remaining_s}s of budget left; waiting up to ${wait_s}s WITHOUT leaving the app"

  # 6. Sit still. No taps, no swipes, no UI dumps — the only thing that may happen is the clock.
  local limited=0 left_the_app="" fg
  for ((i = 0; i < wait_s; i += 5)); do
    if (( $(log_count_re "$clock_re") > 0 )); then
      limited=1
      info "the group budget ran out after ~${i}s of sitting still"
      break
    fi
    fg="$(foreground_package)"
    [[ "$fg" == "$LAUNCHER_PKG" ]] && left_the_app="$fg"
    sleep 5
  done

  if [[ -n "$left_the_app" ]]; then
    fail "the app was left during the sit (saw '${left_the_app}' in front) — this case only proves anything while we stay inside"
    rc=1
  fi
  if (( limited == 0 )); then
    fail "sat ${wait_s}s inside ${GROUP_LIMIT_PKG} with a ${limit_min}m GROUP budget and the limit never fired mid-session"
    grep -E "evaluate package=${GROUP_LIMIT_PKG}|clock (started|stopped|exited)|daily_limit_reached" \
      "$LOGCAT_FILE" 2>/dev/null | tail -12 >&2
    stop_logcat
    # Save the capture BEFORE anything else truncates it (every later case's `start_logcat` does):
    # "the clock never started for a group member", "it ticked and the budget had not crossed" and
    # "it blocked and the grep missed it" are three different bugs and only the capture tells them apart.
    cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-group-limit-midsession-FAIL.txt" 2>/dev/null || true
    return 1
  fi

  # The block landed. Prove it reached the SCREEN without an accessibility session: the overlay is
  # its own activity, so the foreground moving from the member to Nudge is the arrival.
  local fg_blocked
  for ((i = 0; i < 10; i++)); do
    fg_blocked="$(foreground_package)"
    [[ "$fg_blocked" == "$APP_ID" ]] && break
    sleep 1
  done
  shot 55-group-limit-midsession
  if [[ "$fg_blocked" != "$APP_ID" ]]; then
    fail "the limit fired but Nudge's overlay never came to the front (got '${fg_blocked}')"
    rc=1
  fi

  # 7. Push the member back in front WITHOUT going home: same sitting, so the block must be shown
  #    again and must NOT be counted again (issue #36's invariant, on a timer-driven path).
  ash monkey -p "$GROUP_LIMIT_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 8
  shot 56-group-limit-screen-again
  local fg_again
  fg_again="$(foreground_package)"
  [[ "$fg_again" == "$APP_ID" ]] ||
    warn "re-fronting the app did not put the limit screen back (got '${fg_again}') — the count assertion below is the real gate"

  # 8. Leave for good and read the count: +1 for the whole episode.
  go_home
  nudge_route_home
  local after b_after w_after
  after="$(read_blocked_counts)" || { fail "could not re-read the week summary"; return 1; }
  b_after="${after% *}"; w_after="${after#* }"
  info "after:  blocked=${b_after} walkedAway=${w_after}"
  shot 57-dashboard-after-group-midsession
  stop_logcat
  cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-group-limit-midsession.txt" 2>/dev/null || true

  local db=$(( b_after - b_before )) dw=$(( w_after - w_before )) relaunches
  relaunches="$(log_count_re "$clock_re")"
  (( db == 1 )) || {
    fail "Blocked moved by ${db}, expected exactly +1 (the mid-session block is one confrontation, whatever the clock did: ${relaunches} foreground_clock lines)"
    rc=1
  }
  (( dw == 0 )) || { fail "Walked away moved by ${dw}, expected 0 — nothing was declined in this case"; rc=1; }

  CASE_NOTE="${GROUP_LIMIT_LABEL} usage=${usage_ms}ms, derived group limit=${limit_min}m, fired mid-session after ~${remaining_s}s, ${relaunches} clock blocks, Blocked ${b_before}->${b_after}"
  return $rc
}

# ── bounce-non-apps (#181): a system sheet is not an app the user bounced through ──
#
# The report: Delay mode, two apps opened, "Bro. wtf. bounced through 4 apps". A sheet (photo
# picker, document picker, sound picker, account chooser) is an activity of its own package with a
# focused app window, so the classifier reports it as the app in front, and before #181 the check-in
# counted it. Since #181 only a package with a launcher entry that is not a home screen counts.
#
# Two halves on ONE streak, and the order is the proof:
#   NEGATIVE  wall YouTube · sheet 1 · YouTube · app a · sheet 2 · app a · Home · wall YouTube.
#             Two walls, and YouTube + a + two sheets = MIN_APPS, so the pre-#181 rule posts here.
#             The fix posts nothing, and logs each sheet as BOUNCE-SKIP why=not_launchable.
#   POSITIVE  app b (still silent: three apps) · app c: posts once, the BOUNCE line names exactly
#             YouTube, a, b, c with two walls, and notification id 3 is updated. Without this half a
#             check-in that never fires at all would pass the negative.
#   COOLDOWN  app a again: still one post.
#
# Fixture honesty, on the device itself: every app must have a launcher entry and every sheet must
# not (`cmd package resolve-activity`, the same MAIN+INFO then MAIN+LAUNCHER lookup the app's
# getLaunchIntentForPackage does). An answer the script cannot read is a FIXTURE failure, never a
# guess: an "app" that is really not launchable would fail the positive for the wrong reason, a
# "sheet" that is launchable would make the negative a test of nothing. MIN_APPS / MIN_WALLS and the
# notification id are read out of the Kotlin sources, not retyped.
#
# From the moment the check-in is on until the verdicts, NOTHING here takes a UI dump: a
# `uiautomator dump` can rebind the accessibility service, and a rebind forgets the streak
# (docs/architecture/bounce-check-in.md, "Process death, or any accessibility-service rebind").
# Only am / monkey / `dumpsys activity` / logcat, as group-limit-midsession does mid-session.
#
# Needs debug logging (setup turns it on): the oracle is the service's own lines.
BOUNCE_DETECTOR_KT="${REPO_ROOT}/app/src/main/java/com/astraedus/nudge/domain/bounce/BounceDetector.kt"
BOUNCE_NOTIFIER_KT="${REPO_ROOT}/app/src/main/java/com/astraedus/nudge/service/BounceCheckInNotifier.kt"
# BounceDetector.neverCountedPackages minus Nudge itself: these return before the countability is
# asked, so they log no BOUNCE-SKIP and a "sheet" in one of them would exercise nothing (the Android
# 12 share sheet lives in `android`). test-device-qa.sh compares this list with the Kotlin one.
BOUNCE_NEVER_COUNTED="android com.android.systemui com.android.permissioncontroller com.google.android.permissioncontroller"
# Candidate sheets, tried in order until two different non-launchable packages come up. Each is ONE
# string for the device shell (the quotes keep `image/*` from being globbed there; see device_clock
# for why `ash` must get one argument). Whichever two the device has are what the case uses.
BOUNCE_SHEET_INTENTS=(
  "-a android.intent.action.GET_CONTENT -t 'image/*'"
  "-a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*'"
  "-a android.intent.action.RINGTONE_PICKER"
  "-a com.google.android.gms.common.account.CHOOSE_ACCOUNT"
)

# `const val <NAME>: Int = <n>` out of a Kotlin file; prints nothing if it is not there.
kotlin_int_const() { # file name
  sed -n "s/^ *\(private \)\{0,1\}const val $2\(: Int\)\{0,1\} = \([0-9][0-9]*\).*/\3/p" "$1" 2>/dev/null | head -1
}

# yes | no | unknown: does <pkg> have a launcher entry on the device? "no" only when BOTH lookups
# answer "No activity found"; anything else unreadable (an empty answer, a component of another
# package) is "unknown", which every caller turns into a FIXTURE failure.
launchable_state() { # pkg
  local pkg="$1" cat out line nos=0
  for cat in android.intent.category.INFO android.intent.category.LAUNCHER; do
    out="$(ash "cmd package resolve-activity --brief -a android.intent.action.MAIN -c ${cat} ${pkg}" 2>/dev/null | tr -d '\r')"
    while IFS= read -r line; do
      [[ "$line" == "${pkg}/"* ]] && { echo yes; return 0; }
    done <<<"$out"
    [[ "$out" == *"No activity found"* ]] && nos=$((nos + 1))
  done
  (( nos == 2 )) && echo no || echo unknown
}

# The <n> apps to bounce through, one per line: from BOUNCE_APP_CANDIDATES, installed, launchable,
# with no fixture rule, and none of the packages another case owns (a rule on one would wall it).
pick_bounce_apps() { # n
  local want="$1" installed pkg state picked=()
  installed="$(ash pm list packages 2>/dev/null | tr -d '\r')"
  for pkg in $BOUNCE_APP_CANDIDATES; do
    (( ${#picked[@]} >= want )) && break
    case " ${YOUTUBE_PKG} ${LIMIT_PKG} ${GROUP_LIMIT_PKG} ${BOUNDARY_PKG} ${LAUNCHER_PKG} ${APP_ID} " in
      *" ${pkg} "*) continue ;;
    esac
    grep -qF "\"${pkg}\"" "${REPO_ROOT}/.maestro/fixtures/rules.json" && continue
    grep -qFx "package:${pkg}" <<<"$installed" || continue
    state="$(launchable_state "$pkg")"
    case "$state" in
      yes) picked+=("$pkg") ;;
      no)  warn "bounce: ${pkg} has no launcher entry on this device, so it is not an app here; skipped" ;;
      *)   fail "FIXTURE: could not read whether ${pkg} is launchable (resolve-activity gave no usable answer)"; return 1 ;;
    esac
  done
  if (( ${#picked[@]} < want )); then
    fail "FIXTURE: only ${#picked[@]} of ${want} launchable, ruleless apps among BOUNCE_APP_CANDIDATES"
    return 1
  fi
  printf '%s\n' "${picked[@]}"
}

# Prints the new foreground package once it is no longer <pkg>; rc 1 if it never changes.
wait_fg_not() { # package timeout_secs
  local not="$1" timeout="${2:-10}" i fg
  for ((i = 0; i < timeout; i++)); do
    fg="$(foreground_package)"
    [[ -n "$fg" && "$fg" != "$not" ]] && { printf '%s\n' "$fg"; return 0; }
    sleep 1
  done
  return 1
}

# Before anything is armed: which package does each candidate sheet open as, and is it a sheet by
# #181's rule? Prints "<pkg><TAB><intent>" for the first <n> distinct non-launchable ones.
probe_bounce_sheets() { # n [packages the case bounces through, which a sheet must not be]
  local want="$1"; shift
  local intent fg state found=0 seen=" $* ${APP_ID} ${LAUNCHER_PKG} ${YOUTUBE_PKG} "
  for intent in "${BOUNCE_SHEET_INTENTS[@]}"; do
    (( found >= want )) && break
    go_home
    wait_fg "$LAUNCHER_PKG" 10 || { fail "Home did not reach the launcher before the sheet probe"; return 1; }
    ash "am start ${intent}" >/dev/null 2>&1
    if ! fg="$(wait_fg_not "$LAUNCHER_PKG" 8)"; then
      warn "bounce: nothing came up for '${intent}' on this device"
      continue
    fi
    go_home
    case "$seen" in *" ${fg} "*) continue ;; esac
    seen+="${fg} "
    case " ${BOUNCE_NEVER_COUNTED} " in
      *" ${fg} "*) warn "bounce: '${intent}' opened ${fg}, which the check-in never counts anyway; not a test of #181"; continue ;;
    esac
    state="$(launchable_state "$fg")"
    case "$state" in
      no)  printf '%s\t%s\n' "$fg" "$intent"; found=$((found + 1)) ;;
      yes) warn "bounce: '${intent}' opened ${fg}, which HAS a launcher entry, so it counts by design (#181's known gap); not a sheet for this case" ;;
      *)   fail "FIXTURE: could not read whether the sheet ${fg} is launchable"; return 1 ;;
    esac
  done
  if (( found < want )); then
    fail "FIXTURE: only ${found} of ${want} non-launchable sheets came up from BOUNCE_SHEET_INTENTS"
    return 1
  fi
}

# Reads the trace lines in the case's logcat capture:
#   skip <pkg>  the `why` of the LAST BOUNCE-SKIP for that package (nothing if none)
#   fire        "unit=<u> count=<n> walls=<w> apps=<sorted,comma-joined>" of the LAST BOUNCE line
# The regex anchors on the marker after whitespace and takes the JSON to the end of the line, so a
# BOUNCE-SKIP line is never read as a fire and the logcat prefix (`-v time`) does not matter.
bounce_trace() { # skip <pkg> | fire
  python3 -I -c '
import json, re, sys
path, what = sys.argv[1], sys.argv[2]
pat = re.compile(r"(?:^|\s)(BOUNCE-SKIP|BOUNCE) (\{.*\})\s*$")
last = None
try:
    lines = open(path, errors="replace").read().splitlines()
except OSError:
    lines = []
for line in lines:
    m = pat.search(line)
    if not m:
        continue
    try:
        o = json.loads(m.group(2))
    except ValueError:
        continue
    if what == "skip" and m.group(1) == "BOUNCE-SKIP" and o.get("pkg") == sys.argv[3]:
        last = o.get("why")
    elif what == "fire" and m.group(1) == "BOUNCE":
        last = "unit=%s count=%s walls=%s apps=%s" % (
            o.get("unit"), o.get("count"), o.get("walls"), ",".join(sorted(o.get("apps") or [])))
if last is not None:
    print(last)
' "$LOGCAT_FILE" "$@"
}

# The backup file that sets ONLY the check-in switch: no rules, groups or history, so importing it
# changes nothing else (the import merges, and an absent setting is left alone).
#
# "Ask before opening" goes the other way: this case may not dump the screen, so it cannot find
# Continue, and its two walls must open by themselves. The closing `false` import turns it back on.
bounce_settings_json() { # true|false
  local ask
  case "$1" in true) ask=false ;; false) ask=true ;; *) fail "bounce_settings_json: '$1' is not true or false"; return 1 ;; esac
  printf '{"version":1,"exportedAt":1759000000000,"rules":[],"groups":[],"history":[],"settings":{"bounceCheckInEnabled":%s,"askBeforeOpening":%s}}\n' "$1" "$ask"
}

# Sets the switch to a VALUE through Settings > Import backup, the path the user has. Not a tap on the
# Settings row: a tap TOGGLES, so its result depends on a state the script would have to read first.
set_bounce_checkin() { # true|false
  local local_file="${WORK}/bounce-$1.json" device_file="/sdcard/Download/nudge-qa-bounce-$1.json"
  bounce_settings_json "$1" >"$local_file" || return 1
  push_to_download "$local_file" "$device_file" || { fail "could not push ${device_file##*/} to the device"; return 1; }
  import_backup_file "$device_file"
}

# Waits until the capture holds at least <n> lines containing <fixed text>.
wait_log_count() { # fixed n timeout_secs
  local i
  for ((i = 0; i < $3; i++)); do
    (( $(log_count "$1") >= $2 )) && return 0
    sleep 1
  done
  (( $(log_count "$1") >= $2 ))
}

# Foreground is <pkg>, and still is a moment later: a Delay overlay that lands after the app
# resumed is waited out instead of being raced by the next launch.
bounce_settle() { # pkg
  wait_fg "$1" 30 || return 1
  sleep 3
  wait_fg "$1" 30
}

bounce_open() { # pkg
  ash monkey -p "$1" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  bounce_settle "$1" || { fail "${1} did not come to the foreground (got '$(foreground_package)')"; return 1; }
}

bounce_visit_sheet() { # pkg intent
  ash "am start ${2}" >/dev/null 2>&1
  wait_fg "$1" 10 || { fail "the sheet ${1} did not come up again (got '$(foreground_package)')"; return 1; }
  sleep 2
}

# The negative half's verdict. Every check is made and reported, not just the first that fails.
bounce_negative_verdict() { # posts notif_before notif_after why_sheet1 why_sheet2 sheet1 sheet2
  local bad=0 why sheet i
  (( $1 == 0 )) || { fail "the check-in POSTED ($1x) on two apps and two sheets: #181 is back"; bad=1; }
  [[ "$3" == "$2" ]] || { fail "notification ${BOUNCE_NOTIF_ID:-?} was updated (${2} -> ${3}) on two apps and two sheets"; bad=1; }
  for i in 0 1; do
    why=$([[ $i == 0 ]] && echo "$4" || echo "$5"); sheet=$([[ $i == 0 ]] && echo "$6" || echo "$7")
    case "$why" in
      not_launchable) ;;
      "") fail "no BOUNCE-SKIP for ${sheet}: it never reached the count as an app, so this run did not exercise #181 (FIXTURE)"; bad=1 ;;
      *)  fail "${sheet} was left out as '${why}', expected not_launchable"; bad=1 ;;
    esac
  done
  return $bad
}

# The positive half's verdict: exactly one post, the notification updated, and the BOUNCE line
# naming exactly the expected apps and walls.
bounce_positive_verdict() { # posts notif_before notif_after fire_summary expected_summary
  local bad=0
  (( $1 == 1 )) || { fail "expected exactly one check-in on ${5}, got $1"; bad=1; }
  (( $3 > $2 )) || { fail "notification ${BOUNCE_NOTIF_ID:-?} was not updated (${2} -> ${3})"; bad=1; }
  [[ "$4" == "$5" ]] || { fail "the check-in counted '${4:-nothing}', expected '${5}'"; bad=1; }
  return $bad
}

case_bounce_non_apps() {
  local rc=0
  youtube_pip_off
  bounce_non_apps_body || rc=$?
  stop_logcat
  cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-bounce-non-apps.txt" 2>/dev/null || true
  go_home
  # The check-in is off by default and later cases assume it: a failed switch-back fails the case.
  set_bounce_checkin false ||
    { fail "could not switch the bounce check-in back off: turn it off in Settings > Check-ins by hand"; rc=1; }
  youtube_pip_restore
  return $rc
}

bounce_non_apps_body() {
  local min_apps min_walls
  min_apps="$(kotlin_int_const "$BOUNCE_DETECTOR_KT" MIN_APPS)"
  min_walls="$(kotlin_int_const "$BOUNCE_DETECTOR_KT" MIN_WALLS)"
  BOUNCE_NOTIF_ID="$(kotlin_int_const "$BOUNCE_NOTIFIER_KT" BOUNCE_NOTIFICATION_ID)"
  if [[ -z "$min_apps" || -z "$min_walls" || -z "$BOUNCE_NOTIF_ID" ]]; then
    fail "FIXTURE: could not read MIN_APPS / MIN_WALLS / BOUNCE_NOTIFICATION_ID from the Kotlin sources"
    return 1
  fi
  # The sequence below is built on the detector's numbers: exactly two walls (YouTube, Home,
  # YouTube); before the fix it counts YouTube + one app + two sheets (= MIN_APPS); the positive half
  # needs MIN_APPS - 1 apps besides YouTube. A detector change must revisit the sequence, so a
  # mismatch fails here instead of passing or failing for a reason nobody designed.
  (( min_walls == 2 && min_apps == 4 )) ||
    { fail "FIXTURE: the sequence is built for MIN_WALLS=2 and MIN_APPS=4, the detector has ${min_walls} / ${min_apps}"; return 1; }
  local n_apps=$(( min_apps - 1 )) n_sheets=$(( min_apps - 2 ))

  local out apps=() sheets=() intents=() p i
  out="$(pick_bounce_apps "$n_apps")" || return 1
  mapfile -t apps <<<"$out"
  out="$(probe_bounce_sheets "$n_sheets" "${apps[@]}")" || return 1
  while IFS=$'\t' read -r p i; do sheets+=("$p"); intents+=("$i"); done <<<"$out"
  info "bounce: apps ${apps[*]}; sheets ${sheets[*]}"

  # Switch it on FROM OFF, with the capture started in between: the service logs
  # `bounce check-in enabled=` on every change and every reconnect, so only a line written after
  # the `true` import (and the last one) proves the switch is on now. Off also clears any cooldown
  # an earlier check-in left.
  set_bounce_checkin false || return 1
  start_logcat
  set_bounce_checkin true || return 1
  local last=""
  for ((i = 0; i < 20; i++)); do
    last="$(grep -F "bounce check-in enabled=" "$LOGCAT_FILE" 2>/dev/null | tail -1)"
    [[ "$last" == *"enabled=true"* ]] && break
    sleep 1
  done
  [[ "$last" == *"enabled=true"* ]] ||
    { fail "no 'bounce check-in enabled=true' after the import (last: '${last}'); is debug logging on? run 'setup'"; return 1; }
  sleep 3
  a11y_is_bound || { fail "Nudge's accessibility service is not bound after the import"; return 1; }
  # NO UI DUMPS FROM HERE TO THE VERDICTS (see the header).

  local u0 walls
  u0="$(nudge_notif_update_ms "$BOUNCE_NOTIF_ID")"
  local delay="block package=${YOUTUBE_PKG} reason=delay_rule"

  # Wall 1.
  go_home
  wait_fg "$LAUNCHER_PKG" 10 || { fail "Home did not reach the launcher"; return 1; }
  ash am force-stop "$YOUTUBE_PKG" >/dev/null 2>&1
  sleep 1
  walls="$(log_count "$delay")"
  ash monkey -p "$YOUTUBE_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  wait_log_count "$delay" $(( walls + 1 )) 20 || { fail "wall 1: ${YOUTUBE_PKG} was not gated (no delay_rule decision)"; return 1; }
  bounce_settle "$YOUTUBE_PKG" || { fail "wall 1: the countdown never let ${YOUTUBE_PKG} through"; return 1; }

  # Sheet 1 over YouTube, back to YouTube; app a, sheet 2 over it, back to a.
  bounce_visit_sheet "${sheets[0]}" "${intents[0]}" || return 1
  bounce_open "$YOUTUBE_PKG" || return 1
  bounce_open "${apps[0]}" || return 1
  bounce_visit_sheet "${sheets[1]}" "${intents[1]}" || return 1
  bounce_open "${apps[0]}" || return 1

  # Wall 2: Home revokes the pass, so YouTube is walled again, and it is a new wall (they went home).
  go_home
  wait_fg "$LAUNCHER_PKG" 10 || { fail "Home did not reach the launcher"; return 1; }
  walls="$(log_count "$delay")"
  ash monkey -p "$YOUTUBE_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  wait_log_count "$delay" $(( walls + 1 )) 20 || { fail "wall 2: ${YOUTUBE_PKG} was not gated after Home"; return 1; }
  bounce_settle "$YOUTUBE_PKG" || { fail "wall 2: the countdown never let ${YOUTUBE_PKG} through"; return 1; }
  # A sheet's facts are read off the event thread and the streak re-checked when they land.
  sleep 5

  # NEGATIVE: before #181 this exact sequence posted (YouTube, a and the two sheets, two walls).
  bounce_negative_verdict "$(log_count "bounce check-in posted ")" "$u0" "$(nudge_notif_update_ms "$BOUNCE_NOTIF_ID")" \
    "$(bounce_trace skip "${sheets[0]}")" "$(bounce_trace skip "${sheets[1]}")" "${sheets[0]}" "${sheets[1]}" || return 1
  info "negative: no check-in on YouTube, ${apps[0]} and two sheets; both sheets logged not_launchable"

  # POSITIVE: the same streak, real apps. One short of MIN_APPS stays silent; the last one posts.
  local k
  for ((k = 1; k < n_apps - 1; k++)); do
    bounce_open "${apps[$k]}" || return 1
  done
  (( $(log_count "bounce check-in posted ") == 0 )) ||
    { fail "the check-in posted with only $(( min_apps - 1 )) apps"; return 1; }
  ash monkey -p "${apps[$((n_apps - 1))]}" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  wait_log_count "bounce check-in posted " 1 15 || true
  sleep 2
  local expected
  expected="$(printf '%s\n' "$YOUTUBE_PKG" "${apps[@]}" | LC_ALL=C sort | paste -sd, -)"
  bounce_positive_verdict "$(log_count "bounce check-in posted ")" "$u0" "$(nudge_notif_update_ms "$BOUNCE_NOTIF_ID")" \
    "$(bounce_trace fire)" "unit=apps count=${min_apps} walls=${min_walls} apps=${expected}" || return 1

  # COOLDOWN: one more app inside the 30 minutes posts nothing new.
  bounce_open "${apps[0]}" || return 1
  sleep 3
  (( $(log_count "bounce check-in posted ") == 1 )) ||
    { fail "a second check-in posted inside the cooldown"; return 1; }

  CASE_NOTE="sheets ${sheets[*]} not counted (no post on 2 apps + 2 sheets, 2 walls); posted once on ${min_apps} apps; cooldown held"
  return 0
}

# ── notif-idle (#63): the ongoing notification is posted on CHANGE, never on a timer ──
#
# Two halves, and the ORDER matters.
#
# The change-driven half runs FIRST, while the process is certainly alive and the device awake.
# Running it after the idle window (the first arrangement) failed both its assertions, and not
# because the build was wrong: `NudgeMonitorService` re-evaluates health on EVENTS — an unbind
# fires `AccessibilityConnectionSignal` from the accessibility service's own `onDestroy`, a
# rebind from `onServiceConnected` — with `HEALTH_POLL_INTERVAL_MS` (FIVE MINUTES) as the only
# backstop. Coming out of 300s of doze, the monitor process may legitimately be gone, which is
# exactly what #63's battery fix wants; there is then nobody left to re-post, and a 10-second
# expectation is measuring the harness, not the app. So: prove the posting-on-change behaviour
# while it is observable, then prove the silence separately.
#
# A logcat capture is kept either way, because "did not re-post" and "was never asked to
# re-post" are indistinguishable from `dumpsys notification` alone.
case_notif_idle() {
  local rc=0 r0 u0 c0
  start_logcat
  r0="$(nudge_notif_records)"; c0="${r0% *}"; u0="${r0#* }"
  [[ "$u0" == "0" ]] && { fail "no nudge notification record found (id=1, channel=nudge_monitor)"; return 1; }
  info "baseline: records=${c0} mUpdateTimeMs=${u0}"

  # ── Half 1: it MUST post when the state changes ──
  # Revoking the accessibility grant makes the notification's claim ("Nudge is active") false,
  # so exactly one re-post is owed. A notification that never updates is as broken as one that
  # updates every 90 seconds — it is the bug #23 reported from the other side, a green tick over
  # dead enforcement.
  local saved="$SAVED_A11Y_SERVICES" mu su bu
  if ! revoke_a11y; then
    stop_logcat
    return 1
  fi
  info "accessibility grant revoked and the service is confirmed UNBOUND"
  mu="$(wait_notif_change "$u0" 45)"
  if [[ -z "$mu" ]]; then
    fail "the ongoing notification did NOT update after the accessibility grant was revoked — it is claiming Nudge is active while it is not"
    grep -E 'NudgeMonitorService|StatusNotificationGate|AccessibilityConnection' "$LOGCAT_FILE" 2>/dev/null | tail -5 >&2
    rc=1
    mu="$u0"
  else
    info "grant revoked -> notification updated (${u0} -> ${mu}), as designed"
    # ...and then stops. One post per change is the whole invariant; checking only the first
    # half would pass a build that re-posts on a timer the moment anything happens.
    sleep 12
    su="$(nudge_notif_records)"; su="${su#* }"
    if [[ "$su" != "$mu" ]]; then
      fail "the notification kept re-posting after the state settled (${mu} -> ${su}) — that is #63"
      rc=1
    else
      info "and then went quiet, as designed"
    fi
    mu="$su"
  fi

  # Restore the grant — one more owed post — guarding against a literal "null", which is what
  # `settings get` prints for an unset key and what the exit trap already refuses to write back.
  if [[ -n "$saved" && "$saved" != "null" ]]; then
    ash settings put secure enabled_accessibility_services "$saved" >/dev/null 2>&1
  else
    ash settings put secure enabled_accessibility_services "$A11Y_COMPONENT" >/dev/null 2>&1
  fi
  ash settings put secure accessibility_enabled 1 >/dev/null 2>&1
  bu="$(wait_notif_change "$mu" 45)"
  if [[ -z "$bu" ]]; then
    fail "the ongoing notification did NOT update after the grant was restored"
    rc=1
    bu="$mu"
  else
    info "grant restored -> notification updated (${mu} -> ${bu})"
  fi
  ensure_grants >/dev/null 2>&1 || warn "accessibility service did not rebind after the toggle"

  # ── Half 2: it must NOT post while nothing changes. This is the #63 gate. ──
  # `svc power stayon true` — which this runner sets so the other cases can drive the UI — keeps
  # the screen awake while charging and would win against KEYCODE_SLEEP, leaving this half
  # measuring an AWAKE phone and quietly proving nothing.
  local before_idle
  before_idle="$(nudge_notif_records)"
  local ci="${before_idle% *}" ui="${before_idle#* }"
  info "idling ${NOTIF_IDLE_SECS}s with the screen off (from mUpdateTimeMs=${ui})"
  ash svc power stayon false >/dev/null 2>&1
  sleep 1
  ash input keyevent KEYCODE_SLEEP >/dev/null 2>&1
  sleep 3
  local wake
  wake="$(ash dumpsys power 2>/dev/null | tr -d '\r' | sed -n 's/.*mWakefulness=\([A-Za-z]*\).*/\1/p' | head -1)"
  if [[ "$wake" == "Awake" ]]; then
    warn "the screen did not go off (mWakefulness=${wake}); #63 is about an IDLE phone, so this reading is weaker than it looks"
  else
    info "screen off (mWakefulness=${wake})"
  fi
  sleep "$NOTIF_IDLE_SECS"
  "${HOME}/bin/astra-pixel-unlock.sh" >/dev/null 2>&1 || true
  ash svc power stayon true >/dev/null 2>&1

  local after_idle cf uf
  after_idle="$(nudge_notif_records)"; cf="${after_idle% *}"; uf="${after_idle#* }"
  info "after idle: records=${cf} mUpdateTimeMs=${uf}"
  if [[ "$uf" != "$ui" ]]; then
    fail "the ongoing notification was re-posted while idle (mUpdateTimeMs ${ui} -> ${uf}) — #63 regressed"
    rc=1
  fi
  if [[ "$cf" != "$ci" ]]; then
    fail "nudge notification count changed while idle (${ci} -> ${cf})"
    rc=1
  fi

  stop_logcat
  cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-notif-idle.txt" 2>/dev/null || true
  CASE_NOTE="posted on grant revoke, went quiet, posted on restore; then ${NOTIF_IDLE_SECS}s idle with mUpdateTimeMs unchanged"
  return $rc
}

# Polls for the ongoing notification's mUpdateTimeMs to move off `$1`, up to `$2` seconds.
# Prints the new value, or nothing if it never moved.
wait_notif_change() { # previous_update_ms timeout_secs
  local prev="$1" timeout="${2:-45}" i now
  for ((i = 0; i < timeout; i += 3)); do
    now="$(nudge_notif_records)"; now="${now#* }"
    if [[ "$now" != "$prev" && "$now" != "0" ]]; then
      printf '%s' "$now"
      return 0
    fi
    sleep 3
  done
  return 1
}

CRASH_BASELINE=""
# How many dropbox entries record OUR APP CRASHING or hanging.
#
# COUNTED BY TAG, not by "the text mentions our package", and the difference is a red gate.
# `dumpsys dropbox` also holds `system_server_wtf` entries — the SYSTEM's own soft assertions — and
# several of them name whatever app they were about. Measured on 2026-09-29: this run's `pm clear`
# raced a scheduled `androidx.work` job and the JobScheduler logged
# `Hasn't been prepared: JobStatus{… dev.astraedus.nudge/…SystemJobService …}`, so the old count
# rose by one and `crash-check` FAILED on a run where `Crashed services:{}` was empty and the app
# never died once. A gate that reports the harness's own side effects as app crashes gets ignored,
# which is the only way a crash gate can really fail.
#
# The tags below are the ones Android writes when an APP process crashes, crashes natively, or ANRs.
# A `system_server_wtf` naming us is worth reading, and `case_crash_check` prints it — as a warning.
CRASH_TAGS='data_app_crash|data_app_native_crash|data_app_anr|system_app_crash|system_app_native_crash|system_app_anr'

count_app_crashes() {
  local n
  n="$(ash "dumpsys dropbox --print | grep -E '^[0-9-]+ [0-9:]+ ($CRASH_TAGS) ' -A6 | grep -c '^Process: ${APP_ID}'" 2>/dev/null | tr -d '\r')"
  printf '%s' "${n:-0}"
}

# crash_baseline [start|continue]
#   (none)    a per-invocation window — what `all` and every single case have always had.
#   start     the first chunk of a series (it carries `setup`): ALSO records the count in
#             CRASH_BASELINE_FILE.
#   continue  a later chunk: reuses the recorded count, so `crash-check` keeps meaning "no crash
#             since the series started". Re-baselining per chunk would let a crash during group1
#             pass a crash-check that only watches group5 — the chunked gate quietly weaker than
#             `all`. A missing or stale file (> 3h: a series is ~25 minutes, so older is some
#             other day's) falls back to a fresh baseline and says so, rather than inventing a window.
CRASH_BASELINE_FILE="${CRASH_BASELINE_FILE:-${QA_CACHE_DIR}/crash-baseline}"
CRASH_BASELINE_MAX_AGE_SECS=10800

crash_baseline() {
  local mode="${1:-}" stored="" stamp="" age
  CRASH_BASELINE="$(count_app_crashes)"
  case "$mode" in
    start)
      printf '%s %s\n' "$CRASH_BASELINE" "$(date +%s)" >"$CRASH_BASELINE_FILE" ;;
    continue)
      # `2>` BEFORE `<`: redirections apply left to right, so the other order prints "No such file"
      # for the very case (no earlier group1) this branch exists to handle quietly.
      read -r stored stamp 2>/dev/null <"$CRASH_BASELINE_FILE" || true
      age=-1
      [[ "$stamp" =~ ^[0-9]+$ ]] && age=$(( $(date +%s) - stamp ))
      if [[ "$stored" =~ ^[0-9]+$ ]] && (( age >= 0 && age <= CRASH_BASELINE_MAX_AGE_SECS )); then
        CRASH_BASELINE="$stored"
        info "crash baseline carried over from the start of the series: ${stored} (${age}s ago)"
      else
        warn "no fresh crash baseline from a group1 run: crash-check will only cover THIS chunk (start the series with group1)"
      fi ;;
  esac
}

case_crash_check() {
  local rc=0 crashed now
  crashed="$(ash dumpsys accessibility 2>/dev/null | tr -d '\r' | grep -i 'Crashed services' | head -1)"
  info "accessibility: ${crashed:-<no Crashed services line>}"
  if [[ "$crashed" != *'Crashed services:{}'* ]]; then
    fail "accessibility reports crashed services: ${crashed}"
    rc=1
  fi
  now="$(count_app_crashes)"
  info "dropbox crash/ANR entries for ${APP_ID}: baseline=${CRASH_BASELINE} now=${now}"
  if (( now > CRASH_BASELINE )); then
    fail "${APP_ID} crashed or ANRed $(( now - CRASH_BASELINE )) time(s) during this run"
    ash "dumpsys dropbox --print | grep -E '^[0-9-]+ [0-9:]+ ($CRASH_TAGS) ' -A25" 2>/dev/null | tail -80 >&2
    rc=1
  fi
  # The system's own soft assertions are NOT app crashes, and must not fail this case -- but they
  # are worth seeing, because a flood of them naming us usually means we are provoking the platform.
  local wtf
  wtf="$(ash "dumpsys dropbox --print | grep -c 'system_server_wtf'" 2>/dev/null | tr -d '\r')"
  info "system_server_wtf entries on the device (not app crashes): ${wtf:-0}"
  CASE_NOTE="Crashed services:{} · app crash/ANR delta $(( now - CRASH_BASELINE ))"
  return $rc
}

# ── refusal-alert (#62): a REFUSED foreground-service start is a fault of its own ──
case_refusal_alert() {
  if ! has_watchdog_receiver; then
    CASE_NOTE="debug-only trigger absent (release build) — run with APK=debug to cover #62"
    return 77   # SKIP
  fi
  local rc=0 first second
  # PRECONDITION: accessibility must be HEALTHY. `faultToReport` ranks an accessibility fault
  # ABOVE a refused service start on purpose — `ACCESSIBILITY_DISABLED` means blocking is
  # actually dead, which is worse — so with the grant missing the watchdog correctly reports
  # ACCESSIBILITY_DISABLED and this case would "fail" on a perfectly good build. Observed
  # exactly that when an earlier step left the service unbound:
  #   cycle 1: granted=false … reported=ACCESSIBILITY_DISABLED (service start REFUSED by platform)
  #   cycle 2: wasDegraded=true … reported=none        (cycle 1 had spent the 12h cooldown)
  # Same lesson as `revoke_a11y`: check the precondition, and blame the harness when it is the
  # harness. Never report "the app did not raise the fault" for a state the app was never in.
  if ! a11y_is_bound; then
    warn "accessibility is not bound entering refusal-alert — repairing before injecting"
    ensure_grants || {
      fail "PRECONDITION UNMET: accessibility will not bind, so the watchdog would report ACCESSIBILITY_DISABLED (which outranks MONITOR_START_BLOCKED). Harness problem, not an app problem."
      return 1
    }
  fi
  ash appops set "$APP_ID" SYSTEM_ALERT_WINDOW deny >/dev/null 2>&1
  ash am force-stop "$APP_ID" >/dev/null 2>&1
  sleep 2
  # RE-GRANT AFTER THE FORCE-STOP. `am force-stop` does not merely unbind the accessibility
  # service — it clears our component out of `enabled_accessibility_services` entirely, the same
  # pruning `pm clear` triggers. So the snapshot arrives as `granted=false connected=false`, the
  # watchdog correctly reports ACCESSIBILITY_DISABLED (which outranks a refused service start),
  # and the case never reaches the state #62 is about. Measured twice:
  #   cycle 1: granted=false … reported=ACCESSIBILITY_DISABLED (service start REFUSED by platform)
  #   cycle 2: wasDegraded=true … reported=none   (cycle 1 had already spent the 12h cooldown)
  # docs/architecture/service-lifecycle-and-watchdog.md's recipe omits this step; on this device
  # it is required. What #62 needs is granted+connected TRUE with monitorRunning FALSE — i.e. the
  # service alive but its foreground-service start refused, which is the configuration the whole
  # fault describes. Re-granting cannot accidentally heal it: `onServiceConnected`'s own start
  # attempt is refused by the same denied overlay permission, so `isRunning` stays false.
  # `ensure_a11y_bound`, NOT `ensure_grants`: the composite helper would set
  # `SYSTEM_ALERT_WINDOW allow` and undo the denial three lines above — and because that
  # permission IS the foreground-service-start exemption, the start then succeeds and the
  # snapshot comes back healthy (`monitorRunning=true … notify=none dismiss=true`), with no
  # fault left to report. Measured.
  ensure_a11y_bound || {
    fail "PRECONDITION UNMET: could not restore the accessibility grant after the force-stop. Harness problem, not an app problem."
    ash appops set "$APP_ID" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1
    return 1
  }
  info "grant restored (overlay still DENIED); snapshot should read granted=true connected=true monitorRunning=false"
  # --ez reset true clears the degraded flag and the 12-hour alert cooldown, which is
  # what makes this case re-runnable instead of testable twice a day.
  first="$(ash am broadcast -a "$WATCHDOG_ACTION" -n "$WATCHDOG_RECEIVER" --ez reset true 2>&1 | tr -d '\r')"
  info "cycle 1: ${first}"
  sleep 3
  second="$(ash am broadcast -a "$WATCHDOG_ACTION" -n "$WATCHDOG_RECEIVER" 2>&1 | tr -d '\r')"
  info "cycle 2: ${second}"
  # THE BENCH CANNOT ALWAYS REACH THIS STATE, and that is a SKIP, not a FAIL.
  #
  # #62 needs granted+connected TRUE with the monitor service DEAD and its restart REFUSED.
  # Getting there on this device is a vice:
  #   - `am force-stop` prunes our component out of `enabled_accessibility_services`, so without
  #     a re-grant the snapshot is `granted=false` and the watchdog correctly reports
  #     ACCESSIBILITY_DISABLED, which OUTRANKS a refused start by design.
  #   - but re-granting rebinds the service, whose `onServiceConnected` starts the monitor — and
  #     on this Pixel 3 / API 31 that start SUCCEEDS even with SYSTEM_ALERT_WINDOW denied
  #     (measured three times: `monitorRunning=true … notify=none dismiss=true`, i.e. healthy).
  # So the two preconditions fight each other here. This is the same honest dead end the
  # subsystem doc records for ACCESSIBILITY_CRASHED ("What could NOT be verified on the bench"),
  # and its rule applies: DO NOT fake the fault or add a QA-only hold to force it. A test path
  # that runs different code than production proves nothing about production.
  #
  # Reporting FAIL here would be a false accusation against a build whose alert path is pinned by
  # `ProtectionAlertCopyTest` (iterates the real enum, so a fault cannot ship without copy) and
  # `ServiceLifecycleContractTest`. So: SKIP with the reason when the state is unreachable, and
  # FAIL only when the state WAS reached and the verdict is still wrong — which is the only
  # reading that distinguishes the app being broken from the bench being unable to ask.
  if grep -q 'monitorRunning=true' <<<"$second"; then
    ash appops set "$APP_ID" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1
    ensure_grants >/dev/null 2>&1 || true
    CASE_NOTE="state unreachable on this device: re-granting accessibility (required, else ACCESSIBILITY_DISABLED outranks) lets NudgeMonitorService start even with the overlay denied, so no refused start remains. Alert path pinned by ProtectionAlertCopyTest + ServiceLifecycleContractTest."
    return 77
  fi
  grep -q 'reported=MONITOR_START_BLOCKED' <<<"$second" ||
    { fail "cycle 2 did not report MONITOR_START_BLOCKED: ${second}"; rc=1; }
  grep -q 'service start REFUSED by platform' <<<"$second" ||
    warn "cycle 2 did not carry the '(service start REFUSED by platform)' suffix"
  if ! ash dumpsys notification --noredact 2>/dev/null | tr -d '\r' |
       grep 'nudge_protection_alerts' >/dev/null; then
    fail "no notification on channel nudge_protection_alerts — the verdict was reached but the post was dropped"
    rc=1
  else
    info "protection alert present on nudge_protection_alerts."
  fi
  # The alert's tap target is MainActivity, and that is also the CURE: a visible
  # MainActivity is a legal foreground moment, so the resume retry restarts the service.
  ash appops set "$APP_ID" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1
  launch_nudge_home
  sleep 3
  if ash dumpsys activity services "$APP_ID" 2>/dev/null | tr -d '\r' |
     grep 'NudgeMonitorService' >/dev/null; then
    info "NudgeMonitorService is running again after opening Nudge."
  else
    fail "NudgeMonitorService did not come back after MainActivity resumed"
    rc=1
  fi
  CASE_NOTE="cycle2 reported=MONITOR_START_BLOCKED · alert posted · service healed on resume"
  return $rc
}

# ═══════════════════════════════════════════════════════════════════════════════
# Schedule boundaries (#169, #170): the app reacts when a schedule STARTS or ENDS under a user
# who is doing nothing
# ═══════════════════════════════════════════════════════════════════════════════
#
# Both bugs live in the gap a user sitting still opens: no touch means no accessibility event, and
# an event is the only thing that ever re-asked the engine. So a schedule that starts under an open
# app blocked nothing until the user next switched apps (#169), and a block screen whose schedule had
# ended stayed up until they pressed something (#170). The fix is a one-shot timer at the boundary
# minute, which is exactly what a unit test cannot see: it needs a REAL minute boundary on a real
# clock. The device clock is never moved (a forced clock is unproven until a real-time run agrees).
#
# ## How the rule is seeded: an IMPORTED fixture with arbitrary minutes
# The rule editor moves times in 15-minute steps (ui/components/rule/TimeSelector.kt), which would
# make a case wait up to a quarter of an hour. The backup importer takes ANY minute: RuleExporter's
# parseRuleFields reads `scheduleStartMinute` / `scheduleEndMinute` with optIntOrNull (getInt, no
# range or step check, RuleExporter.kt:826-829) and ImportRulesUseCase.toBlockRule passes them
# straight into the BlockRule. So the case reads the DEVICE's local clock (the app evaluates in the
# device zone), writes a one-rule file for the minutes it wants, and imports it through Nudge's own
# Settings > Import backup, driven with element-located taps exactly like set_daily_limit_minutes.
# The import is done BEFORE the app under test is opened: every `uiautomator dump` rebinds the
# accessibility service (see daily-limit-midsession), so no dump may happen once the case is waiting.
#
# ## Why not Calculator
# Calculator carries the 1-minute daily limit, spent by the daily-limit cases that run just before;
# it would be blocked before the schedule starts, and for a different reason than the one under test.
# Not Contacts (com.google.android.contacts) either: group-limit-midsession (#146) puts a group
# daily limit on it, and a run of both would leave Contacts limited for the wrong reason.
# BOUNDARY_PKG (Google Keep by default) is an ordinary app with no other rule.
#
# ## Leftovers
# The imported rule stays (a days-and-times window on today's weekday, or every day when it crosses
# midnight). `setup` starts from `pm clear`, so a series never sees it; a re-run of one of these cases
# first waits (boundary_wait_clear) for the last seeded window to end, then seeds a fresh one. Rules are deduplicated on
# target+mode+schedule, so different minutes never collide.

# "<iso weekday 1-7> <minute of day> <second> <epoch seconds>" on the DEVICE, in its local time.
# One `date` call so the four numbers describe the same instant.
device_clock() {
  local dow hh mm ss epoch
  # ONE string argument: `adb shell` joins argv with spaces and the DEVICE shell re-parses it, so
  # the unquoted form arrived as `date +%u %H %M %S %s` (separate words) and failed on the bench.
  # (Every other multi-word `ash` argument in this file is already passed as one string.)
  read -r dow hh mm ss epoch < <(ash "date +'%u %H %M %S %s'" 2>/dev/null | tr -d '\r')
  [[ -n "${epoch:-}" ]] || return 1
  printf '%d %d %d %d\n' "$dow" $(( 10#$hh * 60 + 10#$mm )) $(( 10#$ss )) "$epoch"
}

# "<days> <start minute> <end minute>" for a window that starts <offset> minutes after the minute
# <now> and lasts <length> minutes. Pure arithmetic (tested device-free). Days is today's ISO weekday,
# or "-" (every day) when the window reaches midnight, where the weekday would be wrong and the
# end<start wrap is the evaluator's own overnight form (ScheduleEvaluator.isScheduledAt).
boundary_window() { # iso_dow minute_of_day offset_min length_min
  local dow="$1" now="$2" start end
  start=$(( now + $3 ))
  end=$(( start + $4 ))
  if (( end < 1440 )); then
    printf '%s %d %d\n' "$dow" "$start" "$end"
  else
    printf '%s %d %d\n' "-" $(( start % 1440 )) $(( end % 1440 ))
  fi
}

# The one-rule backup file: a HARD_BLOCK on <pkg> in the given window. Every key the importer reads
# is spelled out, as in .maestro/fixtures/rules.json, so the file does not lean on parser defaults.
boundary_fixture_json() { # pkg days(or -) start_minute end_minute
  local days_json=null
  [[ "$2" != "-" ]] && days_json="\"$2\""
  cat <<EOF
{
  "version": 1,
  "exportedAt": 1759000000000,
  "rules": [
    {
      "packageName": "$1",
      "groupName": null,
      "mode": "HARD_BLOCK",
      "delaySeconds": 15,
      "dailyLimitMinutes": null,
      "enabled": true,
      "scheduleDays": ${days_json},
      "scheduleStartMinute": $3,
      "scheduleEndMinute": $4,
      "inAppFeatures": null,
      "grayscale": false,
      "showCounter": false,
      "autoKickAfter": null,
      "showTimeRemaining": false,
      "autoKickCooldownSeconds": 60,
      "webDomains": null,
      "autoKickAfterMinutes": null,
      "webBlockMode": null,
      "tabVanish": false,
      "followingSteer": false
    }
  ],
  "groups": [],
  "history": []
}
EOF
}

# #187: a GROUP rule with two "Days and times" windows. Window 1 (the rule's own three keys) is the
# same minutes on a weekday three days away, so it is never the one that is on during the run;
# window 2 (`extraScheduleWindows`) is the window asked for. A block during the run can only come
# from window 2, which is exactly what an app without #187 drops on import (it ignores the key and
# keeps window 1). The group is defined in the same file, as an export writes it.
two_windows_fixture_json() { # pkg days(or -) start_minute end_minute iso_weekday
  local days_json=null other=$(( ($5 + 2) % 7 + 1 ))
  [[ "$2" != "-" ]] && days_json="\"$2\""
  cat <<EOF
{
  "version": 1,
  "exportedAt": 1759000000000,
  "rules": [
    {
      "packageName": null,
      "groupName": "${TWO_WINDOWS_GROUP}",
      "mode": "HARD_BLOCK",
      "delaySeconds": 15,
      "dailyLimitMinutes": null,
      "enabled": true,
      "scheduleDays": "${other}",
      "scheduleStartMinute": $3,
      "scheduleEndMinute": $4,
      "extraScheduleWindows": [
        { "scheduleDays": ${days_json}, "scheduleStartMinute": $3, "scheduleEndMinute": $4 }
      ],
      "inAppFeatures": null,
      "grayscale": false,
      "showCounter": false,
      "autoKickAfter": null,
      "showTimeRemaining": false,
      "autoKickCooldownSeconds": 60,
      "webDomains": null,
      "autoKickAfterMinutes": null,
      "webBlockMode": null,
      "tabVanish": false,
      "followingSteer": false
    }
  ],
  "groups": [
    { "name": "${TWO_WINDOWS_GROUP}", "members": ["$1"] }
  ],
  "history": []
}
EOF
}

# Writes the fixture for a window <offset>/<length> minutes from now, imports it through the UI, and
# sets BOUNDARY_START_EPOCH / BOUNDARY_END_EPOCH (device epoch seconds) to the real boundaries.
#
# <fixture> (default boundary_fixture_json) writes the file from "<pkg> <days> <start> <end> <weekday>",
# so a case that needs a different rule shape (group-two-windows) reuses this whole seed and only
# swaps the file it imports.
seed_boundary_rule() { # offset_min length_min [fixture]
  local dow mod sec epoch days start end fixture="${3:-boundary_fixture_json}"
  read -r dow mod sec epoch < <(device_clock) || { fail "could not read the device clock"; return 1; }
  read -r days start end < <(boundary_window "$dow" "$mod" "$1" "$2")
  # Boundaries are on the minute: the first second of minute `start`, not "start minutes from now".
  BOUNDARY_START_EPOCH=$(( epoch - sec + $1 * 60 ))
  BOUNDARY_END_EPOCH=$(( BOUNDARY_START_EPOCH + $2 * 60 ))
  echo "$BOUNDARY_END_EPOCH" >"$BOUNDARY_LAST_END_FILE"
  info "device clock ${mod}min ${sec}s (weekday ${dow}); seeding ${BOUNDARY_PKG} HARD_BLOCK days=${days} ${start}->${end} (minute of day)"

  "$fixture" "$BOUNDARY_PKG" "$days" "$start" "$end" "$dow" >"${WORK}/boundary-rules.json"
  push_to_download "${WORK}/boundary-rules.json" "$BOUNDARY_FIXTURE_DEVICE_PATH" ||
    { fail "could not push the boundary rule file to the device"; return 1; }

  import_backup_file "$BOUNDARY_FIXTURE_DEVICE_PATH"
}

# Settings > Import backup > the file > Import > Import Complete > OK: the same path
# .maestro/nudge-setup.yaml walks, driven here by element-located taps because a Maestro session
# would hold the accessibility service off (and the caller must not need to re-establish it).
# The file must already be in Download via push_to_download, which also makes the picker list it
# first. Shared by the schedule-boundary seed and bounce-non-apps' settings switch.
import_backup_file() { # device_path
  local name="${1##*/}"
  nudge_route_home
  scroll_to_text "Settings" 8 && ui_tap_text "Settings" 10 || { fail "could not open Settings from the dashboard"; return 1; }
  scroll_to_text "Import backup" 8 && ui_tap_text "Import backup" 10 || { fail "no 'Import backup' row in Settings"; return 1; }
  ui_tap_text "$name" 30 || { fail "the file picker never listed ${name}"; return 1; }
  ui_tap_text "Import" 20 || { fail "no Import button on the preview"; return 1; }
  ui_wait_text "Import Complete" 25 || { fail "the import never reported 'Import Complete'"; return 1; }
  ui_tap_text "OK" 10 || return 1
  nudge_route_home
}

boundary_preflight() {
  ash pm list packages "$BOUNDARY_PKG" 2>/dev/null | tr -d '\r' | grep -qx "package:${BOUNDARY_PKG}" || {
    fail "${BOUNDARY_PKG} is not installed on the bench: set BOUNDARY_PKG to an ordinary single-activity app with no rule"
    return 1
  }
}

# Seconds from now (device clock) until <epoch>, floored at 0.
secs_until_epoch() { # device epoch seconds
  local now
  now="$(ash date +%s 2>/dev/null | tr -d '\r')"
  [[ -n "$now" ]] || { echo 0; return; }
  echo $(( $1 > now ? $1 - now : 0 ))
}

# Case independence: an earlier boundary case's rule is still in the DB (the import merges) and keeps
# covering BOUNDARY_PKG until its own end. Seeding a second window on top of it makes the app
# re-block at the FIRST rule's end (correctly), which the end-overlay case would count as a failure
# (bench 2026-11-08). So wait, on the recorded end epoch (never a fixed sleep), until nothing seeded
# earlier covers the app. A removal through the UI is not an option: this harness does not drive
# the rule editor for state. A leftover from a previous series is wiped by `setup` (pm clear), which
# clears the record too; a stale record only ever costs the (<= window length) wait, never a pass.
boundary_wait_clear() {
  local last="" left deadline
  [[ -s "$BOUNDARY_LAST_END_FILE" ]] && last="$(tr -dc '0-9' <"$BOUNDARY_LAST_END_FILE")"
  [[ -n "$last" ]] || return 0
  left="$(secs_until_epoch "$last")"
  (( left > 0 )) || return 0
  info "an earlier boundary rule still covers ${BOUNDARY_PKG} for ${left}s: waiting for its window to end so this case starts from a clean slate"
  deadline=$(( $(date +%s) + left + BOUNDARY_WAIT_SLACK_SECS ))
  while (( $(date +%s) < deadline )); do
    (( $(secs_until_epoch "$last") == 0 )) && { sleep 2; return 0; }
    sleep 3
  done
  fail "the earlier boundary rule's window never ended on the device clock"
  return 1
}

# Stop the capture and keep it: every case that asserts the app REACTED must leave the log behind
# (a later start_logcat truncates the shared file), because "never armed", "armed but never fired"
# and "fired but the block failed" are three different bugs.
boundary_keep_log() { # tag
  stop_logcat
  cp -f "$LOGCAT_FILE" "${ALBUM}/logcat-$1.txt" 2>/dev/null || true
}

# ── schedule-start-open-app (#169): a schedule that starts over an open app blocks it ──
#
# The app is opened BEFORE the schedule starts (so it is allowed), then nobody touches the phone. At
# the start minute the service's one-shot timer must re-evaluate the app in front and block it
# exactly as a fresh open would. Before the fix the user sat in the app untouched indefinitely.
#
# The sit uses only non-invasive oracles (`dumpsys activity activities` and the service's own log):
# a `uiautomator dump` would rebind the very service whose timer is under test.
case_schedule_start_open_app() {
  local rc=0 i fg
  boundary_preflight || return 1
  go_home
  wait_fg "$LAUNCHER_PKG" 10 || { fail "Home did not reach the launcher"; return 1; }

  # Start BOUNDARY_LEAD_MIN minutes out; the window is 1 minute long (its end is not under test, and
  # schedule-end-overlay waits for it to end before seeding its own, so a short window is chunk time).
  boundary_wait_clear || return 1
  seed_boundary_rule "$BOUNDARY_LEAD_MIN" 1 || return 1

  # Settled start, then open the app. A fresh capture so nothing counted below is a leftover.
  go_home
  ash am force-stop "$BOUNDARY_PKG" >/dev/null 2>&1
  sleep 2
  start_logcat
  ash monkey -p "$BOUNDARY_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  wait_fg "$BOUNDARY_PKG" 15 || { fail "${BOUNDARY_PKG} did not come to the foreground"; boundary_keep_log schedule-start-open-app-FAIL; return 1; }
  sleep 3
  shot 60-boundary-app-open-before-start

  # Precondition, or the case proves nothing: the app must be open and NOT blocked, with the window
  # still in the future. A block here means the import was slower than BOUNDARY_LEAD_MIN (the
  # window already opened, so this would be the ordinary fresh-open path, not #169).
  local wait_s
  wait_s="$(secs_until_epoch "$BOUNDARY_START_EPOCH")"
  if (( wait_s == 0 )) || (( $(log_count "handling block package=${BOUNDARY_PKG}") > 0 )); then
    fail "the window had already started (or the app was already blocked) when the app was opened: the import took too long for BOUNDARY_LEAD_MIN=${BOUNDARY_LEAD_MIN}; this run would test a fresh open, not #169"
    boundary_keep_log schedule-start-open-app-FAIL; return 1
  fi
  info "app open and allowed; the schedule starts in ${wait_s}s of real time. Sitting still, no taps, no dumps."

  # Wait ON THE CONDITION (the block decision for the app, from the service's own log), bounded by
  # the real boundary plus slack. The deadline is derived from the boundary, never a fixed sleep.
  local deadline=$(( $(date +%s) + wait_s + BOUNDARY_WAIT_SLACK_SECS )) blocked=0 left=""
  while (( $(date +%s) < deadline )); do
    if (( $(log_count "handling block package=${BOUNDARY_PKG}") > 0 )); then blocked=1; break; fi
    fg="$(foreground_package)"
    # The launcher in front means we were bounced out, and a block after that would be the
    # fresh-open path in disguise.
    [[ "$fg" == "$LAUNCHER_PKG" ]] && left="$fg"
    sleep 3
  done
  if [[ -n "$left" ]]; then
    fail "the app was left during the sit (saw '${left}' in front): this case only proves anything while we stay inside"
    rc=1
  fi
  if (( blocked == 0 )); then
    fail "the schedule started ${BOUNDARY_WAIT_SLACK_SECS}s ago and the open app was never blocked (no 'handling block package=${BOUNDARY_PKG}')"
    grep -E "schedule boundary|handling block|evaluate package=${BOUNDARY_PKG}" "$LOGCAT_FILE" 2>/dev/null | tail -12 >&2
    boundary_keep_log schedule-start-open-app-FAIL
    return 1
  fi

  # The block must be on the SCREEN: the overlay is Nudge's own activity, so Nudge in front is the
  # arrival. Poll for it, then read nothing from the accessibility tree.
  for ((i = 0; i < 10; i++)); do
    fg="$(foreground_package)"
    [[ "$fg" == "$APP_ID" ]] && break
    sleep 1
  done
  shot 61-boundary-start-blocked
  if [[ "$fg" != "$APP_ID" ]]; then
    fail "the block was decided but Nudge's block screen is not in front (got '${fg}')"
    rc=1
  fi
  # And it must have come from the timer, not from some stray event: the service logs the re-check.
  if (( $(log_count "schedule boundary re-check package=${BOUNDARY_PKG}") == 0 )); then
    fail "blocked, but with no 'schedule boundary re-check package=${BOUNDARY_PKG}' line: the boundary timer did not do it"
    rc=1
  fi
  if (( $(log_count_re "handling block package=${BOUNDARY_PKG} mode=HARD_BLOCK") == 0 )); then
    fail "the block was not the seeded HARD_BLOCK rule (see the capture)"
    rc=1
  fi
  info "armed lines: $(log_count "schedule boundary armed"), re-check lines: $(log_count "schedule boundary re-check package=${BOUNDARY_PKG}")"
  boundary_keep_log "schedule-start-open-app$([[ $rc -ne 0 ]] && echo -FAIL)"
  go_home
  CASE_NOTE="${BOUNDARY_PKG} opened ${wait_s}s before its schedule; blocked untouched after the boundary (re-check line + HARD_BLOCK + overlay in front)"
  return $rc
}

# ── schedule-end-overlay (#170): a block screen closes itself when its schedule ends ──
#
# A HARD_BLOCK window that is already open: opening the app lands on the block screen. Nobody
# touches anything. When the window ends the screen must close and the user must be back in the
# app they had opened (not Nudge, not the launcher), with the overlay's own log line as the proof
# that it was the end-of-block path.
#
# NOT covered here, deliberately: "another rule still covers the app, so ITS block shows instead".
# It needs a second, permanent all-the-time rule on the same app, and the only way to remove a
# rule is the rule-editor UI, which this harness refuses to drive for state (a Compose Switch has
# no text node). Left behind it would block that app in every later case until the next `setup`.
# It is a pure engine question (rules covering a package at a given minute) and belongs at L1.
#
# Independence: this case runs right after schedule-start-open-app on the same package, whose rule is
# still in the DB. boundary_wait_clear() holds this case until that window is over, so only this
# case's rule ever covers the app (see there for why not "just overlap it").
case_schedule_end_overlay() {
  local rc=0 i fg
  boundary_preflight || return 1
  go_home
  wait_fg "$LAUNCHER_PKG" 10 || { fail "Home did not reach the launcher"; return 1; }

  # Already open (offset 0), 3 minutes long: the import (~40s) and the open fit inside it with
  # ~2 minutes to spare before the end.
  boundary_wait_clear || return 1
  seed_boundary_rule 0 3 || return 1

  go_home
  ash am force-stop "$BOUNDARY_PKG" >/dev/null 2>&1
  sleep 2
  start_logcat
  ash monkey -p "$BOUNDARY_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1

  # Precondition: the block screen is up. The decision from the service's log, and Nudge in front.
  local up=0
  for ((i = 0; i < 25; i++)); do
    if (( $(log_count_re "handling block package=${BOUNDARY_PKG} mode=HARD_BLOCK") > 0 )) &&
       [[ "$(foreground_package)" == "$APP_ID" ]]; then up=1; break; fi
    sleep 1
  done
  shot 62-boundary-end-block-up
  if (( up == 0 )); then
    fail "no HARD_BLOCK screen for ${BOUNDARY_PKG} after opening it inside its window (the window may already have ended: slow import?)"
    boundary_keep_log schedule-end-overlay-FAIL; return 1
  fi
  local blocks_before wait_s
  blocks_before="$(log_count "handling block package=${BOUNDARY_PKG}")"
  wait_s="$(secs_until_epoch "$BOUNDARY_END_EPOCH")"
  info "block screen up; its schedule ends in ${wait_s}s of real time. Sitting still, no taps, no dumps."

  # Wait ON THE CONDITION: the app (not Nudge) in front, bounded by the real end plus slack.
  local deadline=$(( $(date +%s) + wait_s + BOUNDARY_WAIT_SLACK_SECS )) back=0
  while (( $(date +%s) < deadline )); do
    fg="$(foreground_package)"
    if [[ "$fg" == "$BOUNDARY_PKG" ]]; then back=1; break; fi
    sleep 3
  done
  if (( back == 0 )); then
    fail "the schedule ended ${BOUNDARY_WAIT_SLACK_SECS}s ago and the block screen is still up (front: '${fg}')"
    grep -E "schedule boundary|block ended under|handling block" "$LOGCAT_FILE" 2>/dev/null | tail -12 >&2
    boundary_keep_log schedule-end-overlay-FAIL
    return 1
  fi

  # Settle, then re-check: back in the app must STAY back (no re-block), and it is the app, not
  # Nudge and not the launcher.
  sleep 5
  fg="$(foreground_package)"
  shot 63-boundary-end-back-in-app
  if [[ "$fg" != "$BOUNDARY_PKG" ]]; then
    fail "after the block ended, '${fg}' is in front, expected ${BOUNDARY_PKG}"
    rc=1
  fi
  if (( $(log_count "handling block package=${BOUNDARY_PKG}") != blocks_before )); then
    fail "the app was blocked AGAIN after its schedule ended (a block after the end means a rule still covered it)"
    rc=1
  fi
  if (( $(log_count "block ended under the overlay, closing back into the app") == 0 )); then
    fail "no 'block ended under the overlay, closing back into the app' line: the overlay did not close itself"
    rc=1
  fi
  boundary_keep_log "schedule-end-overlay$([[ $rc -ne 0 ]] && echo -FAIL)"
  go_home
  CASE_NOTE="${BOUNDARY_PKG} HARD_BLOCK screen closed itself ~${wait_s}s later at its schedule end, app in front, no re-block"
  return $rc
}

# ── group-two-windows (#187): a group rule blocks in its SECOND days-and-times window ──
#
# Seeds, through Settings > Import backup (the boundary cases' seed, with a different file), a group
# HARD_BLOCK rule on BOUNDARY_PKG whose window 1 is on another weekday and whose window 2 is open
# now, then opens the app. It must be blocked by that rule: the service's HARD_BLOCK line, and
# Nudge's block screen in front. On a build without #187 the import keeps window 1 only and the app
# opens, so this case fails there (the counterfactual).
#
# It covers the whole path a second window takes: the backup reader, the import's group-rule check,
# the DB column, the rule snapshot and the engine's any-of. The editor that writes the window is
# JVM- and screenshot-tested; this harness does not drive the rule editor for state.
#
# Independence: like the boundary cases it waits out any earlier window on BOUNDARY_PKG first and
# records its own end, so a boundary case after it waits for this window too. Window 1 stays in the
# DB until the next `setup`; it covers the app only on its own weekday, three days from the run.
case_group_two_windows() {
  local i up=0
  boundary_preflight || return 1
  go_home
  wait_fg "$LAUNCHER_PKG" 10 || { fail "Home did not reach the launcher"; return 1; }

  # Open now (offset 0), 3 minutes. The window starts on the FIRST second of this minute, so a seed at
  # second S has 180 - S seconds of it left (never under 121) and the import plus the open spend ~72
  # of them (measured: 70-73s from the last screenshot of the previous case to the open, the block ~2s
  # after it). At 2 minutes there were 120 - S: seeded at second 53 and 52 (2026-12-20, 2026-12-21)
  # the open landed ~3s after the end and the case FAILED while the app was right. The end is not
  # under test (schedule-end-overlay owns it), so the window is no longer than that needs.
  boundary_wait_clear || return 1
  seed_boundary_rule 0 3 two_windows_fixture_json || return 1

  go_home
  ash am force-stop "$BOUNDARY_PKG" >/dev/null 2>&1
  sleep 2
  start_logcat
  ash monkey -p "$BOUNDARY_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  for ((i = 0; i < 25; i++)); do
    if (( $(log_count_re "handling block package=${BOUNDARY_PKG} mode=HARD_BLOCK") > 0 )) &&
       [[ "$(foreground_package)" == "$APP_ID" ]]; then up=1; break; fi
    sleep 1
  done
  shot 64-two-windows-blocked
  if (( up == 0 )); then
    fail "no HARD_BLOCK screen for ${BOUNDARY_PKG} inside the group rule's SECOND window (front: '$(foreground_package)'). Window 1 is on another weekday, so only window 2 could block it: was it dropped on import?"
    grep -E "handling block|evaluate package=${BOUNDARY_PKG}" "$LOGCAT_FILE" 2>/dev/null | tail -8 >&2
    boundary_keep_log group-two-windows-FAIL
    return 1
  fi
  boundary_keep_log group-two-windows
  go_home
  CASE_NOTE="group '${TWO_WINDOWS_GROUP}' HARD_BLOCK on ${BOUNDARY_PKG}: window 1 on another weekday, blocked inside window 2"
  return 0
}

# ═══════════════════════════════════════════════════════════════════════════════
# group6: Nuke profiles + timer (nuke-profiles, nuke-timer)
# ═══════════════════════════════════════════════════════════════════════════════
#
# Two cases on Nudge's own Nuke screen. Everything here is UI the app draws, so the dump-and-tap
# style of the rest of the file applies unchanged; the one blocking check is "launch a nuked app and
# see 'Nuked.'", a dump of Nudge's own overlay.
#
# DEBUG-ONLY STEPS. Pairing a key and scanning it need a QR scan, and the bench camera faces a desk.
# `adb shell setprop debug.nudge.fakescan '<payload>'` makes the next scan return that payload, but
# only when BuildConfig.DEBUG is true (ui/qr/DebugScanOverride.kt); on the release-signed `main-latest`
# APK the property is ignored. So each case DETECTS a debuggable build (nuke_scan_available) and, when
# there is none, SKIPs its scan steps with the reason instead of failing. The scan-free steps (profile
# save / apply, the timer dropdown) run on every build. The property is cleared on every exit path
# (nuke_fakescan_clear at the end of each case, and in cleanup() for an interrupted run).
#
# ENDING NUKE. nuke-profiles ends Nuke itself (no timer: scanning the key ends it). nuke-timer arms a
# 15-minute timer, so a scan cannot end Nuke for 15 minutes and the emergency code is 64 characters
# (covered by NukeViewModelTest / NukeGateTest, not typed here). It therefore ends via the qa control
# channel's `reset` (nuke_qa_reset) when the installed build is a qa build; on a plain debug build it
# LEAVES NUKE ON and says how to end it (scan the key after the timer, or NUKE_TIMER_WAIT=1). `reset`
# is the bench baseline: it also clears rules, groups and history.

NUKE_QA_KEY="${NUKE_QA_KEY:-qa-nuke-key-183}"
NUKE_APP_A_PKG="${NUKE_APP_A_PKG:-$BOUNDARY_PKG}"
# The label as the Nuke list prints it, in ANY case: nuke_search reads the device's spelling off the
# screen into NUKE_LABEL. Keep was "Keep notes" on the bench until its 2026-11-17 update and "Keep
# Notes" after it; an exact hand-typed label broke the Nuke cases both times it changed.
NUKE_APP_A_LABEL="${NUKE_APP_A_LABEL:-Keep Notes}"
NUKE_APP_B_PKG="${NUKE_APP_B_PKG:-com.google.android.calendar}"
NUKE_APP_B_LABEL="${NUKE_APP_B_LABEL:-Calendar}"
NUKE_LABEL=""   # set by nuke_search: the searched row's label as the device spells it
NUKE_TIMER_WAIT="${NUKE_TIMER_WAIT:-0}"
NUKE_FAKESCAN_SET=0

# Is the installed build debuggable, i.e. does debug.nudge.fakescan do anything? A release APK never
# carries DEBUGGABLE in its package flags.
# Read into a variable, never `| grep -q` (pipefail + SIGPIPE, see screen_is_usable): piped, a debug
# build that DOES match read as "release" and every scan step was silently skipped.
nuke_scan_available() {
  local pkg
  pkg="$(ash dumpsys package "$APP_ID" 2>/dev/null | tr -d '\r')"
  [[ "$pkg" =~ flags=[^$'\n']*DEBUGGABLE ]]
}

# Is the QA control channel (src/qa only) in the installed build?
nuke_has_qa_receiver() {
  local pkg
  pkg="$(ash dumpsys package "$APP_ID" 2>/dev/null | tr -d '\r')"
  [[ "$pkg" == *QaControlReceiver* ]]
}

nuke_fakescan_set() { # payload: the next scan returns it
  NUKE_FAKESCAN_SET=1
  ash setprop debug.nudge.fakescan "'$1'" >/dev/null 2>&1
}

nuke_fakescan_clear() { # idempotent; only touches the device when a payload was ever set
  [[ "$NUKE_FAKESCAN_SET" -eq 1 ]] || return 0
  ash setprop debug.nudge.fakescan "''" >/dev/null 2>&1
  NUKE_FAKESCAN_SET=0
}

# The bench baseline through the qa control channel: Nuke off, timer cleared (and rules/groups/history).
nuke_qa_reset() {
  ash am broadcast -n "${APP_ID}/${NAMESPACE}.qa.QaControlReceiver" \
    -a dev.astraedus.nudge.qa.CMD --es cmd reset >/dev/null 2>&1
  sleep 2
}

# Extra locator modes on the same dump (written next to locate.py by write_ui_state).
#   prefix <needle>    centre of the first CLICKABLE node whose text/content-desc STARTS with it
#   labelxy <label>    centre of the node with that text that is not a text field (an app row's label,
#                      not the search box that now holds the same words)
#   namexy <label>     a point on that row's NAME (a quarter across the node carrying it), never the box
#   checked <label>    "true"/"false": the checkbox in the row of that label
#   boxxy <label>      centre of that checkbox (since 1.31.1 the whole row is the toggle, so this is
#                      the row; before, the box was the row's only clickable node)
#   selected <needle>  "true"/"false": whether the chip with that text/desc is selected
#   tapbottom <text>   bottom y of the touch target of the button labelled exactly <text>
#   rootbottom -       bottom y of the dumped window (a dialog's own bottom edge)
#   code -             the typed-code dialog's code, dashes removed
write_ui_state() {
  cat >"${WORK}/uistate.py" <<'PYEOF'
import re
import sys
import xml.etree.ElementTree as ET

mode, path, needle = sys.argv[1], sys.argv[2], sys.argv[3]
try:
    root = ET.parse(path).getroot()
except ET.ParseError:
    sys.exit(0)
parent = {c: p for p in root.iter() for c in p}


def centre(n):
    b = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
    if not b:
        return None
    x1, y1, x2, y2 = (int(g) for g in b.groups())
    return "%d %d" % ((x1 + x2) // 2, (y1 + y2) // 2)


def names(n):
    return (n.get("text") or "", n.get("content-desc") or "")


nodes = list(root.iter("node"))
if mode == "prefix":
    # A Compose card or row is often a clickable container whose TEXT sits on a child node, so a
    # matching node that is not clickable itself is tapped through its nearest clickable ancestor.
    for n in nodes:
        if not any(s.startswith(needle) for s in names(n)):
            continue
        cur = n
        while cur is not None and cur.get("clickable") != "true":
            cur = parent.get(cur)
        c = centre(cur) if cur is not None else None
        if c:
            print(c)
            break
elif mode == "labelxy":
    for n in nodes:
        if n.get("class") != "android.widget.EditText" and needle in names(n):
            c = centre(n)
            if c:
                print(c)
                break
elif mode == "checked":
    for n in nodes:
        if n.get("class") == "android.widget.EditText" or needle not in names(n):
            continue
        cur = n
        while cur is not None:
            boxes = [d for d in cur.iter("node") if d.get("checkable") == "true"]
            if boxes:
                print(boxes[0].get("checked"))
                sys.exit(0)
            cur = parent.get(cur)
        break
elif mode == "boxxy":
    # Centre of the checkbox in the row of that label. Until 1.31.1 the Nuke list's CheckBox was the
    # row's only clickable node (label and icon taps did nothing); now the merged row is the
    # checkable node, so this finds the row itself, and a tap anywhere on it toggles.
    for n in nodes:
        if n.get("class") == "android.widget.EditText" or needle not in names(n):
            continue
        cur = n
        while cur is not None:
            boxes = [d for d in cur.iter("node") if d.get("checkable") == "true"]
            if boxes:
                c = centre(boxes[0])
                if c:
                    print(c)
                sys.exit(0)
            cur = parent.get(cur)
        break
elif mode == "namexy":
    # A point on an app row's NAME, never on its checkbox (nuke-row-tap, 1.31.1). Before the fix the
    # name is its own small node; after it the row is one merged toggleable node whose text is the
    # name. Either way the name sits in the left part of that node, so a quarter of the way across.
    for n in nodes:
        if n.get("class") != "android.widget.EditText" and needle in names(n):
            b = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
            if b:
                x1, y1, x2, y2 = (int(g) for g in b.groups())
                print("%d %d" % (x1 + (x2 - x1) // 4, (y1 + y2) // 2))
                break
elif mode == "tapbottom":
    # Bottom edge of what a tap on the button labelled exactly <needle> hits: its nearest clickable
    # ancestor (the 48dp touch target, taller than the visible button), else the node itself.
    for n in nodes:
        if n.get("text") != needle:
            continue
        cur = n
        while cur is not None and cur.get("clickable") != "true":
            cur = parent.get(cur)
        b = re.match(r"\[\d+,\d+\]\[\d+,(\d+)\]", ((cur if cur is not None else n).get("bounds")) or "")
        if b:
            print(b.group(1))
        break
elif mode == "rootbottom":
    # Bottom edge of the dumped window's root: for a dialog, the dialog itself.
    b = re.match(r"\[\d+,\d+\]\[\d+,(\d+)\]", (nodes[0].get("bounds") if nodes else "") or "")
    if b:
        print(b.group(1))
elif mode == "code":
    # The challenge code as shown (groups of 5 joined by dashes), printed without the dashes.
    for n in nodes:
        t = n.get("text") or ""
        if re.fullmatch(r"[A-Za-z0-9]{5}(-[A-Za-z0-9]{1,5})+", t):
            print(t.replace("-", ""))
            break
elif mode == "selected":
    for n in nodes:
        if needle not in names(n):
            continue
        kin = [n] + list(n.iter("node"))
        p1 = parent.get(n)
        if p1 is not None:
            kin.append(p1)
            p2 = parent.get(p1)
            if p2 is not None:
                kin.append(p2)
        # A Compose FilterChip reaches the dump as checkable="true" checked="true" on its clickable
        # parent, NOT selected="true" (measured on the bench): reading only `selected` called every
        # chip unselected, and the extra tap opened the chip's menu instead of applying it.
        print("true" if any(k.get("selected") == "true" or
                            (k.get("checkable") == "true" and k.get("checked") == "true")
                            for k in kin) else "false")
        break
PYEOF
}

ui_has_re() { grep -aEq "(text|content-desc)=\"[^\"]*(${1})" "$UI_XML" 2>/dev/null; } # ERE, last snapshot

ui_wait_re() { # ERE timeout_secs: snackbars live ~4s, so this polls as fast as a dump allows
  local timeout="${2:-15}" i
  for ((i = 0; i < timeout; i++)); do
    ui_snapshot
    ui_has_re "$1" && return 0
    sleep 1
  done
  return 1
}

ui_xy() { python3 "${WORK}/uistate.py" "$1" "$UI_XML" "$2"; } # mode needle

ui_tap_xy_mode() { # mode needle [timeout_secs]
  local mode="$1" needle="$2" timeout="${3:-10}" xy i
  for ((i = 0; i < timeout; i++)); do
    ui_snapshot
    xy="$(ui_xy "$mode" "$needle")"
    if [[ -n "$xy" ]]; then
      # shellcheck disable=SC2086
      ash input tap $xy >/dev/null 2>&1
      sleep 1
      return 0
    fi
    sleep 1
  done
  fail "cannot tap (${mode}) '${needle}': not on screen within ${timeout}s"
  return 1
}

nuke_scroll_top() {
  local i
  for ((i = 0; i < 4; i++)); do ash input swipe 540 600 540 1700 250 >/dev/null 2>&1; done
  sleep 1
}

nuke_hide_keyboard() {
  local ime
  # A variable, not `| grep -q` (pipefail + SIGPIPE, see screen_is_usable): piped, a SHOWN keyboard
  # read as hidden and stayed up over the app list.
  ime="$(ash dumpsys input_method 2>/dev/null | tr -d '\r')"
  [[ "$ime" == *mInputShown=true* ]] &&
    ash input keyevent KEYCODE_BACK >/dev/null 2>&1
  sleep 1
}

# Taps $1 (exact text/desc) wherever it is on the Nuke screen: as it is, then from the top, then
# scrolling down a page at a time.
nuke_tap() { # text
  local needle="$1" xy i
  for ((i = 0; i < 9; i++)); do
    ui_snapshot
    xy="$(python3 "${WORK}/locate.py" "$UI_XML" "$needle")"
    if [[ -n "$xy" ]]; then
      # shellcheck disable=SC2086
      ash input tap $xy >/dev/null 2>&1
      sleep 1
      return 0
    fi
    if (( i == 0 )); then
      nuke_scroll_top
    elif (( i >= 2 )); then
      ash input swipe 540 1500 540 700 300 >/dev/null 2>&1
      sleep 1
    fi
  done
  fail "cannot tap '${needle}' on the Nuke screen"
  return 1
}

# Home -> Nuke screen via the dashboard's Nuke card (its description starts with "Nuke").
nuke_open_screen() {
  local i xy
  nudge_route_home
  # The dashboard keeps its scroll position between visits (a previous case may have left it at the
  # bottom, below the card), and the search below only scrolls DOWN: start from the top.
  nuke_scroll_top
  for ((i = 0; i < 8; i++)); do
    ui_snapshot
    xy="$(ui_xy prefix Nuke)"
    if [[ -n "$xy" ]]; then
      # shellcheck disable=SC2086
      ash input tap $xy >/dev/null 2>&1
      sleep 2
      # A fresh install shows the first-run intro card on top; it pushes the header, chips and
      # "Save as profile" below where the cases look (the release gate run failed on exactly that).
      ui_snapshot
      if ui_has "Got it"; then ui_tap_text "Got it" 4 >/dev/null 2>&1 || true; sleep 1; fi
      scroll_to_text "Apps to nuke" 6 && return 0
      fail "tapped the Nuke card but 'Apps to nuke' never appeared"
      return 1
    fi
    ash input swipe 540 1500 540 700 300 >/dev/null 2>&1
    sleep 1
  done
  fail "no Nuke card on the dashboard"
  return 1
}

nuke_is_on() { ui_snapshot; ui_has_re 'Nuke is on · '; }

# Filter the app list to $1 (types into the search box, the one EditText on the screen).
nuke_search() { # label
  local i y
  # Bring the search box into the top half first. Reaching "Apps to nuke" leaves the box at or below
  # the fold (the header, caption and chip row sit above it), and Compose puts no off-screen node in
  # the dump: the box was either missing or the filtered rows under it were, so the row read as "not
  # in the Nuke app list" on the bench.
  for ((i = 0; i < 8; i++)); do
    ui_snapshot
    y="$(python3 - "$UI_XML" <<'PYEOF'
import re
import sys

xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
for attrs in re.findall(r"<node([^>]*)>", xml):
    if 'class="android.widget.EditText"' in attrs:
        b = re.search(r'bounds="\[\d+,(\d+)\]\[\d+,(\d+)\]', attrs)
        # A FOCUSED field scrolled off screen stays in the dump with bounds [0,0][0,0]. That read as
        # y=0, "already in the top half", so after a profile chip tap (which scrolls to the top) the
        # rows were never scrolled into the dump and every read came back '' (1.31.0/1.31.1 gates).
        if b and int(b.group(2)) > int(b.group(1)):
            print((int(b.group(1)) + int(b.group(2))) // 2)
            break
PYEOF
)"
    [[ -n "$y" && "$y" -lt 1100 ]] && break
    ash input swipe 540 1500 540 900 300 >/dev/null 2>&1
    sleep 1
  done
  ui_tap_edittext 10 || { fail "no search field on the Nuke screen"; return 1; }
  # The first word only ("Keep" for "Keep notes"): it is enough to filter the list, and a typed space
  # is where the bench keyboard scrambled the text ("Keep notes" landed as "Keenotesp", which matched
  # no app, emptied the list and clamped the scroll back up).
  nuke_type_field "${1%% *}" || return 1
  nuke_hide_keyboard
  # The row's label as the device spells it, into NUKE_LABEL (the callers read rows by it). The
  # label is the other app's, so it changes under us: Keep's update on 2026-11-17 renamed it from
  # "Keep notes" to "Keep Notes", and every exact-text read of the hand-typed default then found
  # "no such row". Matched case-insensitively here, once, so every read after it stays exact.
  # Retried for ~5 s: ONE snapshot straight after hiding the keyboard can land before the filtered
  # list re-renders, find no row, and fall back to the hand-typed label, whose case then fails every
  # exact read (1.36.0 gate 2026-12-19: "'Keep notes' is not in the Nuke app list" while the row read
  # "Keep Notes"). The fallback stays for a genuinely absent app, so the caller's error still names it.
  local try
  NUKE_LABEL=""
  for ((try = 0; try < 5; try++)); do
  ui_snapshot
  NUKE_LABEL="$(python3 - "$UI_XML" "$1" <<'PYEOF'
import re
import sys

xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
want = sys.argv[2].lower()
for attrs in re.findall(r"<node([^>]*)>", xml):
    if 'class="android.widget.EditText"' in attrs:
        continue
    t = re.search(r' text="([^"]*)"', attrs)
    if t and t.group(1).lower() == want:
        print(t.group(1))
        break
PYEOF
)"
  [[ -n "$NUKE_LABEL" ]] && break
  sleep 1
  done
  NUKE_LABEL="${NUKE_LABEL:-$1}"
}

# The text of the first EditText in the last snapshot.
nuke_field_text() {
  python3 - "$UI_XML" <<'PYEOF'
import re
import sys

xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
for attrs in re.findall(r"<node([^>]*)>", xml):
    if 'class="android.widget.EditText"' in attrs:
        t = re.search(r' text="([^"]*)"', attrs)
        print(t.group(1) if t else "")
        break
PYEOF
}

# Types $1 into the focused field and CHECKS what landed, retrying up to 3 times. `adb input text`
# goes through the keyboard, which can reorder characters on the bench; an unchecked typo turned into
# a misleading "not in the list" failure two steps later.
nuke_type_field() { # text
  local want="$1" try i got=""
  for ((try = 0; try < 3; try++)); do
    ash input keyevent KEYCODE_MOVE_END >/dev/null 2>&1
    for ((i = 0; i < 30; i++)); do ash input keyevent KEYCODE_DEL >/dev/null 2>&1; done
    # One character per `input` call, not the whole string: sent in one burst the bench keyboard
    # dropped and swapped letters ("Calendar" landed as "Calaren", "Keep notes" as "Keenotesp").
    for ((i = 0; i < ${#want}; i++)); do
      if [[ "${want:i:1}" == " " ]]; then
        ash input keyevent KEYCODE_SPACE >/dev/null 2>&1
      else
        ash input text "${want:i:1}" >/dev/null 2>&1
      fi
    done
    sleep 1
    ui_snapshot
    got="$(nuke_field_text)"
    [[ "$got" == "$want" ]] && return 0
  done
  fail "typed '${want}' but the field reads '${got}'"
  return 1
}

# Makes the row of $1 ticked (true) or unticked (false), and checks the dump agrees.
nuke_set_ticked() { # label true|false
  local label="$1" want="$2" now
  nuke_search "$label" || return 1
  label="$NUKE_LABEL"
  ui_wait_text "$label" 8 || { fail "'${label}' is not in the Nuke app list"; return 1; }
  now="$(python3 "${WORK}/uistate.py" checked "$UI_XML" "$label")"
  if [[ "$now" != "$want" ]]; then
    ui_tap_xy_mode boxxy "$label" 8 || return 1
    sleep 1
    ui_snapshot
    now="$(python3 "${WORK}/uistate.py" checked "$UI_XML" "$label")"
  fi
  [[ "$now" == "$want" ]] || { fail "'${label}' should be ticked=${want} but the dump reads '${now}'"; return 1; }
}

# A row read that comes back empty saves what the harness saw (qa_evidence): the 1.31.0 gate's
# nuke-profiles reads after a profile switch came back '' with nothing to diagnose them from.
nuke_read_ticked() { # label -> true|false|""
  local v
  nuke_search "$1" || { qa_evidence "nuke-read-nosearch"; return 1; }
  ui_wait_text "$NUKE_LABEL" 8 || { qa_evidence "nuke-read-norow"; return 1; }
  v="$(python3 "${WORK}/uistate.py" checked "$UI_XML" "$NUKE_LABEL")"
  [[ -n "$v" ]] || qa_evidence "nuke-read-empty"
  printf '%s\n' "$v"
}

nuke_chip_selected() { # name -> true|false|""
  nuke_scroll_top
  ui_snapshot
  python3 "${WORK}/uistate.py" selected "$UI_XML" "$1"
}

# "Save as profile" -> name -> Save (or Update when the name already exists). The link is hidden
# while the list already IS a saved profile (round 1: saving would only duplicate it), which a re-run
# meets when an earlier run left the same profile behind: that counts as saved.
nuke_save_profile() { # name
  local name="$1" i
  nuke_scroll_top
  ui_snapshot
  if ! ui_has "Save as profile" && [[ "$(nuke_chip_selected "$name")" == true ]]; then
    info "the list already is profile '${name}'"
    return 0
  fi
  ui_tap_text "Save as profile" 10 || return 1
  ui_tap_edittext 10 || { fail "no Name field in the save dialog"; return 1; }
  nuke_type_field "$name" || return 1
  nuke_hide_keyboard
  ui_snapshot
  if ui_has "Update"; then ui_tap_text "Update" 8 || return 1; else ui_tap_text "Save" 8 || return 1; fi
  sleep 1
}

nuke_pair_key() { # pairs the QA key via fakescan when the Nuke screen offers it; no-op if a key exists
  nuke_scroll_top
  ui_snapshot
  ui_has "Use a barcode I already have" || { info "a key is already paired; using it"; return 0; }
  nuke_fakescan_set "$NUKE_QA_KEY"
  ui_tap_text "Use a barcode I already have" 10 || return 1
  ui_wait_re 'Paired\. Keep that code somewhere inconvenient\.' 20 || { fail "no 'Paired.' snackbar after the fake scan"; return 1; }
  nuke_fakescan_clear
}

# Presses the scan button $1 ("Scan to end") with the QA key as the next scan result.
nuke_scan_key() { # button
  nuke_fakescan_set "$NUKE_QA_KEY"
  nuke_tap "$1"
}

# Launch app $1 and wait for the Nuke overlay copy.
nuke_assert_blocked() { # pkg
  go_home
  ash monkey -p "$1" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  if ui_wait_text "Nuked." 12; then
    shot "nuke-overlay-$1"
    go_home
    return 0
  fi
  shot "nuke-overlay-MISSING-$1"
  fail "launched ${1} but the 'Nuked.' overlay is not showing"
  go_home
  return 1
}

nuke_preflight() {
  local p
  for p in "$NUKE_APP_A_PKG" "$NUKE_APP_B_PKG"; do
    [[ "$(launchable_state "$p")" == yes ]] || { fail "FIXTURE: ${p} is not a launchable app on this device (set NUKE_APP_A_PKG/_LABEL, NUKE_APP_B_PKG/_LABEL)"; return 1; }
  done
}

# Nuke must be OFF before a case starts. qa build: reset. Debug: scan the key (works when no timer
# is running). Otherwise there is nothing safe to do from here.
nuke_ensure_off() {
  nuke_open_screen || return 1
  nuke_is_on || return 0
  warn "Nuke is already ON entering the case"
  if nuke_has_qa_receiver; then
    nuke_qa_reset
    nuke_open_screen || return 1
  elif nuke_scan_available; then
    nuke_scan_key "Scan to end"
    ui_wait_re 'Nuke is off\.' 12 || true
    nuke_fakescan_clear
  fi
  if nuke_is_on; then
    fail "PRECONDITION: Nuke is on and could not be ended from here (timer running or a foreign key); end it in the app and re-run"
    return 1
  fi
  return 0
}

# The saved profile names on the Nuke screen, one per line, read from each chip's content-desc
# ("Profile <name>" or "Profile <name>, in use").
nuke_profile_names() { # [xml]
  grep -aoE 'content-desc="Profile [^"]*"' "${1:-$UI_XML}" | sed -E 's/^content-desc="Profile //; s/"$//; s/, in use$//'
}

# Deletes every saved profile (Nuke must be off). Part A needs a clean slate: "Save as profile" is
# hidden while the list matches a saved profile, so a bench that already had a profile with the same
# apps (pass 2 left "Focus" = Keep notes + Calendar) failed on "cannot tap 'Save as profile'".
nuke_clear_profiles() {
  local name i
  for ((i = 0; i < 12; i++)); do       # 10 is the app's profile cap; 2 spare tries
    nuke_scroll_top
    ui_snapshot
    name="$(nuke_profile_names | head -1)"
    [[ -z "$name" ]] && return 0
    if [[ "$(nuke_chip_selected "$name")" != true ]]; then
      ui_tap_text "$name" 10 || return 1            # an unselected chip applies the profile first
      sleep 1
    fi
    ui_tap_text "$name" 10 || return 1              # the selected chip opens Rename / Delete
    ui_tap_text "Delete" 8 || return 1              # menu item
    ui_wait_text "Cancel" 8 || { fail "no Delete dialog for profile '${name}'"; return 1; }
    ui_tap_text "Delete" 8 || return 1              # dialog confirm
    sleep 1
  done
  fail "profiles still on the Nuke screen after 12 deletes"
  return 1
}

# ── nuke-profiles: save, switch and delete profiles; an edit during Nuke changes nothing blocked ──
nuke_profiles_part_a() {
  local a="$NUKE_APP_A_LABEL" b="$NUKE_APP_B_LABEL" v rc=0
  nuke_clear_profiles || return 1
  nuke_set_ticked "$a" true || return 1
  nuke_set_ticked "$b" true || return 1
  nuke_save_profile "Two" || return 1
  nuke_set_ticked "$b" false || return 1
  nuke_save_profile "One" || return 1
  shot "nuke-profiles-saved"
  nuke_scroll_top
  ui_tap_text "Two" 10 || return 1
  # shellcheck disable=SC1111  # curly quotes are the app's literal copy
  ui_wait_re 'Switched to “Two”\.' 6 || { fail "no 'Switched to “Two”.' snackbar"; rc=1; }
  v="$(nuke_read_ticked "$a")"; [[ "$v" == true ]] || { fail "after chip Two: '${a}' should be ticked (got '${v}')"; rc=1; }
  v="$(nuke_read_ticked "$b")"; [[ "$v" == true ]] || { fail "after chip Two: '${b}' should be ticked (got '${v}')"; rc=1; }
  v="$(nuke_chip_selected "Two")"; [[ "$v" == true ]] || { fail "chip Two should be selected (got '${v}')"; rc=1; }
  ui_tap_text "One" 10 || return 1
  v="$(nuke_read_ticked "$a")"; [[ "$v" == true ]] || { fail "after chip One: '${a}' should be ticked (got '${v}')"; rc=1; }
  v="$(nuke_read_ticked "$b")"; [[ "$v" == false ]] || { fail "after chip One: '${b}' should be unticked (got '${v}')"; rc=1; }
  v="$(nuke_chip_selected "One")"; [[ "$v" == true ]] || { fail "chip One should be selected (got '${v}')"; rc=1; }
  return $rc
}

nuke_profiles_part_b() {
  local rc=0
  nuke_open_screen || return 1
  nuke_pair_key || return 1
  nuke_scroll_top
  ui_tap_text "Two" 10 || return 1
  # The lock choice is remembered across Nukes, so a bench left on "15 min" (by nuke-timer or by hand)
  # made the key at the end of this part be refused, and the run hung there. This part ends with the
  # key, so it starts with no lock.
  nuke_scroll_top
  nuke_timer_pick "None" || return 1
  ui_tap_text "Nuke now" 10 || nuke_tap "Nuke now" || return 1
  ui_wait_re 'Nuke is on · ' 12 || { fail "Nuke did not turn on"; return 1; }
  nuke_scroll_top
  ui_tap_text "Two" 10 || return 1                 # the SELECTED chip: opens Rename / Delete
  ui_tap_text "Delete" 8 || return 1               # menu item
  ui_wait_text "Cancel" 8 || { fail "no Delete dialog"; return 1; }
  ui_tap_text "Delete" 8 || return 1               # dialog confirm
  sleep 1
  nuke_scroll_top
  ui_snapshot
  if ui_has "Two"; then fail "chip Two is still there after Delete"; rc=1; fi
  nuke_assert_blocked "$NUKE_APP_B_PKG" || rc=1    # only in the deleted profile; still blocked
  # Nuke has no timer here, so the key ends it.
  nuke_open_screen || return 1
  nuke_scan_key "Scan to end"
  ui_wait_re 'Nuke is off\.' 12 || { fail "no 'Nuke is off.' after scanning the key"; rc=1; }
  nuke_fakescan_clear
  return $rc
}

case_nuke_profiles() {
  local rc=0 scan=0
  nuke_preflight || return 1
  nuke_ensure_off || { nuke_fakescan_clear; return 1; }
  nuke_profiles_part_a || rc=1
  if nuke_scan_available; then
    scan=1
    nuke_profiles_part_b || rc=1
  fi
  nuke_fakescan_clear
  go_home
  if (( rc != 0 )); then CASE_NOTE="see the failures above"; return 1; fi
  if (( scan == 0 )); then
    CASE_NOTE="part A (save/switch profiles) passed; part B (delete during Nuke) SKIPPED: release build, debug.nudge.fakescan does nothing. Run with APK=debug to cover it"
    return 77
  fi
  CASE_NOTE="profiles saved/switched; deleting the selected profile during Nuke left ${NUKE_APP_B_LABEL} blocked; Nuke ended with the key"
  return 0
}

# ── nuke-timer: the "Lock code for" picker, and the key is refused while the code is locked ──────────────────────────
nuke_timer_dropdown() { # opens the picker and checks the six presets and "Custom" (#198)
  local o rc=0
  nuke_scroll_top
  ui_snapshot
  ui_has_re 'Lock code for: ' || { fail "no 'Lock code for' row on the Nuke screen"; return 1; }
  ui_tap_xy_mode prefix "Lock code for: " 8 || return 1
  ui_snapshot
  for o in "None" "15 min" "30 min" "45 min" "1 hour" "2 hours" "Custom"; do
    ui_has "$o" || { fail "timer option '${o}' missing from the dropdown"; rc=1; }
  done
  shot "nuke-timer-dropdown"
  return $rc
}

nuke_timer_choice() { ui_snapshot; grep -aoE 'content-desc="Lock code for: [^"]*"' "$UI_XML" | head -1 | sed 's/.*Lock code for: //; s/"$//'; }

nuke_timer_pick() { # option; the dropdown must be closed
  [[ "$(nuke_timer_choice)" == "$1" ]] && return 0
  ui_tap_xy_mode prefix "Lock code for: " 8 || return 1
  ui_tap_text "$1" 8 || return 1
  [[ "$(nuke_timer_choice)" == "$1" ]] || { fail "timer did not change to '${1}'"; return 1; }
}

nuke_timer_scan_flow() {
  local rc=0 a="$NUKE_APP_A_LABEL" waited=0
  nuke_pair_key || return 1
  nuke_set_ticked "$a" true || return 1
  nuke_scroll_top
  nuke_timer_pick "15 min" || return 1
  ui_tap_text "Nuke now" 10 || nuke_tap "Nuke now" || return 1
  ui_wait_re 'Nuke is on · ' 12 || { fail "Nuke did not turn on"; return 1; }
  ui_has_re 'Code locked · .* left' || { fail "no 'Code locked · … left' line on the status card"; rc=1; }
  nuke_scan_key "Scan to end" || rc=1
  ui_wait_re 'Your code is locked for .*\. Scan again after that\.' 12 || { fail "the key was not refused while the code is locked"; rc=1; }
  nuke_fakescan_clear
  nuke_is_on || { fail "Nuke is no longer on after the refused scan"; rc=1; }
  nuke_assert_blocked "$NUKE_APP_A_PKG" || rc=1
  info "emergency-code path: not driven here (64 characters); covered by NukeViewModelTest / NukeGateTest"
  if [[ "$NUKE_TIMER_WAIT" == 1 ]]; then
    info "NUKE_TIMER_WAIT=1: waiting for the real 15-minute timer (up to 17 min)"
    while (( waited < 1020 )); do
      sleep 30; waited=$(( waited + 30 ))
      nuke_open_screen || continue
      # Once the lock runs out the card drops its "Code locked" line (no "done" line, round 1).
      ui_has_re 'Code locked' || break
    done
    nuke_scan_key "Scan to end"
    ui_wait_re 'Nuke is off\.' 12 || { fail "no 'Nuke is off.' after the timer ended and the key was scanned"; rc=1; }
    nuke_fakescan_clear
  fi
  return $rc
}

case_nuke_timer() {
  local rc=0 scan=0 left_on=0 how=""
  nuke_preflight || return 1
  nuke_ensure_off || { nuke_fakescan_clear; return 1; }
  # The "Lock code for" row only shows once a code is paired. A debug build pairs the QA key; a fresh
  # RELEASE install has no code and no scripted way to pair one (no fakescan), so it is a SKIP there,
  # never a FAIL and never a silent pass.
  if nuke_scan_available; then
    nuke_open_screen || return 1
    nuke_pair_key || { nuke_fakescan_clear; return 1; }
  fi
  nuke_scroll_top
  ui_snapshot
  if ! ui_has_re 'Lock code for: ' && ui_has "Pair a Nuke code first." && ! nuke_scan_available; then
    go_home
    CASE_NOTE="SKIPPED: no Nuke code paired on this release install, and a release build cannot pair one by script (the Lock code for row needs a code). Run with APK=debug"
    return 77
  fi
  nuke_timer_dropdown || rc=1
  ui_tap_text "None" 6 >/dev/null 2>&1 || true      # close the open menu on a known choice
  if nuke_scan_available; then
    scan=1
    nuke_timer_scan_flow || rc=1
    nuke_open_screen && nuke_is_on && left_on=1
  fi
  nuke_fakescan_clear
  if (( left_on )); then
    if nuke_has_qa_receiver; then
      nuke_qa_reset
      how="; ended via qa reset (also cleared rules/groups/history)"
    else
      warn "NUKE IS STILL ON (15-minute timer): wait it out, then scan the key (debug.nudge.fakescan=${NUKE_QA_KEY}, Scan to end), or use the emergency code in the app. NUKE_TIMER_WAIT=1 does this for you."
      how="; NUKE LEFT ON (see warning)"
    fi
  fi
  go_home
  if (( rc != 0 )); then CASE_NOTE="see the failures above"; return 1; fi
  if (( scan == 0 )); then
    CASE_NOTE="timer dropdown (six options) passed; scan steps (key refused while the timer runs) SKIPPED: release build, debug.nudge.fakescan does nothing. Run with APK=debug to cover them"
    return 77
  fi
  CASE_NOTE="key refused while the 15-minute timer ran, Nuke stayed on and ${NUKE_APP_A_LABEL} stayed blocked${how}"
  return 0
}

# ═══════════════════════════════════════════════════════════════════════════════
# Driver
# ═══════════════════════════════════════════════════════════════════════════════

# ── nuke-row-tap: a tap on an app's NAME in the Nuke list ticks it (1.31.1) ──────────────────────
# 1.31.0 shipped the Nuke list with only the checkbox clickable: the row's handler went to an
# `onClick` parameter AppListItem never used, so tapping the icon or the name did nothing. The fix
# makes the whole row the toggle (AppPicker's pattern). This taps the NAME, never the box, and reads
# the box. Works on a release build (no scan needed): Nuke stays off, the row ends as it started.
case_nuke_row_tap() {
  local a="$NUKE_APP_A_LABEL" before after back rc=0
  nuke_preflight || return 1
  nuke_ensure_off || return 1
  nuke_search "$a" || return 1
  a="$NUKE_LABEL"
  ui_wait_text "$a" 8 || { fail "'${a}' is not in the Nuke app list"; return 1; }
  before="$(ui_xy checked "$a")"
  [[ "$before" == true || "$before" == false ]] || { fail "cannot read the box on '${a}' (got '${before}')"; return 1; }
  ui_tap_xy_mode namexy "$a" 8 || return 1
  ui_snapshot
  after="$(ui_xy checked "$a")"
  shot "nuke-row-tap-name"
  if [[ "$after" == "$before" ]]; then
    fail "tapping the NAME of '${a}' left its box at ${before} (only the checkbox toggles: the 1.31.0 bug)"
    CASE_NOTE="name tap did nothing (box stayed ${before})"
    rc=1
  else
    # The second name tap is the way back, and itself a second check.
    ui_tap_xy_mode namexy "$a" 8 || return 1
    ui_snapshot
    back="$(ui_xy checked "$a")"
    [[ "$back" == "$before" ]] || { fail "a second name tap on '${a}' should restore ${before} (got '${back}')"; rc=1; }
    CASE_NOTE="name tap: ${before} -> ${after}; second tap: -> ${back}"
  fi
  # Whatever happened above, leave the row as found.
  [[ "$(ui_xy checked "$a")" == "$before" ]] || nuke_set_ticked "$a" "$before" || rc=1
  go_home
  return $rc
}

# ── challenge-ime: the typed-code dialogs keep their buttons above the keyboard (1.31.1) ─────────
# The Strict Mode unlock and the Nuke emergency code share ui/components/ChallengeDialog. In 1.31.0
# its window ran `adjust=pan` (bench `dumpsys window`: sim={adjust=pan}): with the keyboard up the
# whole dialog slid up and its bottom, with Unlock / "End it" and "I changed my mind", went under the
# keyboard (Hard, 32/48 typed: dialog bottom 1300, keyboard top 1224, the buttons' touch targets 10px
# under it). The oracle is geometry from the window manager and the dump, not a screenshot: the
# dialog's bottom and both buttons' touch targets must end at or above the keyboard's top. Then the
# rest of the code is typed and the confirm button tapped WITH THE KEYBOARD STILL UP, which is the
# thing a user could not do. The Strict half runs on any build; the Nuke half needs a scan to start
# Nuke, so like nuke-profiles part B it runs on a debug build only (release: SKIP, rc 77).

# Top edge of the keyboard in screen pixels, empty when no keyboard window is showing. The
# InputMethod window fills the screen; its given content inset is where the keys start.
ime_top() {
  local dump
  dump="$(ash dumpsys window windows 2>/dev/null | tr -d '\r')"
  printf '%s' "$dump" | python3 -c '
import re, sys
for block in re.split(r"\n\s*Window #\d+ ", sys.stdin.read()):
    head = block.split("\n", 1)[0]
    if not re.search(r"\bInputMethod\}", head) or "isVisible=true" not in block:
        continue
    f = re.search(r"mFrame=\[\d+,(\d+)\]", block)
    i = re.search(r"mGivenContentInsets=\[\d+,(\d+)\]", block)
    if f and i and int(i.group(1)) > 0:
        print(int(f.group(1)) + int(i.group(1)))
    break
'
}

# The soft-input mode of Nudge's dialog window (a wrap-content APPLICATION window), for the note.
dialog_window_sim() {
  local dump
  dump="$(ash dumpsys window windows 2>/dev/null | tr -d '\r')"
  printf '%s' "$dump" | python3 -c '
import re, sys
for block in re.split(r"\n\s*Window #\d+ ", sys.stdin.read()):
    if "dev.astraedus.nudge" in block.split("\n", 1)[0] and "(wrapxwrap)" in block and "ty=APPLICATION" in block:
        m = re.search(r"sim=\{([^}]*)\}", block)
        print(m.group(1) if m else "?")
        break
'
}

# Types $1 into the focused field one character per `input` call (bursts reorder letters on the
# bench keyboard, see nuke_type_field) and checks the dialog's own counter reads $2.
challenge_keys() { # chars, one `input text` per character (a typed run of them scrambles on the bench IME)
  local s="$1" i
  for ((i = 0; i < ${#s}; i++)); do ash input text "${s:i:1}" >/dev/null 2>&1; done
  sleep 1
}

challenge_type() { # chars counter, the counter is read WITH the keyboard up (that is what is under test)
  challenge_keys "$1"
  ui_wait_text "$2" 6 || { qa_evidence "challenge-counter-miss"; fail "typed ${#1} characters but the counter never read '${2}'"; return 1; }
}

# With a typed-code dialog on screen: type $2 characters of its code, assert the geometry with the
# keyboard up, type the rest and tap $1 with the keyboard still up. Sets CHALLENGE_NOTE.
challenge_ime_check() { # confirm_label n tag
  local confirm="$1" n="$2" tag="$3" code len top dlg cb kb sim rc=0
  CHALLENGE_NOTE=""
  ui_snapshot
  code="$(ui_xy code -)"
  len=${#code}
  (( len > n )) || { fail "${tag}: no challenge code on screen (read '${code}')"; return 1; }
  ui_tap_edittext 10 || { fail "${tag}: no code field in the dialog"; return 1; }
  challenge_type "${code:0:n}" "${n}/${len}" || return 1
  top="$(ime_top)"
  [[ -n "$top" ]] || { fail "${tag}: the keyboard is not up after typing"; return 1; }
  ui_snapshot
  shot "challenge-ime-${tag}"
  sim="$(dialog_window_sim)"
  dlg="$(ui_xy rootbottom -)"
  cb="$(ui_xy tapbottom "$confirm")"
  kb="$(ui_xy tapbottom "I changed my mind")"
  CHALLENGE_NOTE="${tag}: ${n}/${len} typed, keyboard top ${top}, dialog bottom ${dlg:-?}, '${confirm}' ${cb:-missing}, 'I changed my mind' ${kb:-missing}, sim={${sim}}"
  info "$CHALLENGE_NOTE"
  [[ -n "$dlg" && "$dlg" -le "$top" ]] || { fail "${tag}: the dialog's bottom (${dlg:-?}) is under the keyboard (top ${top})"; rc=1; }
  [[ -n "$cb" && "$cb" -le "$top" ]] || { fail "${tag}: '${confirm}' (${cb:-not in the dump}) is under the keyboard (top ${top})"; rc=1; }
  [[ -n "$kb" && "$kb" -le "$top" ]] || { fail "${tag}: 'I changed my mind' (${kb:-not in the dump}) is under the keyboard (top ${top})"; rc=1; }
  challenge_type "${code:n}" "${len}/${len}" || return 1
  [[ -n "$(ime_top)" ]] || { fail "${tag}: the keyboard went down before the confirm tap"; return 1; }
  ui_tap_text "$confirm" 6 || return 1
  return $rc
}

STRICT_CHALLENGE_KT="${REPO_ROOT}/app/src/main/java/com/astraedus/nudge/domain/lock/StrictModeChallenge.kt"
# The difficulty chips read "<label> (<length>)" (SettingsScreen's StrictModeDifficultyChip); the
# lengths come from the production constants, never typed here (fixture honesty).
challenge_chip() { # Easy|Medium|Hard
  local n
  n="$(kotlin_int_const "$STRICT_CHALLENGE_KT" "LENGTH_$(printf '%s' "$1" | tr '[:lower:]' '[:upper:]')")"
  printf '%s (%s)' "$1" "$n"
}

# Strict Mode off through its own dialog: the whole code typed with the keyboard DOWN, then Unlock.
# A run that dies mid-dialog must not leave the bench locked (the 2026-11-20 gate run did: Strict on,
# Hard, and the difficulty chips refused the restore tap), so the case calls this on entry and on
# every failure after it turned Strict on. Its own typing is not under test here.
strict_force_off() {
  local code
  nuke_hide_keyboard
  ui_snapshot
  if ui_has "Strict Mode locked"; then
    ui_tap_text "I changed my mind" 6 || return 1   # a half-typed dialog: start clean
  fi
  scroll_to_text "Lock my settings (Strict Mode)" 10 || return 1
  case "$(ui_xy checked "Lock my settings (Strict Mode)")" in
    false) return 0 ;;
    true) ;;
    *) qa_evidence "strict-off-noread"; fail "cannot read the Strict Mode switch"; return 1 ;;   # unknown is not off
  esac
  ui_tap_text "Lock my settings (Strict Mode)" 8 || return 1
  ui_wait_text "Strict Mode locked" 8 || { fail "no 'Strict Mode locked' dialog"; return 1; }
  ui_snapshot
  code="$(ui_xy code -)"
  [[ -n "$code" ]] || { fail "cannot read the Strict Mode code"; return 1; }
  ui_tap_edittext 10 || return 1
  challenge_keys "$code"
  nuke_hide_keyboard     # the counter is read with the keyboard DOWN here: a build under test may scroll it off
  ui_wait_text "${#code}/${#code}" 6 || { qa_evidence "strict-off-miss"; fail "typed the Strict code but the counter never read ${#code}/${#code}"; return 1; }
  ui_tap_text "Unlock" 6 || return 1
  ui_wait_text "Lock my settings (Strict Mode)" 8 || true
  [[ "$(ui_xy checked "Lock my settings (Strict Mode)")" == false ]] || { fail "Strict Mode would not turn off"; return 1; }
}

# The case always starts AND ends with Strict Mode off (it used to restore "on" when it found it on,
# which also re-armed a bench that an earlier failed run had left locked). Difficulty is restored.
challenge_ime_strict() {
  local diff_was rc=0 d
  nudge_route_home
  scroll_to_text "Settings" 8 && ui_tap_text "Settings" 10 || { fail "could not open Settings from the dashboard"; return 1; }
  scroll_to_text "Lock my settings (Strict Mode)" 10 || { fail "no Strict Mode row in Settings"; return 1; }
  for d in Easy Medium Hard; do [[ "$(ui_xy selected "$(challenge_chip "$d")")" == true ]] && diff_was="$d"; done
  diff_was="${diff_was:-Medium}"
  if [[ "$(ui_xy checked "Lock my settings (Strict Mode)")" == true ]]; then
    warn "Strict Mode was left on (an earlier run?): turning it off first"
    strict_force_off || { fail "could not turn the left-on Strict Mode off"; return 1; }
  fi
  ui_tap_text "$(challenge_chip Hard)" 8 || return 1     # the longest code: the field wraps
  ui_tap_text "Lock my settings (Strict Mode)" 8 || return 1    # turning it ON is immediate
  sleep 1
  ui_tap_text "Lock my settings (Strict Mode)" 8 || { strict_force_off; return 1; }   # OFF asks for the code
  ui_wait_text "Strict Mode locked" 8 || { fail "no 'Strict Mode locked' dialog"; strict_force_off; return 1; }
  challenge_ime_check "Unlock" 36 strict || rc=1
  STRICT_NOTE="$CHALLENGE_NOTE"
  ui_wait_text "Lock my settings (Strict Mode)" 8 || true
  nuke_hide_keyboard
  if [[ "$(ui_xy checked "Lock my settings (Strict Mode)")" != false ]]; then
    fail "Strict Mode is still on after Unlock (with the keyboard up)"
    rc=1
    strict_force_off || fail "and the clean-up could not turn it off: the bench is left in Strict Mode"
  fi
  ui_tap_text "$(challenge_chip "$diff_was")" 8 || rc=1
  return $rc
}

challenge_ime_nuke() {
  local a="$NUKE_APP_A_LABEL" rc=0
  nuke_preflight || return 1
  nuke_ensure_off || return 1
  nuke_set_ticked "$a" true || return 1
  nuke_pair_key || return 1
  nuke_scroll_top
  nuke_timer_pick "None" || return 1
  ui_tap_text "Nuke now" 10 || nuke_tap "Nuke now" || return 1
  ui_wait_re 'Nuke is on · ' 12 || { fail "Nuke did not turn on"; return 1; }
  nuke_tap "Emergency: end without your code" || return 1
  ui_wait_text "Emergency: end Nuke" 8 || { fail "no 'Emergency: end Nuke' dialog"; return 1; }
  challenge_ime_check "End it" 36 nuke || rc=1
  NUKE_NOTE="$CHALLENGE_NOTE"
  ui_wait_re 'Nuke is off' 12 || { fail "Nuke is still on after 'End it' (with the keyboard up)"; rc=1; }
  nuke_hide_keyboard
  nuke_set_ticked "$a" false || rc=1
  return $rc
}

case_challenge_ime() {
  local rc=0 scan=0
  STRICT_NOTE="" NUKE_NOTE=""
  challenge_ime_strict || rc=1
  if nuke_scan_available; then
    scan=1
    challenge_ime_nuke || rc=1
  fi
  nuke_fakescan_clear
  go_home
  CASE_NOTE="${STRICT_NOTE}${NUKE_NOTE:+; ${NUKE_NOTE}}"
  (( rc != 0 )) && return 1
  if (( scan == 0 )); then
    CASE_NOTE="${CASE_NOTE}; Nuke emergency half SKIPPED: release build, debug.nudge.fakescan cannot pair a key or start Nuke. Run with APK=debug to cover it"
    return 77
  fi
  return 0
}

run_case() { # name
  local name="$1" fn start end rc
  fn="case_${name//-/_}"
  declare -F "$fn" >/dev/null || { fail "unknown case: $name"; return 2; }
  CASE_NOTE=""
  printf '\n[qa] ══ %s ══\n' "$name"
  # Every case needs a bound accessibility service as a PRECONDITION, not as something
  # `setup` arranged once — `notif-idle` deliberately revokes it mid-case, and the OS can
  # prune it on its own. Checked (and repaired) per case so a failure lands on the case
  # that actually broke, not on the next one.
  if [[ "$name" != "setup" ]] && ! a11y_is_bound; then
    warn "accessibility service was not bound entering '${name}' — repairing"
    ensure_grants || { record "$name" FAIL 0 "precondition: accessibility service would not bind"; return 0; }
  fi
  # The SECOND per-case precondition, and it is exactly as load-bearing as the first: a case that
  # runs against a dark or locked screen fails on the phone's power state, not on the build, and
  # says nothing about which. `pm clear` raises the keyguard on its own (see `case_setup`), the
  # `notif-idle` case deliberately lets the device doze, and the screen can simply time out during
  # a long one — so this is checked per case, where a failure lands on the case that actually hit
  # it instead of on whichever one came next.
  if ! screen_is_usable; then
    warn "the screen was dark or locked entering '${name}' — waking it"
    wake_and_unlock || { record "$name" FAIL 0 "precondition: the phone would not wake/unlock"; return 0; }
  fi
  start=$(date +%s)
  "$fn"; rc=$?
  end=$(date +%s)
  archive_screenshots
  case $rc in
    0)  record "$name" PASS "$(( end - start ))" "$CASE_NOTE"; info "$name PASS ($(( end - start ))s)" ;;
    77) record "$name" SKIP "$(( end - start ))" "$CASE_NOTE"; warn "$name SKIP — $CASE_NOTE" ;;
    *)  record "$name" FAIL "$(( end - start ))" "$CASE_NOTE"; fail "$name FAIL ($(( end - start ))s)" ;;
  esac
  return 0
}

print_table() {
  local total=0 failed=0 i
  printf '\n'
  printf '┌─────────────────────────┬────────┬──────────┐\n'
  printf '│ %-23s │ %-6s │ %8s │\n' "case" "result" "duration"
  printf '├─────────────────────────┼────────┼──────────┤\n'
  for i in "${!RESULT_NAMES[@]}"; do
    printf '│ %-23s │ %-6s │ %7ss │\n' "${RESULT_NAMES[$i]}" "${RESULT_STATUS[$i]}" "${RESULT_SECS[$i]}"
    total=$(( total + RESULT_SECS[i] ))
    [[ "${RESULT_STATUS[$i]}" == "FAIL" ]] && failed=$(( failed + 1 ))
  done
  printf '├─────────────────────────┼────────┼──────────┤\n'
  printf '│ %-23s │ %-6s │ %7ss │\n' "TOTAL" "$([[ $failed -eq 0 ]] && echo PASS || echo FAIL)" "$total"
  printf '└─────────────────────────┴────────┴──────────┘\n'
  for i in "${!RESULT_NAMES[@]}"; do
    [[ -n "${RESULT_NOTE[$i]}" ]] && printf '  %-23s %s\n' "${RESULT_NAMES[$i]}:" "${RESULT_NOTE[$i]}"
  done
  printf '\n%s\n' "$(report_load)"
  printf 'screenshots: %s (%s files)\n' "$ALBUM" "$(find "$ALBUM" -name '*.png' 2>/dev/null | wc -l | tr -d ' ')"
  return $failed
}

usage() {
  # Prints the header block, however long it grows — a hardcoded end line silently truncated
  # the usage text the moment the header gained a paragraph.
  awk 'NR>1 { if ($0 !~ /^#/) exit; sub(/^# ?/, ""); print }' "${BASH_SOURCE[0]}"
  printf 'cases:  %s\n' "${ALL_CASES[*]}"
  printf 'group1: %s\ngroup2: %s\ngroup3: %s\ngroup4: %s\ngroup5: %s\n' \
    "${GROUP1_CASES[*]}" "${GROUP2_CASES[*]}" "${GROUP3_CASES[*]}" "${GROUP4_CASES[*]}" "${GROUP5_CASES[*]}"
  printf 'group6: %s\n' "${GROUP6_CASES[*]}"
}

# Fails (exit 2) unless group1+group2+group3+group4+group5+group6 are exactly ALL_CASES, in order, before
# the lock is taken or the phone touched, so a case added to `all` and forgotten here costs one line, not a
# chunked gate that quietly stops running it.
check_groups() {
  local joined="${GROUP1_CASES[*]} ${GROUP2_CASES[*]} ${GROUP3_CASES[*]} ${GROUP4_CASES[*]} ${GROUP5_CASES[*]} ${GROUP6_CASES[*]}"
  [[ "$joined" == "${ALL_CASES[*]}" ]] ||
    die "group1+group2+group3+group4+group5+group6 [${joined}] must concatenate to ALL_CASES [${ALL_CASES[*]}]: a case was added or moved without placing it in a group"
}

# The cases a multi-case target runs, one per line; nonzero for anything else (a single case).
target_cases() { # all | group1 ... group6
  case "$1" in
    all)    printf '%s\n' "${ALL_CASES[@]}" ;;
    group1) printf '%s\n' "${GROUP1_CASES[@]}" ;;
    group2) printf '%s\n' "${GROUP2_CASES[@]}" ;;
    group3) printf '%s\n' "${GROUP3_CASES[@]}" ;;
    group4) printf '%s\n' "${GROUP4_CASES[@]}" ;;
    group5) printf '%s\n' "${GROUP5_CASES[@]}" ;;
    group6) printf '%s\n' "${GROUP6_CASES[@]}" ;;
    *)      return 1 ;;
  esac
}

main() {
  local target="${1:-all}"
  QA_TARGET="$target"
  QA_RERUN_ARGS="$(printf '%q ' "$@")"; QA_RERUN_ARGS="${QA_RERUN_ARGS% }"
  case "$target" in
    -h|--help|help) usage; exit 0 ;;
    list) printf '%s\n' "${ALL_CASES[@]}"; exit 0 ;;
  esac
  check_groups

  local cases=() series=""
  mapfile -t cases < <(target_cases "$target")
  if (( ${#cases[@]} )); then
    # `all` and every group skip the ~40s Calculator-limit restore between the daily-limit cases:
    # the next `setup` re-imports the fixture, and the next chunk does not care.
    RUNNING_ALL=1
    # A group that carries `setup` opens a series; any other group continues one (crash_baseline).
    case "$target" in
      group*) if [[ " ${cases[*]} " == *" setup "* ]]; then series="start"; else series="continue"; fi ;;
    esac
  else
    # shellcheck disable=SC2076
    [[ " ${ALL_CASES[*]} " == *" ${target} "* ]] ||
      die "unknown case '${target}'. Try: ${ALL_CASES[*]} — or all, group1, group2, group3, group4, group5, group6"
    cases=("$target")
    # Every case but `setup` assumes the fixtures `setup` creates, so a single case
    # runs against whatever is on the phone. That is deliberate (it is how you iterate
    # on one case), and the version + grant checks below still run.
  fi

  take_lock
  connect_device
  save_state
  pin_screen
  install_apk
  ensure_grants || warn "grants incomplete — cases may fail for the wrong reason"
  crash_baseline "$series"
  mkdir -p "$ALBUM"
  write_locator
  write_ui_state
  start_sampler
  info "album: ${ALBUM}"
  info "work:  ${WORK}"

  local c
  for c in "${cases[@]}"; do run_case "$c"; done

  print_table
  local failed=$?
  if (( failed > 0 )); then
    fail "${failed} case(s) FAILED"
    exit 1
  fi
  info "ALL CASES PASSED"
  exit 0
}

# Sourceable, so scripts/test-cert-guard.sh can drive the install path (do_install, the APK=debug
# refusal, the exit-trap reminder) against a PATH-shimmed adb without a device. Run directly, it
# behaves exactly as before.
if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  main "$@"
fi

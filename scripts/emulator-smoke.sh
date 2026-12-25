#!/usr/bin/env bash
# emulator-smoke.sh — prove, on a stock CI emulator, that Nudge's blocking works end to end.
#
# WHY THIS EXISTS: every other check on this repo is either a JVM test (no Android runtime, so it
# cannot see the accessibility service) or `scripts/device-qa.sh` (one physical Pixel 3, API 31,
# one agent at a time). Neither can say "does the service bind and block on Android 8 / 12 / 15?".
# This script is the narrow, parallelisable answer, run by `.github/workflows/emulator-smoke.yml`
# inside android-emulator-runner. It is NOT a replacement for device-qa.sh and must never grow
# into one; the physical-only cases (OEM overlays, Recents/Home gestures) stay on the bench.
#
# NEVER run this on the laptop: it drives whatever `adb` device is attached. CI only.
#
# Usage: scripts/emulator-smoke.sh <debug-apk>
# Env:   SMOKE_OUT   artifact dir (default emulator-smoke-out)
#        EMU_T0      epoch seconds taken just before the emulator step started (boot-time metric)
#        SMOKE_CASE  block (default): the Hard-block smoke below.
#                    redirect-lookup: the ONE targeted case for the moto g32 block-screen ANR (two
#                    Play ANRs, 1.31.0/1.31.2): a category-group rule + a saved redirect app, the
#                    installed-apps listing made SEAM_DELAY_MS slow by the debug-only seam
#                    (src/debug/.../RedirectLookupDebugReceiver.kt), then the block screen must be
#                    drawn within FIRST_FRAME_BUDGET_MS of the block decision, BEFORE the slow
#                    lookup finishes, with no ANR, and the bubble must fill in afterwards. On code
#                    that waits for the lookup on the main thread it fails, and says why.
#                    monitor-start-stop: the ONE targeted case for the first-launch
#                    ForegroundServiceDidNotStartInTimeException (CI run 46645535390): the debug-only
#                    seam (src/debug/.../MonitorStartStopDebugReceiver.kt) calls the production
#                    NudgeMonitorService.start then .stop in one main-thread turn, START_STOP_ROUNDS
#                    times, with Nudge in front on its onboarding screen. Passes when the app never
#                    crashes, the platform never brings the service down while it is still owed a
#                    startForeground, the process is the same one afterwards, and the monitor is NOT
#                    running at the end (the stop was honoured). On code where stop() is a bare
#                    stopService it crashes on the first round, and the case says so.
#                    window-read-stall: the ONE targeted case for K021 (Play ANR e54cdce48146 + crash
#                    d8241f2d6ddc, 1.33.1, Android 12): the debug-only seam
#                    (src/debug/.../WindowReadStallDebugReceiver.kt) makes the first-unlock
#                    re-evaluation's active-window read STALL_MS slow (a busy system_server after a
#                    boot), moves the first-unlock stamp through the production preference, and once
#                    the stalled read has begun calls the production NudgeMonitorService.start. Passes
#                    when the main looper and the monitor's startForeground both answer within
#                    STALL_BUDGET_MS of that start, the re-evaluation still completes, and the process
#                    lives. On code that reads the window on the main thread both clocks are about
#                    STALL_MS, and the case says so.
#                    rotation-countdown: the ONE targeted case for #231 (a turned phone restarted the
#                    block screen's countdown): a DELAY rule of ROTATION_DELAY_S on the target, the
#                    blocked app launched, the countdown read off the real screen (uiautomator), the
#                    display turned to landscape and back, and the countdown read again after each
#                    turn. Passes when each count is what the wall clock predicts from the one before
#                    (not higher = no restart, not lower = no skip), the block screen was never rebuilt
#                    ('block overlay recreated' absent), it is still in front after both turns, the
#                    turns really happened (the dump's rotation and the root bounds both change), and
#                    the app opens only once the count has run out (no early exit). On code that
#                    rebuilds the screen on a turn the count jumps back to the full delay, and the
#                    case says so.
#
# Oracle (same philosophy as device-qa.sh, see docs/TESTING.md L6):
#   · `dumpsys accessibility`  -> the service is BOUND, not merely enabled in settings
#   · logcat                   -> BlockEngine's own decision line, i.e. WHICH rule fired
#   · `dumpsys activity`       -> the foreground activity really is BlockOverlayActivity
#
# Fixture honesty (CLAUDE.md must (b)): the applicationId comes from the APK (aapt2) and the
# accessibility component from the installed package's own service table. Nothing is retyped.

set -uo pipefail

APK="${1:?usage: emulator-smoke.sh <debug-apk>}"
OUT="${SMOKE_OUT:-emulator-smoke-out}"
mkdir -p "$OUT"
LOGCAT="${OUT}/logcat.txt"
FIXTURE_DEVICE_PATH="/sdcard/Download/nudge-smoke-rules.json"
T_START="$(date +%s)"
CASE="${SMOKE_CASE:-block}"
case "$CASE" in block|redirect-lookup|monitor-start-stop|window-read-stall|rotation-countdown) ;; *) echo "unknown SMOKE_CASE '${CASE}'" >&2; exit 2 ;; esac
# redirect-lookup: how slow the installed-apps listing is made, and how late the first frame may be.
# 5000 ms is the platform's input-dispatch ANR limit: a block screen later than that is an ANR-class
# freeze on a real phone. The seam is twice that, so code that waits for the lookup cannot squeeze
# under the budget by luck.
SEAM_DELAY_MS="${SEAM_DELAY_MS:-10000}"
FIRST_FRAME_BUDGET_MS="${FIRST_FRAME_BUDGET_MS:-5000}"
# window-read-stall: how long the stalled window read sleeps, and how late the main looper / the
# monitor's startForeground may answer a start made while it sleeps. The stall stays under every API
# level's startForeground deadline, so code that reads on the main thread fails on the clocks (late by
# about the stall), not on a crash that would take the seam's own result line with it.
STALL_MS="${STALL_MS:-4000}"
STALL_BUDGET_MS="${STALL_BUDGET_MS:-1500}"
# rotation-countdown: the block's delay. 60 s, one of the rule editor's own choices. 30 s was tried
# first and is too short: a uiautomator dump takes 4-6 s on the CI API 26/31 images, so the wait
# for the first read plus two bracketed reads used the whole 30 s, the count legitimately reached 0
# and the app opened before the turn-back read (run 49284995125, fix branch, RECREATED_LINES=0).
ROTATION_DELAY_S="${ROTATION_DELAY_S:-60}"

log() { printf '[smoke %s] %s\n' "$(date +%H:%M:%S)" "$*"; }

# Always leave evidence: a screenshot + UI tree + logcat tail, so a red run is diagnosable from
# the artifacts alone (a blind rerun is exactly what this lane exists to avoid).
evidence() { # name
  adb exec-out screencap -p >"${OUT}/$1.png" 2>/dev/null || true
  adb shell uiautomator dump /sdcard/smoke-ui.xml >/dev/null 2>&1 &&
    adb shell cat /sdcard/smoke-ui.xml >"${OUT}/$1.xml" 2>/dev/null || true
}

fail() {
  log "FAIL: $*"
  evidence "fail"
  echo "RESULT=fail" >"${OUT}/result.env"
  echo "REASON=$*" >>"${OUT}/result.env"
  cat "${OUT}/timings-fail.env" >>"${OUT}/result.env" 2>/dev/null || true
  adb shell dumpsys accessibility >"${OUT}/dumpsys-accessibility.txt" 2>&1 || true
  adb shell dumpsys activity activities >"${OUT}/dumpsys-activities.txt" 2>&1 || true
  exit 1
}

# ── device ready ──────────────────────────────────────────────────────────────
adb wait-for-device
until [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == "1" ]]; do sleep 2; done
SDK="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
BOOT_S=$(( T_START - ${EMU_T0:-$T_START} ))
log "case: ${CASE}"
log "device ready: API ${SDK}, ${BOOT_S}s from emulator step start (includes image download + AVD create)"

adb logcat -c
adb logcat -v time >"$LOGCAT" 2>&1 &
LOGCAT_PID=$!
trap 'kill "$LOGCAT_PID" 2>/dev/null || true' EXIT

# ── 1. install ────────────────────────────────────────────────────────────────
AAPT2="$(ls -d "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)"
[[ -x "$AAPT2" ]] || fail "aapt2 not found under the SDK build-tools"
APP_ID="$("$AAPT2" dump packagename "$APK" | tr -d '\r')"
[[ -n "$APP_ID" ]] || fail "could not read the applicationId from ${APK}"
adb install -r -t "$APK" >"${OUT}/install.txt" 2>&1 || { cat "${OUT}/install.txt"; fail "adb install failed"; }
log "installed ${APP_ID}"

# The accessibility component, as the installed package registers it (full class name, no
# manifest-relative '.service.X' guesswork). The service resolver table lists it by its intent
# action on every API level from 26 up.
A11Y_COMPONENT="$(adb shell dumpsys package "$APP_ID" | tr -d '\r' |
  grep -A3 'android.accessibilityservice.AccessibilityService:' |
  grep -o "${APP_ID}/[A-Za-z0-9_.]*" | head -1)"
[[ -n "$A11Y_COMPONENT" ]] || fail "no accessibility service registered by ${APP_ID}"
A11Y_CLASS="${A11Y_COMPONENT#*/}"
log "accessibility component: ${A11Y_COMPONENT}"

# ── 2. grants (the set device-qa.sh apply_grants applies, minus the a11y part, done later) ──
apply_permissions() {
  adb shell appops set "$APP_ID" SYSTEM_ALERT_WINDOW allow
  adb shell appops set "$APP_ID" GET_USAGE_STATS allow
  adb shell pm grant "$APP_ID" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
}
apply_permissions

# ── 3. pick the app to block ──────────────────────────────────────────────────
# Must be launchable on THIS image and NOT on Nudge's essentials list (dialer, SMS, clock,
# settings-class apps are never blockable). Calculator / Contacts differ per API level and per
# google_apis build, so resolve at runtime and record what was used.
TARGET=""
for cand in com.google.android.calculator com.android.calculator2 com.google.android.contacts com.android.contacts; do
  if adb shell pm list packages "$cand" | tr -d '\r' | grep -qx "package:${cand}" &&
     adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$cand" |
       tr -d '\r' | grep -q '/'; then
    TARGET="$cand"; break
  fi
done
adb shell pm list packages | tr -d '\r' | sort >"${OUT}/installed-packages.txt"
[[ -n "$TARGET" ]] || fail "no Calculator/Contacts app on this image; see installed-packages.txt"
log "block target: ${TARGET}"

# ── UI driving helpers (bare uiautomator dump; measured safe next to a bound a11y service) ──
cat >"${OUT}/locate.py" <<'PYEOF'
"""Print "<cx> <cy>" for the first node whose text/content-desc EXACTLY equals the needle."""
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
for attrs in re.findall(r"<node([^>]*)>", xml):
    def attr(n):
        m = re.search(r'\b%s="([^"]*)"' % n, attrs)
        return m.group(1) if m else ""
    if sys.argv[2] not in (attr("text"), attr("content-desc")):
        continue
    b = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", attr("bounds") or "")
    if b:
        x1, y1, x2, y2 = (int(g) for g in b.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PYEOF

UI="${OUT}/ui.xml"
# Swipe geometry from the real screen size: the emulator skin is 320x640, so the bench's
# hardcoded 1080-wide coordinates would swipe off-screen and silently scroll nothing.
read -r SCREEN_W SCREEN_H < <(adb shell wm size | tr -d '\r' | sed -n 's/.*: *\([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -1)
SWIPE="$((SCREEN_W / 2)) $((SCREEN_H * 3 / 4)) $((SCREEN_W / 2)) $((SCREEN_H / 4)) 300"
snapshot() { adb shell uiautomator dump /sdcard/smoke-ui.xml >/dev/null 2>&1; adb shell cat /sdcard/smoke-ui.xml 2>/dev/null | tr -d '\r' >"$UI"; }
has_text() { grep -qF "\"$1\"" "$UI" 2>/dev/null; }
wait_text() { local i; for ((i = 0; i < "${2:-20}"; i++)); do snapshot; has_text "$1" && return 0; sleep 1; done; return 1; }
tap_text() { # text [timeout] [scroll=0|1] — locate+tap on ONE snapshot (the target can vanish between two)
  local xy i
  for ((i = 0; i < "${2:-20}"; i++)); do
    snapshot
    xy="$(python3 "${OUT}/locate.py" "$UI" "$1")"
    if [[ -n "$xy" ]]; then adb shell input tap $xy >/dev/null 2>&1; sleep 1; return 0; fi
    [[ "${3:-0}" == 1 ]] && adb shell input swipe $SWIPE >/dev/null 2>&1
    sleep 1
  done
  fail "cannot tap '$1': not on screen within ${2:-20}s"
}

# ── 3b. monitor-start-stop: the first-launch FGS crash, made deterministic (SMOKE_CASE=monitor-start-stop) ──
# Nudge is brought to the front first (onboarding welcome, exactly the state of the CI crash), so the
# start is a foreground start on every API level and only the stop can make it fail. Oracle: logcat
# (the seam's own lines, the platform's "Bringing down service while still waiting for start
# foreground", any FATAL for our process), `pidof`, and `dumpsys activity services`.
if [[ "$CASE" == monitor-start-stop ]]; then
  ROUNDS="${START_STOP_ROUNDS:-3}"
  SEAM_ACTION="dev.astraedus.nudge.debug.MONITOR_START_STOP"
  SEAM_COMPONENT="$(adb shell dumpsys package "$APP_ID" | tr -d '\r' |
    grep -A3 "${SEAM_ACTION}:" | grep -o "${APP_ID}/[A-Za-z0-9_.]*" | head -1)"
  [[ -n "$SEAM_COMPONENT" ]] || fail "no receiver for ${SEAM_ACTION} in ${APP_ID} (not a debug build?)"
  # The service class as the installed package registers it, for the dumpsys check (no retyped name).
  MONITOR_CLASS="NudgeMonitorService"

  adb shell monkey -p "$APP_ID" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  wait_text "Mindful app usage through gentle friction" 45 || fail "onboarding welcome never appeared"
  sleep 5 # let the launch's own monitor traffic (MainActivity sync, the watchdog's first check) settle
  PID0="$(adb shell pidof "$APP_ID" | tr -d '\r')"
  [[ -n "$PID0" ]] || fail "no ${APP_ID} process after launch"
  log "app in front on onboarding, pid ${PID0}; firing ${ROUNDS} start-then-stop rounds"
  MARK=$(( $(wc -l <"$LOGCAT") + 1 ))

  fired=0
  for ((r = 1; r <= ROUNDS; r++)); do
    res=""
    for ((i = 0; i < 10; i++)); do
      res="$(adb shell am broadcast -a "$SEAM_ACTION" -n "$SEAM_COMPONENT" --ei round "$r" | tr -d '\r')"
      printf '%s\n' "$res" >>"${OUT}/seam-rounds.txt"
      grep -q "fired round=${r} " <<<"$res" && break
      # A crashed process answers nothing: stop retrying and let the judge say why.
      [[ -z "$(adb shell pidof "$APP_ID" | tr -d '\r')" ]] && break
      sleep 2 # "skipped": the monitor was running (a start would return early, proving nothing); the seam stopped it
    done
    grep -q "fired round=${r} start=true " <<<"$res" && fired=$((fired + 1))
    sleep 4
  done
  sleep 4
  tail -n +"$MARK" "$LOGCAT" >"${OUT}/case-logcat.txt"
  PID1="$(adb shell pidof "$APP_ID" | tr -d '\r')"
  adb shell dumpsys activity services "$APP_ID" | tr -d '\r' >"${OUT}/dumpsys-services.txt" 2>&1

  reasons=()
  fatal="$(grep -A2 'FATAL EXCEPTION' "${OUT}/case-logcat.txt" | grep -m1 -F "Process: ${APP_ID}")"
  fgs_crash="$(grep -m1 -E 'ForegroundServiceDidNotStartInTimeException|did not then call Service\.startForeground' "${OUT}/case-logcat.txt")"
  bring_down="$(grep -m1 -F 'Bringing down service while still waiting for start foreground' "${OUT}/case-logcat.txt" | grep -F "${APP_ID}/")"
  [[ -n "$fgs_crash" ]] && reasons+=("the start-then-stop crashed the app: ${fgs_crash:0:220}")
  [[ -n "$fatal" && -z "$fgs_crash" ]] && reasons+=("FATAL EXCEPTION in ${APP_ID}: $(grep -A3 'FATAL EXCEPTION' "${OUT}/case-logcat.txt" | sed -n 4p | cut -c1-200)")
  [[ -n "$bring_down" ]] && reasons+=("the platform brought the monitor down while it still owed startForeground (a stop reached it before onStartCommand)")
  [[ "$PID1" == "$PID0" ]] || reasons+=("process changed: pid ${PID0} before, '${PID1}' after (it died)")
  if grep -q "$MONITOR_CLASS" "${OUT}/dumpsys-services.txt"; then
    reasons+=("the monitor is still running after the last stop: the stop was lost")
  fi
  (( fired == ROUNDS )) || reasons+=("vacuous or interrupted: ${fired} of ${ROUNDS} rounds fired start=true (see seam-rounds.txt)")

  {
    echo "ROUNDS_FIRED=${fired}"
    echo "DEFERRED_STOPS=$(grep -c 'monitor stop deferred: a start is pending' "${OUT}/case-logcat.txt")"
    echo "SELF_STOPS=$(grep -c 'monitor stopping: a stop arrived while this start was pending' "${OUT}/case-logcat.txt")"
    echo "BRING_DOWN_LINES=$(grep -c 'Bringing down service while still waiting for start foreground' "${OUT}/case-logcat.txt")"
    echo "CRASH_LINES=$(grep -cE 'ForegroundServiceDidNotStartInTimeException' "${OUT}/case-logcat.txt")"
  } >"${OUT}/timings.env"
  cat "${OUT}/timings.env"
  if (( ${#reasons[@]} > 0 )); then
    cp "${OUT}/timings.env" "${OUT}/timings-fail.env"
    fail "$(IFS=';'; echo "${reasons[*]}")"
  fi
  TOTAL_S=$(( $(date +%s) - T_START ))
  {
    echo "RESULT=pass"
    echo "CASE=${CASE}"
    echo "API=${SDK}"
    echo "BOOT_S=${BOOT_S}"
    echo "SMOKE_S=${TOTAL_S}"
    cat "${OUT}/timings.env"
  } >"${OUT}/result.env"
  log "PASS monitor-start-stop (API ${SDK}): $(paste -sd ' ' "${OUT}/timings.env")"
  exit 0
fi

# ── 4. seed the Hard-block rule through the real import path ───────────────────
# No control channel exists yet (a sibling lane is building the qa receiver; switch to it then).
# Until then: the same onboarding + Settings > Import backup walk as .maestro/nudge-setup.yaml,
# driven with uiautomator instead of Maestro. Done BEFORE the a11y service is enabled so nothing
# is blocking while the UI is driven.
# redirect-lookup adds ONE enabled rule on a group that checks a category (Games: none on these
# images, so it blocks nothing here). That is what makes the redirect lookup list every installed
# app (RedirectAppRepository.excluded -> DeviceGroupMembers.of), as on the moto g32.
# rotation-countdown seeds a DELAY rule instead of the Hard block: the countdown is what it watches.
python3 - "$TARGET" "$CASE" "$ROTATION_DELAY_S" >"${OUT}/rules.json" <<'PYEOF'
import json, sys
def rule(package, group, mode="HARD_BLOCK", delay=15):
    return {"packageName": package, "groupName": group, "mode": mode, "delaySeconds": delay,
            "dailyLimitMinutes": None, "enabled": True, "scheduleDays": None, "scheduleStartMinute": None,
            "scheduleEndMinute": None, "inAppFeatures": None, "grayscale": False, "showCounter": False,
            "autoKickAfter": None, "showTimeRemaining": False, "autoKickCooldownSeconds": 60,
            "webDomains": None, "autoKickAfterMinutes": None, "webBlockMode": None, "tabVanish": False,
            "followingSteer": False}
rules, groups = [rule(sys.argv[1], None)], []
if sys.argv[2] == "rotation-countdown":
    rules = [rule(sys.argv[1], None, "DELAY", int(sys.argv[3]))]
if sys.argv[2] == "redirect-lookup":
    groups.append({"name": "Smoke games", "members": [], "categories": ["GAME"], "includes": [], "excluded": []})
    rules.append(rule(None, "Smoke games"))
# The rotation case times the countdown against the app opening, so the app must open by itself.
extra = {"settings": {"askBeforeOpening": False}} if sys.argv[2] == "rotation-countdown" else {}
print(json.dumps({"version": 1, "exportedAt": 1759000000000, "rules": rules, "groups": groups, "history": [], **extra}))
PYEOF
adb push "${OUT}/rules.json" "$FIXTURE_DEVICE_PATH" >/dev/null
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://${FIXTURE_DEVICE_PATH}" >/dev/null 2>&1

adb shell monkey -p "$APP_ID" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
wait_text "Mindful app usage through gentle friction" 45 || fail "onboarding welcome never appeared"
tap_text "Next"
wait_text "Permissions" 15 || fail "onboarding permissions page never appeared"
tap_text "Next"
wait_text "You're all set" 15 || fail "onboarding ready page never appeared"
tap_text "Get Started"
# The tour follows setup (1.35.0). Skip is on every page and ends setup.
wait_text "Pick the apps that pull you in" 15 || fail "the tour never appeared after Get Started"
tap_text "Skip"
wait_text "Screen Time" 20 || fail "dashboard never appeared after onboarding"
tap_text "Settings" 20 1
tap_text "Import backup" 20 1
# API 26's DocumentsUI "Recent" is empty for a freshly pushed file (the media scan does not index
# JSON there), so fall back to browsing the Downloads root, which lists it on every level.
if ! wait_text "nudge-smoke-rules.json" 8; then
  tap_text "Show roots" 10
  tap_text "Downloads" 10
fi
wait_text "nudge-smoke-rules.json" 30 || { evidence picker; fail "document picker does not list the fixture"; }
tap_text "nudge-smoke-rules.json"
wait_text "Import" 20 || fail "import preview never appeared"
tap_text "Import"
wait_text "Import Complete" 25 || fail "import did not complete"
tap_text "OK"
log "rule seeded: $([[ "$CASE" == rotation-countdown ]] && echo "DELAY ${ROTATION_DELAY_S}s" || echo HARD_BLOCK) ${TARGET}"

# ── 5. enable the accessibility service and prove it BOUND ────────────────────
# Ordering is load-bearing (device-qa.sh ensure_grants): AccessibilityManagerService prunes a
# setting written before the app's first launch, so the grant goes in AFTER onboarding, and is
# re-checked a few seconds later instead of trusting the first success.
# API 26's dumpsys has no 'Bound services' section (it lists a plain `services:`, which also holds
# enabled-but-unbound services), so there the app's own "accessibility service connected" log line,
# newer than this attempt's grant, is the proof of binding.
a11y_bound() {
  if (( SDK >= 28 )); then
    adb shell dumpsys accessibility | tr -d '\r' | grep -A3 'Bound services' | grep -q "$A11Y_CLASS"
  else
    tail -n +"$MARK" "$LOGCAT" | grep -qF "accessibility service connected"
  fi
}
bound=0
for attempt in 1 2 3; do
  apply_permissions
  MARK=$(( $(wc -l <"$LOGCAT") + 1 ))
  adb shell settings put secure enabled_accessibility_services "$A11Y_COMPONENT"
  adb shell settings put secure accessibility_enabled 1
  for ((i = 0; i < 60; i++)); do a11y_bound && break; sleep 1; done
  a11y_bound || { log "attempt ${attempt}: not bound after 60s"; continue; }
  sleep 4
  a11y_bound && { bound=1; break; }
done
(( bound == 1 )) || fail "accessibility service never reached 'Bound services' in dumpsys accessibility"
log "accessibility service bound"

# ── 6c. window-read-stall: K021, the main thread parked in rootInActiveWindow (SMOKE_CASE=window-read-stall) ──
# Replaces step 6 for this case. The accessibility service is bound (step 5) and the launcher is in
# front, so the first-unlock re-evaluation reads a real, non-Nudge window and goes on to evaluate it.
# Oracle: logcat. The seam's own lines (tag WindowReadStallSeam: stall begin/end with the thread that
# made the read, and one `result` line with the two clocks), the service's re-evaluation line, and any
# FATAL / ANR / startForeground failure for our process; plus `pidof` before and after.
if [[ "$CASE" == window-read-stall ]]; then
  SEAM_ACTION="dev.astraedus.nudge.debug.WINDOW_READ_STALL"
  SEAM_COMPONENT="$(adb shell dumpsys package "$APP_ID" | tr -d '\r' |
    grep -A3 "${SEAM_ACTION}:" | grep -o "${APP_ID}/[A-Za-z0-9_.]*" | head -1)"
  [[ -n "$SEAM_COMPONENT" ]] || fail "no receiver for ${SEAM_ACTION} in ${APP_ID} (not a debug build?)"

  adb shell input keyevent KEYCODE_HOME; sleep 4
  PID0="$(adb shell pidof "$APP_ID" | tr -d '\r')"
  [[ -n "$PID0" ]] || fail "no ${APP_ID} process before the case"
  MARK=$(( $(wc -l <"$LOGCAT") + 1 ))
  log "launcher in front, pid ${PID0}; stalling the first-unlock window read ${STALL_MS}ms"
  adb shell am broadcast -a "$SEAM_ACTION" -n "$SEAM_COMPONENT" --el stall_ms "$STALL_MS" \
    >"${OUT}/seam-broadcast.txt" 2>&1
  for ((i = 0; i < 60; i++)); do
    tail -n +"$MARK" "$LOGCAT" | grep -q 'WindowReadStallSeam.*result ' && break
    [[ -z "$(adb shell pidof "$APP_ID" | tr -d '\r')" ]] && break
    sleep 1
  done
  sleep 4 # the re-evaluation finishes after the stalled read returns
  tail -n +"$MARK" "$LOGCAT" >"${OUT}/case-logcat.txt"
  PID1="$(adb shell pidof "$APP_ID" | tr -d '\r')"

  result="$(grep -m1 'WindowReadStallSeam.*result ' "${OUT}/case-logcat.txt" | sed 's/.*result //')"
  field() { sed -n "s/.*\b$1=\([^ ]*\).*/\1/p" <<<"$result"; }
  stall_thread="$(field stall_thread)"; main_ms="$(field main_ms)"; fg_ms="$(field foreground_ms)"
  started="$(field start)"
  stall_begin="$(grep -m1 'WindowReadStallSeam.*stall begin' "${OUT}/case-logcat.txt")"
  reeval="$(grep -m1 -E 'first-unlock stamp moved, re-evaluating package=|window read superseded by a window event' "${OUT}/case-logcat.txt")"

  reasons=()
  fatal="$(grep -A2 'FATAL EXCEPTION' "${OUT}/case-logcat.txt" | grep -m1 -F "Process: ${APP_ID}")"
  fgs="$(grep -m1 -E 'ForegroundServiceDidNotStartInTimeException|did not then call Service\.startForeground' "${OUT}/case-logcat.txt")"
  anr="$(grep -m1 -E "ANR in ${APP_ID}|Application Not Responding: ${APP_ID}" "${OUT}/case-logcat.txt")"
  if [[ -z "$result" ]]; then
    reasons+=("the seam never reported a result (process gone? see case-logcat.txt)")
  elif [[ "$result" != fired* ]]; then
    reasons+=("vacuous: the seam did not fire: ${result:0:200}")
  else
    [[ -n "$stall_begin" ]] || reasons+=("vacuous: no 'stall begin' line, the read was never stalled")
    [[ "$started" == true ]] || reasons+=("vacuous: NudgeMonitorService.start returned ${started:-nothing}")
    if [[ -z "$main_ms" || "$main_ms" -lt 0 || "$main_ms" -gt "$STALL_BUDGET_MS" ]]; then
      reasons+=("the main looper was blocked by the stalled window read: a runnable posted at the start ran +${main_ms}ms later (budget ${STALL_BUDGET_MS}ms, stall ${STALL_MS}ms on thread ${stall_thread})")
    fi
    if [[ -z "$fg_ms" || "$fg_ms" -lt 0 || "$fg_ms" -gt "$STALL_BUDGET_MS" ]]; then
      reasons+=("NudgeMonitorService reached startForeground +${fg_ms}ms after its start (budget ${STALL_BUDGET_MS}ms): onStartCommand was queued behind the stalled read on thread ${stall_thread}")
    fi
    [[ -n "$reeval" ]] || reasons+=("the first-unlock re-evaluation never completed after the stalled read (no re-evaluating/superseded line)")
  fi
  [[ -n "$fgs" ]] && reasons+=("startForeground deadline missed: ${fgs:0:220}")
  [[ -n "$fatal" && -z "$fgs" ]] && reasons+=("FATAL EXCEPTION in ${APP_ID}")
  [[ -n "$anr" ]] && reasons+=("ANR for ${APP_ID}: ${anr:0:200}")
  [[ "$PID1" == "$PID0" ]] || reasons+=("process changed: pid ${PID0} before, '${PID1}' after (it died)")

  {
    echo "STALL_MS=${STALL_MS}"
    echo "STALL_THREAD=${stall_thread}"
    echo "MAIN_MS=${main_ms}"
    echo "FOREGROUND_MS=${fg_ms}"
    echo "REEVAL_LINE=$(cut -c1-160 <<<"$reeval")"
  } >"${OUT}/timings.env"
  cat "${OUT}/timings.env"
  if (( ${#reasons[@]} > 0 )); then
    cp "${OUT}/timings.env" "${OUT}/timings-fail.env"
    fail "$(IFS=';'; echo "${reasons[*]}")"
  fi
  TOTAL_S=$(( $(date +%s) - T_START ))
  {
    echo "RESULT=pass"
    echo "CASE=${CASE}"
    echo "API=${SDK}"
    echo "BOOT_S=${BOOT_S}"
    echo "SMOKE_S=${TOTAL_S}"
    cat "${OUT}/timings.env"
  } >"${OUT}/result.env"
  log "PASS window-read-stall (API ${SDK}): $(paste -sd ' ' "${OUT}/timings.env")"
  exit 0
fi

# ── 6b. redirect-lookup: the targeted case for the block-screen ANR (SMOKE_CASE=redirect-lookup) ──
# Replaces step 6 for this case. Everything but the installed-apps listing is the production path:
# the engine decides, the service launches BlockOverlayActivity, render() asks
# RedirectAppRepository.current(), which lists every installed app because a rule's group checks a
# category. The seam only makes that listing slow (and logs when the screen is drawn).
#
# Oracle: logcat, one clock. The block decision line, the seam's "launcherApps start/end", the
# overlay's "first-draw" (app-side: the platform marks an activity resumed when it SCHEDULES the
# resume, so `dumpsys activity` cannot tell a screen stuck in onCreate from a drawn one), and this
# script's own markers (`log -t RedirectLookupCase`) for what the UI dump showed and when.
cat >"${OUT}/judge.py" <<'PYEOF'
"""Judge the redirect-lookup case from logcat. Prints KEY=VALUE lines; FAIL_n lines are failures."""
import re, sys
from datetime import datetime
path, want, app_id, budget, label = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), sys.argv[5]
TS = re.compile(r"^(\d\d-\d\d \d\d:\d\d:\d\d\.\d{3})")
lines = []
for raw in open(path, encoding="utf-8", errors="replace"):
    m = TS.match(raw)
    if m:
        t = datetime.strptime("2000-" + m.group(1), "%Y-%m-%d %H:%M:%S.%f")
        lines.append((t, raw.rstrip("\n")))
def first(*needles, after=None):
    for t, l in lines:
        if all(n in l for n in needles) and (after is None or t >= after):
            return t
    return None
def ms(a, b):
    return None if a is None or b is None else int((a - b).total_seconds() * 1000)
decision = first(want)
start = first("RedirectLookupSeam", "launcherApps start", after=decision) if decision else None
end = first("RedirectLookupSeam", "launcherApps end", after=start) if start else None
draw = first("RedirectLookupSeam", "overlay first-draw", after=decision) if decision else None
empty = first("RedirectLookupCase", "empty-seen", after=decision) if decision else None
filled = first("RedirectLookupCase", "filled-seen", after=decision) if decision else None
anr = [l for _, l in lines if re.search(r"ANR in " + re.escape(app_id) + r"|Application Not Responding: " + re.escape(app_id), l)
       or ("Input dispatching timed out" in l and (app_id in l or "BlockOverlayActivity" in l))]
out = {
    "DRAW_MS": ms(draw, decision), "SEAM_START_MS": ms(start, decision), "SEAM_END_MS": ms(end, decision),
    "EMPTY_SEEN_MS": ms(empty, decision), "FILLED_SEEN_MS": ms(filled, decision), "ANR_LINES": len(anr),
}
for k, v in out.items():
    print(f"{k}={'' if v is None else v}")
fails = []
if decision is None:
    fails.append(f"no block decision line '{want}'")
elif start is None:
    fails.append("the slow installed-apps listing never ran after the block decision: the case did not reach the lookup (warm cache or a changed path), so it proves nothing")
elif draw is None:
    fails.append(f"the block screen was never drawn (seam listing {'finished at +%dms' % out['SEAM_END_MS'] if end else 'still running'})")
else:
    if end is not None and draw >= end:
        fails.append(f"first frame waited for the redirect lookup: drawn +{out['DRAW_MS']}ms after the block decision, "
                     f"{ms(draw, end)}ms after the slow listing finished (budget {budget}ms)")
    elif out["DRAW_MS"] > budget:
        fails.append(f"first frame late: +{out['DRAW_MS']}ms after the block decision (budget {budget}ms), before the listing finished")
if anr:
    fails.append(f"ANR for {app_id} in logcat: {anr[0].strip()[:200]}")
if decision is not None and start is not None and draw is not None and not fails:
    if empty is None:
        fails.append("the empty bubble ('Pick a better app to go to instead') was never seen before the lookup finished")
    elif end is not None and empty > end:
        fails.append("the empty bubble was only seen after the listing finished, so the late fill-in was not observed")
    if filled is None:
        fails.append(f"the bubble never filled in with 'Go to {label} instead'")
    elif end is None or filled < end:
        fails.append("the bubble showed the redirect app before the slow listing finished: the lookup did not go through the seam")
for i, f in enumerate(fails):
    print(f"FAIL_{i}={f}")
PYEOF

if [[ "$CASE" == redirect-lookup ]]; then
  REDIRECT=""
  for cand in com.google.android.deskclock com.android.deskclock com.google.android.contacts com.android.contacts \
              com.google.android.calculator com.android.calculator2 com.android.chrome; do
    [[ "$cand" == "$TARGET" ]] && continue
    if adb shell pm list packages "$cand" | tr -d '\r' | grep -qx "package:${cand}" &&
       adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$cand" |
         tr -d '\r' | grep -q '/'; then
      REDIRECT="$cand"; break
    fi
  done
  [[ -n "$REDIRECT" ]] || fail "no launchable app to use as the redirect app; see installed-packages.txt"

  SEAM_ACTION="dev.astraedus.nudge.debug.SLOW_REDIRECT_LOOKUP"
  # The receiver component as the installed package registers it (no retyped class name).
  SEAM_COMPONENT="$(adb shell dumpsys package "$APP_ID" | tr -d '\r' |
    grep -A3 "${SEAM_ACTION}:" | grep -o "${APP_ID}/[A-Za-z0-9_.]*" | head -1)"
  [[ -n "$SEAM_COMPONENT" ]] || fail "no receiver for ${SEAM_ACTION} in ${APP_ID} (not a debug build?)"

  adb shell input keyevent KEYCODE_HOME; sleep 2
  kill "$LOGCAT_PID" 2>/dev/null || true
  wait "$LOGCAT_PID" 2>/dev/null || true
  adb logcat -c
  adb logcat -v time >"$LOGCAT" 2>&1 &
  LOGCAT_PID=$!

  ARM="$(adb shell am broadcast -a "$SEAM_ACTION" -n "$SEAM_COMPONENT" \
    --el delay_ms "$SEAM_DELAY_MS" --es redirect_package "$REDIRECT" | tr -d '\r')"
  printf '%s\n' "$ARM" >"${OUT}/seam-arm.txt"
  grep -q "armed delayMs=${SEAM_DELAY_MS} source=SlowInstalledAppsSource redirect=${REDIRECT} " <<<"$ARM" ||
    fail "seam did not arm: ${ARM}"
  LABEL="$(sed -n 's/.* label=\(.*\)"$/\1/p' <<<"$ARM" | tail -1)"
  [[ -n "$LABEL" && "$LABEL" != null ]] || fail "seam armed but returned no label for ${REDIRECT}: ${ARM}"
  log "seam armed: listing +${SEAM_DELAY_MS}ms, redirect app ${REDIRECT} ('${LABEL}')"

  adb shell monkey -p "$TARGET" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  want="block package=${TARGET} reason=unconditional_hard_block"
  decided=0
  for ((i = 0; i < 30; i++)); do grep -qF "$want" "$LOGCAT" && { decided=1; break; }; sleep 1; done
  (( decided == 1 )) || { grep -F "evaluate package=${TARGET}" "$LOGCAT" | tail -3; fail "no '${want}' in logcat"; }
  log "BlockEngine decided: ${want}"

  # One harmless key while the screen comes up: a main thread parked in render() leaves it
  # undelivered, which is how a slow block screen becomes the "isn't responding" ANR on a phone.
  # Shift does nothing on the block screen.
  sleep 1
  adb shell input keyevent KEYCODE_SHIFT_LEFT >/dev/null 2>&1
  adb shell log -t RedirectLookupCase probe-key-sent >/dev/null 2>&1

  EMPTY_DESC="Pick a better app to go to instead"
  FILLED_DESC="Go to ${LABEL} instead"
  empty_seen=0; filled_seen=0
  deadline=$(( $(date +%s) + SEAM_DELAY_MS / 1000 + 30 ))
  while (( $(date +%s) < deadline )); do
    snapshot
    if (( empty_seen == 0 )) && has_text "$EMPTY_DESC"; then
      empty_seen=1; adb shell log -t RedirectLookupCase empty-seen >/dev/null 2>&1
      evidence "first-frame"
    fi
    if has_text "$FILLED_DESC"; then
      filled_seen=1; adb shell log -t RedirectLookupCase filled-seen >/dev/null 2>&1
      break
    fi
    sleep 1
  done
  evidence "blocked"
  sleep 2 # let the capture flush the last markers
  python3 "${OUT}/judge.py" "$LOGCAT" "$want" "$APP_ID" "$FIRST_FRAME_BUDGET_MS" "$LABEL" >"${OUT}/judge.env"
  cat "${OUT}/judge.env"
  grep -v '^FAIL_' "${OUT}/judge.env" >"${OUT}/timings.env"
  if grep -q '^FAIL_' "${OUT}/judge.env"; then
    reasons="$(sed -n 's/^FAIL_[0-9]*=//p' "${OUT}/judge.env" | paste -sd ';' -)"
    cp "${OUT}/timings.env" "${OUT}/timings-fail.env"
    fail "$reasons"
  fi
  TOTAL_S=$(( $(date +%s) - T_START ))
  {
    echo "RESULT=pass"
    echo "CASE=${CASE}"
    echo "API=${SDK}"
    echo "TARGET=${TARGET}"
    echo "REDIRECT=${REDIRECT}"
    echo "BOOT_S=${BOOT_S}"
    echo "SMOKE_S=${TOTAL_S}"
    cat "${OUT}/timings.env"
  } >"${OUT}/result.env"
  log "PASS redirect-lookup (API ${SDK}): $(paste -sd ' ' "${OUT}/timings.env")"
  exit 0
fi

# ── 6d. rotation-countdown: #231, turning the phone restarted the block screen's countdown ──
# Replaces step 6 for this case. Production path end to end: the engine decides DELAY, the service
# launches BlockOverlayActivity, the countdown runs. The oracle is the SCREEN, not a log line: the
# number in the ring, read from a uiautomator dump (the only all-digits text on the delay screen), so
# no seam or log line had to be added to the app. The turn is the platform's own user rotation
# (accelerometer off + user_rotation), and the dump's root `rotation` attribute plus the root node's
# bounds prove it happened, so a turn the image ignored cannot pass as "the count survived".
if [[ "$CASE" == rotation-countdown ]]; then
  cat >"${OUT}/countdown.py" <<'PYEOF'
"""Print "<rotation> <root-w> <root-h> <count>" from a uiautomator dump; count is '-' if none shown.

The count is the delay screen's ring number: the one node whose text is all digits. More than one
such node would make the read ambiguous, so that prints '-' as well (the case then fails, loudly).
Every field is printed as '-' when absent so the shell's `read` never shifts a later field left."""
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
rot = re.search(r'<hierarchy[^>]*\brotation="(\d)"', xml)
root = re.search(r'<node[^>]*\bbounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
w = h = "-"
if root:
    x1, y1, x2, y2 = (int(g) for g in root.groups())
    w, h = x2 - x1, y2 - y1
nums = re.findall(r'\btext="(\d+)"', xml)
print(rot.group(1) if rot else "-", w, h, nums[0] if len(nums) == 1 else "-")
PYEOF
  # One read: "<before> <after> <rotation> <w> <h> <count>" from a fresh dump of whatever is on
  # screen, bracketed by the epoch second before the dump began and after it was parsed. The count
  # was captured somewhere inside that bracket; a dump can take 1-3 s on these images, so the judge
  # below works with the bracket instead of pretending the read had one instant.
  read_screen() {
    local b; b=$(date +%s)
    snapshot
    echo "$b $(date +%s) $(python3 "${OUT}/countdown.py" "$UI")"
  }
  is_num() { [[ "$1" =~ ^[0-9]+$ ]]; }
  fg_activity() {
    adb shell dumpsys activity activities | tr -d '\r' |
      sed -n 's/.*ResumedActivity.* u0 \([^ ]*\)\/\([^ }]*\).*/\1\/\2/p' | head -1
  }
  turn() { # 0 = natural, 1 = landscape
    adb shell settings put system accelerometer_rotation 0
    adb shell settings put system user_rotation "$1"
  }
  turn 0; sleep 1

  adb shell input keyevent KEYCODE_HOME; sleep 2
  kill "$LOGCAT_PID" 2>/dev/null || true
  wait "$LOGCAT_PID" 2>/dev/null || true
  adb logcat -c
  adb logcat -v time >"$LOGCAT" 2>&1 &
  LOGCAT_PID=$!
  adb shell monkey -p "$TARGET" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  want="block package=${TARGET} reason=delay_rule"
  decided=0
  for ((i = 0; i < 30; i++)); do grep -qF "$want" "$LOGCAT" && { decided=1; break; }; sleep 1; done
  (( decided == 1 )) || { grep -F "evaluate package=${TARGET}" "$LOGCAT" | tail -3; fail "no '${want}' in logcat"; }
  log "BlockEngine decided: ${want}"

  # The first read is taken once the count is at least RESTART_GAP_S below the full delay. That gap
  # is what separates the two outcomes: a rebuilt screen starts again from the full delay, so after
  # a turn it reads about RESTART_GAP_S HIGHER than the clock predicts, while one that kept its count
  # reads what the clock predicts give or take a dump. The first version of this case waited for only
  # 4 s off the delay and judged "never went up": on API 26/31 the post-turn dump landed ~5 s after
  # the rebuild, the restarted count had already ticked back down to the pre-turn reading, and main's
  # code PASSED while logging two rebuilds (run 49282974102). Hence the clock-based judge below.
  RESTART_GAP_S=10
  R0="-"; ROT0="-"; W0="-"; H0="-"
  for ((i = 0; i < 30; i++)); do
    read -r B0 A0 ROT0 W0 H0 R0 < <(read_screen)
    is_num "$R0" && (( R0 <= ROTATION_DELAY_S - RESTART_GAP_S )) && break
    sleep 1
  done
  evidence "before-turn"
  is_num "$R0" || fail "vacuous: no countdown number on screen (fg $(fg_activity)); see before-turn.png"
  (( R0 <= ROTATION_DELAY_S - RESTART_GAP_S )) || fail "vacuous: the countdown never moved off ${R0} of ${ROTATION_DELAY_S}s"
  log "before turn: rotation=${ROT0} ${W0}x${H0} count=${R0} (read ${B0}..${A0})"

  turn 1; sleep 2
  read -r B1 A1 ROT1 W1 H1 R1 < <(read_screen)
  FG1="$(fg_activity)"
  evidence "after-turn-1"
  log "after turn 1: rotation=${ROT1} ${W1}x${H1} count=${R1} fg=${FG1} (read ${B1}..${A1})"

  turn 0; sleep 2
  read -r B2 A2 ROT2 W2 H2 R2 < <(read_screen)
  T_R2=$A2 # the completion clock starts at the read, so dump/evidence time is not counted as waiting
  FG2="$(fg_activity)"
  evidence "after-turn-2"
  log "after turn 2: rotation=${ROT2} ${W2}x${H2} count=${R2} fg=${FG2}"

  reasons=()
  # Vacuity: both turns really reached the window (rotation attribute AND a changed root size).
  if [[ "$ROT1" == "$ROT0" || "$W1" == "-" || "$W1" == "$W0" ]]; then
    reasons+=("vacuous: the first turn did not happen (rotation ${ROT0}->${ROT1}, root ${W0}x${H0}->${W1}x${H1})")
  fi
  if [[ "$ROT2" != "$ROT0" || "$W2" != "$W0" ]]; then
    reasons+=("vacuous: the turn back did not happen (rotation ${ROT1}->${ROT2}, root ${W1}x${H1}->${W2}x${H2})")
  fi
  # The bypass direction first: a turn must never take the block screen away.
  [[ "$FG1" == *BlockOverlayActivity ]] || reasons+=("the block screen was not in front after the turn (fg '${FG1}')")
  [[ "$FG2" == *BlockOverlayActivity ]] || reasons+=("the block screen was not in front after the turn back (fg '${FG2}')")
  # #231 itself, judged against the clock. Between two reads at most (after_n - before_m) and at
  # least (before_n - after_m) seconds passed, so a count that carried on lies in
  # [prev - max - SLACK, prev - min + SLACK]. Above that window = the count went back up (a restart,
  # #231); below it = the wait was cut short (the bypass direction, never acceptable either).
  # SLACK 2: one tick of staleness on each side of a dump.
  SLACK=2
  judge_step() { # label prev Bprev Aprev cur Bcur Acur
    local label=$1 prev=$2 bp=$3 ap=$4 cur=$5 bc=$6 ac=$7
    local lo=$(( prev - (ac - bp) - SLACK )) hi=$(( prev - (bc - ap) + SLACK ))
    if ! is_num "$cur"; then
      reasons+=("no countdown on screen after the ${label}")
    elif (( cur > hi )); then
      reasons+=("the countdown restarted on the ${label}: ${prev} before, ${cur} after, expected at most ${hi} by the clock (full delay ${ROTATION_DELAY_S}s)")
    elif (( cur < lo )); then
      reasons+=("the countdown jumped ahead on the ${label}: ${prev} before, ${cur} after, expected at least ${lo} by the clock")
    fi
  }
  judge_step "turn" "$R0" "$B0" "$A0" "$R1" "$B1" "$A1"
  is_num "$R1" && judge_step "turn back" "$R1" "$B1" "$A1" "$R2" "$B2" "$A2"
  # The mechanism, from the app's own line (BlockOverlayActivity.onCreate logs it for a recreation):
  # a turn must not rebuild the block screen at all.
  RECREATED="$(grep -c 'block overlay recreated' "$LOGCAT")"
  (( RECREATED == 0 )) || reasons+=("the block screen was rebuilt ${RECREATED}x by the turns ('block overlay recreated' in logcat)")

  # Completion: once the count runs out the app opens, and not before. Polled through dumpsys only
  # (a uiautomator dump every second would load the emulator under the clock it is judging).
  OPENED_AFTER_S=""
  if (( ${#reasons[@]} == 0 )); then
    for ((i = 0; i < R2 + 25; i++)); do
      fg="$(fg_activity)"
      if [[ "$fg" == "${TARGET}/"* ]]; then OPENED_AFTER_S=$(( $(date +%s) - T_R2 )); break; fi
      sleep 1
    done
    evidence "after-countdown"
    if [[ -z "$OPENED_AFTER_S" ]]; then
      reasons+=("the app never opened after the countdown (last count ${R2}, fg '$(fg_activity)')")
    # 3 s of slack: the count on screen can be up to a tick stale when dumped, plus dumpsys polling.
    elif (( OPENED_AFTER_S + 3 < R2 )); then
      reasons+=("the app opened early: ${OPENED_AFTER_S}s after the screen still showed ${R2}")
    fi
  fi

  {
    echo "DELAY_S=${ROTATION_DELAY_S}"
    echo "COUNT_BEFORE=${R0}"
    echo "COUNT_AFTER_TURN=${R1}"
    echo "COUNT_AFTER_TURN_BACK=${R2}"
    echo "ROTATION=${ROT0}>${ROT1}>${ROT2}"
    echo "ROOT=${W0}x${H0}>${W1}x${H1}>${W2}x${H2}"
    echo "RECREATED_LINES=${RECREATED}"
    echo "OPENED_AFTER_S=${OPENED_AFTER_S}"
  } >"${OUT}/timings.env"
  cat "${OUT}/timings.env"
  if (( ${#reasons[@]} > 0 )); then
    cp "${OUT}/timings.env" "${OUT}/timings-fail.env"
    fail "$(IFS=';'; echo "${reasons[*]}")"
  fi
  TOTAL_S=$(( $(date +%s) - T_START ))
  {
    echo "RESULT=pass"
    echo "CASE=${CASE}"
    echo "API=${SDK}"
    echo "TARGET=${TARGET}"
    echo "BOOT_S=${BOOT_S}"
    echo "SMOKE_S=${TOTAL_S}"
    cat "${OUT}/timings.env"
  } >"${OUT}/result.env"
  log "PASS rotation-countdown (API ${SDK}): $(paste -sd ' ' "${OUT}/timings.env")"
  exit 0
fi

# ── 6. launch the blocked app; assert decision + foreground ───────────────────
adb shell input keyevent KEYCODE_HOME; sleep 2
# Restart the capture instead of clearing under it: on API 26 `logcat -c` ends a running
# `logcat` stream, so the old writer died and the file stayed empty (the block was happening,
# the assertion just could not see it). A fresh stream after the clear works on every level.
kill "$LOGCAT_PID" 2>/dev/null || true
wait "$LOGCAT_PID" 2>/dev/null || true
adb logcat -c
adb logcat -v time >"$LOGCAT" 2>&1 &
LOGCAT_PID=$!
adb shell monkey -p "$TARGET" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1

want="block package=${TARGET} reason=unconditional_hard_block"
decided=0
for ((i = 0; i < 30; i++)); do grep -qF "$want" "$LOGCAT" && { decided=1; break; }; sleep 1; done
(( decided == 1 )) || { grep -F "evaluate package=${TARGET}" "$LOGCAT" | tail -3; fail "no '${want}' in logcat"; }
log "BlockEngine decided: ${want}"

fg=""
for ((i = 0; i < 15; i++)); do
  fg="$(adb shell dumpsys activity activities | tr -d '\r' |
    sed -n 's/.*ResumedActivity.* u0 \([^ ]*\)\/\([^ }]*\).*/\2/p' | head -1)"
  [[ "$fg" == *BlockOverlayActivity ]] && break
  sleep 1
done
[[ "$fg" == *BlockOverlayActivity ]] || fail "foreground activity is '${fg}', not BlockOverlayActivity"
evidence "blocked"
log "foreground: ${fg}"

TOTAL_S=$(( $(date +%s) - T_START ))
{
  echo "RESULT=pass"
  echo "API=${SDK}"
  echo "TARGET=${TARGET}"
  echo "BOOT_S=${BOOT_S}"
  echo "SMOKE_S=${TOTAL_S}"
} >"${OUT}/result.env"
log "PASS (API ${SDK}, target ${TARGET}, smoke ${TOTAL_S}s)"

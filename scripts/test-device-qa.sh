#!/usr/bin/env bash
#
# test-device-qa.sh, device-free tests for the logic of the release-gate harness itself.
#
# `scripts/device-qa.sh` is the L6 gate, and until now nothing tested the gate. Three defects in it
# made the v1.22.0 gate run unclean on 2026-10-15 even though the product passed:
#   (a) set_daily_limit_minutes tapped a "Custom" chip that a custom limit REPLACES with its own
#       value ("1m"), so `daily-limit-midsession` run alone after `setup` died at the Custom step;
#   (b) nudge_notif_records read the FIRST Nudge notification record instead of id=1, so a
#       lingering usage reminder (id 4, listed first) made `notif-idle` read a timestamp that
#       never moves;
#   (c) `all` runs ~30 minutes, more than a bounded call can hold, so there are now group1-6
#       chunks: they must cover `all` exactly, and a chunked series must keep crash-check's
#       whole-series meaning.
# Later: home-reopen turns YouTube's picture-in-picture off for its own duration (its PiP
# explainer stood in front of the launcher), so the save/restore of that appop is tested too.
# The schedule-boundary cases (#169, #170) seed a rule at minutes computed from the device clock, so
# the arithmetic, the fixture they write and the seeding order are tested here too; the waits
# themselves need the real clock and the real device.
#
# Everything here runs against a shimmed `adb` and a stateful fake of the config screen, with no
# device and no lock, exactly as test-cert-guard.sh does for the install path. device-qa.sh is
# SOURCED (it only runs main when executed), so the real functions are what run.
#
# Run: scripts/test-device-qa.sh
#      QA_SCRIPT=/path/to/older/device-qa.sh scripts/test-device-qa.sh   # prove a check fails before a fix
#
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
QA="${QA_SCRIPT:-$ROOT/scripts/device-qa.sh}"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

pass=0
fail=0
ok()  { echo "  ok   - $1"; pass=$((pass + 1)); }
bad() { echo "  FAIL - $1" >&2; fail=$((fail + 1)); }
check() { # <name> <command...>, passes when the command succeeds
  local name="$1"; shift
  if "$@"; then ok "$name"; else bad "$name"; fi
}

SHIMS="$TMP/shims"; mkdir -p "$SHIMS"
cat >"$SHIMS/adb" <<'EOF'
#!/usr/bin/env bash
# `adb -s <serial> shell dumpsys notification --noredact` prints the fixture; nothing else is answered.
[[ "${1:-}" == "-s" ]] && shift 2
[[ "$*" == "shell dumpsys notification --noredact" ]] && cat "$NOTIF_FIXTURE"
exit 0
EOF
chmod +x "$SHIMS/adb"

# run_qa <out-file> [ENV=val ...] -- <bash snippet>: source device-qa.sh in a subshell with a
# throwaway HOME (its WORK dir lands under $HOME/.cache), then run the snippet.
run_qa() {
  local out="$1"; shift
  local envs=()
  while [[ "$1" != "--" ]]; do envs+=("$1"); shift; done; shift
  env -i PATH="$SHIMS:/usr/bin:/bin" HOME="$TMP/home" "${envs[@]}" \
    bash -c ". '$QA'; $1" >"$out" 2>&1
}
OUT="$TMP/out.txt"

# ─── 1. (b) nudge_notif_records: the id=1 record, not the first Nudge record ────
echo "nudge_notif_records:"

# One `dumpsys notification` record, shaped like the real dump (header, then a timestamp line some
# way below it). <pkg> <id> <mUpdateTimeMs, or - for a record with no timestamp line> [tag]
rec() {
  local pkg="$1" id="$2" ts="$3" tag="${4:-null}"
  printf '    NotificationRecord(0x%08x: pkg=%s user=UserHandle{0} id=%s tag=%s importance=3 key=0|%s|%s|%s|10678: Notification(channel=c vis=PRIVATE))\n' \
    "$RANDOM" "$pkg" "$id" "$tag" "$pkg" "$id" "$tag"
  printf '      uid=10678 userId=0\n      opPkg=%s\n      flags=0x10\n      notification=\n            number=0\n' "$pkg"
  [[ "$ts" == - ]] || printf '      mCreationTimeMs=%s\n      mUpdateTimeMs=%s\n      mInterruptionTimeMs=0\n' "$ts" "$ts"
}
N=dev.astraedus.nudge
notif() { # <fixture file> -> "<count> <ts>"
  run_qa "$OUT" NOTIF_FIXTURE="$1" -- "nudge_notif_records" && tr -d '\n' <"$OUT"
}
fixture() { # <name> <rec invocations as a shell snippet>
  { echo "Current Notification Manager state:"; echo "  Notification List:"; eval "$2"; } >"$TMP/$1"
}
fixture reminder_first "rec org.telegram.messenger 77 111; rec $N 4 400; rec $N 1 100"
fixture ongoing_first  "rec $N 1 100; rec $N 4 400; rec org.telegram.messenger 77 111"
fixture ongoing_only   "rec org.telegram.messenger 77 111; rec $N 1 100"
fixture reminder_only  "rec $N 4 400"
fixture no_stamp       "rec $N 1 -; rec org.telegram.messenger 77 111"
fixture decoy          "rec android 1 999 $N/com.astraedus.nudge.service.NudgeAccessibilityService; rec $N 1 100"
fixture id_prefix      "rec $N 10 500; rec $N 11 600; rec $N 1 100"
fixture id_prefix_only "rec $N 10 500; rec $N 11 600"

check "usage reminder (id 4) listed BEFORE id=1: reads id=1's timestamp (2 records)" \
  test "$(notif "$TMP/reminder_first")" = "2 100"
check "id=1 listed first: same answer"            test "$(notif "$TMP/ongoing_first")" = "2 100"
check "only the ongoing notification: 1 record"   test "$(notif "$TMP/ongoing_only")" = "1 100"
check "only the reminder: no id=1 -> timestamp 0 (the case then fails loudly)" \
  test "$(notif "$TMP/reminder_only")" = "1 0"
check "id=1 record with no timestamp line does not borrow the next record's" \
  test "$(notif "$TMP/no_stamp")" = "1 0"
check "pkg=android record that only NAMES Nudge in its tag is neither counted nor selected" \
  test "$(notif "$TMP/decoy")" = "1 100"
check "id=10 / id=11 are not id=1" test "$(notif "$TMP/id_prefix")" = "3 100"
check "only id=10 / id=11 present -> timestamp 0" test "$(notif "$TMP/id_prefix_only")" = "2 0"

# ─── 2. (a) set_daily_limit_minutes, from every state of the fifth chip ────────
echo "set_daily_limit_minutes (stateful fake of the Calculator config screen):"
# Models UnifiedAppConfigScreen: the fifth chip reads "Custom" only while the limit is one of the
# four presets (15, 30, 60, 120); with a custom limit it reads that value instead. A preset chip
# sets the limit (a draft until Save); the Custom dialog is pre-filled with the current value.
cat >"$TMP/fake-ui.sh" <<'EOF'
FAKE_DIALOG=0; FAKE_FIELD=""; FAKE_SAVED=""
fifth_chip() { case "$FAKE_LIMIT" in 15|30|60|120) echo "Custom" ;; *) echo "${FAKE_LIMIT}m" ;; esac; }
nudge_route_home() { :; }
scroll_to_text() { :; }
sleep() { :; }
ui_wait_text() { case "$1" in "Custom Daily Limit") (( FAKE_DIALOG )) ;; *) return 0 ;; esac; }
ui_tap_text() {
  case "$1" in
    2h)     FAKE_LIMIT=120 ;;
    Custom) [[ "$(fifth_chip)" == "Custom" ]] || { echo "cannot tap 'Custom': the chip reads '$(fifth_chip)'" >&2; return 1; }
            FAKE_DIALOG=1; FAKE_FIELD="$FAKE_LIMIT" ;;
    Set)    (( FAKE_DIALOG )) || return 1; FAKE_LIMIT="$FAKE_FIELD"; FAKE_DIALOG=0 ;;
    Save)   FAKE_SAVED="$FAKE_LIMIT" ;;
    *)      : ;;   # Manage Apps, Search apps..., Calculator, Value (minutes)
  esac
}
ash() {
  case "$*" in
    "input keyevent KEYCODE_DEL") FAKE_FIELD="${FAKE_FIELD%?}" ;;
    "input text "*)               FAKE_FIELD="${FAKE_FIELD}${*:3}" ;;
  esac
}
EOF
limit_from() { # <current minutes> <wanted minutes> -> "rc=<rc> saved=<minutes>"
  run_qa "$OUT" FAKE_LIMIT="$1" -- ". '$TMP/fake-ui.sh'; set_daily_limit_minutes $2; echo \"rc=\$? saved=\$FAKE_SAVED\"" || true
  tail -1 "$OUT"
}
check "custom limit already set (7m: the chip says '7m'): sets and saves 5"    test "$(limit_from 7 5)"   = "rc=0 saved=5"
check "the fixture's own 1m limit (custom): sets and saves 3"                  test "$(limit_from 1 3)"   = "rc=0 saved=3"
check "a '1h 30m' custom limit: sets and saves 5"                              test "$(limit_from 90 5)"  = "rc=0 saved=5"
check "480m (the maximum): sets and saves 1 (restore_daily_limit's value)"     test "$(limit_from 480 1)" = "rc=0 saved=1"
check "a preset limit (2h: the chip says 'Custom'): sets and saves 5"          test "$(limit_from 120 5)" = "rc=0 saved=5"
check "the 15m preset: sets and saves 1"                                       test "$(limit_from 15 1)"  = "rc=0 saved=1"

# ─── 3. (c) the chunks cover `all`, exactly and in order ──────────────────────
echo "group1 / group2 / group3 / group4 / group5 / group6:"
cases_of() { run_qa "$OUT" -- "target_cases $1" && tr '\n' ' ' <"$OUT"; }
all_cases="$(run_qa "$OUT" -- 'printf "%s " "${ALL_CASES[@]}"' && cat "$OUT")"
check "group1 is the setup chunk, then group-two-windows (#187, the chunk with room)" \
  test "$(cases_of group1)" = "setup delay-block home-reopen walkaway-count group-two-windows "
check "group2 is the daily-limit chunk" test "$(cases_of group2)" = "daily-limit-refresh daily-limit-midsession "
check "group3 is the mid-session clock chunk, then bounce-non-apps (#181)" \
  test "$(cases_of group3)" = "group-limit-midsession bounce-non-apps "
check "group4 is the schedule-boundary chunk" test "$(cases_of group4)" = "schedule-start-open-app schedule-end-overlay "
check "group5 is the idle / crash chunk (refusal-alert last: it needs the cert switch)" \
  test "$(cases_of group5)" = "notif-idle crash-check refusal-alert "
check "group6 is the Nuke chunk: profiles, the 1.31.1 row-tap and keyboard cases, then timer LAST (it may leave Nuke locked on)" \
  test "$(cases_of group6)" = "nuke-profiles nuke-row-tap challenge-ime nuke-timer "
check "all is every case, in the run order" test "$(cases_of all)" = "$all_cases"
check "group1 + group2 + group3 + group4 + group5 + group6 == ALL_CASES, in order" \
  test "$(cases_of group1)$(cases_of group2)$(cases_of group3)$(cases_of group4)$(cases_of group5)$(cases_of group6)" = "$all_cases"
rc=0; run_qa "$OUT" -- 'target_cases delay-block' || rc=$?
check "a single case is not a multi-case target (nonzero, prints nothing)" bash -c "[[ $rc != 0 && ! -s '$OUT' ]]"
check "check_groups passes on the real lists" run_qa "$OUT" -- "check_groups"
rc=0; run_qa "$OUT" -- 'GROUP2_CASES=(daily-limit-refresh); check_groups' || rc=$?
check "a case dropped from the groups: exits 2 and names ALL_CASES" bash -c "[[ $rc == 2 ]] && grep -q 'ALL_CASES' '$OUT'"
rc=0; run_qa "$OUT" -- 'GROUP5_CASES=(crash-check notif-idle refusal-alert); check_groups' || rc=$?
check "the order of the groups matters: exits 2" test "$rc" = 2
rc=0; run_qa "$OUT" -- 'GROUP4_CASES=(schedule-end-overlay schedule-start-open-app); check_groups' || rc=$?
check "the schedule cases swapped inside group4: exits 2" test "$rc" = 2
rc=0; run_qa "$OUT" -- 'GROUP5_CASES+=(brand-new-case); check_groups' || rc=$?
check "a case added to a group but not to ALL_CASES: exits 2" test "$rc" = 2
rc=0; run_qa "$OUT" -- 'GROUP4_CASES=(); check_groups' || rc=$?
check "group4 is part of the concatenation (emptying it): exits 2" test "$rc" = 2
rc=0; run_qa "$OUT" -- 'GROUP5_CASES=(); check_groups' || rc=$?
check "group5 is part of the concatenation (emptying it): exits 2" test "$rc" = 2
rc=0; run_qa "$OUT" -- 'GROUP6_CASES=(); check_groups' || rc=$?
check "group6 is part of the concatenation (emptying it): exits 2" test "$rc" = 2
rc=0; run_qa "$OUT" -- 'GROUP6_CASES=(nuke-timer nuke-profiles); check_groups' || rc=$?
check "the nuke cases swapped inside group6: exits 2" test "$rc" = 2
# A case named in ALL_CASES with no case_<name> function only fails when the chunk reaches it on the
# bench ("unknown case"), minutes into a gate run. Checked here for every case, so registering a
# case and writing it cannot drift apart.
run_qa "$OUT" -- 'for c in "${ALL_CASES[@]}"; do declare -F "case_${c//-/_}" >/dev/null || echo "MISSING $c"; done'
check "every case in ALL_CASES has a case_<name> function" bash -c "! grep -q MISSING '$OUT'"

# These three EXECUTE the real script, so they must stay on the paths main() answers before it
# takes the lock or touches adb (--help, list, an unknown target) — and their output is only ever
# read from files, never spliced into a shell string: help text is full of example commands, and a
# `bash -c "...$help..."` here once ran them (the lock refused it; without the lock it would have
# been a gate run on the bench).
check "list is unchanged: one case per line, in order" \
  test "$(bash "$QA" list | tr '\n' ' ')" = "$all_cases"
bash "$QA" --help >"$OUT" 2>&1
check "--help documents the chunks (group1-group6, NUKE_TIMER_WAIT and the APK=installed hand-off)" \
  bash -c "grep -q '^group1: setup delay-block home-reopen walkaway-count group-two-windows$' '$OUT' && grep -q group2 '$OUT' && grep -q '^group3: group-limit-midsession bounce-non-apps$' '$OUT' && grep -q '^group4: schedule-start-open-app' '$OUT' && grep -q '^group5: notif-idle' '$OUT' && grep -q '^group6: nuke-profiles nuke-row-tap challenge-ime nuke-timer$' '$OUT' && grep -q 'NUKE_TIMER_WAIT' '$OUT' && grep -q 'APK=installed' '$OUT'"
rc=0; bash "$QA" no-such-case >"$OUT" 2>&1 || rc=$?
check "an unknown target dies (exit 2) before the lock or the phone, and names the groups" \
  bash -c "[[ $rc == 2 ]] && grep -q 'group1' '$OUT'"

# ─── 4. (c) crash-check keeps its whole-series meaning across chunks ───────────
echo "crash baseline across chunks:"
CBF="$TMP/crash-baseline"
cb() { # <mode: start|continue|-> <crashes counted right now> -> "<CRASH_BASELINE>"; output + warnings in $OUT
  local mode="$1"; [[ "$mode" == "-" ]] && mode=""
  run_qa "$OUT" CRASH_BASELINE_FILE="$CBF" FAKE_CRASHES="$2" -- \
    "count_app_crashes() { printf '%s' \"\$FAKE_CRASHES\"; }; crash_baseline $mode; echo \"BASELINE=\$CRASH_BASELINE\"" || true
  sed -n 's/^BASELINE=//p' "$OUT"
}
rm -f "$CBF"
check "group1 (start) baselines at the current count" test "$(cb start 3)" = 3
check "  ...and records it" grep -Eq '^3 [0-9]+$' "$CBF"
check "group2/3 (continue) reuse the series-start count, not the current one" test "$(cb continue 5)" = 3
check "  ...and say so" grep -q 'carried over' "$OUT"
printf '3 1\n' >"$CBF"
check "a record older than 3h (a different series) is not used: fresh baseline" test "$(cb continue 5)" = 5
check "  ...and the run warns that crash-check covers one chunk" grep -q 'only cover THIS chunk' "$OUT"
rm -f "$CBF"
check "no record at all: fresh baseline" test "$(cb continue 5)" = 5
check "  ...and the same warning" grep -q 'only cover THIS chunk' "$OUT"
printf 'garbage\n' >"$CBF"
check "an unreadable record: fresh baseline" test "$(cb continue 4)" = 4
printf '3 %s\n' "$(( $(date +%s) + 7200 ))" >"$CBF"
check "a record from the FUTURE (clock skew) is not trusted" test "$(cb continue 6)" = 6
rm -f "$CBF"
check "no mode (all, a single case): per-invocation baseline" test "$(cb - 7)" = 7
check "  ...and it never writes the record" test ! -e "$CBF"

# ─── 5. home-reopen turns YouTube's PiP off, and puts back exactly what was there ────
echo "home-reopen YouTube PiP appop:"
# A fake `ash` that answers `appops get` with $FAKE_PIP_GET and records every `appops set` to a
# file (the real calls send stdout to /dev/null, so the record cannot ride on it).
# <what appops get prints> <snippet> -> the recorded `appops set` lines, '|'-joined
PIP_LOG="$TMP/pip.log"
pip() {
  : >"$PIP_LOG"
  run_qa "$OUT" FAKE_PIP_GET="$1" PIP_LOG="$PIP_LOG" -- \
    "ash() { case \"\$*\" in 'appops get '*) printf '%b\n' \"\$FAKE_PIP_GET\" ;; 'appops set '*) echo \"SET \$*\" >>\"\$PIP_LOG\" ;; esac; }; $2" || true
  tr '\n' '|' <"$PIP_LOG"
}
Y=com.google.android.youtube
check "never set on YouTube ('No operations.'): off, then back to default" \
  test "$(pip 'No operations.\nDefault mode: allow' 'youtube_pip_off; youtube_pip_restore')" = \
  "SET appops set $Y PICTURE_IN_PICTURE ignore|SET appops set $Y PICTURE_IN_PICTURE default|"
check "a mode someone set (deny) is what goes back, not allow" \
  test "$(pip 'PICTURE_IN_PICTURE: deny; time=+1d' 'youtube_pip_off; youtube_pip_restore')" = \
  "SET appops set $Y PICTURE_IN_PICTURE ignore|SET appops set $Y PICTURE_IN_PICTURE deny|"
check "restore twice (case end, then cleanup) sets it back once" \
  test "$(pip 'PICTURE_IN_PICTURE: allow' 'youtube_pip_off; youtube_pip_restore; youtube_pip_restore')" = \
  "SET appops set $Y PICTURE_IN_PICTURE ignore|SET appops set $Y PICTURE_IN_PICTURE allow|"
check "a run that never reached home-reopen touches nothing at cleanup" \
  test "$(pip 'PICTURE_IN_PICTURE: allow' 'youtube_pip_restore')" = ""
check "a run killed mid-case: the EXIT trap's cleanup puts it back" \
  test "$(pip 'PICTURE_IN_PICTURE: allow' 'youtube_pip_off; exit 1')" = \
  "SET appops set $Y PICTURE_IN_PICTURE ignore|SET appops set $Y PICTURE_IN_PICTURE allow|"

# ─── 6. a11y_is_bound reads the Bound services line, never the Enabled line under it ────
echo "a11y_is_bound:"
ENABLED='Enabled services:{{dev.astraedus.nudge/com.astraedus.nudge.service.NudgeAccessibilityService}}'
bound() { # <dumpsys accessibility text> -> "bound" / "unbound"
  run_qa "$OUT" FAKE_A11Y="$1" -- \
    "ash() { printf '%b\\n' \"\$FAKE_A11Y\"; }; if a11y_is_bound; then echo bound; else echo unbound; fi" || true
  tail -n1 "$OUT"
}
check "suppressed (Bound empty, grant still enabled): unbound" \
  test "$(bound "    Bound services:{}\r\n    $ENABLED")" = unbound
check "bound: Nudge's label on the Bound line" \
  test "$(bound "    Bound services:{Service[label=Nudge - App Blocker, feedbackType[FEEDBACK_GENERIC]]}\n    $ENABLED")" = bound
check "another service bound, Nudge only enabled: unbound" \
  test "$(bound "    Bound services:{Service[label=TalkBack, feedbackType[FEEDBACK_SPOKEN]]}\n    $ENABLED")" = unbound
check "grant off entirely: unbound" \
  test "$(bound "    Bound services:{}\n    Enabled services:{}")" = unbound

# ─── 7. group-limit-midsession (#146): the case is real, cleans up, and tests the right app ────
echo "group-limit-midsession:"
# daily_usage_ms <pkg> serves both mid-session cases. The oracle for "the budget is the member's
# OWN" is that two packages' `limits` lines interleave in one capture and each is read separately.
LC="$TMP/logcat.txt"
cat >"$LC" <<'EOF'
01-01 10:00:00.000 D BlockEngine: limits package=com.google.android.calculator usedMs=[1m:111]
01-01 10:00:01.000 D BlockEngine: limits package=com.google.android.deskclock usedMs=[120m:60000]
01-01 10:00:02.000 D BlockEngine: limits package=com.google.android.deskclock usedMs=[3m:75000]
01-01 10:00:03.000 D BlockEngine: limits package=com.google.android.calculator usedMs=[2m:222, 120m:5]
01-01 10:00:04.000 D BlockEngine: limits package=com.google.android.deskclock.beta usedMs=[1m:999]
01-01 10:00:05.000 D BlockEngine: evaluate package=com.google.android.deskclock rules=1 detectedFeature=null includeWholeAppRulesForFeature=false
EOF
usage() { # <pkg> -> daily_usage_ms output
  run_qa "$OUT" -- "LOGCAT_FILE='$LC'; daily_usage_ms $1" && tr -d '\n' <"$OUT"
}
check "daily_usage_ms: the LAST line of THAT package (deskclock, not calculator, not deskclock.beta)" \
  test "$(usage com.google.android.deskclock)" = 75000
check "daily_usage_ms: calculator's own last line" test "$(usage com.google.android.calculator)" = 222
check "daily_usage_ms: no line for the package -> empty" test -z "$(usage com.example.absent)"
run_qa "$OUT" -- "LOGCAT_FILE='$LC'; calculator_daily_usage_ms"
check "calculator_daily_usage_ms is still the LIMIT_PKG wrapper" test "$(tr -d '\n' <"$OUT")" = 222

run_qa "$OUT" -- 'declare -f case_group_limit_midsession'
check "the case is no longer the placeholder (no 'return 77')" bash -c "! grep -q 'return 77' '$OUT' && grep -q delete_qa_group '$OUT'"

# The member must get its clock from the GROUP only: a direct rule on it would pass this case on the
# path the app already had before #146. Read from the script's own variable, not retyped here.
run_qa "$OUT" -- 'printf %s "${GROUP_LIMIT_PKG:-}"' || true
GPKG="$(cat "$OUT")"
check "GROUP_LIMIT_PKG is set to a package name" bash -c "[[ '$GPKG' =~ ^[a-z][a-z0-9_.]+$ ]]"
check "GROUP_LIMIT_PKG has no direct rule in .maestro/fixtures/rules.json" \
  bash -c "[[ -n '$GPKG' ]] && ! grep -qF '\"$GPKG\"' '$ROOT/.maestro/fixtures/rules.json'"

# Cleanup runs after EVERY outcome of the body, pre-sweeps first, and a failed delete fails the case.
# The body and delete_qa_group are stubbed; the case's own sequencing is what runs.
DLOG="$TMP/del.log"
case_run() { # <body rc> <delete rc> -> "<case rc>|<delete calls>"
  : >"$DLOG"
  run_qa "$OUT" DLOG="$DLOG" -- \
    "stop_logcat() { :; }; group_limit_midsession_body() { return $1; }; delete_qa_group() { echo \"DEL \$*\" >>\"\$DLOG\"; return $2; }; case_group_limit_midsession; echo \"rc=\$?\"" || true
  printf '%s|%s' "$(sed -n 's/^rc=//p' "$OUT")" "$(tr '\n' ',' <"$DLOG")"
}
check "body passes: swept before, deleted after, case passes"  test "$(case_run 0 0)" = "0|DEL pre,DEL ,"
check "body FAILS early: the group is still deleted, failure kept" test "$(case_run 1 0)" = "1|DEL pre,DEL ,"
check "body passes but the delete fails: the case fails" test "$(case_run 0 1)" = "1|DEL pre,DEL ,"

# delete_qa_group with no such group is a no-op, quiet up front and a warning at cleanup.
dq() { # <pre|-> -> "<rc>"; message in $OUT
  local arg="$1"; [[ "$arg" == "-" ]] && arg=""
  run_qa "$OUT" -- "qa_group_open() { return 2; }; delete_qa_group $arg; echo \"rc=\$?\"" || true
  sed -n 's/^rc=//p' "$OUT"
}
check "delete_qa_group, no group, up-front sweep: rc 0 and says so" \
  bash -c "[[ \"$(dq pre)\" == 0 ]] && grep -q 'no leftover' '$OUT'"
check "delete_qa_group, no group, at cleanup: rc 0 with a WARN" \
  bash -c "[[ \"$(dq -)\" == 0 ]] && grep -q 'WARN' '$OUT'"
run_qa "$OUT" -- 'qa_group_open() { return 1; }; delete_qa_group; echo "rc=$?"' || true
check "delete_qa_group, editor could not be opened: rc 1 (a leftover group must be reported)" \
  grep -q '^rc=1$' "$OUT"

# The two raw-coordinate helpers, against a canned uiautomator tree and a fake `ash`.
cat >"$TMP/fake-grp.sh" <<'EOF'
ash() {
  case "$*" in
    "wm size") printf 'Physical size: 1080x2220\r\n' ;;
    "input tap "*) echo "TAP ${*:3}" >>"$TAP_LOG" ;;
  esac
}
ui_snapshot() { UI_XML="$TMP_XML"; }
sleep() { :; }
EOF
cat >"$TMP/ui.xml" <<'EOF'
<hierarchy><node index="0" class="android.widget.TextView" text="Name" bounds="[48,200][200,240]" />
<node index="1" class="android.widget.EditText" text="" bounds="[48,300][1032,420]" />
<node index="2" class="android.widget.TextView" text="Daily limit for each app" bounds="[48,1000][700,1080]" /></hierarchy>
EOF
TAPLOG="$TMP/tap.log"
tapped() { # <snippet> -> the TAP lines, ','-joined
  : >"$TAPLOG"
  run_qa "$OUT" TAP_LOG="$TAPLOG" TMP_XML="$TMP/ui.xml" -- \
    ". '$TMP/fake-grp.sh'; write_locator; $1" || true
  tr '\n' ',' <"$TAPLOG"
}
check "ui_tap_edittext taps the EditText by class, not the 'Name' label above it" \
  test "$(tapped 'ui_tap_edittext 1')" = "TAP 540 360,"
check "ui_tap_switch_of taps the right edge of the labelled row (width read from wm size)" \
  test "$(tapped 'ui_tap_switch_of "Daily limit for each app" 1')" = "TAP 970 1040,"

# ─── 8. schedule-boundary cases (#169, #170): clock arithmetic, fixture, seeding ──
echo "schedule boundaries:"
bw() { run_qa "$OUT" -- "boundary_window $*" && tr -d '\n' <"$OUT"; }
check "a window 3 min out, 2 min long, on a Wednesday at 10:00: weekday 3, 603->605" test "$(bw 3 600 3 2)" = "3 603 605"
check "already open (offset 0), 3 min long: 600->603" test "$(bw 3 600 0 3)" = "3 600 603"
check "ending the minute before midnight stays on today's weekday (1439)" test "$(bw 3 1435 2 2)" = "3 1437 1439"
check "ending AT midnight (1440) wraps: every day, end 0 (an overnight window)" test "$(bw 3 1437 0 3)" = "- 1437 0"
check "straddling midnight: every day, start 1438, end 1 (overnight form)" test "$(bw 3 1438 0 3)" = "- 1438 1"
check "starting past midnight: every day, small start < small end" test "$(bw 3 1438 3 2)" = "- 1 3"

dclock() { # <what `date +'%u %H %M %S %s'` prints on the device>
  run_qa "$OUT" FAKE_DATE="$1" -- "ash() { printf '%b\n' \"\$FAKE_DATE\"; }; device_clock" || true
  tr -d '\n' <"$OUT"
}
check "device_clock: 09/08 are decimal, not octal (a bad-octal error would print nothing)" \
  test "$(dclock '5 09 08 08 1700000000\r')" = "5 548 8 1700000000"
check "device_clock: midnight and the last second of a minute" \
  test "$(dclock '7 00 00 59 1700000059')" = "7 0 59 1700000059"
rc=0; run_qa "$OUT" -- "ash() { :; }; device_clock" || rc=$?
check "device_clock: no answer from the device is a failure, not a zero" test "$rc" != 0

until_epoch() { # <device now> <target epoch>
  run_qa "$OUT" FAKE_NOW="$1" -- "ash() { printf '%s\r\n' \"\$FAKE_NOW\"; }; secs_until_epoch $2" || true
  tr -d '\n' <"$OUT"
}
check "secs_until_epoch: 90s ahead" test "$(until_epoch 1000 1090)" = 90
check "secs_until_epoch: already past floors at 0" test "$(until_epoch 1000 900)" = 0
run_qa "$OUT" -- "ash() { :; }; secs_until_epoch 99" || true
check "secs_until_epoch: an unreadable device clock floors at 0 (the precondition then fails the case)" \
  test "$(tr -d '\n' <"$OUT")" = 0

# The rule file: valid JSON, one HARD_BLOCK on the package, the minutes asked for, and EXACTLY the
# keys the shipped fixture has (fixture honesty: a key the importer reads must not be silently
# left to a parser default).
bjson() { # <days, or - for every day> -> $TMP/boundary.json
  run_qa "$OUT" -- "boundary_fixture_json com.example.app $1 603 605" || true
  cp "$OUT" "$TMP/boundary.json"
}
bjson 3
check "boundary fixture: valid JSON, one rule, HARD_BLOCK, the package, the minutes, weekday '3'" \
  python3 -I -c "
import json
r = json.load(open('$TMP/boundary.json'))['rules']
assert len(r) == 1
r = r[0]
assert (r['mode'], r['packageName'], r['scheduleDays'], r['scheduleStartMinute'], r['scheduleEndMinute'], r['enabled']) == ('HARD_BLOCK', 'com.example.app', '3', 603, 605, True), r"
bjson -
check "boundary fixture: days '-' becomes null (every day)" \
  python3 -I -c "import json; assert json.load(open('$TMP/boundary.json'))['rules'][0]['scheduleDays'] is None"
check "boundary fixture: same keys as .maestro/fixtures/rules.json (no key left to a parser default)" \
  python3 -I -c "
import json
mine = json.load(open('$TMP/boundary.json'))
ship = json.load(open('$ROOT/.maestro/fixtures/rules.json'))
assert set(mine) == set(ship), (set(mine), set(ship))
assert set(mine['rules'][0]) == set(ship['rules'][0]), set(mine['rules'][0]) ^ set(ship['rules'][0])"

# seed_boundary_rule against fakes: the order of the import walk, the real boundaries it reports and
# the file it pushes. Device clock 10:00:20 (minute 600), weekday 3, epoch 1700000020.
SEED_FAKES='
device_clock() { echo "3 600 20 1700000020"; }
adbs() { [[ "$1" == push ]] && cp "$2" "$SEED_PUSHED"; return 0; }
ash() { return 0; }
sleep() { :; }
nudge_route_home() { echo "home" >>"$SEED_LOG"; }
scroll_to_text() { echo "scroll:$1" >>"$SEED_LOG"; }
ui_wait_text() { echo "wait:$1" >>"$SEED_LOG"; [[ "$1" != "$SEED_FAIL" ]]; }
ui_tap_text() { echo "tap:$1" >>"$SEED_LOG"; [[ "$1" != "$SEED_FAIL" ]]; }
'
seed() { # <offset> <length> [step that fails] -> rc; log in $TMP/seed.log, pushed file in $TMP/seed.json
  : >"$TMP/seed.log"; rm -f "$TMP/seed.json"
  run_qa "$OUT" SEED_LOG="$TMP/seed.log" SEED_PUSHED="$TMP/seed.json" SEED_FAIL="${3:-}" -- \
    "$SEED_FAKES seed_boundary_rule $1 $2; rc=\$?; echo \"EPOCHS=\$BOUNDARY_START_EPOCH \$BOUNDARY_END_EPOCH\"; exit \$rc"
}
rc=0; seed 3 2 || rc=$?
check "seed_boundary_rule: succeeds" test "$rc" = 0
check "  ...boundaries are the FIRST SECOND of the start / end minute (epoch - sec + offset), not 'N min from now'" \
  grep -qx 'EPOCHS=1700000180 1700000300' "$OUT"
check "  ...pushes a rule for minutes 603->605 on weekday 3" \
  python3 -I -c "
import json
r = json.load(open('$TMP/seed.json'))['rules'][0]
assert (r['scheduleStartMinute'], r['scheduleEndMinute'], r['scheduleDays']) == (603, 605, '3'), r"
check "  ...walks Settings > Import backup > the file > Import > Import Complete > OK, in that order" \
  test "$(grep -v '^scroll' "$TMP/seed.log" | tr '\n' ' ')" = \
  "home tap:Settings tap:Import backup tap:nudge-qa-boundary.json tap:Import wait:Import Complete tap:OK home "
seed 0 3 || true
check "offset 0: the start boundary is the minute already running" grep -qx 'EPOCHS=1700000000 1700000180' "$OUT"
for step in "nudge-qa-boundary.json" "Import" "Import Complete"; do
  rc=0; seed 3 2 "$step" || rc=$?
  check "a failing import step ('$step') fails the seed, so the case never waits on a rule that is not there" test "$rc" != 0
done

# ─── 9. the four defects found by the 2026-11-08 bench run ───────────────────
echo "bench-run defects:"
# (1) device_clock must hand the device shell ONE argument: adb joins argv with spaces and the device
# re-parses it, so `ash date +'%u ...'` (several words) failed "could not read the device clock".
run_qa "$OUT" ARGC_FILE="$TMP/argc" -- "ash() { echo \"ARGC=\$#\" >\"\$ARGC_FILE\"; echo '3 10 00 20 1700000020'; }; device_clock"
check "device_clock: the date command reaches the device as ONE argument" grep -qx ARGC=1 "$TMP/argc"

# (2) the group-limit app must be one the Nudge picker lists: Contacts, not Clock; env still wins.
run_qa "$OUT" -- 'echo "$GROUP_LIMIT_PKG $GROUP_LIMIT_LABEL"'
check "GROUP_LIMIT defaults to Contacts (the Clock is not in the bench's app picker)" \
  grep -qx 'com.google.android.contacts Contacts' "$OUT"
run_qa "$OUT" GROUP_LIMIT_PKG=com.example.x GROUP_LIMIT_LABEL=Ex -- 'echo "$GROUP_LIMIT_PKG $GROUP_LIMIT_LABEL"'
check "  ...and the env override still wins" grep -qx 'com.example.x Ex' "$OUT"

# (3) a pushed file must be touched to "now" ON THE DEVICE, after the push, as one quoted argument.
PUSH_FAKES='
adbs() { echo "adbs:$*" >>"$PL"; [[ -z "$PUSH_FAIL" ]]; }
ash()  { echo "ash#$#:$*" >>"$PL"; return 0; }
sleep() { :; }
'
: >"$TMP/push.log"
run_qa "$OUT" PL="$TMP/push.log" PUSH_FAIL= -- "$PUSH_FAKES push_to_download /tmp/local.json /sdcard/Download/x.json; echo rc=\$?"
check "push_to_download: pushes, THEN touches the device copy as one argument" \
  test "$(head -2 "$TMP/push.log" | tr '\n' '|')" = \
  "adbs:push /tmp/local.json /sdcard/Download/x.json|ash#1:touch '/sdcard/Download/x.json'|"
: >"$TMP/push.log"
run_qa "$OUT" PL="$TMP/push.log" PUSH_FAIL=1 -- "$PUSH_FAKES push_to_download /tmp/local.json /sdcard/Download/x.json; echo rc=\$?"
check "push_to_download: a failed push fails, and nothing is touched" \
  bash -c "grep -qx 'rc=1' '$OUT' && ! grep -q touch '$TMP/push.log'"
: >"$TMP/push.log"
run_qa "$OUT" PL="$TMP/push.log" PUSH_FAIL= -- "$PUSH_FAKES push_fixture; echo rc=\$?"
check "push_fixture: the setup fixture is touched on the device (so it lists first in the picker)" \
  grep -q "touch '/sdcard/Download/nudge-qa-rules.json'" "$TMP/push.log"
: >"$TMP/push.log"
run_qa "$OUT" SEED_LOG="$TMP/seed.log" SEED_PUSHED="$TMP/seed.json" SEED_FAIL= PL="$TMP/push.log" -- \
  "$SEED_FAKES ash() { echo \"ash#\$#:\$*\" >>\"\$PL\"; }; seed_boundary_rule 3 2"
check "seed_boundary_rule: the boundary file is touched too (same picker)" \
  grep -q "touch '/sdcard/Download/nudge-qa-boundary.json'" "$TMP/push.log"

# (4) back-to-back boundary cases are independent: a case waits, on the recorded end epoch, for any
# earlier boundary rule's window to be over before seeding its own.
WAIT_FAKES='
sleep() { :; }
secs_until_epoch() { echo "secs_until:$1" >>"$WL"; local n; n=$(( $(cat "$WCOUNT") )); echo $(( n - 1 )) >"$WCOUNT"; echo $(( n > 0 ? n : 0 )); }
'
waitclear() { # <record content, or - for no record file> <initial seconds left>; log in $TMP/w.log
  : >"$TMP/w.log"; echo "$2" >"$TMP/w.count"
  local pre='rm -f "$BOUNDARY_LAST_END_FILE";'
  [[ "$1" != "-" ]] && pre="echo '$1' >\"\$BOUNDARY_LAST_END_FILE\";"
  run_qa "$OUT" WL="$TMP/w.log" WCOUNT="$TMP/w.count" -- "$WAIT_FAKES $pre boundary_wait_clear; echo rc=\$?"
}
waitclear - 99
check "boundary_wait_clear: no earlier boundary rule recorded: returns at once, never asks the clock" \
  bash -c "grep -qx 'rc=0' '$OUT' && [[ ! -s '$TMP/w.log' ]]"
waitclear 1700000300 0
check "boundary_wait_clear: the earlier window is already over: no wait" \
  bash -c "grep -qx 'rc=0' '$OUT' && ! grep -q 'waiting for its window' '$OUT'"
waitclear 1700000300 6
check "boundary_wait_clear: an earlier window still open: waits on the recorded epoch, then proceeds" \
  bash -c "grep -qx 'rc=0' '$OUT' && grep -q 'waiting for its window' '$OUT' && [[ \$(grep -c 'secs_until:1700000300' '$TMP/w.log') -ge 3 ]]"
waitclear 'garbage' 5
check "boundary_wait_clear: an unreadable record is ignored, not a hang" \
  bash -c "grep -qx 'rc=0' '$OUT' && ! grep -q 'waiting for its window' '$OUT'"
run_qa "$OUT" SEED_LOG="$TMP/seed.log" SEED_PUSHED="$TMP/seed.json" SEED_FAIL= -- \
  "$SEED_FAKES seed_boundary_rule 3 2; cat \"\$BOUNDARY_LAST_END_FILE\""
check "seed_boundary_rule: records its window's end epoch for the next case" grep -qx '1700000300' "$OUT"
# group-two-windows (#187): the two-window group rule file. Window 1 must never be on during the run
# (another weekday, for EVERY weekday the bench can be on), window 2 is exactly the window asked for,
# the group the rule names is defined in the same file with the package in it, and the keys are the
# shipped fixture's plus the one new key: what the case proves rests on all four.
twjson() { # <days, or -> <weekday> -> $TMP/two.json
  run_qa "$OUT" -- "two_windows_fixture_json com.example.app $1 603 605 $2" || true
  cp "$OUT" "$TMP/two.json"
}
for dow in 1 2 3 4 5 6 7; do
  twjson "$dow" "$dow"
  check "two-window fixture, weekday $dow: a group HARD_BLOCK rule, window 1 on ANOTHER weekday, window 2 today 603->605" \
    python3 -I -c "
import json
d = json.load(open('$TMP/two.json'))
(r,) = d['rules']
(g,) = d['groups']
assert r['packageName'] is None and r['groupName'] == g['name'] and g['members'] == ['com.example.app'], (r, g)
assert (r['mode'], r['enabled']) == ('HARD_BLOCK', True), r
assert r['scheduleDays'] in [str(n) for n in range(1, 8)] and r['scheduleDays'] != '$dow', r['scheduleDays']
assert (r['scheduleStartMinute'], r['scheduleEndMinute']) == (603, 605), r
assert r['extraScheduleWindows'] == [{'scheduleDays': '$dow', 'scheduleStartMinute': 603, 'scheduleEndMinute': 605}], r"
done
twjson - 3
check "two-window fixture: days '-' makes window 2 every day (null), window 1 still one other weekday" \
  python3 -I -c "
import json
r = json.load(open('$TMP/two.json'))['rules'][0]
assert r['extraScheduleWindows'][0]['scheduleDays'] is None and r['scheduleDays'] not in (None, '3'), r"
check "two-window fixture: the shipped fixture's keys plus extraScheduleWindows, and nothing else" \
  python3 -I -c "
import json
mine = json.load(open('$TMP/two.json'))
ship = json.load(open('$ROOT/.maestro/fixtures/rules.json'))
assert set(mine) == set(ship), (set(mine), set(ship))
assert set(mine['rules'][0]) == set(ship['rules'][0]) | {'extraScheduleWindows'}, set(mine['rules'][0]) ^ set(ship['rules'][0])"
# Fixture honesty: the window's keys are the ones the app's backup reader looks up, read from its
# source, not retyped. A rename there fails here instead of silently importing window 1 only.
check "two-window fixture: window 2's keys are the ones RuleExporter reads for extraScheduleWindows" \
  python3 -I -c "
import json, re
src = open('$ROOT/app/src/main/java/com/astraedus/nudge/data/export/RuleExporter.kt').read()
assert re.search(r'opt\(\"extraScheduleWindows\"\)', src), 'reader key moved'
body = src[src.index('fun windowJson'):][:400]
keys = set(re.findall(r'put\(\"(\w+)\"', body))
mine = json.load(open('$TMP/two.json'))['rules'][0]['extraScheduleWindows'][0]
assert keys == set(mine), (keys, set(mine))"
# The seed with the two-window writer: same walk, same file, the device's weekday reaches the writer.
seed2() { # -> rc; pushed file in $TMP/seed.json
  : >"$TMP/seed.log"; rm -f "$TMP/seed.json"
  run_qa "$OUT" SEED_LOG="$TMP/seed.log" SEED_PUSHED="$TMP/seed.json" SEED_FAIL= -- \
    "$SEED_FAKES seed_boundary_rule 0 2 two_windows_fixture_json"
}
rc=0; seed2 || rc=$?
check "seed_boundary_rule <fixture>: pushes the two-window group rule for minutes 600->602, window 2 on the device's weekday 3" \
  bash -c "[[ $rc == 0 ]] && python3 -I -c \"
import json
r = json.load(open('$TMP/seed.json'))['rules'][0]
assert r['groupName'] and r['scheduleDays'] != '3', r
assert r['extraScheduleWindows'] == [{'scheduleDays': '3', 'scheduleStartMinute': 600, 'scheduleEndMinute': 602}], r\""
check "  ...through the same import walk as the boundary cases" \
  test "$(grep -v '^scroll' "$TMP/seed.log" | tr '\n' ' ')" = \
  "home tap:Settings tap:Import backup tap:nudge-qa-boundary.json tap:Import wait:Import Complete tap:OK home "
run_qa "$OUT" -- "declare -f case_group_two_windows"
check "case_group_two_windows seeds with the two-window writer and asserts the HARD_BLOCK line and Nudge in front" \
  bash -c "grep -q 'seed_boundary_rule 0 [0-9]* two_windows_fixture_json' '$OUT' && grep -q 'mode=HARD_BLOCK' '$OUT' && grep -q 'APP_ID' '$OUT'"
for fn in case_schedule_start_open_app case_schedule_end_overlay case_group_two_windows; do
  run_qa "$OUT" -- "declare -f $fn"
  check "$fn: waits for earlier boundary rules BEFORE it seeds its own" \
    bash -c "w=\$(grep -n 'boundary_wait_clear ||' '$OUT' | head -1 | cut -d: -f1); s=\$(grep -n 'seed_boundary_rule ' '$OUT' | head -1 | cut -d: -f1); [[ -n \$w && -n \$s && \$w -lt \$s ]]"
done

# group-two-windows seeded late in a minute (2026-12-20 at second 53, 2026-12-21 at second 52) failed
# while the app was right: the window starts on the minute's FIRST second, so a seed at second S has
# length*60 - S seconds of it left, and the import plus the open spend ~72s of them (measured over
# those runs and three passing ones: 70-73s from the previous case's last screenshot to the open),
# the block lands ~2s after the open. S can be 59, so the window must leave NEED = 72 + 2 + a ~25s
# cushion = 100s there: 2 minutes leave 61 (the false FAIL), 3 leave 121. The real case runs here
# with its collaborators stubbed; the stub seed prints what it was asked for and ends the case.
NEED=100
run_qa "$OUT" -- "boundary_preflight() { :; }; go_home() { :; }; wait_fg() { :; }; boundary_wait_clear() { :; }
seed_boundary_rule() { echo \"seed \$*\"; return 1; }
case_group_two_windows"
check "case_group_two_windows: a seed at second 59 still leaves its window ${NEED}s (the import and open take ~75s of it)" \
  awk -v need=$NEED '$1 == "seed" && $2 == 0 && $4 == "two_windows_fixture_json" && $3 * 60 - 59 >= need { ok = 1 } END { exit !ok }' "$OUT"

# run_case derives the function from the case name, so both must exist.
for fn in case_schedule_start_open_app case_schedule_end_overlay case_group_two_windows two_windows_fixture_json; do
  check "$fn is defined" run_qa "$OUT" -- "declare -F $fn"
done

# ─── 10. bounce-non-apps (#181): a system sheet is not an app ────────────────
echo "bounce-non-apps:"
DET_KT="$ROOT/app/src/main/java/com/astraedus/nudge/domain/bounce/BounceDetector.kt"
NOTIFIER_KT="$ROOT/app/src/main/java/com/astraedus/nudge/service/BounceCheckInNotifier.kt"
kconst() { run_qa "$OUT" -- "kotlin_int_const '$1' $2" && tr -d '\n' <"$OUT"; }
pyconst() { python3 -I -c "
import re, sys
m = re.search(r'const val $2(?::\s*Int)?\s*=\s*(\d+)', open('$1').read())
print(m.group(1) if m else '')"; }
check "kotlin_int_const reads MIN_APPS as the Kotlin source has it" test "$(kconst "$DET_KT" MIN_APPS)" = "$(pyconst "$DET_KT" MIN_APPS)"
check "kotlin_int_const reads MIN_WALLS as the Kotlin source has it" test "$(kconst "$DET_KT" MIN_WALLS)" = "$(pyconst "$DET_KT" MIN_WALLS)"
check "kotlin_int_const reads a private const (BOUNCE_NOTIFICATION_ID)" \
  test "$(kconst "$NOTIFIER_KT" BOUNCE_NOTIFICATION_ID)" = "$(pyconst "$NOTIFIER_KT" BOUNCE_NOTIFICATION_ID)"
check "  ...and the values are real numbers (4 / 2 / 3 today)" \
  bash -c "[[ '$(kconst "$DET_KT" MIN_APPS)' =~ ^[0-9]+$ && '$(kconst "$DET_KT" MIN_WALLS)' =~ ^[0-9]+$ && '$(kconst "$NOTIFIER_KT" BOUNCE_NOTIFICATION_ID)' =~ ^[0-9]+$ ]]"
# Every "prints nothing" check below also requires the function to exist: an empty output from a
# missing function would pass it vacuously (it did, against the pre-#181 script).
check "kotlin_int_const: an absent const prints nothing (the case then fails FIXTURE)" \
  run_qa "$OUT" -- "declare -F kotlin_int_const >/dev/null && [[ -z \$(kotlin_int_const '$DET_KT' NO_SUCH_CONST) ]]"
# The sequence's arithmetic: YouTube + 1 app + 2 sheets, and YouTube + 3 apps, each == MIN_APPS, on 2
# walls. A detector change fails HERE, on CI, instead of on the bench.
check "the case's sequence matches the detector: 1 + 1 + 2 sheets == 1 + 3 apps == MIN_APPS, MIN_WALLS == 2" \
  bash -c "a=$(kconst "$DET_KT" MIN_APPS); w=$(kconst "$DET_KT" MIN_WALLS); (( 1 + 1 + 2 == a && 1 + 3 == a && w == 2 ))"
run_qa "$OUT" -- 'printf "%s\n" $BOUNCE_NEVER_COUNTED | sort' || true
check "BOUNCE_NEVER_COUNTED is BounceDetector.neverCountedPackages minus Nudge itself" \
  python3 -I -c "
import re
src = open('$DET_KT').read()
body = re.search(r'fun neverCountedPackages\(ownPackage: String\)[^=]*=\s*setOf\((.*?)\)', src, re.S).group(1)
kt = sorted(re.findall(r'\"([^\"]+)\"', body))
mine = open('$OUT').read().split()
assert 'ownPackage' in body and kt == mine, (kt, mine)"

# Notification id selection for the check-in's id 3 (ids 30 / 31 are not 3), through the shared parser.
rec "$N" 30 300 >"$TMP/n3";  rec "$N" 31 310 >>"$TMP/n3"; rec "$N" 3 333 >>"$TMP/n3"; rec "$N" 1 100 >>"$TMP/n3"
rec "$N" 30 300 >"$TMP/n3_absent"; rec "$N" 1 100 >>"$TMP/n3_absent"
upd3() { run_qa "$OUT" NOTIF_FIXTURE="$1" -- "nudge_notif_update_ms $2" && tr -d '\n' <"$OUT"; }
check "nudge_notif_update_ms 3: id=3's time, not id=30 / id=31 listed before it" test "$(upd3 "$TMP/n3" 3)" = 333
check "nudge_notif_update_ms 1: the same parser still picks id=1" test "$(upd3 "$TMP/n3" 1)" = 100
check "nudge_notif_update_ms 3 with no id=3: 0" test "$(upd3 "$TMP/n3_absent" 3)" = 0
check "nudge_notif_records still reads id=1 after the refactor" test "$(notif "$TMP/n3")" = "4 100"

# launchable_state against a fake device: what `cmd package resolve-activity --brief` prints.
lstate() { # <pkg> <INFO answer> <LAUNCHER answer>  (printf %b escapes)
  run_qa "$OUT" P="$1" IO="$2" LO="$3" ARGC_FILE="$TMP/largc" -- '
ash() { echo "ARGC=$#" >>"$ARGC_FILE"; case "$*" in
  *"category.INFO $P") printf "%b" "$IO" ;;
  *"category.LAUNCHER $P") printf "%b" "$LO" ;; esac; }
launchable_state "$P"' && tr -d '\n' <"$OUT"
}
HIT='priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=false\r\ncom.x.app/com.x.app.Main\r\n'
NONE='No activity found\r\n'
: >"$TMP/largc"
check "launchable_state: a LAUNCHER entry is yes" test "$(lstate com.x.app "$NONE" "$HIT")" = yes
check "  ...and the lookup reaches the device as ONE argument" bash -c "! grep -qv '^ARGC=1$' '$TMP/largc' && [[ -s '$TMP/largc' ]]"
check "launchable_state: an INFO entry alone is yes (getLaunchIntentForPackage asks INFO first)" \
  test "$(lstate com.x.app "$HIT" "$NONE")" = yes
check "launchable_state: 'No activity found' twice is no" test "$(lstate com.x.app "$NONE" "$NONE")" = no
check "launchable_state: empty answers are unknown, never no" test "$(lstate com.x.app "" "")" = unknown
check "launchable_state: one empty answer is unknown" test "$(lstate com.x.app "$NONE" "")" = unknown
check "launchable_state: a component of ANOTHER package is not this one's (unknown)" \
  test "$(lstate com.x "$NONE" 'priority=0\r\ncom.x.app/com.x.app.Main\r\n')" = unknown

# pick_bounce_apps against a fake package list and fake launchable answers.
pick() { # <candidates> <installed, comma> <"pkg:state ..."> [snippet before] -> output + "rc=N"
  run_qa "$OUT" BOUNCE_APP_CANDIDATES="$1" INST="$2" ST="$3" -- "
ash() { [[ \"\$*\" == 'pm list packages' ]] && for p in \${INST//,/ }; do printf 'package:%s\r\n' \"\$p\"; done; return 0; }
launchable_state() { local kv; for kv in \$ST; do [[ \"\${kv%%:*}\" == \"\$1\" ]] && { echo \"\${kv#*:}\"; return; }; done; echo unknown; }
${4:-}
pick_bounce_apps 3; echo rc=\$?" || true
}
pick "com.a com.b com.c com.d" com.a,com.b,com.c,com.d "com.a:yes com.b:yes com.c:yes com.d:yes"
check "pick_bounce_apps: the first three launchable candidates, in order" \
  test "$(tr '\n' ' ' <"$OUT")" = "com.a com.b com.c rc=0 "
pick "com.google.android.youtube com.google.android.contacts com.google.android.keep com.google.android.apps.nexuslauncher dev.astraedus.nudge com.a com.b com.c" \
  com.google.android.youtube,com.google.android.contacts,com.google.android.keep,com.google.android.apps.nexuslauncher,dev.astraedus.nudge,com.a,com.b,com.c \
  "com.google.android.youtube:yes com.google.android.contacts:yes com.google.android.keep:yes com.google.android.apps.nexuslauncher:yes dev.astraedus.nudge:yes com.a:yes com.b:yes com.c:yes"
check "pick_bounce_apps: never YouTube, the group/boundary apps, the launcher or Nudge" \
  test "$(grep -v '^\[qa\]' "$OUT" | tr '\n' ' ')" = "com.a com.b com.c rc=0 "
pick "com.google.android.youtube com.a com.b com.c" com.google.android.youtube,com.a,com.b,com.c \
  "com.google.android.youtube:yes com.a:yes com.b:yes com.c:yes" "YOUTUBE_PKG=com.example.renamed"
check "pick_bounce_apps: a package with a rule in .maestro/fixtures/rules.json is skipped on that ground alone" \
  test "$(grep -v '^\[qa\]' "$OUT" | tr '\n' ' ')" = "com.a com.b com.c rc=0 "
pick "com.a com.gone com.b com.c" com.a,com.b,com.c "com.a:yes com.b:yes com.c:yes"
check "pick_bounce_apps: an uninstalled candidate is skipped (and never looked up)" \
  test "$(grep -v '^\[qa\]' "$OUT" | tr '\n' ' ')" = "com.a com.b com.c rc=0 "
pick "com.a com.nolauncher com.b com.c" com.a,com.nolauncher,com.b,com.c "com.a:yes com.nolauncher:no com.b:yes com.c:yes"
check "pick_bounce_apps: a candidate with no launcher entry is skipped with a warning" \
  bash -c "[[ \"\$(grep -v '^\[qa\]' '$OUT' | tr '\n' ' ')\" == 'com.a com.b com.c rc=0 ' ]] && grep -q 'no launcher entry' '$OUT'"
pick "com.a com.what com.b com.c" com.a,com.what,com.b,com.c "com.a:yes com.what:unknown com.b:yes com.c:yes"
check "pick_bounce_apps: an unreadable answer is a FIXTURE failure, not a skip" \
  bash -c "grep -qx 'rc=1' '$OUT' && grep -q 'FIXTURE' '$OUT' && ! grep -qx 'com.a' '$OUT'"
pick "com.a com.b" com.a,com.b "com.a:yes com.b:yes"
check "pick_bounce_apps: fewer than three is a FIXTURE failure" bash -c "grep -qx 'rc=1' '$OUT' && grep -q 'FIXTURE' '$OUT'"

# probe_bounce_sheets: each intent opens <pkg> (MAP lines "intent|pkg"), launchable answers in ST.
probe() { # <MAP> <"pkg:state ..."> [packages the case bounces through] -> output + "rc=N"; starts in $TMP/pl
  : >"$TMP/pl"
  run_qa "$OUT" MAP="$1" ST="$2" PL="$TMP/pl" FGF="$TMP/fg" -- "
BOUNCE_SHEET_INTENTS=(i1 i2 i3 i4)
go_home() { :; }; wait_fg() { return 0; }; sleep() { :; }
ash() { echo \"ARGC=\$# \$*\" >>\"\$PL\"; local s=\"\${*#am start }\" intent pkg; : >\"\$FGF\"
  while IFS='|' read -r intent pkg; do [[ \"\$intent\" == \"\$s\" ]] && echo \"\$pkg\" >\"\$FGF\"; done <<<\"\$MAP\"; }
wait_fg_not() { local f; f=\"\$(cat \"\$FGF\")\"; [[ -n \"\$f\" ]] && echo \"\$f\"; }
launchable_state() { local kv; for kv in \$ST; do [[ \"\${kv%%:*}\" == \"\$1\" ]] && { echo \"\${kv#*:}\"; return; }; done; echo unknown; }
probe_bounce_sheets 2 ${3:-}; echo rc=\$?" || true
}
sheets_of() { grep -v '^\[qa\]' "$OUT" | grep -v '^rc=' | cut -f1 | tr '\n' ' '; }
probe $'i1|com.media\ni2|com.docs\ni3|com.sound' "com.media:no com.docs:no com.sound:no"
check "probe_bounce_sheets: the first two non-launchable sheets, with their intents" \
  bash -c "[[ \"\$(grep -v '^\[qa\]' '$OUT' | tr '\t\n' '| ')\" == 'com.media|i1 com.docs|i2 rc=0 ' ]]"
check "  ...stops once it has two (i3 is never started)" test "$(grep -c 'am start' "$TMP/pl")" = 2
check "  ...and each am start reaches the device as ONE argument" bash -c "grep -q 'am start' '$TMP/pl' && ! grep -v '^ARGC=1 ' '$TMP/pl' | grep -q ."
probe $'i1|android\ni2|com.google.android.gms\ni3|com.media\ni4|com.sound' "android:no com.google.android.gms:yes com.media:no com.sound:no"
check "probe_bounce_sheets: skips a never-counted package and a launchable one (warned)" \
  bash -c "[[ \"$(sheets_of)\" == 'com.media com.sound ' ]] && grep -q 'never counts' '$OUT' && grep -q 'HAS a launcher entry' '$OUT'"
probe $'i1|com.media\ni2|com.media\ni4|com.docs' "com.media:no com.docs:no"
check "probe_bounce_sheets: one surface from two intents is one sheet; nothing coming up is skipped" \
  bash -c "[[ \"$(sheets_of)\" == 'com.media com.docs ' ]] && grep -q 'nothing came up' '$OUT'"
probe $'i1|com.a\ni2|com.media\ni3|com.docs' "com.a:no com.media:no com.docs:no" "com.a com.b com.c"
check "probe_bounce_sheets: never one of the apps the case bounces through" test "$(sheets_of)" = "com.media com.docs "
probe $'i1|com.media\ni2|com.what' "com.media:no"
check "probe_bounce_sheets: an unreadable launchable answer is a FIXTURE failure" \
  bash -c "grep -qx 'rc=1' '$OUT' && grep -q 'FIXTURE' '$OUT'"
probe $'i1|com.media' "com.media:no"
check "probe_bounce_sheets: only one sheet is a FIXTURE failure" bash -c "grep -qx 'rc=1' '$OUT' && grep -q 'FIXTURE' '$OUT'"

# bounce_trace over a logcat capture shaped like `logcat -v time`.
TRACE_KT="$ROOT/app/src/main/java/com/astraedus/nudge/service/AccessibilityEventTrace.kt"
check "the markers bounce_trace reads are the Kotlin ones" \
  bash -c "grep -qF 'BOUNCE_PREFIX = \"BOUNCE \"' '$TRACE_KT' && grep -qF 'BOUNCE_SKIP_PREFIX = \"BOUNCE-SKIP \"' '$TRACE_KT' && grep -qF 'TAG = \"NudgeA11yTrace\"' '$TRACE_KT'"
SVC_KT="$ROOT/app/src/main/java/com/astraedus/nudge/service/NudgeAccessibilityService.kt"
check "the service lines the case waits on exist ('bounce check-in posted ', 'bounce check-in enabled=')" \
  bash -c "grep -qF '\"bounce check-in posted \$unit=' '$SVC_KT' && grep -qF 'log.i(\"bounce check-in enabled=\$enabled\")' '$SVC_KT'"
LCB="$TMP/bounce-logcat.txt"
cat >"$LCB" <<'EOF'
11-11 23:00:00.100 D/NudgeA11yTrace(12345): BOUNCE-SKIP {"pkg":"com.s1","why":"unknown"}
11-11 23:00:00.200 D/NudgeA11yTrace(12345): BOUNCE-SKIP {"pkg":"com.s1","why":"not_launchable"}
11-11 23:00:00.300 D/NudgeA11yTrace(12345): BOUNCE-SKIP {"pkg":"com.home","why":"home"}
11-11 23:00:00.400 D/NudgeA11yTrace(12345): EV {"t":"STATE","pkg":"com.s2"}
11-11 23:00:01.000 I/Nudge(12345): bounce check-in posted apps=4 minutes=1
11-11 23:00:01.001 D/NudgeA11yTrace(12345): BOUNCE {"unit":"sites","count":3,"minutes":2,"walls":3,"apps":[]}
11-11 23:00:01.002 D/NudgeA11yTrace(12345): BOUNCE {"unit":"apps","count":4,"minutes":1,"walls":2,"apps":["com.z","com.a","com.m","com.google.android.youtube"]}
EOF
trace() { run_qa "$OUT" -- "LOGCAT_FILE='$1'; bounce_trace ${*:2}" && tr -d '\n' <"$OUT"; }
check "bounce_trace skip: the LAST why for that package" test "$(trace "$LCB" skip com.s1)" = not_launchable
check "bounce_trace skip: home is read as home" test "$(trace "$LCB" skip com.home)" = home
check "bounce_trace skip: a package with only an EV line has no skip" \
  run_qa "$OUT" -- "declare -F bounce_trace >/dev/null && LOGCAT_FILE='$LCB' && [[ -z \$(bounce_trace skip com.s2) ]]"
check "bounce_trace fire: the LAST BOUNCE line, apps sorted (byte order)" \
  test "$(trace "$LCB" fire)" = "unit=apps count=4 walls=2 apps=com.a,com.google.android.youtube,com.m,com.z"
grep -v '"apps":\["com.z' "$LCB" >"$TMP/lc-sites"
check "bounce_trace fire: a sites line names no app" test "$(trace "$TMP/lc-sites" fire)" = "unit=sites count=3 walls=3 apps="
grep 'BOUNCE-SKIP' "$LCB" >"$TMP/lc-skips"
check "bounce_trace fire: BOUNCE-SKIP lines are never a fire" \
  run_qa "$OUT" -- "declare -F bounce_trace >/dev/null && LOGCAT_FILE='$TMP/lc-skips' && [[ -z \$(bounce_trace fire) ]]"
check "bounce_trace: no capture file is empty, not an error" \
  run_qa "$OUT" -- "declare -F bounce_trace >/dev/null && LOGCAT_FILE='$TMP/none' && [[ -z \$(bounce_trace fire) ]]"

# The settings-only backup: valid, sets the check-in and its ask-before-opening counterpart, shaped like the shipped fixture.
run_qa "$OUT" -- "bounce_settings_json true" || true
cp "$OUT" "$TMP/bounce-true.json"
check "bounce_settings_json true: rules/groups/history empty, settings is bounceCheckInEnabled=true and askBeforeOpening=false" \
  python3 -I -c "
import json
d = json.load(open('$TMP/bounce-true.json'))
ship = json.load(open('$ROOT/.maestro/fixtures/rules.json'))
assert d['settings'] == {'bounceCheckInEnabled': True, 'askBeforeOpening': False}, d
assert d['rules'] == d['groups'] == d['history'] == [], d
assert set(d) == set(ship) | {'settings'}, set(d) ^ set(ship)
assert d['version'] == ship['version'], d['version']"
run_qa "$OUT" -- "bounce_settings_json false" || true
check "bounce_settings_json false: bounceCheckInEnabled=false, askBeforeOpening back on" \
  python3 -I -c "import json; assert json.load(open('$OUT'))['settings'] == {'bounceCheckInEnabled': False, 'askBeforeOpening': True}"
rc=0; run_qa "$OUT" -- "declare -F bounce_settings_json >/dev/null || exit 0; bounce_settings_json yes" || rc=$?
check "bounce_settings_json: anything but true/false is refused, and nothing is written" \
  bash -c "[[ $rc != 0 ]] && ! grep -q '{' '$OUT'"
check "the importer reads the 'settings' object and both keys" \
  bash -c "grep -qF 'objectOrNull(\"settings\")' '$ROOT/app/src/main/java/com/astraedus/nudge/data/export/RuleExporter.kt' && grep -qF 'setting(\"bounceCheckInEnabled\", ' '$ROOT/app/src/main/java/com/astraedus/nudge/data/export/RuleExporter.kt' && grep -qF 'setting(\"askBeforeOpening\", ' '$ROOT/app/src/main/java/com/astraedus/nudge/data/export/RuleExporter.kt'"

# set_bounce_checkin walks the same import as the boundary seed, with its own file.
: >"$TMP/seed.log"; rm -f "$TMP/seed.json"
rc=0; run_qa "$OUT" SEED_LOG="$TMP/seed.log" SEED_PUSHED="$TMP/seed.json" SEED_FAIL= -- \
  "$SEED_FAKES set_bounce_checkin true" || rc=$?
check "set_bounce_checkin true: succeeds" test "$rc" = 0
check "  ...walks Settings > Import backup > nudge-qa-bounce-true.json > Import > Import Complete > OK" \
  test "$(grep -v '^scroll' "$TMP/seed.log" | tr '\n' ' ')" = \
  "home tap:Settings tap:Import backup tap:nudge-qa-bounce-true.json tap:Import wait:Import Complete tap:OK home "
check "  ...and pushes exactly bounce_settings_json true" cmp -s "$TMP/seed.json" "$TMP/bounce-true.json"
rc=0; run_qa "$OUT" SEED_LOG="$TMP/seed.log" SEED_PUSHED="$TMP/seed.json" SEED_FAIL="Import Complete" -- \
  "$SEED_FAKES declare -F set_bounce_checkin >/dev/null || exit 0; set_bounce_checkin false" || rc=$?
check "set_bounce_checkin: a failed import fails" test "$rc" != 0

# The verdicts: every problem is reported, not just the first.
neg() { run_qa "$OUT" -- "bounce_negative_verdict $*; echo rc=\$?" || true; sed -n 's/^rc=//p' "$OUT"; }
check "negative verdict: no post, notification untouched, both sheets not_launchable -> pass" \
  test "$(neg 0 5 5 not_launchable not_launchable com.s1 com.s2)" = 0
check "negative verdict: a post fails" test "$(neg 1 5 5 not_launchable not_launchable com.s1 com.s2)" = 1
check "negative verdict: the notification moving fails" test "$(neg 0 5 9 not_launchable not_launchable com.s1 com.s2)" = 1
nv="$(neg 0 5 5 not_launchable '""' com.s1 com.s2)"
check "negative verdict: a sheet with no BOUNCE-SKIP is a FIXTURE failure" \
  bash -c "[[ '$nv' == 1 ]] && grep -q FIXTURE '$OUT'"
check "negative verdict: a sheet left out as home is not not_launchable" test "$(neg 0 5 5 home not_launchable com.s1 com.s2)" = 1
neg 1 5 9 home '""' com.s1 com.s2 >/dev/null
check "negative verdict: four problems, four ERROR lines (all sheet pairs, not first-failure)" \
  test "$(grep -c 'ERROR' "$OUT")" = 4
pos() { run_qa "$OUT" -- "bounce_positive_verdict $*; echo rc=\$?" || true; sed -n 's/^rc=//p' "$OUT"; }
X="unit=apps count=4 walls=2 apps=a,b,c,d"
check "positive verdict: one post, notification updated, the expected set -> pass" test "$(pos 1 5 9 "'$X'" "'$X'")" = 0
check "positive verdict: no previous notification (0) and now one -> pass" test "$(pos 1 0 9 "'$X'" "'$X'")" = 0
check "positive verdict: no post fails" test "$(pos 0 5 9 "'$X'" "'$X'")" = 1
check "positive verdict: two posts fail" test "$(pos 2 5 9 "'$X'" "'$X'")" = 1
check "positive verdict: the notification not updated fails" test "$(pos 1 5 5 "'$X'" "'$X'")" = 1
check "positive verdict: a different counted set fails" test "$(pos 1 5 9 "'unit=apps count=4 walls=2 apps=a,b,c,s1'" "'$X'")" = 1
check "positive verdict: three walls (a sheet read as leaving) fails" test "$(pos 1 5 9 "'unit=apps count=4 walls=3 apps=a,b,c,d'" "'$X'")" = 1

# The case = body + teardown: the switch goes back off after EVERY outcome, and a failed switch-off fails.
# (`trap - EXIT`: the script's own exit trap restores PiP again, which is not the case's call.)
BLOG="$TMP/bounce-case.log"
bcase() { # <body rc> <switch-off rc> -> "<case rc>|<calls>"
  : >"$BLOG"
  run_qa "$OUT" BLOG="$BLOG" -- "youtube_pip_off() { echo pipoff >>\"\$BLOG\"; }; youtube_pip_restore() { echo piprestore >>\"\$BLOG\"; }; stop_logcat() { :; }; go_home() { :; }; bounce_non_apps_body() { echo body >>\"\$BLOG\"; return $1; }; set_bounce_checkin() { echo \"SET \$*\" >>\"\$BLOG\"; return $2; }; case_bounce_non_apps; echo \"rc=\$?\"; trap - EXIT" || true
  printf '%s|%s' "$(sed -n 's/^rc=//p' "$OUT")" "$(tr '\n' ',' <"$BLOG")"
}
check "bounce case: body passes -> switched off, PiP restored, pass" test "$(bcase 0 0)" = "0|pipoff,body,SET false,piprestore,"
check "bounce case: body FAILS -> still switched off and restored, failure kept" test "$(bcase 1 0)" = "1|pipoff,body,SET false,piprestore,"
check "bounce case: body passes but the switch-off fails -> the case fails" test "$(bcase 0 1)" = "1|pipoff,body,SET false,piprestore,"

# No UI dump while the streak is live: from the bound check to the end of the body, and inside every
# helper it calls there, nothing that runs `uiautomator dump` (a dump can rebind the service).
UI_RE='(^|[^a-z_])(ui_[a-z_]+|scroll_to_text|nudge_route_home|import_backup_file|set_bounce_checkin|read_blocked_counts|run_flow)([^a-z_]|$)'
run_qa "$OUT" -- 'declare -f bounce_non_apps_body' || true
sed -n '/a11y_is_bound/,$p' "$OUT" >"$TMP/streak.txt"
check "bounce body: the streak part exists (fixture for the next check)" grep -q 'bounce_positive_verdict' "$TMP/streak.txt"
check "bounce body: no UI dump after the service is checked bound" bash -c "[[ -s '$TMP/streak.txt' ]] && ! grep -Eq '$UI_RE' '$TMP/streak.txt'"
run_qa "$OUT" -- 'for f in bounce_open bounce_visit_sheet bounce_settle wait_log_count bounce_trace bounce_negative_verdict bounce_positive_verdict nudge_notif_update_ms notif_update_ms_in log_count wait_fg foreground_package go_home; do declare -f "$f" || echo "MISSING $f"; done' || true
check "  ...nor in any helper the streak calls" bash -c "! grep -q MISSING '$OUT' && ! grep -Eq '$UI_RE' '$OUT'"
check "case_bounce_non_apps is defined" run_qa "$OUT" -- "declare -F case_bounce_non_apps"

# ─── 8. group6: nuke-profiles + nuke-timer (Nuke profiles and timer) ───────────
echo "group6 (nuke-profiles, nuke-timer):"
NLOG="$TMP/nuke.log"
# The two cases with their UI parts stubbed (those need the device); the build detection, the SKIP
# path, the fakescan property handling and the cleanup are the real functions, over a shim `ash`
# that answers the dumpsys package queries from $PKGFLAGS and logs every other call.
ncase() { # <case fn> <flags: debug|release|qa> [part rc] [nokey] -> "<case rc>|<ash calls>"
  : >"$NLOG"
  run_qa "$OUT" NLOG="$NLOG" -- "
    nuke_preflight() { return 0; }; nuke_ensure_off() { return 0; }; go_home() { :; }; sleep() { :; }
    nuke_profiles_part_a() { echo partA >>\"\$NLOG\"; return ${3:-0}; }
    nuke_profiles_part_b() { echo partB >>\"\$NLOG\"; return 0; }
    nuke_timer_dropdown() { echo dropdown >>\"\$NLOG\"; return ${3:-0}; }
    nuke_timer_scan_flow() { echo scanflow >>\"\$NLOG\"; nuke_fakescan_set payload-1; return 0; }
    ui_tap_text() { :; }; nuke_open_screen() { return 0; }; nuke_is_on() { [[ '$2' == qa ]]; }
    nuke_pair_key() { :; }; nuke_scroll_top() { :; }; ui_snapshot() { :; }; ui_has_re() { return 1; }
    ui_has() { [[ '${4:-}' == nokey && \"\$1\" == 'Pair a Nuke code first.' ]]; }
    ash() {
      if [[ \"\$1 \$2\" == 'dumpsys package' ]]; then
        case '$2' in
          release) echo '    flags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]' ;;
          debug)   echo '    flags=[ DEBUGGABLE HAS_CODE ]' ;;
          qa)      echo '    flags=[ DEBUGGABLE HAS_CODE ]'; echo '    dev.astraedus.nudge/com.astraedus.nudge.qa.QaControlReceiver' ;;
        esac
      else echo \"ash \$*\" >>\"\$NLOG\"; fi
    }
    $1; echo \"rc=\$?\"; trap - EXIT" || true
  printf '%s|%s' "$(sed -n 's/^rc=//p' "$OUT")" "$(tr '\n' ',' <"$NLOG")"
}
check "nuke-profiles on a RELEASE build: part A runs, part B is skipped (rc 77, SKIP) and no setprop is ever sent" \
  test "$(ncase case_nuke_profiles release)" = "77|partA,"
check "nuke-timer on a RELEASE build: dropdown asserted, scan flow skipped (rc 77) and no setprop is ever sent" \
  test "$(ncase case_nuke_timer release)" = "77|dropdown,"
check "nuke-timer on a RELEASE install with NO code paired: SKIP (rc 77) before the dropdown, no setprop" \
  test "$(ncase case_nuke_timer release 0 nokey)" = "77|"
check "nuke-profiles on a DEBUG build: both parts run, rc 0" test "$(ncase case_nuke_profiles debug)" = "0|partA,partB,"
check "a part A failure on a RELEASE build is a FAIL, not a SKIP" test "$(ncase case_nuke_profiles release 1)" = "1|partA,"
check "a dropdown failure on a RELEASE build is a FAIL, not a SKIP" test "$(ncase case_nuke_timer release 1)" = "1|dropdown,"
check "nuke-timer on a DEBUG build: the fakescan property is cleared at the end (setprop '')" \
  test "$(ncase case_nuke_timer debug)" = "0|dropdown,scanflow,ash setprop debug.nudge.fakescan 'payload-1',ash setprop debug.nudge.fakescan '',"
check "nuke-timer on a QA build ends Nuke via the reset command after the scan flow" \
  bash -c "r='$(ncase case_nuke_timer qa)'; [[ \"\$r\" == 0\|* && \"\$r\" == *'qa.QaControlReceiver -a dev.astraedus.nudge.qa.CMD --es cmd reset'* ]]"
check "nuke-timer on a plain DEBUG build never sends the reset command (it leaves Nuke on and says so)" \
  bash -c "! grep -q 'cmd reset' '$NLOG' || true; r='$(ncase case_nuke_timer debug)'; [[ \"\$r\" != *'cmd reset'* ]]"

# A real `dumpsys` keeps writing long after the line that matters. Piped into `grep -q` under
# pipefail, the writer is SIGPIPEd and a MATCH reads as a miss: on the bench that made a debug build
# read as release (every scan step skipped) and a shown keyboard read as hidden. The shim prints the
# matching line FIRST and then 200k more lines, so a `| grep -q` version fails these checks.
bigdump() { # <first line> -> an ash shim body
  printf '%s' "ash() { if [[ \"\$1\" == dumpsys ]]; then echo '$1'; seq 1 200000; else echo \"ash \$*\" >>\"\$NLOG\"; fi; }"
}
run_qa "$OUT" -- "$(bigdump '    flags=[ DEBUGGABLE HAS_CODE ]'); nuke_scan_available && echo yes || echo no" || true
check "nuke_scan_available reads a DEBUGGABLE build as debug even when dumpsys keeps writing (no pipefail SIGPIPE)" \
  test "$(cat "$OUT")" = "yes"
run_qa "$OUT" -- "$(bigdump '    flags=[ HAS_CODE ALLOW_CLEAR_USER_DATA ]'); nuke_scan_available && echo yes || echo no" || true
check "nuke_scan_available still reads a release build as release" test "$(cat "$OUT")" = "no"
run_qa "$OUT" -- "$(bigdump '    dev.astraedus.nudge/com.astraedus.nudge.qa.QaControlReceiver'); nuke_has_qa_receiver && echo yes || echo no" || true
check "nuke_has_qa_receiver finds the receiver in a long dump" test "$(cat "$OUT")" = "yes"
: >"$NLOG"; run_qa "$OUT" NLOG="$NLOG" -- "$(bigdump '  mInputShown=true'); sleep() { :; }; nuke_hide_keyboard" || true
check "nuke_hide_keyboard presses Back when the keyboard is shown, even in a long dump" \
  grep -qx 'ash input keyevent KEYCODE_BACK' "$NLOG"
: >"$NLOG"; run_qa "$OUT" NLOG="$NLOG" -- "$(bigdump '  mInputShown=false'); sleep() { :; }; nuke_hide_keyboard" || true
check "nuke_hide_keyboard sends nothing when the keyboard is hidden" test ! -s "$NLOG"

# The dashboard keeps its scroll position, and the card search only scrolls DOWN: on the bench a case
# that left Home at the bottom made "no Nuke card on the dashboard". The first swipes must go UP.
: >"$NLOG"
run_qa "$OUT" NLOG="$NLOG" -- "
  ash() { echo \"ash \$*\" >>\"\$NLOG\"; }; sleep() { :; }; nudge_route_home() { :; }; ui_snapshot() { :; }
  ui_xy() { echo '540 400'; }; scroll_to_text() { return 0; }
  nuke_open_screen; echo rc=\$?" || true
first_swipe="$(grep -m1 'input swipe' "$NLOG" || true)"
check "nuke_open_screen scrolls the dashboard back UP before searching down for the card" \
  bash -c "read -r _ _ _ _ y1 _ y2 _ <<<'$first_swipe'; [[ -n \"\$y1\" && \$y1 -lt \$y2 ]] && grep -q 'rc=0' '$OUT'"

# The profile-name reader behind nuke_clear_profiles: both chip shapes, nothing else.
cat >"$TMP/nuke-chips.xml" <<'XML'
<hierarchy><node content-desc="Profile Focus, in use" /><node content-desc="Profile Notes only" /><node content-desc="Lock code for: None" /></hierarchy>
XML
run_qa "$OUT" -- "nuke_profile_names '$TMP/nuke-chips.xml'" || true
check "nuke_profile_names lists every chip, selected or not, and only chips" \
  test "$(tr '\n' '|' <"$OUT")" = "Focus|Notes only|"

# The REAL chip shape from a bench dump: the clickable parent is checkable+checked, nothing is selected.
cat >"$TMP/nuke-realchips.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0">
<node text="" class="android.view.View" checkable="true" checked="true" clickable="true" selected="false" bounds="[44,1848][238,1980]"><node text="" class="android.view.View" content-desc="Profile Focus, in use" checkable="false" checked="false" clickable="false" selected="false" bounds="[44,1870][238,1958]"><node text="Focus" class="android.widget.TextView" checkable="false" checked="false" clickable="false" selected="false" bounds="[88,1887][194,1942]" /></node></node>
<node text="" class="android.view.View" checkable="true" checked="false" clickable="true" selected="false" bounds="[260,1848][535,1980]"><node text="" class="android.view.View" content-desc="Profile Notes only" checkable="false" checked="false" clickable="false" selected="false" bounds="[260,1870][535,1958]"><node text="Notes only" class="android.widget.TextView" checkable="false" checked="false" clickable="false" selected="false" bounds="[304,1887][491,1942]" /></node></node>
</hierarchy>
XML
run_qa "$OUT" -- "WORK='$TMP'; write_ui_state; python3 '$TMP/uistate.py' selected '$TMP/nuke-realchips.xml' Focus; python3 '$TMP/uistate.py' selected '$TMP/nuke-realchips.xml' 'Notes only'" || true
check "uistate selected reads the REAL FilterChip shape (checkable+checked parent): Focus in use, Notes only not" \
  test "$(tr '\n' '|' <"$OUT")" = "true|false|"

# nuke_type_field checks what landed: a scrambled field is retried, then FAILS loudly, never passes.
mkfield() { printf '%s' "<hierarchy><node class=\"android.widget.EditText\" text=\"$1\" bounds=\"[0,0][10,10]\" /></hierarchy>"; }
run_qa "$OUT" -- "ash() { :; }; sleep() { :; }; ui_snapshot() { UI_XML='$TMP/f.xml'; printf '%s' '$(mkfield Keenotesp)' >\"\$UI_XML\"; }; nuke_type_field Keep && echo ok || echo failed" || true
check "nuke_type_field fails when the field never reads what was typed" grep -q '^failed$' "$OUT"
run_qa "$OUT" -- "ash() { :; }; sleep() { :; }; ui_snapshot() { UI_XML='$TMP/f.xml'; printf '%s' '$(mkfield Keep)' >\"\$UI_XML\"; }; nuke_type_field Keep && echo ok || echo failed" || true
check "nuke_type_field passes when the field reads the typed text" grep -q '^ok$' "$OUT"

# The REAL app row from a bench dump: icon (desc = label), CheckBox (the only clickable node), label.
cat >"$TMP/nuke-realrow.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0">
<node text="Calendar" class="android.widget.EditText" clickable="true" checkable="false" checked="false" bounds="[44,1566][1036,1720]" />
<node text="" class="android.view.View" clickable="false" checkable="false" checked="false" bounds="[44,1780][1036,1930]">
<node text="" class="android.view.View" content-desc="Calendar" clickable="false" checkable="false" checked="false" bounds="[88,1797][198,1907]" />
<node text="" class="android.widget.CheckBox" clickable="true" checkable="true" checked="false" bounds="[861,1787][993,1919]" />
<node text="Calendar" class="android.widget.TextView" clickable="false" checkable="false" checked="false" bounds="[242,1819][429,1885]" />
</node></hierarchy>
XML
run_qa "$OUT" -- "WORK='$TMP'; write_ui_state; python3 '$TMP/uistate.py' boxxy '$TMP/nuke-realrow.xml' Calendar; python3 '$TMP/uistate.py' checked '$TMP/nuke-realrow.xml' Calendar" || true
check "uistate boxxy taps the row's CheckBox (not the icon labelxy finds), and checked reads it" \
  test "$(tr '\n' '|' <"$OUT")" = "927 1853|false|"

# The fakescan helpers send exactly one quoted payload and exactly one empty clear, and clear is a
# no-op when nothing was ever set (a release run must not touch the property at all).
nfs() { : >"$NLOG"; run_qa "$OUT" NLOG="$NLOG" -- "ash() { echo \"\$*\" >>\"\$NLOG\"; }; $1" || true; tr '\n' '|' <"$NLOG"; }
check "nuke_fakescan_set quotes the payload" test "$(nfs 'nuke_fakescan_set qa-nuke-key-183')" = "setprop debug.nudge.fakescan 'qa-nuke-key-183'|"
check "nuke_fakescan_clear restores the camera after a set" \
  test "$(nfs 'nuke_fakescan_set k >/dev/null; nuke_fakescan_clear')" = "setprop debug.nudge.fakescan 'k'|setprop debug.nudge.fakescan ''|"
check "nuke_fakescan_clear with nothing set sends nothing" test -z "$(nfs 'nuke_fakescan_clear')"

# The dump readers, against a canned Nuke screen: a chip row (Two selected), a search box that holds
# the same words as a row, two app rows with checkboxes, and the "Lock code for" row.
cat >"$TMP/nuke-ui.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0">
<node text="" class="android.view.View" clickable="true" content-desc="Nuke is off. 2 apps ready." bounds="[0,100][1080,300]" />
<node text="" class="android.widget.Button" clickable="true" content-desc="Lock code for: 15 min" bounds="[600,400][1000,500]" />
<node text="Two" class="android.view.View" clickable="true" selected="true" bounds="[0,600][200,700]" />
<node text="One" class="android.view.View" clickable="true" selected="false" bounds="[250,600][450,700]" />
<node text="Keep Notes" class="android.widget.EditText" bounds="[0,800][1080,900]" />
<node class="android.view.View" clickable="true" bounds="[0,950][1080,1050]">
  <node text="Keep Notes" class="android.widget.TextView" bounds="[100,950][600,1050]" />
  <node text="" class="android.widget.CheckBox" checkable="true" checked="true" bounds="[900,950][1000,1050]" />
</node>
<node class="android.view.View" clickable="true" bounds="[0,1100][1080,1200]">
  <node text="Calendar" class="android.widget.TextView" bounds="[100,1100][600,1200]" />
  <node text="" class="android.widget.CheckBox" checkable="true" checked="false" bounds="[900,1100][1000,1200]" />
</node>
</hierarchy>
XML
ui() { run_qa "$OUT" -- "write_ui_state; python3 \"\$WORK/uistate.py\" $1 '$TMP/nuke-ui.xml' '$2'" || true; tr -d '\n' <"$OUT"; }
check "uistate prefix: the Home Nuke card (clickable, description starts with Nuke)" test "$(ui prefix Nuke)" = "540 200"
check "uistate prefix: the Lock code for row" test "$(ui prefix 'Lock code for: ')" = "800 450"
check "uistate checked: a ticked app row" test "$(ui checked 'Keep Notes')" = "true"
check "uistate checked: an unticked app row (the search box with the same words is ignored)" test "$(ui checked 'Calendar')" = "false"
check "uistate selected: the selected chip" test "$(ui selected Two)" = "true"
check "uistate selected: an unselected chip" test "$(ui selected One)" = "false"
check "uistate labelxy: the row label, never the search box holding the same words" test "$(ui labelxy 'Keep Notes')" = "350 1000"
printf '%s' '<node text="Your code is locked for 15 more min. Scan again after that." />' >"$TMP/snack.xml"
check "ui_has_re matches the refusal snackbar regex" \
  run_qa "$OUT" -- "UI_XML='$TMP/snack.xml'; ui_has_re 'Your code is locked for .*\\. Scan again after that\\.'"
rc=0; run_qa "$OUT" -- "UI_XML='$TMP/snack.xml'; ui_has_re 'Nuke is off\\.'" || rc=$?
check "ui_has_re rejects a different message" test "$rc" = 1
check "case_nuke_profiles and case_nuke_timer are defined" run_qa "$OUT" -- "declare -F case_nuke_profiles case_nuke_timer"

# ─── 9. 1.31.1: nuke-row-tap and challenge-ime ──────────────────────────────────
echo "nuke-row-tap, challenge-ime:"
# namexy lands on the NAME in both row shapes: 1.31.0's (the name its own small node, only the box
# clickable) and 1.31.1's (the whole row one checkable node), and never on the box.
cat >"$TMP/nuke-mergedrow.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0">
<node text="Calendar" class="android.widget.EditText" clickable="true" checkable="false" checked="false" bounds="[44,1566][1036,1720]" />
<node text="" class="android.view.View" clickable="true" checkable="true" checked="true" bounds="[44,1780][1036,1930]">
<node text="" class="android.view.View" content-desc="Calendar" clickable="false" checkable="false" checked="false" bounds="[88,1797][198,1907]" />
<node text="Calendar" class="android.widget.TextView" clickable="false" checkable="false" checked="false" bounds="[242,1819][429,1885]" />
<node text="" class="android.view.View" clickable="false" checkable="false" checked="false" bounds="[861,1787][993,1919]" />
</node></hierarchy>
XML
uix() { run_qa "$OUT" -- "WORK='$TMP'; write_ui_state; python3 '$TMP/uistate.py' $1 '$2' '$3'" || true; tr -d '\n' <"$OUT"; }
nx="$(uix namexy "$TMP/nuke-realrow.xml" Calendar)"
check "uistate namexy on the 1.31.0 row: a point on the name (the icon's desc node comes first and is left of the box too)" \
  bash -c "read -r x y <<<'$nx'; (( x < 861 && y > 1780 && y < 1930 ))"
nx="$(uix namexy "$TMP/nuke-mergedrow.xml" Calendar)"
check "uistate namexy on the 1.31.1 merged row: left of the box, inside the row" \
  bash -c "read -r x y <<<'$nx'; (( x < 861 && y > 1780 && y < 1930 ))"
check "uistate checked on the merged row reads the ROW's state (the row is the checkable node)" \
  test "$(uix checked "$TMP/nuke-mergedrow.xml" Calendar)" = "true"

# The typed-code dialog, with the numbers the bench read on 1.31.0 (Hard, 32/48, keyboard top 1224).
cat >"$TMP/challenge.xml" <<'XML'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0">
<node text="" class="android.widget.FrameLayout" clickable="false" bounds="[100,77][980,1300]">
<node text="Strict Mode locked" class="android.widget.TextView" bounds="[265,253][815,341]" />
<node text="BdDse-CFsDe-kU8EJ-SD4dq-k65vY-3D6Rw-7HNjJ-K7HVE-ZcNbj-EBQ" class="android.widget.TextView" bounds="[166,500][914,700]" />
<node text="Unlock code" class="android.widget.TextView" bounds="[180,760][400,800]" />
<node text="BdDseCFsDekU8EJSD4dqk65vY3D6Rw7H" class="android.widget.EditText" clickable="true" bounds="[166,775][914,975]" />
<node text="32/48" class="android.widget.TextView" bounds="[166,992][263,1036]" />
<node text="" class="android.view.View" clickable="true" bounds="[313,1102][705,1234]"><node text="I changed my mind" class="android.widget.TextView" bounds="[340,1140][680,1196]" /></node>
<node text="" class="android.view.View" clickable="true" bounds="[727,1102][914,1234]"><node text="Unlock" class="android.widget.TextView" bounds="[760,1140][880,1196]" /></node>
</node></hierarchy>
XML
check "uistate code: the shown code without its dashes (48 characters)" \
  test "$(uix code "$TMP/challenge.xml" -)" = "BdDseCFsDekU8EJSD4dqk65vY3D6Rw7HNjJK7HVEZcNbjEBQ"
check "uistate tapbottom: the touch target's bottom (the clickable parent), exact label only ('Unlock code' comes first)" \
  test "$(uix tapbottom "$TMP/challenge.xml" Unlock)" = "1234"
check "uistate tapbottom: the other button too" \
  test "$(uix tapbottom "$TMP/challenge.xml" 'I changed my mind')" = "1234"
check "uistate rootbottom: the dialog window's bottom" test "$(uix rootbottom "$TMP/challenge.xml" -)" = "1300"

# ime_top / dialog_window_sim against a `dumpsys window windows` cut from the 1.31.0 bench run.
cat >"$TMP/win-ime.txt" <<'TXT'
WINDOW MANAGER WINDOWS (dumpsys window windows)
  Window #3 Window{a9cb472 u0 InputMethod}:
    mAttrs={(0,0)(fillxfill) gr=BOTTOM CENTER_VERTICAL sim={adjust=pan} ty=INPUT_METHOD fmt=TRANSPARENT
    mGivenContentInsets=[0,1147][0,0] mGivenVisibleInsets=[0,1147][0,0]
    mFrame=[0,77][1080,2160] last=[0,77][1080,2160]
    isVisible=true
  Window #4 Window{29d329c u0 dev.astraedus.nudge/com.astraedus.nudge.MainActivity}:
    mAttrs={(0,0)(wrapxwrap) gr=CENTER sim={adjust=pan} ty=APPLICATION fmt=TRANSPARENT wanim=0x10302ff
    mFrame=[100,77][980,1300] last=[100,77][980,1300]
    isVisible=true
  Window #5 Window{d6a55ea u0 dev.astraedus.nudge/com.astraedus.nudge.MainActivity}:
    mAttrs={(0,0)(fillxfill) sim={adjust=pan forwardNavigation} ty=BASE_APPLICATION wanim=0x10302fe
    isVisible=true
TXT
sed 's/isVisible=true/isVisible=false/' "$TMP/win-ime.txt" >"$TMP/win-noime.txt"
winq() { run_qa "$OUT" -- "ash() { cat '$1'; }; $2" || true; tr -d '\n' <"$OUT"; }
check "ime_top: the InputMethod window's top + its given content inset (77 + 1147)" \
  test "$(winq "$TMP/win-ime.txt" ime_top)" = "1224"
check "ime_top: empty when the keyboard window is not visible" test -z "$(winq "$TMP/win-noime.txt" ime_top)"
check "dialog_window_sim: the wrap-content dialog window's mode, not the activity's" \
  test "$(winq "$TMP/win-ime.txt" dialog_window_sim)" = "adjust=pan"

# case_nuke_row_tap's verdict: the name tap must flip the box. A stateful fake row: a name tap
# toggles it only when ROW=fixed (1.31.1), never when ROW=broken (1.31.0).
rowcase() { # fixed|broken -> "<rc>|<final state>"
  printf 'false' >"$TMP/row.state"
  run_qa "$OUT" -- "
    nuke_preflight() { return 0; }; nuke_ensure_off() { return 0; }; nuke_search() { return 0; }
    ui_wait_text() { return 0; }; ui_snapshot() { :; }; shot() { :; }; go_home() { :; }; sleep() { :; }
    ui_xy() { [[ \"\$1\" == checked ]] && cat '$TMP/row.state'; }
    ui_tap_xy_mode() { [[ '$1' == fixed && \"\$1\" == namexy ]] || return 0
      local v; v=\$(cat '$TMP/row.state'); if [[ \$v == true ]]; then printf false; else printf true; fi >'$TMP/row.state'; }
    nuke_set_ticked() { printf '%s' \"\$2\" >'$TMP/row.state'; }
    case_nuke_row_tap; echo \"rc=\$?\"; trap - EXIT" || true
  printf '%s|%s' "$(sed -n 's/^rc=//p' "$OUT")" "$(cat "$TMP/row.state")"
}
check "nuke-row-tap PASSES when a name tap ticks the row, and leaves it as found" test "$(rowcase fixed)" = "0|false"
check "nuke-row-tap FAILS on the 1.31.0 row (name tap does nothing), and leaves it as found" test "$(rowcase broken)" = "1|false"

# challenge_ime_check's verdict, from the geometry alone: 1.31.0's numbers fail, a fitted dialog passes.
imecheck() { # dialog_bottom button_bottom -> "<rc>|<taps>"
  : >"$NLOG"
  run_qa "$OUT" NLOG="$NLOG" -- "
    ui_snapshot() { :; }; shot() { :; }; sleep() { :; }; ui_tap_edittext() { return 0; }
    challenge_type() { echo \"typed \${#1}\" >>\"\$NLOG\"; }; ime_top() { echo 1224; }; dialog_window_sim() { echo adjust=x; }
    ui_tap_text() { echo \"tap \$1\" >>\"\$NLOG\"; }
    ui_xy() { case \"\$1\" in code) echo BdDseCFsDekU8EJSD4dqk65vY3D6Rw7HNjJK7HVEZcNbjEBQ ;; rootbottom) echo $1 ;; tapbottom) echo $2 ;; esac; }
    challenge_ime_check Unlock 36 strict; echo \"rc=\$?\"; trap - EXIT" || true
  printf '%s|%s' "$(sed -n 's/^rc=//p' "$OUT")" "$(tr '\n' ',' <"$NLOG")"
}
check "challenge_ime_check FAILS on 1.31.0's geometry (dialog bottom 1300, buttons 1234, keyboard 1224)" \
  bash -c "[[ '$(imecheck 1300 1234)' == 1\|* ]]"
check "challenge_ime_check PASSES when the dialog and both buttons end above the keyboard; types 36 then 12, then taps Unlock" \
  test "$(imecheck 1224 1180)" = "0|typed 36,typed 12,tap Unlock,"

# case_challenge_ime: the Nuke half runs on a debug build only (release: SKIP 77, no setprop).
ccase() { # debug|release [strict rc] -> "<rc>|<log>"
  : >"$NLOG"
  run_qa "$OUT" NLOG="$NLOG" -- "
    go_home() { :; }; sleep() { :; }
    challenge_ime_strict() { echo strict >>\"\$NLOG\"; STRICT_NOTE=s; return ${2:-0}; }
    challenge_ime_nuke() { echo nuke >>\"\$NLOG\"; NUKE_NOTE=n; return 0; }
    ash() { if [[ \"\$1 \$2\" == 'dumpsys package' ]]; then
        [[ '$1' == debug ]] && echo '    flags=[ DEBUGGABLE HAS_CODE ]' || echo '    flags=[ HAS_CODE ]'
      else echo \"ash \$*\" >>\"\$NLOG\"; fi; }
    case_challenge_ime; echo \"rc=\$?\"; trap - EXIT" || true
  printf '%s|%s' "$(sed -n 's/^rc=//p' "$OUT")" "$(tr '\n' ',' <"$NLOG")"
}
check "challenge-ime on a RELEASE build: Strict half runs, Nuke half SKIPPED (rc 77), no setprop" \
  test "$(ccase release)" = "77|strict,"
check "challenge-ime on a DEBUG build: both halves, rc 0" test "$(ccase debug)" = "0|strict,nuke,"
check "a Strict half failure is a FAIL, not a SKIP" test "$(ccase release 1)" = "1|strict,"

# nuke_search reads the row's label off the screen, case-insensitively: Keep's 2026-11-17 update
# renamed it "Keep Notes", and the hand-typed default "Keep notes" then found no row at all.
cat >"$TMP/nuke-search.xml" <<'XML'
<hierarchy><node text="Keep" class="android.widget.EditText" bounds="[44,700][1036,850]" />
<node text="Keep Notes" class="android.widget.TextView" bounds="[242,919][483,985]" /></hierarchy>
XML
run_qa "$OUT" -- "ash() { :; }; sleep() { :; }; ui_tap_edittext() { return 0; }; nuke_type_field() { return 0; }
  nuke_hide_keyboard() { :; }; ui_snapshot() { UI_XML='$TMP/nuke-search.xml'; }
  nuke_search 'Keep notes'; echo \"label=\$NUKE_LABEL\"" || true
check "nuke_search: NUKE_LABEL is the device's spelling ('Keep Notes'), whatever case was configured" \
  grep -qx 'label=Keep Notes' "$OUT"
run_qa "$OUT" -- "ash() { :; }; sleep() { :; }; ui_tap_edittext() { return 0; }; nuke_type_field() { return 0; }
  nuke_hide_keyboard() { :; }; ui_snapshot() { UI_XML='$TMP/nuke-search.xml'; }
  nuke_search 'Calendar'; echo \"label=\$NUKE_LABEL\"" || true
check "nuke_search: a label not on screen falls back to the configured one (the read then fails loudly)" \
  grep -qx 'label=Calendar' "$OUT"

run_qa "$OUT" -- 'for d in Easy Medium Hard; do challenge_chip "$d"; echo; done' || true
check "challenge_chip: the Settings chip labels, lengths read from StrictModeChallenge's constants" \
  test "$(tr '\n' '|' <"$OUT")" = "Easy (12)|Medium (24)|Hard (48)|"

# challenge_ime_strict leaves Strict Mode OFF whatever happens (the 2026-11-20 gate run that failed
# mid-dialog left the bench locked on Hard). A stateful fake Settings screen: the row turns ON with a
# plain tap, OFF only through "Unlock"; CHECK=pass makes the dialog check unlock it, CHECK=fail does not.
strictcase() { # start(on|off) check(pass|fail) -> "<rc>|<final state>|<log>"
  printf '%s' "$([[ $1 == on ]] && echo true || echo false)" >"$TMP/strict.state"
  : >"$NLOG"
  run_qa "$OUT" NLOG="$NLOG" -- "
    nudge_route_home() { :; }; scroll_to_text() { return 0; }; ui_wait_text() { return 0; }
    nuke_hide_keyboard() { :; }; ui_snapshot() { :; }; ui_has() { return 1; }; sleep() { :; }
    ui_tap_edittext() { return 0; }; shot() { :; }
    ui_xy() { case \"\$1\" in checked) cat '$TMP/strict.state' ;; selected) [[ \"\$2\" == 'Medium (24)' ]] && echo true || echo false ;;
      code) echo BdDseCFsDekU8EJSD4dqk65vY3D6Rw7HNjJK7HVEZcNbjEBQ ;; esac; }
    ui_tap_text() { echo \"tap \$1\" >>\"\$NLOG\"
      if [[ \"\$1\" == 'Lock my settings (Strict Mode)' && \$(cat '$TMP/strict.state') == false ]]; then printf true >'$TMP/strict.state'; fi
      if [[ \"\$1\" == Unlock ]]; then printf false >'$TMP/strict.state'; fi; return 0; }
    challenge_type() { echo \"typed \${#1}\" >>\"\$NLOG\"; }; challenge_keys() { echo \"keys \${#1}\" >>\"\$NLOG\"; }
    challenge_ime_check() { echo check >>\"\$NLOG\"; CHALLENGE_NOTE=c
      [[ '$2' == pass ]] && { printf false >'$TMP/strict.state'; return 0; }; return 1; }
    challenge_ime_strict; echo \"rc=\$?\"; trap - EXIT" || true
  printf '%s|%s|%s' "$(sed -n 's/^rc=//p' "$OUT")" "$(cat "$TMP/strict.state")" "$(tr '\n' ',' <"$NLOG")"
}
check "challenge-ime strict half PASS: ends with Strict off and the difficulty restored" \
  test "$(strictcase off pass)" = "0|false|tap Settings,tap Hard (48),tap Lock my settings (Strict Mode),tap Lock my settings (Strict Mode),check,tap Medium (24),"
check "a failed Unlock (keyboard up) is a FAIL, and the clean-up still turns Strict off (whole code, counter read with the keyboard down)" \
  test "$(strictcase off fail)" = "1|false|tap Settings,tap Hard (48),tap Lock my settings (Strict Mode),tap Lock my settings (Strict Mode),check,tap Lock my settings (Strict Mode),keys 48,tap Unlock,tap Medium (24),"
check "a bench left in Strict Mode is unlocked FIRST, and is not re-locked at the end" \
  test "$(strictcase on pass)" = "0|false|tap Settings,tap Lock my settings (Strict Mode),keys 48,tap Unlock,tap Hard (48),tap Lock my settings (Strict Mode),tap Lock my settings (Strict Mode),check,tap Medium (24),"

# An empty row read saves its evidence (screen + dump) instead of leaving only "got ''".
readcase() { # checked-value -> "<printed>|<log>"
  : >"$NLOG"
  run_qa "$OUT" NLOG="$NLOG" -- "
    nuke_search() { NUKE_LABEL='Keep Notes'; }; ui_wait_text() { return 0; }
    qa_evidence() { echo \"evidence \$1\" >>\"\$NLOG\"; }
    printf '%s' '$1' >'$TMP/read.val'
    python3() { cat '$TMP/read.val'; }
    printf 'v=%s\n' \"\$(nuke_read_ticked 'Keep notes')\"; trap - EXIT" || true
  printf '%s|%s' "$(sed -n 's/^v=//p' "$OUT")" "$(tr '\n' ',' <"$NLOG")"
}
check "nuke_read_ticked: a read value passes through with no evidence" test "$(readcase true)" = "true|"
check "nuke_read_ticked: an EMPTY read saves evidence and still prints ''" test "$(readcase '')" = "|evidence nuke-read-empty,"

# challenge_type's miss path runs under `set -u` (a stale variable name there aborted a bench run).
run_qa "$OUT" -- "ash() { :; }; sleep() { :; }; ui_wait_text() { return 1; }; qa_evidence() { echo \"evidence \$1\"; }
  challenge_type abc 3/48; echo \"rc=\$?\"; trap - EXIT" || true
check "challenge_type: a counter miss is a clean FAIL (rc 1) with evidence, not a shell abort" \
  bash -c "grep -qx 'rc=1' '$OUT' && grep -q 'evidence challenge-counter-miss' '$OUT' && grep -q 'typed 3 characters' '$OUT'"

# After a profile chip tap the Nuke screen is at the top, and the FOCUSED search field, now off
# screen, stays in the dump as [0,0][0,0]. nuke_search must scroll then, not take y=0 as "on screen".
cat >"$TMP/nuke-top.xml" <<'XML'
<hierarchy><node text="Apps to nuke" class="android.widget.TextView" bounds="[44,1639][1036,1705]" />
<node text="Keep" class="android.widget.EditText" focused="true" bounds="[0,0][0,0]" /></hierarchy>
XML
printf top >"$TMP/scroll.state"
run_qa "$OUT" -- "sleep() { :; }; ui_tap_edittext() { return 0; }; nuke_type_field() { return 0; }; nuke_hide_keyboard() { :; }
  ash() { [[ \"\$1 \$2\" == 'input swipe' ]] && { printf scrolled >'$TMP/scroll.state'; }; return 0; }
  ui_snapshot() { if [[ \$(cat '$TMP/scroll.state') == top ]]; then UI_XML='$TMP/nuke-top.xml'; else UI_XML='$TMP/nuke-search.xml'; fi; }
  nuke_search 'Keep notes'; echo \"label=\$NUKE_LABEL\"" || true
check "nuke_search: an off-screen focused field ([0,0][0,0]) is scrolled into view, and the row's label is read" \
  bash -c "grep -qx scrolled '$TMP/scroll.state' && grep -qx 'label=Keep Notes' '$OUT'"

# take_lock must adopt a lock its OWN session already holds under another owner label, and keep
# refusing (with the exact rerun line) a lock held by anyone else. Uses the REAL device-lock.sh with
# a throwaway state dir (DEVICE_LOCK_STATE_DIR), never the real Pixel lock. Liveness anchors on the
# nearest ancestor whose comm is DEVICE_LOCK_ANCHOR_COMM, so a symlink named qaanchor stands in for
# the Claude session: every lock call below shares that one pid, exactly like agents in one session.
DL="$HOME/bin/device-lock.sh"
if [[ -x "$DL" ]]; then
  ln -s "$(command -v bash)" "$TMP/qaanchor"
  # The inner script runs in a CHILD bash: forked subshells inherit comm qaanchor and would each
  # become their own anchor. The trailing `:` stops the outer bash exec-ing it away.
  cat >"$TMP/lockcase.sh" <<'LC'
. "$QA"
eval "$LC_SETUP"
QA_RERUN_ARGS='all'; LOCK_OWNER=device-qa-new
take_lock; echo "owner=$LOCK_OWNER held=$LOCK_HELD"; trap - EXIT
LC
  lockcase() { # <holder-setup snippet>; leaves the take_lock result in $OUT
    rm -rf "$TMP/locks"
    env -i PATH="$SHIMS:/usr/bin:/bin" HOME="$TMP/home" DEVICE_LOCK_STATE_DIR="$TMP/locks" \
      DEVICE_LOCK_LOG="$TMP/locks.log" DEVICE_LOCK_ANCHOR_COMM=qaanchor DEVICE_LOCK_BIN="$DL" \
      QA="$QA" LC_SETUP="$1" "$TMP/qaanchor" -c "bash '$TMP/lockcase.sh'; :" >"$OUT" 2>&1 || true
  }
  lockcase "'$DL' acquire pixel --owner earlier-probe >/dev/null"
  check "take_lock: a lock held by this SAME session under another owner is adopted, not released by us" \
    bash -c "grep -qx 'owner=earlier-probe held=0' '$OUT' && grep -q 'adopting' '$OUT'"
  sleep 60 & FOREIGN=$!
  lockcase "'$DL' acquire pixel --owner foreign-probe --pid $FOREIGN >/dev/null"
  kill "$FOREIGN" 2>/dev/null
  check "take_lock: a lock held by a DIFFERENT session is refused, never adopted, with the rerun line" \
    bash -c "! grep -q 'adopting' '$OUT' && ! grep -q '^owner=' '$OUT' && grep -q 'rerun: QA_LOCK_OWNER=foreign-probe scripts/device-qa.sh all' '$OUT'"
  lockcase "true"
  check "take_lock: a free lock is acquired normally under our own owner and released by us" \
    bash -c "grep -qx 'owner=device-qa-new held=1' '$OUT' && ! grep -q 'adopting' '$OUT'"
else
  echo "  skip - take_lock tests (no device-lock.sh)"
fi

echo
echo "$pass passed, $fail failed"
[[ "$fail" -eq 0 ]]

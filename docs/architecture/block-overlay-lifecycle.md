# Block overlay lifecycle, the walk-away path, the daily pass, and the HOLD mode

Covers `BlockOverlayActivity`'s lifecycle invariant (the delay only runs while you are looking at it),
the "I changed my mind" walk-away write path that feeds every stat, the daily 2-minute escape hatch
rendered on every overlay, the redirect-app bubble on every block screen, and `BlockMode.HOLD`, the
block whose timer only runs under a thumb.
**Read before touching `ui/overlay/`, `ui/redirect/`, `RecordWalkAwayUseCase`, `HoldProgress`/`HoldTarget`,
`EmergencyPass*`, `RedirectAppPolicy`, or before adding a block mode.**

## Block overlay lifecycle — the delay only runs while you are looking at it (fixes #8)

Fix for [#8](https://github.com/astraedus/nudge/issues/8): the delay could be bypassed by tabbing out and back in. `BlockOverlayActivity` is `singleInstance` in its own task with an empty `taskAffinity`, so pressing Home mid-countdown only **stopped** it — the activity stayed alive in the background. The countdown ran as a plain `LaunchedEffect(Unit) { while (…) { delay(1000L); … } }`, which is **not** frame-gated (only recomposition pauses; `delay()` keeps running). The timer therefore hit zero invisibly while the user was on the launcher, called `onComplete()` → `passthroughManager.grant(pkg)` + `finish()`, and the next entry into the app hit `shouldSkipForegroundEvaluation` and opened with **zero** delay. The same stale background task is why the reporter saw the overlay/timer "persist" after tabbing out.

**Invariant: the delay only progresses while the overlay is actually on screen, and leaving the overlay abandons the attempt entirely.** Three layers, outermost first:

- **Finish on stop** — `BlockOverlayActivity.onStop()` clears `NudgeAccessibilityService.isOverlayActive` and `finish()`es, guarded by `!isFinishing` (the normal completion paths — `onTimerComplete` / `navigateHome` / emergency pass — already finished us) and `!isChangingConfigurations` (**a rotation must not dismiss a live block**). Home, a recents switch or screen-off therefore dismiss the overlay; the next entry into the blocked app is evaluated fresh and gets a fresh FULL delay. This also permanently removes the orphaned-overlay-task case that `isOverlayBypassedByForeground` exists to paper over.
- **Lifecycle-gated tickers** — both countdowns run inside `lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED)` (`DelayContent`, `BreathingContent`), covering the `onPause`→`onStop` gap. `repeatOnLifecycle` **cancels and restarts from the top**, so all countdown state is `remember`ed OUTSIDE the block and a pause resumes rather than restarts. Uses `androidx.lifecycle.compose.LocalLifecycleOwner` (NOT the deprecated `androidx.compose.ui.platform` one); `repeatOnLifecycle` resolves from the existing `lifecycle-runtime-compose:2.8.7`, which carries `lifecycle-runtime-ktx` as an **api** dependency — no new Gradle dep needed.
- **Defensive grant** — `onTimerComplete()` only calls `passthroughManager.grant()` when `lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)`. A countdown that somehow completed while backgrounded finishes without opening the app.
- **Exactly-once completion** — `onComplete()` sits after the countdown loop *inside* the `repeatOnLifecycle` block, so once the count has reached zero a pause/resume cycle would fall straight through the loop and fire it again. `DelayContent` guards it with an `AtomicBoolean.compareAndSet` (this path runs only with "Ask before opening" off, see below). Not reachable today (`onTimerComplete` always `finish()`es, so the activity never returns to RESUMED after completing) — but `onComplete` **grants passthrough**, and this path must not depend on an invariant that lives in another file.
- `BreathingContent` additionally accumulates elapsed time **per visible segment** (`advanceBreathingElapsed`/`breathingProgress`/`isBreathingComplete`, pure + unit-tested in `BreathingElapsedTest`) instead of measuring `now - startTime` from one timestamp — otherwise wall-clock time spent away from the overlay would still count toward completion. The accumulator clamps at zero so a backwards clock jump cannot rewind progress.
- **The breathing screen's clock (1.40.0, #213)** is frame-based: `rememberBreathingClock` adds each visible frame to that accumulator, so the wait ends on its exact second (it used to be checked once per 4 s phase, which made a 5 s wait take 8 s). `BreathPacer` (pure, `BreathPacerTest`) fits whole breaths of about 8 s into the wait, so it always ends on an out-breath, and turns elapsed time into breath size, phase and seconds left. `BreathingBloom` draws them. The composable takes a `clock` so screenshot tests can pin a moment.
- **A finished wait asks, it does not open (1.40.0, #213, "Ask before opening", on by default).** On DELAY, HOLD, BREATHING and MIRROR the centre turns into "Still want it?" and `ContinueButton` appears above "I changed my mind". On the first three it takes the place of the line under the centre (`ContinueSlot`, which has the button's height from the start and keeps the line's own), on MIRROR the exits are anchored to the bottom, so the leave button never moves under a finger. `onComplete` (the pass grant) runs from that tap only, once (`AtomicBoolean` in `ContinueButton`). Leaving, Home and Back from the question are the same walk-away as during the wait, and the question waits as long as it takes. MIRROR keeps the camera open while it asks and closes it on Continue. `BlockOverlayActivity` reads `NudgePreferences.askBeforeOpening` before the first frame and hands it to the four bodies as `askFirst`; off, each calls `onComplete` itself when the wait ends. Turning it off is a weakening (`LockedToggle.ASK_BEFORE_OPENING`, and an axis of `ImportedSettingsWeakening`). HARD_BLOCK and Nuke have no wait and no question. Pinned by `LeaveButtonContractTest`.
- **Known cosmetic**: rotation recreates the activity, and countdown state is `remember` (not `rememberSaveable`), so the timer restarts at full length. Errs toward *more* delay, never less.
- **Device-verified** (Pixel 3, 15s DELAY rule on Keep): Home mid-count → wait past the would-be expiry → return shows a fresh full delay with no passthrough grant in logcat; Home → immediate return shows 15/15, not a continued count; rotation mid-count keeps `BlockOverlayActivity` resumed.

### A block that ends under its screen ([#170](https://github.com/astraedus/nudge/issues/170))

A block screen up at 22:59 under a 22:00-23:00 rule used to stay up past 23:00, and "Use for 2
minutes" there spent the day's one pass on a block that was already over. Now the screen closes at
its block's end:

- **The end travels with the block.** `handleDecision` puts `BlockDecision.Block.endsAt` in
  `EXTRA_ENDS_AT`: the earlier of the window's end and, for a spent daily limit, the next local
  midnight. A daily-limit block on a rule that is on all the time has no `until` but still gets an
  end. A daily limit spent mid-session reaches the same `handleDecision` (`enforceExhaustedBudget`),
  so it gets the midnight end too. Absent means nothing on a clock ends this block. The two
  auto-kick cooldown launches (app and web) set none: a cooldown's countdown is its own end.
- **`scheduleBlockEnd` waits, `OverlayLifecycle.onBlockEnded` decides.** The wait is a
  `lifecycleScope` coroutine under `repeatOnLifecycle(STARTED)`, re-reading the wall clock every time
  it resumes or elapses (`BlockInForce.msUntil`; `delay` runs on uptime, so a clock set back would
  otherwise close it early). It is NOT on `mainHandler`: a new delivery's `CancelPendingFailSafe`
  clears every message there. `onBlockEnded` refuses when the token is stale (a newer block was
  delivered; its end is its own), after a walk-away or a fullscreen hand-off, while finishing or
  destroyed, or below STARTED. That last one is invariant #8's: a stopped overlay is already finished
  by `onStopped`, and the end must not be a second finish behind it.
- **The close is a finish WHILE RESUMED**, which pops the app underneath forward. That pop is the
  thing the walk-away avoids (#26), and here it is wanted: it fires a real window event, the service
  evaluates that arrival afresh, and if another rule covers the app its block is launched
  (`BlockLaunchGuard`'s fingerprint lets a different rule's block through). If none does, the user is
  back in their app. No pass is granted, so this path cannot skip a rule still in force. Log line:
  `block ended under the overlay, closing back into the app`.
- **The pass is spent only while the block is in force.** `onUsePass` asks the pure
  `BlockInForce.isInForce(endsAt, now)`; `OverlayLifecycle.onEmergencyPassTapped(inForce)` gives
  `UseEmergencyPass + Finish` while it is, and otherwise closes like the end and keeps the pass (log
  line `daily pass not spent, the block had already ended`).

Tests: `BlockInForceTest` (L1), `OverlayLifecycleBlockEndTest` (L3), the `EXTRA_ENDS_AT` wiring
contract in `ScheduleBoundaryTriggerPathTest`, and `schedule-end-overlay` in `scripts/device-qa.sh`
(L6, real clock). Known edge: a block ending under a second after its launch can meet the service's
same-package debounce on the pop, and the arrival is then not re-evaluated. A second rule that also
covers the app then waits for the next window event; not covered by a test.

## The walk-away path — "I changed my mind" (2026-08-20)

`navigateHome()` is the terminal path for the button on every overlay and for the back button. It is the ONLY writer of `userChangedMind = true`, so it is the sole source of the home screen's "Walked Away" tile and of every number on the Willpower insight page. It had no owner and no voice; both defects were silent, which is why the report arrived as "it just doesn't count".

- **The write is a `@Singleton` use case, not a coroutine the activity spawns.** `domain/usecase/RecordWalkAwayUseCase.kt`. The old code did `CoroutineScope(Dispatchers.IO).launch { … }` inline: created per tap, parented to nothing, referenced by nothing, on an activity that `finish()`es microseconds later — a promise nobody held. Worse, `launch` without a `CoroutineExceptionHandler` propagates to the thread's default handler, so a Room/SQLite failure here would have **killed the process** and with it the accessibility service; losing one stat row must never stop blocking. The singleton scope carries a `SupervisorJob` + a handler that logs, and it outlives the activity by construction.
- **It logs, unconditionally, both ways** (`walk-away recorded package=… mode=…` / `walk-away NOT recorded: insert failed`). Without this, "the row never appeared" and "the row appeared and the tile did not move" are indistinguishable from a device — the same trap that cost a release cycle on the PiP work.
- **Going home uses `GLOBAL_ACTION_HOME`, not a HOME intent.** `startActivity(HOME)` then `finish()` was a race: this activity is singleInstance in its own task with an empty taskAffinity, so finishing pops back to the task underneath — the blocked app. That is the backlog item "'I changed my mind' can leave the user inside the blocked app". `NudgeAccessibilityService.requestGoHome()` is dispatched by the system, does not race our `finish()`, and is not subject to background activity-start restrictions; it is already how `EmergencyPassManager`, `AutoKickExecutor` and `StrictModeGuardActivity` leave an app. The HOME intent remains the fallback for when the service is not connected.
- **Exactly one event per attempt** — a `walkedAway` `AtomicBoolean.compareAndSet` gate, because the button and the back button both land here. Verified on device: a triple tap and a back press each produce exactly one row.
- **Never grants passthrough.** Turning around is not permission to enter — the next attempt gets a fresh, full block. (`onTimerComplete`, i.e. waiting it out, is the only path that may grant.) Guarded by `BlockOverlayWalkAwayContractTest`.
- **The row shape is a cross-file contract.** A walk-away row carries `wasBlocked = true` **and** `userChangedMind = true`, i.e. one confrontation can be TWO rows. Every "Blocked" number therefore counts `wasBlocked && !userChangedMind` — `UsageEvent.isShownConfrontation` in memory, `AND userChangedMind = 0` in the DAO — and flipping `wasBlocked` here silently starts under-reporting. Until 1.17.2 only the insight screens applied that correction, so the home tile and the Today widget read a walk-away as two blocks (device: 210 blocked / 29 walked away for 181 real confrontations). Pinned by `RecordWalkAwayUseCaseTest.buildEvent` + `BlockedCountSemanticsContractTest`.
- **Tests**: `RecordWalkAwayUseCaseTest` (row shape incl. every block mode, blank package, timestamp bucket, single insert, failure logged not thrown, success logged) and `BlockOverlayWalkAwayContractTest` — a SOURCE-level test, in the same spirit as `ContentFilterAssetTest` testing the shipped asset: the activity is not JVM-testable and the bug was not in any value, it was in the shape of the code, so the test fails on any future edit that reaches for a throwaway `CoroutineScope(…)` to write a stat, hand-rolls the go-home intent, drops the once-only gate, or grants passthrough while walking away.
- **Device-verified** (Pixel 3 / Android 12, clean installs): release v1.13.0 (vc41) 3/3 rule-DELAY walk-aways recorded and landed on the launcher, home tiles reading Blocked 6 / Walked Away 3 off exactly those rows (that "6" is the double-count above, recorded here before it was understood as a bug; the same run reads Blocked 3 from 1.17.2 on); debug build 3/3 on the rule path plus the auto-kick **cooldown** overlay (the "post-lockout" repro) and the daily-pass-available layout.

> **Diagnosing "the counter didn't move", start with the DB, not the tile.** The debug build is `run-as`-able: `adb shell "run-as dev.astraedus.nudge cat databases/nudge.db" > /tmp/n.db` **plus the `-wal`** (a fresh DB's whole schema can still be sitting in the WAL — the bare `.db` will look like an empty 4KB file), then `sqlite3 /tmp/n.db "select … from usage_events"`. Two ADB gotchas that will otherwise waste a cycle: `am force-stop dev.astraedus.nudge` **disables the accessibility service** (force-stop is the one event AOSP actively strips the component from `ENABLED_ACCESSIBILITY_SERVICES` for; `adb install -r` was observed to need the same re-enable, but note that is the ADB dev-install path and NOT what a Play in-place update does, `onPackageUpdateFinished` clears the crashed set and rebinds, see `ops/routes/nudge/research/service-resilience-audit-2026-09-06.md`) — re-enable with `settings put secure enabled_accessibility_services …` + `accessibility_enabled 1` and re-check `dumpsys accessibility`), and because `allowBackup=true` a reinstall can silently **restore an old cloud backup** over your clean slate, rules and all.


### The "click twice" race: `GLOBAL_ACTION_HOME` does not stop the pop underneath it ([#26](https://github.com/astraedus/nudge/issues/26))

Three reporters, every time: tap "I changed my mind" on a block overlay, land back on the blocked app instead of the launcher, and the block fires again as if the tap never happened. A second tap always got them out. The bench Pixel 3 never reproduced it once, across every device session run against it: the reproduction is device and launcher timing, not logic.

`navigateHome()` used to dispatch `GLOBAL_ACTION_HOME` and call `finish()` on the very next line. `BlockOverlayActivity` is `singleInstance` in its own task with an empty `taskAffinity`, so `finish()` pops straight back to the task underneath, which is the blocked app's task. `GLOBAL_ACTION_HOME` is dispatched asynchronously: it is a request to the platform, not an instruction that completes before the next line runs. On a device where the launcher wins that race, nothing goes wrong. On a device where the finish's pop wins, the blocked app's window genuinely resurfaces, fires a real `TYPE_WINDOW_STATE_CHANGED`, for a real foreground app, with the overlay already gone and `isOverlayActive` already false. The 1000ms `DEBOUNCE_MS` is long past, because the user was sitting on the overlay reading it, so every gate in the service says "evaluate this app" and the block re-arms over an app the user had just declined. The second tap "works" only because by then the launcher has caught up and is where the pop lands.

**The foreground check alone cannot fix this.** At the instant the phantom window event fires, the blocked app really IS in front, and there is no stale foreground to compare against, no package name lying about where it is. What is missing is not information about where the user is, it is that the service does not know a departure is already in flight. That is why this lives in the same gate as [#31](https://github.com/astraedus/nudge/issues/31) rather than as a second, narrower patch: both questions collapse into "is this decision still about where the user is going to be", and #26 needs the half of that answer that comes from the walk-away path itself, not from the accessibility stream.

`navigateHome()` no longer calls `finish()`. In order, it now: records the walk-away, clears the overlay-active flag, arms `blockLaunchGuard.onWalkAwayStarted(passthroughPackage)` **before** dispatching the go-home (armed after would miss a resurfacing window event landing on the very next frame), dispatches `GLOBAL_ACTION_HOME` (falling back to a `HOME` intent when the service is not connected), and schedules `scheduleWalkAwayFinish()`. `onStop()` now does the actual `finish()`, once the launcher has genuinely stopped this activity: a finish issued from the background pops nothing forward, because there is no visible transition left to interrupt. Arming the walk-away tells the service, through `BlockLaunchGuard`'s pending `WalkAway`, that a departure for that package is in flight: if that same package's window resurfaces before the transition completes, `BlockLaunchGate.decide` returns `DROP_WALK_AWAY_IN_FLIGHT` instead of `LAUNCH`, and the phantom re-block that used to reach `BlockOverlayActivity` never gets there.

`WALK_AWAY_FINISH_FAILSAFE_MS = 1200` covers the other failure direction: a `GLOBAL_ACTION_HOME` the platform accepted and never honoured, which would otherwise strand the user on an overlay whose buttons have already fired. If that fail-safe finish ever runs, it reproduces the old bug's pop on purpose, as a last resort, so it must land while the gate is still suppressing the block it would cause. It is deliberately **shorter** than `BlockLaunchGate.WALK_AWAY_TRANSITION_MS` (1500ms), and `BlockOverlayLaunchContractTest` pins the inequality between the two constants directly rather than leaving it to a comment, because the relationship spans two files and a comment living in only one of them is exactly how it would drift unnoticed.

The window a walk-away arms closes on evidence, not the clock. `BlockLaunchGate.walkAwayAfter` drops it the moment a foreground signal proves the transition happened: `ForegroundSignal.Home` closes it outright, and any *other* app's window closes it too, since that is proof the departure completed by a different route. The one signal that must NOT close it is the blocked app's own window matching the armed package, since that is precisely the resurfacing #26 is about. `ForegroundSignal.OwnUi` also leaves it open, deliberately: the overlay finishing is itself Nudge UI on its way out, and its own dying window event arrives before the transition it is waiting for. Closing on it would make the window last approximately zero milliseconds and quietly restore #26.

**Deferring the finish made `walkedAway` per-delivery.** That `AtomicBoolean` used to be latched for the life of the activity, which was correct only because `navigateHome` finished immediately: a re-delivered block always arrived on a fresh instance. Now the activity stays RESUMED for up to 1200ms, so a block for a DIFFERENT package delivered through `onNewIntent` inside that window renders on this same instance, and a latched flag would leave its "I changed my mind" and its back gesture both dead. On a `HARD_BLOCK`, which has no completion path, that is not a lost stat, it is a user with no way off the screen. `render` therefore resets it, and drops the previous attempt's pending fail-safe, exactly as it already resets `renderToken`. This cannot double-count one attempt: the only delivery that could be the SAME attempt is one for the same package, and `BlockLaunchGate.WALK_AWAY_TRANSITION_MS` refuses those for 1500ms, longer than the 1200ms this activity can survive a walk-away. The two constants were paired for the race above; they carry this too.

Pinned by `BlockLaunchGateTest` (every branch of `decide` and `walkAwayAfter` in isolation), `BlockLaunchGuardReplayTest` (the reported sequence replayed through the real `EventClassifier` and `SittingTracker`, with a counterfactual proving the pre-fix rule really does launch on it, plus the fail-safe-timing case and the false-positive suite for the shade, the active keyboard, the framework package and a permission dialog), and `BlockOverlayLaunchContractTest` (source-level: the window is armed before `goHome()` runs, `navigateHome` no longer calls `finish()` inline, and the two timing constants stay in the right order), and `BlockOverlayWalkAwayContractTest`'s "a re-delivered block gets a fresh walk-away budget and fresh timers" (that `render` resets the once-only flag and cancels the stale fail-safe, and that `onNewIntent` reaches `render` so the reset actually applies to a re-delivery). Device QA for this fix is pending; the ordering that produces #26 is device and launcher timing the bench Pixel 3 has never shown, which is why the reproduction lives in the replay test instead.

### Walking away from a WEBSITE leaves the page, not just the screen ([#78](https://github.com/astraedus/nudge/issues/78))

**The trap.** A web block (a rule's website, or the content filter) covers the BROWSER, and its only exit was the walk-away's go-home. Going home does not touch the browser: the tab stays on the blocked URL, `HARD_BLOCK` never grants a pass, so the next time the browser came forward the service read the same URL bar and blocked again. Chrome restores tabs through a force-stop and Brave restores its last tab, so the reporter's browser was blocked on every launch until Nudge was switched off (a content-filter false positive, "cnc machine" under strict keywords, made it a trap with nothing to apologise for). The assumption that leaving clears the offending state holds for an app and is false for a tab.

**The exit.** `navigateHome` passes `escapeBrowser` (the RAW `EXTRA_PASSTHROUGH_PACKAGE`, which only the two web launch sites set) to `OverlayLifecycle.onWalkAwayRequested`. For a web block with no redirect choice that returns `Effect.LeaveBlockedPage(browser, fallback)` in the slot `GoHome` takes, and the activity starts `ACTION_VIEW about:blank`, `setPackage(browser)`, `Browser.EXTRA_APPLICATION_ID = our package`, `FLAG_ACTIVITY_NEW_TASK`. The user lands in the same browser on a blank page. Every choice is argued in `domain/block/WebBlockEscape.kt`; in short: `about:blank` needs no network, can never itself be blocked (no domain, so `WebDomainGate` says UNREADABLE), and Chromium explicitly accepts it from an external app (`ExternalIntentUrlChecker`'s safe exceptions, the `about` scheme on `IntentDispatcher`); the app id makes Chromium replace the tab it opened for us last time instead of piling up blank tabs. `GLOBAL_ACTION_BACK` was rejected: it only reaches the browser once the overlay is gone, so the page is on screen while it is processed, and on a tab with no history Chromium's back minimises the browser and keeps the tab, the very restored-tab case reported.

**No walk-away window on this exit, deliberately.** The window suppresses blocks for the package being left; here that package is the destination. If the browser comes forward still on the blocked URL it must be blocked on that event (fail closed), never let through for 1.5s. `OverlayLifecycleGuardTest` pins this against the real guard, with the pre-fix effect list as the counterfactual (`DROP_WALK_AWAY_IN_FLIGHT` over the page).

**Not looping.** Failing closed alone could loop: a browser that accepts the intent and ignores it would bounce the user between the block and the browser. `WebBlockEscape` (process singleton) remembers the last escape; the SAME block (browser + domain) delivered again within `ESCAPE_VERIFY_MS` (3s) marks that browser's escape as failed, and the next walk-away from it runs the fallback (window armed, then home: exactly the pre-#78 walk-away). One-shot, so a mis-read costs one trip home and the escape is tried again after. The fallback also runs when the intent cannot be started (a browser without an `about:` filter throws `ActivityNotFoundException`), and the walk-away fail-safe after an escape goes home first instead of finishing, because finishing would pop the browser forward on the page.

**What it does not do.** The redirect bubble still wins (the user named a destination), so a web block left through the bubble keeps its tab; the next block's "Go Back" clears it. The blocked tab itself is not closed, only no longer the front one: picking it from the tab switcher blocks again, which is correct. Backing out of our blank tab closes it (Chromium closes a tab an external app opened), which re-selects the previous tab; if that is the blocked one, the next launch blocks and escapes again. Nuke's block on a browser is an app block (no passthrough extra) and still goes home.

Pinned by `WebBlockEscapeTest` (L1: the decision matrix, and the neutral page against the shipped content-filter asset, the keyword lists and `WebDomainGate`), `OverlayLifecycleTest` + `OverlayLifecycleGuardTest` (L3: exact effect lists, the fallback order, the escape fail-safe, the fail-closed property with its counterfactual) and `WebBlockEscapeContractTest` (the activity wires it: the raw extra, the effect executed, the intent's shape). Whether Chrome and Brave really land on the blank tab is L6, and logcat is its oracle: `web walk-away: leaving the page in <browser>` on every dispatched escape, `web walk-away: escape did not take in <browser>` when the same block came straight back (a failed or spurious re-block), and `last escape did not take, going home this once` on the fallback.


## ONE CONFRONTATION PER ARRIVAL — what a `wasBlocked` row means ([#36](https://github.com/astraedus/nudge/issues/36))

> Read this before adding any block path, any overlay launch site, or anything that writes to `usage_events`.

The report was *"Statistics page registered 2500 interventions on one day when baseline is a couple of hundred usually"*, on v1.17.1. 2500 is not a double count; at a second or two per round it is about two hours of a loop, and it needs no finger on the screen.

**The structural cause is that "show an overlay" and "record an intervention" had one answer between them.** Every gate in this subsystem — `BlockLaunchGate.decide`, `isGenuineBypass`, the walk-away window, the foreground check — decides whether an overlay may be SHOWN, and each is correct about that. `handleDecision` then wrote a `UsageEvent` for every launch those gates allowed, so the count inherited a rule that was never about counting. Any mechanism that could put the overlay back up on its own also put a row in the database, once per iteration, forever.

There are several such mechanisms and they are all legitimate behaviour:

| Mechanism | What happens |
|---|---|
| **The overlay is stopped without finishing** (screen off, or the blocked app's task re-fronting on a device whose launcher loses that race) | `onStop` clears `isOverlayActive` and `finish()`es. The app resumes underneath and fires a genuine `TYPE_WINDOW_STATE_CHANGED`. Every gate is telling the truth — a real app really is in front with no overlay up — and the 1-second debounce was already defeated, because `clearOverlays(nudgePackage, "block_overlay_active")` moved `lastPackage` to Nudge. So it blocks again, and the overlay it puts up is stopped again. |
| **Re-delivery starves the bypass rule** | A second block for the same target reaches the `singleInstance` activity through `onNewIntent`, which never re-runs `onResume`. `onOverlayLaunched` used to reset `windowShown` to false for an overlay that was on the screen, and nothing could ever set it back — so after `OVERLAY_SETTLE_MS` every trailing window event from the app underneath read as a bypass, each one worth a fresh evaluation and a fresh row, every three seconds. |
| **A dying overlay clears a live one's state** | An overlay finishing from `onStop` has its `onDestroy` run AFTER the replacement instance's `onResume`. `onOverlayDismissed()` cleared unconditionally, wiping the live overlay's pending state and handing the newly blocked app's start-up windows straight back to the bypass rule. |
| **The walk-away fail-safe pops the app back** | `WALK_AWAY_FINISH_FAILSAFE_MS` (1200ms) deliberately reproduces #26's pop when a `GLOBAL_ACTION_HOME` is accepted and never honoured. Armed only at the tap, the suppression window (`WALK_AWAY_TRANSITION_MS`, 1500ms) leaves 300ms for the pop, the app's resume and its window event to all land — on precisely the slow devices that reported #26. Past that the block re-armed, and counted. |

Fixing those four leaves the structure that guarantees a fifth. So the fix is an invariant over the OUTCOME, and the four mechanisms are fixed underneath it:

> **A `wasBlocked` row for target T may be written only if, since the previous row for that same confrontation, the foreground genuinely left T.**

- **The state lives in `BlockLaunchGuard`** (which already owns foreground, walk-away and pending-overlay) and **the decision is pure in `BlockLaunchGate`** (`Arrival`, `confrontationKey`, `isNewConfrontation`, `arrivalAfterConfrontation`, `arrivalAfterSignal`), so the whole matrix is a JVM test instead of a device session.
- **A departure is**: `ForegroundSignal.Home`; a different app's `AppWindow`; Nudge's own MAIN app window; a screen-off. It is **not** our own block overlay, the notification shade, a keyboard, a framework popup, a PiP bubble, or nothing at all. The first two come off the classified signal. The other two cannot: a screen-off is a broadcast and never enters the accessibility stream, and *every* Nudge window is `OwnUi` — the block overlay, the Strict Mode guard, the PiP explainer, and the overlay TASK's first window, which arrives ~600ms early carrying the framework class `android.widget.FrameLayout`. Letting `OwnUi` end an arrival would mean the overlay's own appearance re-opened the arrival it belongs to, which is the loop itself. So both are reported explicitly through `BlockLaunchGuard.onDeparture`, and the "is this Nudge's own app?" question is asked **positively, by exact class** (`isOwnMainAppWindowEvent`), never as "Nudge and not the overlay".
- **A confrontation's identity is what the user ran into**, not who was blocked from re-entry: attributed package + feature key + web domain (`confrontationKey`). That is why a second blocked site in one Chrome sitting counts again (the domain changed) while sitting on one blocked site counts once, and why a Reels block after a completed whole-app block is its own entry. The feature in that key is the DECIDING RULE's (`BlockDecision.Block.feature`, via `BlockLaunchGate.identityOf`), never the path's: a whole-app rule surfaced by the Shorts detector is the same confrontation as the same rule surfaced by the foreground path ([#131](https://github.com/astraedus/nudge/issues/131)).
- **The ceiling is a hard cap, not an eviction policy.** `MAX_COUNTED_CONFRONTATIONS_PER_ARRIVAL = 32` refuses further new keys inside one arrival. Remembering only the last N keys would bound what we store and leave the rows unbounded — an evicted key looks new again next time round — which is a tidier data structure and the same bug. The cap is what makes the count unable to explode under a mechanism nobody has thought of yet.
- **ENFORCEMENT IS NOT TOUCHED.** The claim sits in `handleDecision` *after* `launchBlockOverlay` and *after* grayscale, and refuses only the row. Someone still sitting in a blocked app should go on meeting the block; what must not go on is the number rising for a confrontation they never walked into. `BlockOverlayLaunchContractTest` pins that ordering at source level, because it is invisible in any value.
- **The loop still says so, once.** The invariant makes the count safe whatever fires, and therefore makes the mechanism invisible — the symptom that used to arrive as "2500 interventions" now arrives as nothing at all. `launchBlockOverlay` counts ATTEMPTS (not launches: a run the gate keeps dropping writes no rows and is exactly where the next loop would hide) and logs ONE `w`-level `block overlay launch storm` line per storm, naming the target, the attempt count, the decisions seen, the foreground and the pending-overlay state. One line, not one per event: a loop firing every second would otherwise push the surrounding evidence out of logcat.

### The pending overlay is a claim about a BLOCK, not about a package ([#50](https://github.com/astraedus/nudge/issues/50))

The second mechanism in that table has a twin, and it is the one that reaches the user. `PendingOverlay` was the answer to "is an overlay for this package still on its way to the screen", and `Decision.DROP_ALREADY_PENDING` read it as "so this launch is a duplicate". Those are the same sentence only while the pending record describes the block the new launch would show.

1.17.3 device QA: a Keep rule whose daily limit was already exceeded shows the **"Daily limit reached"** hard block; the user taps "Go Back", raises the limit in Nudge, cold-launches Keep — and meets **the same stale screen**, while logcat shows the fresh evaluation computing a non-blocking `DELAY` with 17 minutes remaining and the launch refused as `DROP_ALREADY_PENDING`. A further Home → relaunch showed the correct 5s delay, which is the settle window expiring rather than anything working.

The ordering that produces it is this table's own second row wearing a different hat: the daily-limit clock launches at an instance that is **already RESUMED**, so the delivery arrives through `onNewIntent`, `onResume` never runs again, nothing can report the overlay shown, and the record sits at `windowShown = false` for the full `OVERLAY_SETTLE_MS` under an activity the user is looking at.

`PendingOverlay` now carries a `decisionKey` (`BlockLaunchGate.decisionFingerprint`: the confrontation's identity, plus the block mode, plus whether it is the daily-limit variant), and a launch is a duplicate only while the fingerprint matches. Nothing that TICKS is in it — a countdown in a fingerprint would make every re-launch look new and hand this table's whole problem back. A re-delivery keeps the on-screen overlay's id and `windowShown` and adopts the NEW fingerprint, because that is the block it is about to render. Full reasoning, the two rejected alternatives (a rule-change flow, the record's age), and the test list: `foreground-detection.md`, *"Already pending" has to mean the SAME BLOCK*.

### A pending overlay can be BURIED, and then it is re-shown, not dropped ([#143](https://github.com/astraedus/nudge/issues/143))

`PendingOverlay` had one meaning for two different situations: *the screen will show this any moment* and *nothing will ever show this*. The second is a trampoline launcher. Cold-launching Google Camera under a Delay rule on the bench Pixel 3 (Android 12), 5/5:

```
.553  ATM   START BlockOverlayActivity                 <- our launch; its record is created
.556  ATM   wm_new_intent / set_resumed BlockOverlay   <- ...in its own task, brought to front
.605  ATM   wm_task_to_front Camera task               <- CameraLauncher re-fronts ITS task (REQUEST_PERMISSIONS)
.609  ATM   wm_create_activity GrantPermissionsActivity
.945  nudge block overlay bypassed by foreground switch, re-evaluating package=...permissioncontroller
2.012 nudge block overlay launch dropped target=...GoogleCamera reason=DROP_ALREADY_PENDING
```

The overlay record is never created on the client (no `onCreate`, no `onResume`), so nothing reports it shown, and nothing finishes it either: it sits in a background task. The service evaluated correctly at both events: the permission dialog's window really is a bypass, and Camera coming back really is a block. The gate refused the block anyway, as a "duplicate" of an overlay nobody would see. It reproduced on v1.23.0 and v1.23.1, so it is not a regression from #131.

The fix is evidence, not a timer. `BlockLaunchGate.pendingOverlayAfterSignal` marks an unshown pending overlay `displaced` the moment ANOTHER app's `AppWindow` comes forward. That is the departure evidence every rule in this file already uses, so it is not Camera-specific: any launcher that bounces through another app's window during its cold start buries the overlay the same way. Then:

- **`decide` answers the same block for a displaced overlay with `Decision.RESHOW_HIDDEN`**, and asks it *below* the walk-away and foreground checks, unlike `DROP_ALREADY_PENDING`. A re-show puts an overlay on screen, so it must never drag a buried overlay over an app the user really moved on to. A DIFFERENT block (#50) still launches afresh, and a displaced overlay past `OVERLAY_SETTLE_MS` falls back to an ordinary launch.
- **`launchBlockOverlay` re-shows through the same `startActivity`.** `singleInstance` brings the existing overlay task forward, and on the device the never-created record is then created and resumed. It marks the overlay active again. It reports no new wall to the bounce check-in and makes no new pending overlay: same id and same block, with only the settle window restarted (`pendingOverlayAfterReshow`).
- **One tap is still one row (#131).** The displacing window also ends the arrival (`arrivalAfterSignal`), so a re-show would otherwise look like a fresh confrontation. The pending record keeps the arrival as it stood BEFORE the displacement (`displacedArrival`). `BlockLaunchGuard.onOverlayReshown` merges it back (`arrivalAfterReshow`), so `handleDecision`'s ordinary `claimConfrontation` finds the tap already counted. It is a merge rather than a restore because the original claim runs on the IO scope and can land on either side of the displacement.
- **`isGenuineBypass` also says yes for the target's own window over a displaced overlay.** A displacing event that did not go through the bypass branch (a verified content change, a floating window) would otherwise leave `isOverlayActive` up, and Camera's return would be swallowed as "still starting up under its overlay".

Walk-away and Delay completion are untouched: both act on an overlay that reached the screen (`windowShown = true`), and a shown overlay is never displaced.

Tests: `TrampolineLaunchReplayTest` (L2, `camera-cold-trampoline-pending-drop.jsonl` through the real classifier, guard, gate and engine; asserts a re-show after the permission dialog and one row in both claim orders, with the pre-fix gate on the same events as the counterfactual) and `BlockLaunchGateTest` (the displacement, decide and re-show functions branch by branch, including the class test that nothing but another app's window displaces).

### A block buried by its OWN app is re-asserted by the arrival check (2026-11-02)

#143's displacement needs ANOTHER app's window. Google Docs' first launch after an install buries the Hard block with its own: `NewMainProxyActivity` (the trampoline) starts `HomescreenActivity` in the same task, after our `startActivity`. Measured on the bench Pixel 3 under an All apps Hard rule, main-latest 97ad2e4: 3 escapes in 9 first launches, later launches blocked every time. Two shapes, both proven by the `wm_*` events in the same run's logcat (header of `docs-first-launch-trampoline-buries-overlay.jsonl`):

- **M2, the overlay was shown, then finished under the re-block.** The overlay resumes at +0.42 s, Docs' trampoline fronts `HomescreenActivity` at +0.43 s, the server stops the overlay at +1.46 s, and the bypass branch reads Homescreen and re-launches at +1.51 s. `singleInstance` delivers that START as `wm_new_intent` to the SAME instance, whose queued `onStop` then finishes it (+1.52 s, `OverlayLifecycle.onStopped`). The re-block reached an instance on its way out.
- **M1, the overlay never resumed.** The trampoline's window is the target's own, so it is neither a bypass nor a displacement; the re-block is swallowed under `isOverlayActive` or refused as `DROP_ALREADY_PENDING` for an overlay nobody will draw.

Both end the same way: no further `TYPE_WINDOW_STATE_CHANGED` ever says "Docs is in front", so no event-driven rule can catch it. That is why this one IS a timer, gated on evidence:

- Every launch and re-show arms a numbered check (`BlockLaunchGuard.armArrivalCheck`), posted `OVERLAY_ARRIVAL_CHECK_MS` (1.5 s) later on the main handler. The overlay resumes about 230 ms after START and the trampoline lands inside 1.1 s, so 1.5 s is after both.
- The check reads `rootInActiveWindow`'s package. Only the blocked app itself in front is a rescue (`ArrivalVerdict.RESCUE`). Our overlay, the launcher, another app or a dialog is `NOT_BURIED`; an unreadable window is `UNVERIFIED` and never acts; a check for a launch a later one replaced is `SUPERSEDED`; Home or another app's window ends the watch (`MOVED_ON`).
- A rescue is a FRESH evaluation, never a replay: it marks an unshown pending overlay displaced (`pendingOverlayAfterRescue`, so the gate answers `RESHOW_HIDDEN`, not `DROP_ALREADY_PENDING`), applies `AppWindow(target)`, drops `isOverlayActive`, resets the debounce and calls `evaluateForegroundPackage`. A completed Delay or a pass is answered by its grant, so a rescue never re-blocks an app the user was let into.
- At most `MAX_ARRIVAL_RESCUES` (2) per stay, then one `log.w` and nothing more: a device where the check is wrong costs two launches, not a loop. `claimConfrontation` keeps it one row.

Tests: `OverlayArrivalCheckTest` (L1: the verdict matrix, the watch lifecycle with a class test over every `ForegroundSignal`, and the rescue turning a refused re-block into a re-show) and `OverlayArrivalReplayTest` (L2: the committed capture through the real classifier, guard, gate and engine with the platform's effects scripted; the counterfactual without the check ends with nothing on screen, the M1 shape with the overlay window withheld, the reversed order where the overlay lands after Homescreen and the check stands down, and the cap).

Not covered: the QA report's Firefox case (the default-browser role dialog). The dialog is another app's window and IS read as a bypass; its dismissal sends no window-state event, so nothing re-evaluates Firefox. It did not reproduce on the bench (8/8 blocked, 4 under CPU load) and is tracked as foreground detection, not overlay arrival.

Tests: `InterventionCountReplayTest` (every mechanism above replayed through the real classifier, guard and gate, each asserting ROWS — with the launch count on the same run as the counterfactual, since one row per allowed launch is literally what the old code did; plus the arrival matrix over every departure kind × every block kind, and the dated 100-iteration regression), `ArrivalAndStormGateTest` (the pure functions, branch by branch), `BlockOverlayLaunchContractTest` (the claim's position, the single row writer, the two reported departures, the storm log, the fail-safe re-arm).

## The redirect apps — better apps on every block screen (v1.20.0, a list since #197)

> Read before changing the bubbles, the picker, `RedirectAppPolicy`, or anything that renders a block body.

The owner's request: *"redirect you to a more useful app, like Wikipedia or a to-do list app... a single
app like that."* Since [#197](https://github.com/astraedus/nudge/issues/197) it is a short ordered list
("no reason why we can't do multiple redirects instead of just one"). Every block screen
`BlockOverlayActivity` renders (`HardBlockContent` incl. the daily-limit variant, `DelayContent` incl. the
auto-kick cooldown, `HoldContent`, `BreathingContent`, `MirrorContent`, `NukeBlockContent`) carries the
`RedirectAppBubbles` slot between its message and its primary button:

- **None saved**: ONE empty bubble, a dashed ring with a vector `+`, "Pick a better app". Tap or long-press
  opens the picker.
- **One saved**: the single bubble exactly as before #197, icon, name and "Go here instead".
- **Two to four saved**: one centred row of the same 64dp bubbles, in the order picked, each 68dp wide with
  only the name under it. **Tap leaves for that app.** Long-press (600ms, `REDIRECT_LONG_PRESS_MS`, longer
  than the platform's ~400ms so a hesitant tap still opens the app; haptic tick) on any of them opens the
  picker. Each bubble shares the row by weight, so a phone narrower than 360dp shrinks them rather than
  pushing the last one off screen.
- **The cap is four** (`RedirectAppPolicy.MAX_APPS`): a block body has 32dp padding a side, which leaves
  296dp on a 360dp phone, and 4 × 68dp + 3 × 8dp gaps = 296dp exactly. It is also the four the All apps
  block's "Open an allowed app" row shows. Gallery frame `blockOverlay_hardBlock_redirectApps_360dp` is that
  case at 1.3x font scale.
- The picker is multi-select (a checkbox per row, the rule editor's pattern). A tap saves at once and adds
  the app at the END of the list; unticking removes it; at the cap the unticked rows are disabled. "Done"
  closes it, as does back or a swipe, with nothing to lose.
- One GLOBAL list, not per rule. **Stored in two DataStore strings** (`RedirectAppPref`): the FIRST app in
  the 1.32.1 key `redirect_app_package`, the rest comma-separated in `redirect_app_packages_more`. So the
  upgrade needs no migration (a 1.32.1 choice simply reads as a list of one) and a downgrade is safe (an old
  build reads and writes only the first key; if it removed the app, the list reads as empty).
  **Device-local**: not in the backup format, like the Nuke list, because a package chosen on one phone may
  not exist on the next, so there is nothing for export/import to round-trip. Settings → Personalize →
  "Redirect apps" (supporting text: "None", the one name, or "Wikipedia +2") opens the same picker, so the
  feature can be found without first being blocked.

### A tap on the bubble IS a walk-away, through the one walk-away path

The bubble calls `navigateHome(redirectPackage = …)`, the same gated method the button and the back
gesture call, and `OverlayLifecycle.onWalkAwayRequested` returns the button's effect list exactly, with
`Effect.LaunchRedirectApp(pkg)` in the slot `Effect.GoHome` would take:

`RecordWalkAway` → `MarkOverlayInactive` → `ArmWalkAwayWindow` → **`LaunchRedirectApp`** → `ScheduleFailSafeFinish`

So everything the walk-away section above guarantees holds unchanged: one `RecordWalkAway` per delivery
(the bubble, the button and back share ONE budget, in either order), which means the usual TWO
`usage_events` rows per walk-away (`wasBlocked` + `userChangedMind`, see the row-shape note above) and never
a third; the #26 window armed BEFORE anything leaves; no passthrough grant; no inline `finish()`. The
redirect app's window arriving is a genuine departure (`BlockLaunchGate.walkAwayAfter` closes on any other
app's window, and the arrival ends), and `onStop` finishes the overlay from the background exactly as it
does when the launcher lands. `launchRedirectApp` falls back to `goHome()` if the launch intent is gone or
the start throws: the walk-away is already recorded and the overlay marked inactive, so failing to leave
would strand the user on a spent block. The start is allowed by the background-activity-start rules because
the overlay is the foreground activity and the user just touched it.

### All apps blocks and the rule footer (groups spec 3.9)

- **One footer.** `RuleFooter(ruleName, until)` is the only place the "Rule: ..." line is printed; the hard, delay, hold and breathing bodies all render it (Nuke has no rule line). Under it, "Until 8:42 AM" appears for ANY block carrying `EXTRA_UNTIL`, in the device 12/24h format.
- **All apps (`EXTRA_ALL_APPS_*` extras present):** the rule line reads `RuleSummary.allAppsTitle(...)` ("All apps except Spotify, Maps": group names, then installed except-app labels). The redirect bubble is hidden; its slot holds `AllowedAppsRow` ("Open an allowed app", up to four installed + launchable icons, never the blocked package). The first frame shows `EXTRA_ALL_APPS_ALLOWED_PACKAGES` (the rule's own apps, then its allowed groups' hand-added apps); `fillInGroupMembers` then resolves the groups in `EXTRA_ALL_APPS_EXCEPT_GROUP_IDS` on the device (`DeviceGroupMembers`, off the main thread) and swaps in `AllAppsBlock.allowedPackagesOf`, so an app allowed through a category group is offered too. A failure keeps the first frame and never affects the block. A tap calls `navigateHome(redirectPackage = pkg)`, i.e. the redirect walk-away, so lifecycle, passthrough and stats are identical. No surviving icon = the row renders nothing. The daily pass is unchanged.
- Pure choices live in `OverlayBlockInfo` (L1: `OverlayBlockInfoTest`); the wiring is pinned by `RuleFooterContractTest`.

### Never an app Nudge would block: the loop the policy exists to prevent

`domain/redirect/RedirectAppPolicy` is pure and owns every decision; `RedirectAppRepository` only gathers
inputs (rules, group members, the Nuke list, PackageManager). Excluded, in the picker AND at render time:

- **Nudge itself** (opening Nudge is not a departure: its windows are `OwnUi`).
- **Every package an ENABLED rule targets**, directly or through a group, regardless of schedule or mode.
  "Allowed right now" would be a bubble that works at 8pm and loops at 10am.
- **The whole Nuke list**, whether or not Nuke is on, for the same reason.
- **The block's own packages**: the blocked app, and for a web block the browser the user is sitting in. A
  browser is a fine destination from an app block and a bypass from a web block inside that browser.

The saved list is re-resolved on every delivery (`RedirectAppPolicy.resolveAll`): an app that is
uninstalled, no longer launchable, or blocked/nuked since it was chosen is **skipped silently** and the
ones after it move up; none left → the empty state. Never a crash and never a door into another block.
The Settings row counts only the apps that survive the same check.

The write goes through `RedirectAppPolicy.sanitize` (`RedirectAppRepository.save`), never the raw request:
Nudge, rule targets and the Nuke list are never kept; an app NEW to the list must also be allowed on the
screen it was picked from (the browser of a web block is not offered there, so it cannot be picked there);
an app ALREADY saved survives a pick made where it is hidden, so picking a second app on a Chrome web block
does not silently drop Chrome chosen earlier in Settings. That is also why the picker's ticks come from
`RedirectAppRepository.selection()`, which is NOT narrowed by the block on screen. Saves are serialised by
the controller's write lock and each writes the newest selection, so two quick ticks cannot land out of
order.

The lookup runs on IO, never inside `render()`'s `runBlocking` (the 1.32.1 ANR fix, PR #201): the first
frame waits for it through `FirstFrameLookup.awaitWithin` for at most `REDIRECT_FIRST_FRAME_BUDGET_MS`
(300ms), which normally covers it, so the bubbles are right on the first frame; a slower answer fills them
in afterwards through `RedirectAppController.showWhenResolved`, unless the user already ticked or unticked
an app on this screen. Any exception is logged and rendered as the empty state: it can never stop a block
from showing.

**Package visibility**: the manifest declares `QUERY_ALL_PACKAGES`, so `getLaunchIntentForPackage` sees every
installed app on API 30+ and no `<queries>` entry is needed. Nothing here is above API 26.

### The picker: a ModalBottomSheet, and why that choice is the safety argument

The overlay is `singleInstance` with an always-enabled back callback that walks away (predictive back,
targetSdk 36), and its `onStop` abandons the block. The picker must not trip either. Options considered:

- **A separate picker Activity**: stops or pauses the overlay, and from a `singleInstance` task it lands in a
  different task, so `onStop` would abandon the block mid-pick and the arrival machinery would see a Nudge
  `OwnUi` window. Rejected.
- **An in-window panel**: shares the overlay's window, so the back gesture reaches the overlay's walk-away
  callback unless a `BackHandler` is layered on top and kept in sync with the panel. One forgotten condition
  and back walks away mid-pick. Rejected.
- **Material 3 `ModalBottomSheet`** (chosen): a separate DIALOG window owned by the overlay activity, with its
  own back dispatcher. While it is up, back (predictive or not) dismisses the sheet and nothing else; the
  overlay never sees it, never pauses, never stops, never finishes, and stays flagged active. A dialog window
  is `OwnUi` to the service, which is not a departure. Drag-to-dismiss and the scrim come for free.

**The timers hold still while the picker is open** (`PauseWhile`). Because the activity stays RESUMED under a
dialog, the countdown, the breathing exercise and the hold would otherwise keep running behind the scrim, and
a 15s delay could finish mid-pick and drop the user into the blocked app, the opposite of what they asked for.
`PauseWhile` caps the `LocalLifecycleOwner` the block body sees at STARTED while the picker is open, so every
`repeatOnLifecycle(RESUMED)` timer pauses through the mechanism issue #8 already built, with no change to any
timer. It only holds BACK (never raises a state), and the activity's own lifecycle, which the passthrough
grant gate reads, is untouched.

### Block bodies scroll only when they overflow (`overlayContentScroll`)

The bubble adds ~100dp to every body, and several were already within a few dp of a Pixel 3's usable height
with a daily-limit line, the daily pass and a rule footer showing; on a short Android 8 screen they clipped
top and bottom, "I changed my mind" included. Each body now sits in `wrapContentHeight(CenterVertically)` +
`verticalScroll`: centred while it fits, scrollable when it does not. Scrolling is ENABLED only when
`scroll.maxValue > 0`: an enabled scroll container claims a vertical drag past touch slop even when it cannot
move, which would cancel a HOLD whose thumb drifts. On a screen where the body fits, HOLD sees exactly the
input it saw before.

### The leave button (`LeaveButton`)

Every block body's way out is ONE shared composable, `LeaveButton`: a filled primary `Button`, at least 56dp
tall, `widthIn(max = 320.dp).fillMaxWidth()` (cap first, or the cap never bites), `titleMedium` label.
"I changed my mind" on Delay/Hold/Breathing, "Go Back" on the hard block, "Go home" on Nuke. It sits
directly under the centre visual, ABOVE the redirect bubble, the daily pass and the rule footer, so leaving
is the biggest and easiest target on the screen. On Delay and Hold the title sits
above the visual so the visual and the button stay together in the vertical middle. The countdown ring and
the `HoldTarget` are never the exit: on HOLD the centre is the press-and-hold that lets the user IN.
Layout only; every callback is the body's existing one. Pinned by `LeaveButtonContractTest`.

### Tests

- `RedirectAppPolicyTest` (L1): rule targets incl. groups and disabled rules, the excluded set, every
  `resolve` fallback (nothing saved, unlaunchable, blocked/nuked since, the block's own browser), picker
  filter/search/sort/dedupe; for the list, `resolveAll` order/skip/cap, `toggle` append/remove/cap and
  `sanitize` (never a rule target or Nuke entry, a saved app hidden on this block kept, a new one refused);
  and an invariant over every combination of rules × Nuke list × block that no picker row, no shown bubble
  and no saved list ever holds an excluded package, and no list exceeds the cap.
- `RedirectAppPrefTest` (L4): the stored format, blanks and repeats, clear-on-empty, both keys' stability,
  **the 1.32.1 upgrade** (a choice written the way 1.32.1 wrote it, through a real file-backed DataStore,
  reads as a list of one after reopening), the three downgrade cases (old read, old pick, old remove), and a
  save/change/remove round trip through a fresh DataStore instance.
- `FirstFrameLookupTest` (L1): the bounded first-frame wait, the late fill-in, a tick made while waiting
  not overwritten by the late answer, two quick ticks ending with both saved in order, a reopened picker
  ticking what the last tap saved, and a tick past the cap saving nothing.
- `RedirectAppsSummaryTest` (L1): the Settings row's "None" / name / "Name +N".
- `OverlayLifecycleTest` (L3): the redirect walk-away's exact effect list, never GoHome + launch, never a
  grant, one budget across bubble/button in either order, blank redirect = home.
- `OverlayLifecycleGuardTest` (L3, real guard): the declined app resurfacing mid-transition is dropped, the
  redirect app's window is a departure, and returning later is one new confrontation (with counterfactual).
- `RedirectAppContractTest` (source): the body list is DERIVED from the activity's `when (mode)` and every
  body takes and renders the slot; the tap goes through `navigateHome`; launch failure falls back home; the
  bubble/picker/controller never `startActivity`, `finish()`, record, grant or go home; the picker is a
  ModalBottomSheet; every body is inside `PauseWhile`; the cap never raises a state; scroll is enabled only on
  overflow. `BlockOverlayWalkAwayContractTest`/`BlockOverlayLaunchContractTest` now anchor on
  `navigateHome(` (a missing anchor made `substringAfter` return the whole file, which passed vacuously).

## Daily 2-minute pass (emergency escape hatch) — v1.9.0, made GLOBAL + 2min in v1.9.2

Opt-in escape hatch on the block overlays. **ONE 2-minute free window per rolling 24h across the WHOLE device** (v1.9.2 — was per-app, 1 minute). Using it on any app grants that app a 2-minute window AND locks the pass out for *every* app for 24h. Availability is governed **solely by its own Settings master toggle** — Strict Mode does NOT hide it (changed in v1.10.0; see "Strict Mode vs. the escape hatch" below).

- **`domain/emergency/EmergencyPass.kt`** — pure Kotlin. Ledger `parse`/`serialize` (format `pkg=epochMillis;…`, fails soft to empty map on malformed input, never throws) kept for **migration**: `globalLastUsed(usage)` takes the MAX timestamp across ALL entries, so a legacy per-app ledger is reinterpreted as one global last-used. `canUseGlobal(usage, now, cooldownMs)`, `nextAvailableGlobalMs(...)` (remaining lockout for the UI hint), `recordGlobal(now)` (collapses the ledger to a single `GLOBAL_KEY="*"` entry). Constants `PASS_DURATION_MS=120_000`, `LOCKOUT_MS=86_400_000`. Fully unit-tested (`EmergencyPassTest`, 22 cases incl. cross-app lockout + migration).
- **`service/EmergencyPassManager.kt`** (`@Singleton`) — modeled on `PassthroughManager`. In-memory `activeUntil: ConcurrentHashMap<pkg, Long>` — the active window stays **per-app** (pressing the pass on Instagram unblocks Instagram, not everything); only the lockout is global. Per-package `kickJobs` so a fresh grant replaces the prior timer. `isPassActive(pkg)` is the non-blocking hot-path check. `usePass(pkg)` opens the window, persists the global lockout (`prefs.recordEmergencyPassUsed(now)`), and schedules `delay(PASS_DURATION_MS) → remove → kickHome()` **only if `isGlobalEnabled`** (a scheduled kick must not fire while Nudge is globally disabled). `cancelAll()` cancels every window + pending kick (called on global-disable). `kickHome()` prefers `NudgeAccessibilityService.requestGoHome()` and falls back to a HOME intent. The active window is in-memory only — a restart ends the window (fail-safe toward re-blocking); only the lockout is persisted.
- **Prefs** (`NudgePreferences`): `emergencyPassEnabled` (bool, default **true**) + `emergencyPassUsage` (serialized ledger string) + `recordEmergencyPassUsed(now)` (overwrites the ledger with the single global entry — the lockout is global, no per-app merge).
- **Service integration** (`NudgeAccessibilityService`): `emergencyPassManager()` on the EntryPoint; in `evaluateForegroundPackage`, `if (isPassActive(pkg)) return` placed **before** the auto-kick-cooldown block so an active pass overrides cooldown too. When the window expires the scheduled kick sends the user home AND the next foreground event re-blocks normally (backstop).
- **UI**: `ui/overlay/EmergencyPassAction.kt` — the pure resolver **plus** one shared composable rendered by every overlay below the primary button: muted `TextButton` "Use for 2 minutes · once a day" when available; a **disabled/greyed** `TextButton` "Daily pass used · next in Xh" when spent (visible, not hidden); nothing otherwise. `internal fun resolveEmergencyPassState(packageName, passEnabled, usage, now, lockoutMs)` → `EmergencyPassUiState(canUse, locked, nextPassMs)` owns the **entire** decision (pseudo-package skip → toggle → `canUseGlobal`/`nextAvailableGlobalMs`); it is pure so it is JVM-tested (`EmergencyPassVisibilityTest`) instead of buried in the Activity. `BlockOverlayActivity` just calls it inside the existing `runBlocking` alongside the message pools (correct on first composition, no flash) and forwards the three fields. Rendered on ALL `BlockOverlayActivity` launch paths — rule blocks (`handleDecision`), auto-kick cooldown DELAY (`evaluateForegroundPackage`), and daily-limit HARD_BLOCK (`TimeRemainingHandler`) — since all set a real package and go through `render()`. Tap → `emergencyPassManager.usePass(pkg); finish()`, but only while the block is still in force (#170, `OverlayLifecycle.onEmergencyPassTapped`; see "A block that ends under its screen"). Settings master toggle under "Escape Hatch" (live under Strict Mode; enabling it is challenge-gated).
- **Strict Mode vs. the escape hatch (v1.10.0)** — Strict Mode used to hide the pass on overlays and freeze/grey the Settings toggle. That silently revoked an escape hatch the user had deliberately opted into, so the lock now bites where protection is actually WEAKENED instead: **`resolveEmergencyPassState` takes no strict-mode flag at all** (a regression would have to add the parameter back), and turning the toggle OFF→ON while Strict Mode is on requires the typed unlock challenge. Turning it ON→OFF strengthens protection and is always free. Policy lives in `domain/lock/SettingsWeakening.requiresUnlock(toggle, enable, strictModeEnabled)` with `LockedToggle` = { STRICT_MODE, EMERGENCY_PASS, CONTENT_FILTER, CONTENT_FILTER_STRICT_KEYWORDS } — the Settings-screen sibling of `RuleWeakening`.
- **Device-verified**: v1.9.0 (per-app 1min); v1.9.2 (global 2min button text, cross-app greyed lockout). v1.10.0 semantics change is unit-tested; device QA pending.

## HOLD, a block mode whose timer only runs under your thumb ([#35](https://github.com/astraedus/nudge/issues/35), v1.17.3)

> Read this before changing anything about how a timed block COMPLETES, or before adding a block mode.

A user wrote in on 2026-09-18 and left the same request as a Play review the same week: make the
unlock a press-and-hold. They cite Wall Habit. The owner agreed to this item and explicitly deferred
the other two on the issue (per-app hold durations, uninstall protection).

The first attempt (PR #45) built it as a short hold appended AFTER a DELAY or BREATHING timer, plus
a global "Hold to unlock" setting. That was the wrong shape, and the owner said so: *"it's meant to
be another option to do INSTEAD of the delay or breathing timer -- like instead of waiting 15
seconds, you have to be holding a button or pressing the screen for 15 or however many seconds
before you can use the app."* All of the bolt-on was removed; what survived is `HoldProgress`.

**So HOLD is a peer of HARD_BLOCK / DELAY / BREATHING, not a step attached to one.** The reason it
is worth a mode is not the gesture, it is what the gesture changes about the cost of entering.
A `DELAY`'s entire price is *waiting*, and waiting is something a thumb can pay while the person is
somewhere else entirely. A hold is the same seconds spent *choosing*, and **letting go is the cheap
action** — the direction every affordance in this app should point.

### Shape

- **`domain/hold/HoldProgress.kt`**, pure Kotlin, no Android, no Compose. `press` / `release` /
  `fraction` / `advance` / `reset`. `advance` returns true **exactly once** per completed hold and
  is the only thing between a sustained press and two passthrough grants. A release before
  completion abandons the attempt; a second `press` while already pressed RESTARTS from that moment,
  which is what makes time spent off-screen worthless (the same rule the countdown follows, issue
  #8). Unit-tested end to end in `HoldProgressTest`, because every interesting rule here is a rule
  about a gesture, and a gesture needs a finger and a stopwatch to observe on a device.
- **`ui/overlay/HoldTarget.kt`**, rendering and input only. It drives one `HoldProgress` from a
  `withFrameMillis` loop inside `repeatOnLifecycle(RESUMED)` and calls its callback when `advance`
  says the hold landed. One haptic tick at completion.
- **`ui/overlay/HoldContent.kt`**, the overlay body. Structurally `DelayContent` with the countdown
  swapped for the target: same app label and "X left today" line, same headline pool (including the
  user's own custom delay titles), same "I changed my mind", same daily pass, same rule footer.
  There is no ticker in it at all — the only thing that moves this block's time forward is a finger.
- **The duration is the rule's own `delaySeconds`.** Same column, same meaning, same picker, so a
  rule flipped between DELAY and HOLD keeps its length and there is no migration to regret. The
  editors relabel the control "Hold Duration" when the live mode is HOLD; the seconds are not a
  countdown the user watches, and calling them a delay reads as a second, separate wait.

### The invariants, and why each one is pinned

- **The hold IS the block's timer; it is never a second way in.** `HoldContent` passes its own
  `onComplete` straight through as the target's `onHoldComplete`, so completion lands in
  `onTimerComplete()` — which is lifecycle-gated, because a countdown that reached zero off-screen
  was the issue #8 bypass. `HoldModeContractTest` asserts `passthroughManager.grant` has exactly ONE
  call site in the activity, that all three timed overlays complete into `onTimerComplete`, and that
  neither hold file can reach `PassthroughManager` or `finish()` at all. This is the assertion the
  whole test file exists for: a press-and-hold that opens apps is one careless edit away from being
  an unguarded second door. **`OverlayLifecycle` is untouched by this feature** — deliberately, and
  its unchanged tests are the evidence.
- **The hold only progresses while the overlay is on screen.** RESUMED-gated loop, and `press`
  restarts on re-entry rather than resuming, so wall-clock time away can never count toward opening
  an app. Issue #8, one layer further in.
- **A re-delivered block starts from zero.** Nothing new was built for this: the machine is
  `remember`ed inside the per-delivery `key(blockToken)` subtree the activity already mints in
  `render()` (issue #15), so a block arriving through `onNewIntent` discards it with everything
  else. Hooking into the same token is the point — a second freshness mechanism is a second thing
  to forget.
- **Walking away still works, and still costs nothing.** "I changed my mind" and the back gesture
  are untouched and live throughout the hold; the button sits below the target. On a HOLD the user's
  thumb is already on the screen, so the one affordance that must never get harder to reach is the
  one that lets them stop.
- **TalkBack can operate it.** A press-and-hold is invisible to a screen reader — TalkBack consumes
  touch exploration, so the gesture detector never sees a finger. On a DELAY such a user could still
  just wait; on a HOLD there is nothing else to do, so without a second path a blind user would be
  looking at the one control on screen that opens their app and be unable to use it: a block with no
  way through. The target publishes a semantic click action that starts the SAME hold on the SAME
  machine for the SAME duration. The friction is the wait, not the finger, so nothing is given away.
- **HOLD and DELAY are EQUAL strength to `RuleWeakening`.** At one duration they cost the same
  wall-clock wait, and the hold additionally costs attention for all of it, so neither is the softer
  one and switching between them is not an edit Strict Mode should stand in the way of. Ranking HOLD
  lower would have meant the stricter of the two needed a challenge to select.

### Adding a block mode after this one

Four lists used to have to be edited by hand for a new mode, and every one of them failed SILENTLY:
no crash, no failing assertion, just a mode shown to the user by its raw enum name, or filed under
"Other" with no bar on the interventions chart, or given a duration picker that never appears. They
are now derived or shared:

- `BlockEngine` scans one ordered `TIMED_MODES_STRONGEST_FIRST` instead of a branch per mode.
- `blockModeLabel` / `blockModeDescription` live in `ui/components/BlockModeLabels.kt` and are
  exhaustive `when`s, so a new mode does not COMPILE until it has a name and a sentence.
- `BlockMode.usesDuration` / `FeatureMode.usesDuration` replace `== DELAY || == BREATHING`, and
  `FeatureMode.toBlockMode` / `fromBlockMode` replace four hand-written mapping `when`s.
- `InsightsCalculator.KNOWN_MODES` derives from `BlockMode.entries`, and `InterventionsScreen`'s
  `MODE_ORDER` derives from that.

What cannot be derived — the per-screen label `when (mode: String)` blocks, which have an `else` —
is pinned by `HoldModeContractTest`'s two enum-driven tests: every `BlockMode` entry must have a
branch on every screen that labels modes, and must render a real overlay body rather than falling
through to `Unit` beside `NONE`.

**Device QA pending.** The gesture's rules are unit-tested and its wiring is pinned at source level;
what no JVM test can see is whether the target reads as something you press, whether fifteen seconds
of holding feels like friction or like a bug, and whether TalkBack announces it usefully on a real
phone.

## MIRROR, your front camera for the wait (2026-11-09)

MIRROR is a DELAY with a different picture. It takes the same `delaySeconds`, the same duration
picker, the same exits ("I changed my mind", the redirect bubble, the daily pass) and the same one
completion path (`onTimerComplete`). The only thing that changes is the body: the front camera's
live preview, mirrored like a selfie, full bleed, with the app name and the countdown number at the
top, "Still want it?" and the exits at the bottom, and a dark gradient behind both so they stay
legible over any face or room.

### Shape

- `rememberBlockCountdown` (`ui/overlay/OverlayCountdown.kt`) is the countdown DELAY and MIRROR
  share. It runs on the frame clock: `BlockCountdown.advance` adds each visible frame, the number
  (`remainingSeconds`) and the ring (`fractionLeft`) are both read from that one total, so the ring
  empties evenly instead of in one step per second (`BlockCountdownTest`). It holds the #8 invariant (ticks only inside `repeatOnLifecycle(RESUMED)`, state remembered
  outside it) and the exactly-once completion `AtomicBoolean`. `DelayContent` is now
  `rememberBlockCountdown` + `DelayBody`; `MirrorContent` makes ONE countdown and hands it to
  whichever body it shows.
- `MirrorFallback.bodyFor(permissionGranted, hasFrontCamera, cameraFailed)` is the pure decision
  (`ui/overlay/MirrorFallback.kt`, tested in `MirrorFallbackTest`): the camera body only when all
  three allow it, otherwise `DelayBody`.
- `mirrorCameraLifecycleState(parent, open)` decides when the camera is OPEN. CameraX
  binds the `Preview` use case to a `GatedLifecycleOwner` (the same class `PauseWhile` uses) held at
  that state: RESUMED only while the block body is RESUMED and `open` holds (for MIRROR: the
  countdown is running or the screen is asking), CREATED otherwise, never above the parent. The camera itself is
  `FrontCameraPreview` (`ui/overlay/FrontCameraPreview.kt`), the one composable that draws the camera
  on a block screen; MIRROR and the camera backdrop below both draw it.

### The fallback rule: the camera is a picture, never a gate

Any of these shows `DelayBody` for the same wait, with the same countdown still running:

- no CAMERA permission (checked when the block opens);
- no front camera (`PackageManager.FEATURE_CAMERA_FRONT`, then `hasCamera(DEFAULT_FRONT_CAMERA)`);
- `ProcessCameraProvider` fails to load, `bindToLifecycle` throws, or the camera reports ANY
  `CameraState.error`, including the "recoverable" in-use ones (another app has the camera).

The failure is sticky for the delivery, so a flapping camera never flickers between bodies, and the
swap mid-wait does not restart or complete the countdown, because the countdown lives above both
bodies. A camera problem can only cost the user the picture, never the wait, so it can never be a
way into the app. A DARK frame is not a failure and is never checked: a phone face down on a desk,
or a dark room, is a working camera showing the truth.

### Camera lifecycle: when it closes

The camera owner drops below STARTED (and CameraX closes the camera) when the user taps Continue (or,
with "Ask before opening" off, when the countdown reaches zero), when the user walks away (the activity pauses), when the redirect picker opens (`PauseWhile`
caps the body at STARTED), when the activity stops, and when the body leaves composition (a new
block token, a camera failure swapping to `DelayBody`, the overlay finishing). On dispose it calls
`unbind(preview)`, never `unbindAll()`, so it can never touch a use case it did not bind.

### Privacy

The only use case bound is `Preview`. There is no `ImageCapture`, no `ImageAnalysis`, no
`VideoCapture`; frames go from the camera to the screen's `PreviewView` surface and nowhere else.
Nothing is recorded, saved, analysed or kept in memory, and Nudge has no INTERNET permission, so
there is nowhere for a frame to go. MIRROR reuses the CAMERA permission the QR scanner already
declares (`docs/architecture/qr.md`); it adds no permission and no dependency.

### Permission in the editor

Picking Mirror in any block-mode picker asks for the camera if it is not granted
(`rememberMirrorCameraAccess`, `ui/components/rule/MirrorCameraAccess.kt`, using the QR scanner's
`CameraPermissionFlow` to tell "denied" from "denied for good"). A denial keeps Mirror selected and
shows one line under the picker: "Camera is off, so Mirror shows a countdown instead.", with "Allow
camera" (or "Open settings" once Android stops asking). The permission is re-read on resume, so the
line goes away after the user grants it in Settings.

The block-mode picker became a row of chips (`BlockModePicker`, was `BlockModeSegmentedRow`): five
segments do not fit "Breathing" at 360 dp.

### Strict Mode

`RuleWeakening` ranks MIRROR EQUAL to DELAY and HOLD: at one duration it is the same wait, so
switching between them is not a weakening, while MIRROR to BREATHING or NONE is, and so is
shortening a MIRROR rule's wait.

**Device QA pending:** that the camera opens and closes on the edges above (`adb shell dumpsys
media.camera`, "Active Camera Clients"), and that a camera held by another app shows the countdown.

## Camera on block screens, an opt-in background (2026-11-10)

One switch in Settings ("Show the camera on block screens", Personalize, default OFF,
`NudgePreferences.cameraOnBlockScreens`, carried by export/import) draws the mirrored front camera
as the full-bleed BACKGROUND of every block screen, with that screen's own message, info and exits on
top. Only the picture changes. The screen's text, timers, exits, the passthrough path, the daily pass
and Strict Mode are exactly the ones it has with the switch off.

### Which screens get it

`OverlayScreen.of(mode, nuke)` names the screen the activity's `when (mode)` renders, and
`BlockBackdrop.wantsCamera` (`ui/overlay/BlockBackdrop.kt`, tested in `BlockBackdropTest`) says
which of them try the camera:

| Branch | Body | Camera | Why |
|---|---|---|---|
| HARD_BLOCK | `HardBlockContent` | yes | also the daily limit reached (`dailyTimeRemainingMs <= 0`) and a hard-block schedule window |
| HARD_BLOCK + nuke | `NukeBlockContent` | yes | a block that keeps you out like any other |
| DELAY | `DelayContent` | yes | also the kicked-out re-entry (the auto-kick cooldown is launched as DELAY, "Auto-kick cooldown"), the web cooldown and a delay schedule window |
| HOLD | `HoldContent` | yes | every screen the overlay shows; the hold face keeps its own fill |
| BREATHING | `BreathingContent` | yes | the bloom is translucent and stays visible over the scrim |
| MIRROR | `MirrorContent` | no | its body already IS the camera; a second backdrop would open it twice |
| NONE | none | no | never rendered |

Not block screens, so not covered: `PhoneNudgeActivity` (a pause, not a block), the Strict Mode
guard, and `PipEscapeActivity`.

### Shape

`CameraBackdrop` (`ui/overlay/CameraBackdrop.kt`) wraps the whole `when (mode)` inside
`key(blockToken)` and `PauseWhile`. With the setting off (or on MIRROR) it is a plain pass-through.
With it on it draws an opaque black Surface, `FrontCameraPreview(open = true)`, and a uniform
`CameraBackdropPalette.SCRIM` (black at 65%), then the body over it. Each body colours its own
full-bleed Surface with `overlaySurfaceColor()`, which is the theme background as before, or clear
only while the camera is drawn. The setting is read in `render`'s `runBlocking` with the other
preferences, so the first frame is already the right one.

The body is always composed through the same call, camera or not, so a camera failing mid-wait swaps
the background and colours and nothing else: every `remember` in the body (countdown, hold,
breathing clock) carries on.

### Fallback and lifecycle

`BlockBackdrop.backdropFor` reuses `MirrorFallback.bodyFor`: no permission, no front camera, or any
camera failure (provider, bind, any `CameraState.error`) gives the PLAIN screen, sticky for the
delivery. Never a bypass, because nothing about the screen's behaviour depends on the camera. The
camera closes by the same rules as MIRROR: the activity pausing (Home, walk-away, a finish from
`scheduleBlockEnd` at `endsAt`, any exit), the redirect picker (`PauseWhile` caps at STARTED), and
the composable leaving (`unbind(preview)`, never `unbindAll`).

### Legibility

Over the camera the body is drawn in the dark theme with `cameraColorScheme`: every role drawn
straight onto the background (onBackground, onSurface, onSurfaceVariant, outline, primary, error,
tertiary) is a fixed colour that passes WCAG AA over the scrim on a pure white frame and a black one,
and onPrimary passes on primary (`CameraBackdropContrastTest`). Containers keep the dark scheme's
own fills. With the setting off nothing about the theme changes, which the Paparazzi gallery pins.

### Permission and Strict Mode

Turning the switch on asks for CAMERA through `rememberMirrorCameraAccess`; a denial keeps the switch
on and shows "Camera is off, so block screens stay plain." with "Allow camera" / "Open settings".
The switch is not a Strict Mode axis (like `bounceCheckInEnabled`): it changes no block's strength,
so turning it either way, or importing it, is never a weakening (`ImportedSettingsWeakeningTest`).
Shape pins: `CameraBackdropContractTest`.

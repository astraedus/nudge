# Timed sessions: "Override" and Receipts (#261, 1.41.0; reworked in 1.42.0 and 1.43.0)

On screen this is **Override**. It shipped as "Trust me, bro" in 1.41.0 and was renamed because that
was too informal (Anti, 2026-12-28). The code, the tables, the string keys and the route still say
`trust`; renaming tables and keys would be a migration for nothing.

"I need these apps for a real reason: let me in for a while, then block again by yourself." The user
picks apps, types a reason and a length (up to 3 days). It LOOSENS rules for a while. It is not a
focus mode and never blocks anything. Approved by Anti on 2026-12-27; the approved decisions are in
the "Rules" list below, so a change to one of those is a feature change and needs a yes.

## Rules

- The session's apps open without a wait, a block, an auto-kick, a usage reminder or grayscale.
- Blocks on a PART of an app (Reels, Shorts, a limit that only counts Reels, the Following steer)
  stay on, unless "Open Reels too" is switched on for the session.
- Time in the session uses up no daily limit. It still counts as screen time.
- **Nuke always wins.** A nuked app stays shut and is never reminded about.
- **The user chooses how it starts** (Anti, 2026-12-29), on the Override page: Hold, Delay, Breathing or
  Instant, for 1 to 300 seconds. **A 30 second hold is the default** (`TrustStart.DEFAULT`), and the same
  start applies with Strict Mode on or off. Letting go of a hold, or leaving the page during a wait,
  starts it over. With Strict Mode on, choosing something EASIER takes the code (`TrustStart.isWeakening`:
  fewer seconds, or a softer mode; Hold and Delay count alike, then Breathing, then Instant). Not in the
  backup file.
- **It is behind the power button** at the top of Home (Anti, 2026-12-29; `ui/screens/home/PowerButton.kt`),
  which replaced the on/off switch and the row at the bottom of Home. While Nudge is on, a press opens a
  sheet with two choices: Override, or turn Nudge off, which still goes through the Nuke and Strict Mode
  locks (`HomeViewModel.turnOff`). While Nudge is off, a press turns it on at once. The card near the top
  is only for a session that is running or waiting for "Done?": an offer there would invite people to use it.
- **It can be switched off** (Settings, Escape Hatch; on by default, `NudgePreferences.overrideEnabled`).
  Off is free, ends a running session, and takes the choice out of the power button's sheet. **Back on always takes the full code,
  Strict Mode or not** (`LockedToggle.OVERRIDE`). The form says so to people who use it out of habit.
  Not in the backup file. While off, Settings shows a "Receipts" row, so old photos can still be deleted.
- Under 8 hours: a reminder every 25 minutes (adjustable) of time spent IN the apps. From 8 hours up:
  no timer; the reason shows when one of the apps is opened (first time, or after 2 minutes away).
- When the time is up the rules come back by themselves, over the app in front too.
- Started from inside Nudge only, never from a block screen.
- Photos are optional, in Nudge's private storage, deletable, used for nothing else, and not in the
  backup file. Neither are the sessions.

## Pieces

| Piece | What it owns |
|---|---|
| `domain/trust/TrustSession` | one session, and when it is over: `elapsedMs` from the monotonic clock on the same boot, the wall clock after a reboot, "all of it" when the wall clock cannot be right |
| `domain/trust/TrustAccess`, `TrustLift` | what evaluation asks ("is this app let through?") and which rules a grant leaves on |
| `domain/trust/TrustReminder` | when a reminder is due; pure |
| `data/repository/TrustSessionRepository` | tables `trust_sessions` + `trust_notes` (DB 20), the newest 50 in memory, start / settle / end / notes / photos |
| `service/TrustSessionController` | one timer, armed for the next reminder or the end, whichever is first; none without a session or with the screen off (#63) |
| `NudgeAccessibilityService.onTrustSessionChanged` | the start and the end on the live service: caches, passes, grayscale, "Done?" or a re-evaluation |
| `ui/overlay/TrustReminderActivity` | the sheet over the app; translucent, launched by the service like the phone nudge |
| `ui/overlay/TrustDoneActivity` | "Done?"; opaque so the app under it stops. **Opening it ends a running session.** `singleTask`, for the camera permission dialog |
| `ui/trust/` | start screen, Receipts, the photo, the words (`TrustCopy`) |
| `domain/trust/TrustStart` | how a session starts (mode and seconds), what counts as easier, the fallback for an unreadable value; stored in `NudgePreferences.overrideStart` |
| `ui/trust/TrustStartWait` | the Delay and Breathing starts: the block screens' own bodies with the typed reason as the message, in place of the page. "Ask before opening" applies; Back or leaving the app cancels |
| `ui/trust/HoldToStartButton` | the hold, on `HoldProgress` like the HOLD block mode. Keeps the screen on while held (a still finger does not reset the screen timeout); a screen reader's click starts the same hold |
| `ui/screens/settings/OverrideSettings` | the switch and what turning it off does |

## Invariants

- **Whether a session runs is asked of the clock on every evaluation**, never of a stored flag. The
  end needs no timer, no live process and no write: `EvaluateBlockUseCase` stops getting a grant the
  moment the time is up. `settle()` writes the end down later, dated to when the time ran out.
- **"No session" is never guessed.** Before the first Room emission `grantFor` reads the table.
- **An earned pass does not outlive the session, and a session earns none.** At the end the counters
  of its apps are reset and a passthrough held for one of them is dropped, so the app opens through
  its rules like any other day.
- **Limits subtract the session's windows** (`windowsToday`) from today's usage, only for apps a
  session covered today. On other days the ordinary read is untouched.
- The counter cache keeps the app's clock running (its tick re-asks the rules, so a lifted limit
  enforces nothing) and loses only the kick and reminder thresholds.
- The time-up screen is skipped in a call, a map or with the camera open (`PhoneNudgeController
  .canInterrupt`): the rules then apply as usual and Home offers "Done?" instead.
- "Done?" arms the block guard's walk-away window for the app it covers (`onWalkAwayStarted`). The rules
  are back by then, and that app's trailing window event put its block over "Done?" on the bench Pixel.
- Deleting a receipt deletes its notes and its photo file.

## Photo

`ui/trust/TakePhoto` binds `Preview` + `ImageCapture` on the shutter screen only. The picture is
re-encoded from pixels (`ReceiptJpeg`: longest side 1600, no EXIF) into `filesDir/receipts/`, which the
FileProvider does not expose and both backup rule files exclude. It is the only picture Nudge keeps;
PRIVACY.md and the README say so. Mirror and the block-screen camera stay preview only.

## Tests

`TrustSessionClockTest` (clock changes, reboot), `TrustLiftTest`, `TrustReminderTest`,
`TrustRequestTest`, `TrustSessionRepositoryTest`, `EvaluateBlockTrustTest` (through the real use case,
Nuke included), `TrustSessionControllerTest` (L3, real controller over a fake scheduler),
`CounterCacheCoverageDriftTest`, `TrustCopyTest`, `TrustStartTest`, `OverrideSwitchTest` (the switch and the start setting through the real Home, start and Settings view
models), `SettingsWeakeningTest`, the 19->20 case in `NudgeDatabaseMigrationTest`, and the
`trust_*` and `home_power*` goldens.

# Round 3 review B: controller, activity, install, onboarding, CI, tests

Scope: BabyModeController, BabyPreferences, TermuxActivity (including bootstrap and install), TermuxInstaller, BootstrapInstallCoordinator, TerminalSessionKiller, TermuxService session intents, TermuxTerminalViewClient, TermuxTerminalSessionActivityClient, session bar, onboarding, manifest, layouts, `.github/workflows`, `app/lint.xml`, and tests.

Base: HEAD `e3c352b`, which merges round-2 P1 to P4. The round-2 diff is `1cf36cc..HEAD`. CI on HEAD is green (tests, release build and lint, both debug variants).

No source was edited for this review.

**Count: CRITICAL 0, HIGH 0, MEDIUM 2, LOW 5, plus 1 test-quality item (LOW).**

---

## 1. Round-2 C and D findings: verification

| Round-2 item | Status | Evidence |
|---|---|---|
| C HIGH-1: a mode swipe also clicks the view underneath | **Fixed** | `TermuxActivity.dispatchTouchEvent` 1280-1312 works like this: `onFling` sets `mModeSwitchedByThisGesture`, and the same UP is then sent to the children as `ACTION_CANCEL`. The flag is reset on DOWN and on gesture end. Easy entry points are gated by `isEasyShowable` / `isEasyInteractive` (BabyModeController 519-537), so a card, the next-step card or "Find a command" cannot fire. Side effect: see M-2. |
| C HIGH-2: Easy Home repair banner | **Fixed** | Banner wiring: `view_baby_home.xml` 86-126 and BabyModeController 1607-1663. The banner is hidden while any run is active and refreshed from the registry listener. Listener order is correct: the `BabyRunSessions` listener ends the marker before the controller listener reads it. The banner dedups against a running repair. The runner-sheet Repair goes through `startRunSession` with `REPAIR_SOURCE_ID`, which is equivalent (`setRepairStarter` is never called, which is harmless). The stop-install warning is in the bar-X confirm (TermuxActivity 1121-1135). |
| C MEDIUM-1: onboarding re-show | **Fixed, no loop** | `onActivityResult` 2153-2166 records `mOnboardingCancelledAwaitingIntent` only for CANCELED, without the user-exit extra and not completed. `onNewIntent` 588-593 turns that into a re-request, and `onResume` 485-488 clears it after `showOnboardingWhenReady`. **The USER_EXITED wiring is correct:** `TermuxActivity.EXTRA_ONBOARDING_USER_DISMISSED` (261) *is* `BabyOnboardingActivity.EXTRA_ONBOARDING_USER_EXITED` (51), which only Back on page 0 sets (BabyOnboardingActivity 340-347). No path re-requests from `onActivityResult`/`onResume` by itself, so no loop. Edge cases: L-3. No test (T-1). |
| C MEDIUM-2: explicit show-session extra | **Fixed** | `TermuxService.handleSessionAction` 799-805 uses `startTermuxActivityShowingSession` only for SWITCH_TO_NEW_SESSION_AND_OPEN_ACTIVITY. KEEP_CURRENT and notification intents carry no extra. Handled in `onNewIntent` 616-618 (bound) and in `onServiceConnected` 675-678 (unbound or cold, skipped after recreation). Edge case with onboarding: L-3. |
| C MEDIUM-3: `removeFinishedSession` moves the screen | **Fixed** | TermuxTerminalSessionActivityClient 479-505 reassigns only when the removed session was current (or the current one is gone). Index is clamped. |
| C MEDIUM-4: bar X kills only the shell | **Mostly fixed** | `TerminalSessionKiller` covers same-sid members, parent-chain descendants and pid reuse. Real daemons still escape: L-1. Baby runs: chip X goes `dismissRunSession` → `registry.remove` → `dismiss` → `session.cancel()` → executor handle cancel (the graceful tree stop from P1). The session stays registered until it is finished, so `hasRunning()` stays true and the banner and repair gate stay honest. |
| C LOW-1, LOW-2, LOW-4, MEDIUM-5, MEDIUM-7 | **Fixed** | Installer checker is set and refreshed (BabyModeController 415-416, 1600-1604). `mCloseRequestedHandles` is saved and swept (TermuxActivity 249-251, 1088-1102). `onKeyDown`/`onKeyUp` return `!e.isSystem()`. Root has `importantForAccessibility="no"`. Placeholders are localized at all three sites. |
| C LOW-3 / D2-L5: stale lint ignore | **Fixed** | `app/lint.xml` has no ignores. Lint is green on HEAD. |
| D2-M1: recreated activity joins the install; result goes to the live one | **Fixed for the first-run install. Not fixed for the in-app repair: M-1.** | The activity-level guard is gone. `setupBootstrapIfNeeded` 276-281 does an atomic `joinIfRunning` plus a progress dialog. `startInstall` 474-508 delivers success to every live waiter and failure to the newest live one, or parks it in `sPendingFailure`. Error and repair dialogs replace each other (`showDialog` 403-417). |
| D2-M2: way back to repair after "Keep as is" | **Partially fixed** | A route now exists: `offerRepairIfBroken` (TermuxActivity 1905-1922), run on every resume with a 2-minute cooldown, leads into the same two-step confirm. Easy Home still says "Getting ready…" and Pro commands queue forever: L-4. |
| D2-L1: TOCTOU | **Fixed** | `joinIfRunning` is atomic, and `performInstallLocked` 530-533 refuses a non-repair install over a usable prefix. |
| D2-L2: orphans and free space | **Fixed** | `recoverInterruptedSwap` (UI thread, `tryLock`) and background `cleanupOrphans` are serialized with the install by `FS_LOCK`. The cleanup re-checks `isRunning()` under the lock. The old prefix is deleted only when the prefix is usable. Staging is deleted on failure. The repair preflight (546-557) uses zip×6 against `getUsableSpace` of the files dir (same filesystem) and reports MB. "Try again" deletes nothing. |
| D2-L3: repair gate | **Fixed** | `startUserRepair` blocks on `mTermuxTasks` and on `BabyCommandExecutor.isBusy()`. The gate is static per prefix, so `new BabyCommandExecutor()` sees app and onboarding runs. |
| D2-L4: release ordering and versionCode | **Fixed, with a caveat** | Triggered by a tag, then verify, then build, then a draft release. versionCode comes from the tag and must strictly increase. Caveat: L-5. |
| CI caching | **Correct; no secrets cached** | `setup-gradle` is read-only except on master. The release jobs are `cache-read-only: true`, so nothing is saved from the job that holds the keystore and passwords. The keystore is written with `umask 077` to `mktemp` outside the workspace and removed by `trap`. `~/.m2` (Robolectric jars only) is cached by `actions/cache`, whose PR and tag caches are ref-scoped and cannot poison master. `gradle-retry.sh` keeps the real exit status (`PIPESTATUS`). |

---

## 2. Findings

### M-1 (MEDIUM): The in-app repair is never joined by a recreated activity. Its result is lost, the repair offer re-appears while it runs, and a failure stays parked to pop up later out of context

**Where:**
- `TermuxActivity.onServiceConnected` 649-681: only the `isTermuxSessionsEmpty()` branch calls `ensureBootstrapAndInitialSession`, which is the only caller of `TermuxInstaller.setupBootstrapIfNeeded`, and that is the only place that does `joinIfRunning` and `consumePendingFailure` (TermuxInstaller 270, 276-281).
- The in-app repair (`startUserRepair` 1924-1935) is only offered when terminal sessions exist. `onBootstrapReady` after "Keep as is" always creates one.
- `startInstall` 474-508: waiters are only the activities that joined. With none live, the failure goes to `sPendingFailure`.

**Scenario:**
1. The user taps Repair, then "Replace". Extraction runs for tens of seconds behind a progress dialog on activity A.
2. Dark mode switches on schedule, or the user changes font size or language, or leaves the app and the system destroys the stopped activity. B is created.
3. B binds with sessions present, so it never joins the install. B has no progress dialog, and B's `mIsBootstrapSetupRunning` is false.
4. `onServiceConnected` → `markBabyEnvironmentReady` → `offerRepairIfBroken`: B's cooldown is 0 and the prefix is still the old broken one. The "setup is incomplete, Repair…" dialog appears **while the repair is running**.
   - "Not now": B never learns the outcome.
5. Outcomes:
   - **Success:** A is not live and B is not a waiter, so nobody runs `onBootstrapReady`. Easy Home keeps "Getting ready…" until the next resume.
   - **Failure** (ENOSPC during extraction, swap failure): `live.isEmpty()`, so the error, including the storage hint, goes to `sPendingFailure`. B never calls `setupBootstrapIfNeeded` while sessions exist, so nobody shows it. The user just gets the repair offer again 2 minutes later.
   - The parked failure is shown much later, out of context: the next time all sessions are gone and a setup check runs (`consumePendingFailure`). That dialog offers "Abort", which finishes the app.
6. Also, while B is not joined, `switchToProMode(cmd)` / `runPendingProCommand` and Baby cards run against a prefix that is about to be swapped.

**Fix direction:** Make the join independent of the session count:
- In `onServiceConnected` (sessions branch) and in `onResume`, call an installer `joinIfRunning(activity, whenDone)` / `consumePendingFailure(activity, whenDone)`. Set `mIsBootstrapSetupRunning=true` when it joins.
- Have `offerRepairIfBroken` return early while `TermuxInstaller.isInstallRunning()`.
- Test: start a repair with sessions present on activity A, destroy A, bind B, then fail or succeed. Assert the error dialog or `onBootstrapReady` on B, and assert no repair offer while it runs.

### M-2 (MEDIUM): A runner sheet opened from a Baby run chip in Pro mode has dead "Run again" and "Open in Pro" buttons (integration P2 sheet × P3 gating)

**Where:**
- `BabyModeController.openRunSession` 966-977 is deliberately allowed in Pro: the chip tap opens the sheet over the terminal (P3 PR note, "intentional").
- The sheet's `secondaryButton` ("Run again") and `openProButton` (BabyCommandRunnerSheet 210-218, 235-242) both go through `confirmRun` → `runConfirmation`. That is `createRunnerSheet` 913-918 → `confirmCommand` 481-482, which starts with `if (!isEasyShowable()) return;`. `isEasyShowable` requires `babyHomeRoot` to be VISIBLE, and it is GONE in Pro.

**Scenario:**
1. A Baby install or command fails, for example a network error.
2. The user is in Pro and taps its chip in the session bar.
3. The sheet shows the failure with "Run again" and "Open in Pro". Both taps do nothing, with no feedback.
4. Only Close, Stop, Repair (which goes through `startRunSession`) and "Type it myself" (which bypasses `confirmRun`) work.

**Fix direction:** The gate exists to stop a mode-switch gesture from starting runs from Easy Home. A tap inside a visible sheet is a different case.
- Option 1: pass a "from sheet" path to `confirmCommand` that only checks `canShowUi()` plus RESUMED, and keep the danger and custom confirms.
- Option 2: switch to Easy before opening the sheet from a Pro chip.
- Add a test: Pro mode → `openRunSession(finished)` → click secondary → a new run exists.

### L-1 (LOW): The session close still leaves real daemons running, and the shell kill queues behind other closes' grace sleeps

**Where:**
- `TerminalSessionKiller` 24-34 (class doc), `collectTree` 136-155, `killSessionTree` 70-85, `killTree` 87-118.
- `strings_baby_p3.xml:17` ("…including ones running in the background, will stop too").

**Problem 1, daemons escape:**
- A process that daemonizes (fork, parent exits, `setsid`) is reparented away from the shell **when it starts**, not when the session is closed. Examples: `sshd`, the `tmux` server, `setsid -f`, `daemonize`, `crond`.
- At close time it has `sid != shellPid`, and its `ppid` is not in the shell's tree, so `collectTree` cannot find it.
- The doc comment ("processes that did setsid() (daemons, tmux servers) are found through the parent chain") is wrong for exactly those programs.
- Scenario: the user starts `sshd` or `tmux` in a Pro terminal and closes the chip. The confirm dialog promises background programs stop, but they keep running, using battery and holding the network port.

**Problem 2, serialized kills:**
- `EXECUTOR` is a single thread, and each job sleeps `GRACE_MS` (1.5 s) whenever the session had any child. A session with any foreground program (`python`, `nano`, `top`) has one.
- When several sessions are closed in a row, each later shell is SIGKILLed only after the previous jobs' sleeps. The chip keeps "running" for seconds.
- The comment at 76-79 ("kill it from here so the exit is observed promptly") does not match the code: the shell is killed on the worker.

**Fix direction:**
- Mark session processes so that the mark survives `setsid`. For example, export a per-session env var (`TERMUX_BABY_SESSION=<handle>`) and match `/proc/<pid>/environ` for the same uid. Otherwise soften the string to what is actually guaranteed.
- Kill the shell immediately: `session.finishIfRunning()` after the snapshot, on the caller's job.
- Do the SIGKILL sweep with a `ScheduledExecutorService` instead of `Thread.sleep` on the shared thread.

### L-2 (LOW): First-run onboarding now opens before the service binds; if the bind arrives after `onStop`, the bootstrap install does not start until onboarding is closed

**Where:**
- P4 removed the `sh` gate from `showOnboardingWhenReady` (1937-1951). Its only remaining gate is `mIsBootstrapSetupRunning`, which is still false in the first `onResume` because `mTermuxService` is null (482-485), so onboarding is launched from `onResume` immediately.
- `onServiceConnected` 649-655 then starts the install only `if (mIsVisible)`. Otherwise it does nothing, because `mIsOnboardingInProgress` suppresses the finish.

**Scenario:**
1. First launch on a slow device: the service is created cold and its `onCreate` builds notifications and `BabyRunSessions`. The binding callback lands after onboarding has covered TermuxActivity (`onStop`).
2. No install is started.
3. Onboarding's try step stays "not ready" for its whole duration.
4. The 30-60 s extraction only starts after the user leaves onboarding.

This is timing-dependent. In the common case the bind arrives before `onStop`, the install starts, and its progress and error dialogs sit unseen behind onboarding.

**Fix direction:** In `onServiceConnected`, start `ensureBootstrapAndInitialSession` when sessions are empty and onboarding is in progress, whatever `mIsVisible` is. Or launch onboarding only after the service has bound and the bootstrap decision has been made.

### L-3 (LOW): Onboarding re-show edge cases override what the user or plugin just asked for

**Case (a): a show-session request vs. onboarding:**
- `onNewIntent` 588-593 runs the onboarding re-request for **any** intent that cleared onboarding, including the `EXTRA_SHOW_SESSION` intent. It runs before 616-618 switches to Pro, so `onResume` immediately relaunches onboarding over the session the plugin asked to show.
- On completion of a first-run onboarding, `BabyOnboardingActivity.completeOnboarding` 541 sets Baby mode, and `onActivityResult` 2162 applies it. The requested session ends up hidden behind Easy Home again.
- The same happens on a cold start (`onCreate` 406 plus `onServiceConnected` 675-680).
- Scenario: the user, still in onboarding, gets a Tasker/Widget RUN_COMMAND (default SWITCH_TO_NEW_SESSION_AND_OPEN_ACTIVITY). The interactive script waits invisibly, as round-2 C MEDIUM-2 described.

**Case (b): a deliberate Back exit returns on recreation:**
- `onCreate` 406-407 sets `mIsOnboardingRequested` whenever onboarding is not completed.
- After a deliberate Back exit (USER_EXITED), the next recreation (scheduled dark mode, font or language change) re-opens the onboarding the user just dismissed. The intent was "not shown again until the next start".

**Fix direction:**
- (a): when the intent carries `EXTRA_SHOW_SESSION`, do not re-request onboarding (or defer it until that session finishes). Do not force Baby mode on completion when a show-session request is pending.
- (b): persist "user exited onboarding this process" (a static or saved-instance flag) and skip the request on recreation.

### L-4 (LOW): The broken-prefix state is still shown as "Getting ready…", and Pro commands queue forever (D2-M2 residual)

**Where:**
- `BabyModeController.updateStatusBadge` 1529-1543 has only one not-ready text.
- `TermuxActivity.switchToProMode` 1590-1603 and `runPendingProCommand` 1617-1622 keep `mPendingProCommand` queued while `sh` is not executable, with a "Getting ready…" toast.
- The repair route is `offerRepairIfBroken` 1905-1922. It runs only on resume, with a 2-minute cooldown, and the cooldown also starts on "Keep as is" (1848-1850).

**Scenario:**
1. The user taps "Keep as is" (or "Not now"), or `sh` breaks during a Pro `pkg` run.
2. Easy Home says "Getting ready…". Nothing is preparing, and there is no button.
3. "Open in Pro" or an agent launch shows "Getting ready…" and silently queues the command. It never runs: there is no install that would call `runPendingProCommand`.
4. The repair dialog only comes back if the user leaves and returns after more than 2 minutes.

**Fix direction:**
- Give the header a "broken" variant with a Repair action (the controller can take a callback to `startUserRepair`) when `isPrefixBroken` and no install is running.
- In `switchToProMode`, when the prefix is broken and nothing installs, open the repair offer instead of queueing.

### L-5 (LOW): The release job attaches to an already *published* release if one exists for the tag

**Where:** `.github/workflows/attach_debug_apks_to_release.yml` 189-193. A draft is only created when no release exists. Otherwise `gh release upload --clobber` uploads to whatever release is there.

**Scenario:**
1. The maintainer follows the old habit: create and publish the release in the GitHub UI with a new `v*` tag. Creating the tag fires the tag push.
2. The release is already public (and notified) before `verify` runs.
3. If `verify` or `build` fails, a published release without APKs remains, which is exactly D2-L4(a).
4. If they pass, assets are clobbered onto the live release.

**Fix direction:**
- Before uploading, read `gh release view --json isDraft`. Fail with a clear message if the release is already published, or require that none exists.
- Document in the workflow header that releases must not be created in the UI.

---

## 3. Tests

### T-1 (LOW): The round-2 TermuxActivity wiring has no tests, and the installer flow test bypasses the real entry path

**No test covers:**
- `onActivityResult` before `onNewIntent` ordering, the USER_EXITED extra, or `onResume` clearing the flag.
- `EXTRA_SHOW_SESSION` in `onNewIntent` and `onServiceConnected`, including "ignored after recreation".
- The `dispatchTouchEvent` CANCEL conversion.
- `removeFinishedSession` keeping the current session.
- `sweepCloseRequestedSessions` after recreation.
- Grep of `app/src/test` finds none of these symbols.

**Weaker than it looks:**
- `BabyControllerRound2Test.entryPoints_*` only checks that hidden Easy Home blocks the helper, installer and note. It does not check that the in-sheet buttons still work in Pro (the gap that let M-2 through).
- `TermuxInstallerFlowTest` calls `TermuxInstaller.startInstall` directly. It never goes through `setupBootstrapIfNeeded`, `joinIfRunning` or `consumePendingFailure` as `TermuxActivity` does. Its hosts are `BabyOnboardingActivity` instances, so the activity-side condition that causes M-1 (sessions present → no join) is outside what the test can see.

**Suggested:** Robolectric tests on a real `TermuxActivity` with a fake service binder are heavy. A cheaper option is to extract the decision logic as package-private static helpers and unit test those:
- "should re-request onboarding" (result code, extras, completed, awaiting intent).
- "should switch to Pro for intent" (extra, recreated).
- "join or start repair state".

Add one flow test for M-1 (repair with sessions present plus recreation).

**Flakiness:** none found.
- `TermuxInstallerFlowTest` uses latches and an `awaitMain` poll with a 10 s deadline.
- The pending-failure test tolerates the window between `INSTALL_COORDINATOR.finish()` and `sPendingFailure` assignment, because it polls `consumePendingFailure`.
- No lingering install threads cross tests: every started fake is released.
- `BootstrapInstallCoordinatorTest`'s threads do not depend on order.
- The root-dependent prefix test is now an explicit `assume`.

---

## 4. Checked and OK (no finding)

**Gestures and taps:**
- Rapid swipes and taps: mode switches are idempotent, and the content animation is cancelled and restarted.
- CANCEL goes to the original touch target even after Easy Home becomes GONE.
- A fling starting on the chip bar, the toolbar pager, the drawer edge, a selection or mouse tracking is blocked.

**Closing sessions:**
- Closing the last session while it runs: confirm text says the app exits. The watch removes the session, then `finishActivityIfNotFinishing`.
- Baby runs survive in the application-scoped registry. The service stays up while runs are active.

**Process and activity lifecycle:**
- Swipe-away or Home mid-command: `BabyModeController.destroy` only detaches. Runs and markers continue. The bar is rebuilt from the registry on return.
- Service or process death: `recoverAfterProcessDeath` gives a KILLED_BY_SYSTEM banner. Saved stale close handles are dropped by the sweep. A saved runner-sheet id for a dead run is ignored. `onDestroy` clears `$PREFIX/tmp` only after runs wind down.
- Recreation during the first-run install: progress on the joiner, success to every live waiter, failure to the newest live one or parked and consumed once. Covered by tests.
- Recreation with the startup repair dialog up: the new instance re-asks (the dialog is not lost silently).

**Installer, storage and repair:**
- Storage full during bootstrap: ENOSPC is detected through the cause chain (including `Os.symlink` errno text), staging is deleted, and the hint is shown. "Try again" reinstalls only into an empty prefix.
- Repair after "Keep as is": the offer → two-step confirm → `startInstall(…, true)` path is gated on background tasks and Baby runs, and open windows are warned about.
- Swap rollback, interrupted-swap recovery and orphan cleanup are lock-serialized with the install. There is no path that deletes a non-empty prefix without the confirmed repair.

**Misc:**
- `TermuxTerminalViewClient`: Baby-mode keys are swallowed, and system keys pass.
- Integration P1×P3: bar X on a Baby run uses `registry.dismiss` (graceful stop, keeps its bookkeeping). The repair banner's dedup and the runner Repair's `startRunSession` dedup agree on `REPAIR_SOURCE_ID`.

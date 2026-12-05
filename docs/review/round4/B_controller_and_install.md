# Round 4 review B: controller, activity, install, onboarding, CI, tests

Scope: BabyModeController, BabyPreferences, TermuxActivity, TermuxInstaller, BootstrapInstallCoordinator, TerminalSessionKiller, TermuxService (session intents and tmp cleanup), onboarding, the home and session-bar layouts, `.github/workflows`, and tests.

Base: HEAD `42f4287` on `claude/gallant-keller-o1knkz`. This merges the round-3 PRs #17 and #18 and master. The round-3 diff is `eae72cc..HEAD`.

No source was edited for this review. There is no Android SDK locally, so CI is the compiler.

**Count: CRITICAL 0, HIGH 0, MEDIUM 1, LOW 3, plus 1 test-quality item (LOW).**

---

## 1. Round-3 findings: verification

| Round-3 item | Status | Evidence |
|---|---|---|
| A HIGH-1, controller side (custom package command) | **Timeout and chip warning fixed. The format choice brings a regression: M-1.** | `BabyModeController.runCustomCommand` 496-506 picks the INSTALL timeout (1800 s) and the INSTALL format through `BabyInterruptedRunStore.isPackageCommand`. The bar-X confirm in `TermuxActivity` 1151-1155 uses the same check. "Run again" keeps the session's own timeout and format (`BabyCommandRunnerSheet` 237-243). Every grid and next-card path goes through `runCustomCommand` (1282, 1321). |
| A LOW-1 (banner refresh after a hidden run) | **Fixed** | The registry listener calls `updateRepairBanner()` on every change, not only when the visible snapshot changes (BabyModeController 218-232). A dismissed run that finishes reaches the listener: `sessionForwarder.onStateChanged` calls `notifyChanged()` and then `removeNow()` (BabyRunSessionRegistry 44-51). The banner reads `hasRunning()` over every session, dismissed ones included. |
| B M-1 (a recreated activity joins the in-app repair) | **Fixed** | `joinRunningInstallIfAny` (TermuxActivity 1878-1888) runs from `onServiceConnected` (sessions branch, 679) and from `onResume` (494). It is guarded by `mIsBootstrapSetupRunning`, so there is no double join and no double `onBootstrapReady`. `offerRepairIfBroken` returns early while `TermuxInstaller.isInstallRunning()` (1975). Success reaches the live joiner. A failure with no live activity is parked and then consumed by the next resume. A failed repair's dialog now says "Keep as is", which runs `whenDone` instead of `finish()` (TermuxInstaller 851-858). Gap: "Try again" in that dialog, see L-1. |
| B M-2 (runner-sheet buttons when opened from a Pro chip) | **Fixed; stale swipes still cannot act** | `createRunnerSheet` 953-964 only accepts a confirm when the sheet is `activeSheet`, it is showing, and the activity is RESUMED. Then `confirmCommandChecked` skips the Easy Home gate but keeps the danger and custom confirms. Home cards still use `confirmCommand`, which requires `isEasyShowable`. Each button also has a per-button `ClickGuard`, so a double tap cannot run twice. |
| B L-1 (session close) | **Partial, as declared** | The SIGKILL sweep is scheduled (`EXECUTOR.schedule`, TerminalSessionKiller 111-115), so one close no longer delays the next. The class doc and the dialog string now say that self-daemonized programs survive. No regression found: the scan runs before the shell kill, and pid reuse is guarded by the start time. |
| B L-2 (install while onboarding covers the activity) | **Fixed** | `onServiceConnected` 665 starts the install when `mIsVisible \|\| mIsOnboardingInProgress`. |
| B L-3 (onboarding edge cases) | **Fixed, with a scope problem: L-2** | `onCreate` 412-416 and `onNewIntent` 599-608 skip onboarding for a show-session intent. A deliberate exit is remembered in a static flag (2229). |
| B L-4 ("Needs repair" state on Home) | **Fixed** | `markBabyEnvironmentReady` 1960-1962 feeds `setNeedsRepair`. The badge text and tap are wired through `onRepairRequested` → `startUserRepair` with no cooldown, and the tap is gated by `isEasyInteractive`. While a repair runs, the joiner computes `needsRepair=false`. A failed repair followed by "Keep as is" sets it again. `switchToProMode` and `runPendingProCommand` no longer queue forever when the prefix is broken (1630, 1661-1669). Touch-target issue: L-3. |
| B L-5 (release workflow) | **Fixed** | `attach_debug_apks_to_release.yml` 193-201 reads `isDraft`. If the release is already published, the job errors out before `upload --clobber`. Otherwise it creates a draft. A failing `gh release view` falls through to `create`, which fails safely if the release exists. |
| B T-1 | **Partial** | Flow tests now cover joining and the parked failure on the installer. There is still no `TermuxActivity` wiring test. One new test is order-dependent: T-1 below. |

---

## 2. Findings

### M-1 (MEDIUM): Custom package shortcuts now report "<name> is ready to use!" and hide their output, including for read-only commands

**Where:**
- `BabyModeController.runCustomCommand` 500-505: `pkg ? OutputFormat.INSTALL : GENERIC`.
- `BabyOutputFormatter.parse` 171-175 and `formatForDisplay` 534-537: on exit code 0, INSTALL always becomes `INSTALL_OK`, which displays `baby_summary_install_done` ("%1$s is ready to use!"). The output preview is not shown.
- `BabyCommandRunnerSheet.renderResultUnsafe` 687-706 shows that text as the success summary. The real output is only in the collapsed raw view.

**Why it happens:** `isPackageCommand` matches any command whose program is `pkg/apt/apt-get/dpkg/npm/npx/pnpm/yarn/pip/pip3/pipx/proot-distro`. That includes commands that only read or query something, and commands that run a tool rather than install it.

**Scenario:**
1. The user registers custom shortcuts such as "My packages" = `pkg list-installed`, "Outdated" = `apt list --upgradable`, "Pip libs" = `pip list`, "Search" = `pkg search python`, or "Cow" = `npx cowsay hi`.
2. Before round 3 they showed their output (GENERIC preview).
3. Now each one shows "My packages is ready to use!" (or the Japanese 「… を使う準備ができました！」). The answer the user wanted is hidden behind the raw toggle.
4. The test `BabyControllerRound3Test.customPackageCommand_getsInstallTimeoutAndFormat` (77-89) locks this behaviour in.

**Fix direction:** Separate "package-ness" (timeout, stop warning, Repair) from the output format:
- Keep GENERIC for custom commands and use only the long timeout. The runner's `isPackageRun` and the bar-X warning already follow the command, not the format.
- Alternatively, add a format that shows the GENERIC preview under a neutral "Done" headline.
- Change the test to assert `GENERIC` + `INSTALL_TIMEOUT_SECONDS`.

### L-1 (LOW): "Try again" after a failed in-app repair skips the repair gate and the open-windows warning

**Where:**
- `TermuxInstaller.showBootstrapErrorDialog` 859-865: "Try again" calls `setupBootstrapIfNeeded(activity, whenDone)`.
- For the still-broken prefix, that goes to `showRepairDialog(activity, whenDone, false)` (296), which is the start-up variant: `openSessions = 0` and no `repairBlockReason`.
- Its "Replace" calls `startInstall(…, true)` directly.

**Scenario:**
1. The user repairs from Home with terminal windows open. The repair fails, for example on ENOSPC.
2. When the user taps "Try again", the second step no longer shows `baby_p4_repair_sessions_warning`.
3. Neither `mTermuxTasks` nor `BabyCommandExecutor.isBusy()` is checked.
4. With M-1 of round 3 now fixed, the failure can be parked and shown much later in a new instance (`joinRunningInstallIfAny` from `onResume`). By then a Termux:Boot or Tasker background task, such as `sshd` running from `$PREFIX`, may have started.
5. Confirming the repair moves the prefix aside and deletes it underneath that task. This is exactly the D2-L3 gate, bypassed.

**Fix direction:**
- For `wasRepair`, make "Try again" re-enter the user-repair entry: `startUserRepair(activity, tasks, busy, sessions, whenDone, …)` through a host callback, or pass the gate inputs into the error dialog.
- Alternatively, have `TermuxActivity` handle "Try again" by calling its own `startUserRepair()`.

### L-2 (LOW): A deliberate onboarding exit is remembered for the whole process, not just across recreation

**Where:** `TermuxActivity` 264 (`static volatile boolean sOnboardingUserExited`), set at 2229 and read at 414 and 607. It is never reset.

**Scenario:**
1. A first-time user backs out of onboarding on page 0.
2. Termux's foreground service keeps the process alive as long as any session exists. That is normally until a reboot, a force stop, or "Exit" from the notification.
3. Later the user leaves with Back, which finishes the activity, and launches again from the launcher.
4. The new instance has `savedInstanceState == null` but still sees the flag, so onboarding never comes back. The round-3 intent was "not shown again until the next start" (the recreation case only).

**Fix direction:**
- Save the flag in the instance state (`onSaveInstanceState`) instead of a static, so only recreation carries it.
- Alternatively, clear the static in `onCreate` when `savedInstanceState == null`.

### L-3 (LOW): The new "Needs repair · tap to fix" badge is a tap target about 22 dp tall

**Where:**
- `view_baby_home.xml` 53-63: `wrap_content` with 4 dp vertical padding, a 12 sp text and a 14 dp icon.
- It was made clickable in `BabyModeController.updateStatusBadge` 1581-1590.

**Problem:**
- This badge is now the primary way back to repair on Easy Home, for the audience that most needs large targets.
- Missed taps fall through to the Easy Home root, which consumes them, so the user sees nothing happen.
- Accessibility Scanner flags it, since the minimum target is 48 dp.

**Fix direction:**
- Give the badge `minHeight="48dp"` (or a TouchDelegate) while it is tappable.
- Better, in the needs-repair state show a real button (for example a `MaterialButton` "Repair") in the header row.

---

## 3. Tests

### T-1 (LOW): `failedRepairWithNoLiveActivityIsShownInContextAndKeepAsIsDoesNotCloseTheApp` is timing-dependent and can test the wrong path

**Where:** `TermuxInstallerFlowTest` 298-320, which polls `awaitMain(() -> TermuxInstaller.joinRunningInstallOrReportFailure(second, …))` (310).

**Problem:**
- Unlike `consumePendingFailure`, which the round-2 test polled and which returns false while the install runs, `joinRunningInstallOrReportFailure` returns **true by joining** when the background thread has not yet reached `INSTALL_COORDINATOR.finish()`.
- In that interleaving:
  1. The parked-failure path the test is named after is never exercised.
  2. `attachProgress` shows a `ProgressDialog`.
  3. The error dialog is posted later from the install thread through `runOnUiThread`, possibly after the single `ShadowLooper.idleMainLooper()`.
  4. `ShadowAlertDialog.getLatestAlertDialog()` can then be the `ProgressDialog`, so `getButton(BUTTON_NEGATIVE)` is null, which throws an NPE.
- In practice building `second` (a Robolectric activity setup) usually outlasts the thread's throw-and-finish, so the test passes almost always. The order is still not guaranteed.

**Fix direction:**
- Before creating `second`, wait until `!TermuxInstaller.isInstallRunning()` (`awaitMain`), so the failure is parked deterministically.
- Then call `joinRunningInstallOrReportFailure` once.
- Wait for a non-`ProgressDialog` alert, as `recreatedActivityGetsTheFailureDialogWithTheStorageHint` already does.

**Other round-3 tests:**
- `BabyControllerRound3Test`: the badge test is sound. The custom-format test encodes M-1, as noted above.
- `TermuxInstallerFlowTest.recreatedActivityJoinsARunningRepair…` and `joiningWithNothingRunningDoesNothing`: deterministic, using latches and a polling deadline.
- `BabyTmpCleanerTest`: deterministic (explicit mtimes, symlink cases skip when unsupported).
- `BabyRunnerRound3Test`: uses a real executor with 15 s polling deadlines. It is slow but has no ordering race.
- Still missing: any `TermuxActivity` wiring test (`joinRunningInstallIfAny` from `onResume` and `onServiceConnected`, the onboarding flags, the `switchToProMode` repair offer).

---

## 4. Checked and OK (no finding)

**Rapid taps and swipes:**
- A double tap on the badge: the second `startUserRepair` returns because `mIsBootstrapSetupRunning` is set synchronously.
- Sheet buttons have per-button `ClickGuard`s.
- A mode swipe cannot reach a sheet confirm (the sheet-live, shown and RESUMED gate).

**Recreation (dark mode, language, font) mid-repair:**
- B joins with a progress dialog. A's waiter is skipped as not live.
- Success reaches B. A failure is shown on B, or parked and consumed by the next resume.
- No repair offer appears while the repair runs.
- `joinRunningInstallIfAny` called from both `onServiceConnected` and `onResume` never double-joins.

**Service death and notification "Exit":**
- `onServiceDisconnected` finishes the activity.
- An install thread that is still running reports into the coordinator. A failure is parked. An interrupted swap is recovered on the next start (unchanged).

**Hidden runs:**
- Closing a chip mid-run (`dismiss`) keeps `hasRunning()` true until the run is really over, then refreshes the banner.

**TermuxService tmp cleanup:**
- The generation counter and thread interrupt cancel a stale wipe.
- Only entries older than the destroy time are removed.
- The "do not clear" setting (`days < 0`) is honoured.

**Release workflow:**
- Not triggered by PRs. Release jobs use a read-only cache.
- The draft check precedes `upload --clobber`. A re-run on its own draft works.

**`offerRepairInsteadOfQueueing`:** shows the dialog only when the prefix is truly broken and nothing installs. Otherwise it shows a toast and does not queue the command.

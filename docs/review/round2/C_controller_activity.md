# Round 2 review C: controller / activity (BabyModeController, BabyPreferences, TermuxActivity, view clients, manifest, layouts)

Branch `claude/gallant-keller-o1knkz` @ 98d018a (merges R1-P1..P4). Diff base f5181e3. Line numbers are HEAD.
Method: code reading of the diff plus the unchanged code paths it relies on (terminal-view `TerminalView`, `TermuxService`,
`TermuxTerminalSessionActivityClient`). No device or emulator. Items marked "needs device check" are reasoned from AOSP behaviour.

Summary: CRITICAL 0 · HIGH 2 · MEDIUM 7 · LOW 4

---

## 1. Round-1 verification

| R1 | Verdict | Notes |
|---|---|---|
| C1 hidden terminal | **Fixed** | `lockTerminalForBabyMode` (TermuxActivity 1658-1676) makes the view INVISIBLE, non-focusable, NO_HIDE_DESCENDANTS, ends selection, hides IME, closes the context menu. INVISIBLE views get no touch / generic-pointer (mouse, stylus, wheel) events and cannot take focus, so tap, long-press, Copy/Paste toolbar, hardware keys, Tab focus search, mouse right/middle click and TalkBack are all unreachable. Extra-keys pager is GONE and its handler is guarded; drawer is LOCKED_CLOSED; context menu / options menu guarded. IME open at switch time is hidden and the focus owner disappears. See LOW-4 for one guard that would leak if it were ever reached, and MEDIUM-5 for an a11y side effect of the clickable root. |
| H1 X on running session | **Fixed, with a gap** | Confirm → `finishIfRunning()` (SIGKILL of the shell pid) → poll → remove. Last session asks first. Only the shell is killed: see MEDIUM-4. |
| H2 closing non-current chip | **Fixed for the bar** | `removeTerminalSession` (1022-1057) only reassigns when the removed session was current. Same bug still lives on the automatic path: MEDIUM-3. |
| H3 uiMode/fontScale | **Fixed** | Removed from `configChanges`; recreation now restores sheet kind, runner id and dialog drafts (`saveState`/`restoreState`). Theme, system-bar icons and `sp` sizes are re-read on recreate. |
| M1 fling during selection / mouse | **Fixed** | Blocked at DOWN (1173-1188). New fling problem: HIGH-1. |
| M2 RUN_COMMAND / shortcut / failsafe hidden | **Partial** | Works when the activity instance is alive. Fails whenever the instance is not alive (much wider than "process cold start"): MEDIUM-2. |
| M3 double runs | **Fixed** | Choke point in `startRunSession`, debounce, per-command confirm guard. |
| M4 default vs live mode | **Fixed** | `default_baby_mode` seeds live mode in `TermuxApplication.onCreate`; Settings writes only the default. |
| M5 retained sessions pile up | **Partial (as stated)** | Viewed+finished pruned, oldest finished recycled at the cap. OK. |
| M6 last-session exit without asking | **Fixed** | Confirms with "app will exit". |
| M7 stale chips | **Fixed** | Bar refreshed from `termuxSessionListNotifyUpdated`, chip actions re-check `getIndexOfSession`. |
| M8 recreation drops sheet/input | **Fixed** | (Quick-note draft owned by P2, done there.) |
| L1-L9 | **Fixed** | Checked each; nothing left. |
| D-M2 onboarding killed by singleTask | **Not fixed in practice** | The fix depends on `onNewIntent` running before `onActivityResult`; Android does the opposite: MEDIUM-1. |

---

## 2. Findings

### HIGH-1. A mode-switch fling on Easy Home also "taps" the card or button under the finger (runs a command / opens a sheet over Pro)
- `TermuxActivity.dispatchTouchEvent` 1232-1247: the fling detector is fed the ACTION_UP **before** `super.dispatchTouchEvent(ev)`. `GestureDetector.onFling` fires on that UP and calls `switchToProMode` (→ `hideBabyHome`, root GONE). Then `super` delivers the same UP to the existing touch target. ViewGroup keeps delivering to `mFirstTouchTarget` even after the view went GONE, and `View.onTouchEvent(UP)` performs the click when the finger is still within the view (+touch slop). Prepressed state inside the ScrollView also clicks on UP.
- Scenario: a ≥96 dp horizontal fling that starts and ends on the full-width "next step" card (`baby_next_card`, bound with the same `bindCard` click listener), on the full-width "Find a command" button, or within a grid card (≈150 dp wide on phones). Result: the app switches to Pro AND the card's click runs: a mastered card executes immediately via `runGridItemDirect` (e.g. `pkg update -y`, no sheet, holds the apt lock), a non-mastered card opens the runner sheet, "Find a command" opens the helper sheet, a custom card shows its run confirm. These sheets/dialogs appear over the Pro terminal because `openRunSession` / `openCommandHelper` / `openRunnerSheet` only check `canShowUi()` (not that Easy Home is visible).
- Severity HIGH: an unintended command run from an ordinary navigation gesture.
- Fix: when the detector switched mode on this event, send `ACTION_CANCEL` to the children instead of the UP (`MotionEvent c = MotionEvent.obtain(ev); c.setAction(ACTION_CANCEL); super.dispatchTouchEvent(c); c.recycle(); return true;`). Defense in depth: early-return from controller UI entry points (`openRunSession`, `openCommandHelper`, `openToolInstaller`, `openQuickNote`, `openRunnerSheet`, `runGridItemDirect`, `confirmCommand`) when `!isBabyHomeVisible()`.

### HIGH-2. (Integration P1) The interrupted-install repair flow has no UI, yet the error text tells the user to "Tap Repair"
- `BabyRunSessions.getPendingRepair/startRepair/dismissRepair` (BabyRunSessions.java 47-70) and `TranslatedError.hasRepairAction()/repairCommand` have **no caller** in the app (grep). The banner strings `baby_p1_repair_banner_*`, `baby_p1_repair_action`, `baby_p1_stop_install_warning` are unused.
- `baby_p1_error_dpkg_interrupted` (strings_baby_p1.xml:4) says "Tap Repair, then try again." There is no Repair button anywhere.
- Scenario: user stops an install from the runner or the bar X (now a graceful stop that can leave dpkg half-configured), or Android kills the app mid-install. The marker is persisted, nothing surfaces it. Every later install fails with DPKG_INTERRUPTED pointing at a button that does not exist; the only way out is typing `dpkg --configure -a` in Pro, which the target user does not know.
- Fix (controller + runner, both need it):
  1. Easy Home: in `refreshState()`/`showBabyHome()` read `getRunSessions().getPendingRepair()`; show a banner (reason-specific `baby_p1_repair_banner_*`) with Repair → `openRunSession(startRepair())` and Not now → `dismissRepair()`. Refresh it from the registry listener.
  2. Runner sheet failure state: when `translated.hasRepairAction()`, show a Repair button running `startRepair()`.
  3. `confirmCloseRunSession` (TermuxActivity 1077) and the runner Stop button: for `OutputFormat.INSTALL` runs use `baby_p1_stop_install_warning`.

### MEDIUM-1. D-M2 fix never triggers: `onActivityResult` is delivered before `onNewIntent`
- `onNewIntent` 571-574 re-requests onboarding only if `mIsOnboardingInProgress` is still true. `onActivityResult` 2034-2037 clears that flag and calls `showOnboardingWhenReady()` while `mIsOnboardingRequested` is still false.
- When singleTask clears the onboarding activity, its RESULT_CANCELED is queued on TermuxActivity and the new intent is queued too (activity is stopped). On resume the framework adds `ActivityResultItem` before `NewIntentItem` (AOSP `resumeTopActivityInnerLocked`: "Deliver all pending results" then `newIntents`; pre-P: `scheduleSendResult` before `scheduleNewIntent`). So: result clears the flag and does nothing; `onNewIntent` then sees `mIsOnboardingInProgress == false` and does not re-request. Onboarding stays gone until the next recreation (needs device check, but every API level orders it this way).
- Fix: decide in `onActivityResult`. Have onboarding mark a deliberate exit (e.g. `setResult(RESULT_CANCELED, new Intent().putExtra("user_dismissed", true))` in its `onBackPressed`), and in `onActivityResult` for `REQUEST_CODE_ONBOARDING` set `mIsOnboardingRequested = true` when `resultCode == RESULT_CANCELED && data == null && !isOnboardingCompleted()`. `showOnboardingWhenReady()` in `onResume` then relaunches it. Add a Robolectric test that delivers the result first, then the intent.

### MEDIUM-2. (P3 M2 partial) RUN_COMMAND / session-action sessions stay hidden behind Easy Home whenever no activity instance is alive, not only on a process cold start
- `onServiceConnected` 656-660: without ACTION_RUN, current = `getCurrentStoredSessionOrLast()` (which the service just set to the new session in `handleSessionAction` 767) and `mBabyBaselineSession` = that same session. Nothing compares, so Easy Home stays.
- This happens every time the activity instance is gone while the service lives: Back on the root activity (API < 31 finishes it), task swiped from Recents (foreground service keeps running), "Don't keep activities", or the system destroying a background activity. Scenario: Termux:Widget / Tasker runs an interactive script (default `SWITCH_TO_NEW_SESSION_AND_OPEN_ACTIVITY`) after the user backed out → the activity opens on the Easy grid and the script waits for input invisibly.
- The baseline heuristic also has false positives (see MEDIUM-3: a notification tap forces Pro after an unrelated background exit).
- Fix (needs `TermuxService`): pass an explicit request instead of inferring it. In `TermuxService.handleSessionAction` for `SWITCH_TO_NEW_SESSION_AND_OPEN_ACTIVITY` start the activity with an extra (e.g. `TERMUX_ACTIVITY.EXTRA_SHOW_SESSION = true`, via a `startTermuxActivity(context, boolean showSession)` overload). In `TermuxActivity`, handle it in both `onNewIntent` and `onServiceConnected` (read `getIntent()` before `setIntent(null)`, skip when `mIsActivityRecreated`) → `showRequestedSessionInPro()`. Then drop `mBabyBaselineSession` and its five update sites. The notification intent (`newInstance`) carries no extra, so taps keep the current mode.

### MEDIUM-3. H2 still exists on the automatic removal path: a background session exiting moves the visible terminal (and in Easy mode makes the next notification tap force Pro)
- `TermuxTerminalSessionActivityClient.onSessionFinished` 176/182 → `removeFinishedSession` 479-498, which always does `setCurrentSession(getTermuxSession(min(index, size-1)))`, even when the finished session was not current. Not changed by P3 (the H2 fix lives only in `TermuxActivity.removeTerminalSession`).
- Scenario: sessions [A current, B, C]. B is a non-retained session that exits 0/130 or is a plugin command with a pending result (Tasker/Widget with KEEP_CURRENT session action, or a shell in another tab the user `exit`ed via a plugin). B is auto-removed → current jumps to C. Pro: the next keystrokes meant for A go to C. Easy: current (C) ≠ baseline (A, alive) → the next notification tap goes through `onNewIntent` 598-603 and forces Pro on C.
- Fix: in `removeFinishedSession`, reassign only when `finishedSession == mActivity.getCurrentSession()` (or route both paths through the activity's `removeTerminalSession`). With MEDIUM-2's explicit extra the false Pro switch disappears too.

### MEDIUM-4. Bar X "Anything running in this terminal will stop" only SIGKILLs the shell; background jobs, `nohup`, daemons and detached children keep running
- `closeTerminalSessionNow` 986-988 → `TerminalSession.finishIfRunning()` = `kill(shellPid, SIGKILL)`. The kernel then sends SIGHUP only to the tty's foreground process group. Jobs started with `&` in an interactive shell (own process group), anything that ignores SIGHUP (`nohup`, tmux server, sshd, `npm run dev &`, node children spawned `detached`) survive as orphans of the app process. SIGKILL also prevents bash from sending its own SIGHUP to jobs.
- Scenario: the user starts `python -m http.server &` or an agent that spawns a detached helper in Pro, then closes the chip believing everything stopped (the dialog says so, baby_strings.xml:156). The processes keep CPU/network/battery with no session to see or stop them; the service may even stop (no sessions) while they run.
- Fix: kill the whole session: the shell is the session leader, so every descendant has `sid == shellPid`. Scan `/proc/*/stat` (field 6) for that sid on a background thread and SIGTERM, then SIGKILL after a grace period (P1's executor already has a /proc tree helper to reuse). Or at least soften the message.

### MEDIUM-5. `baby_home_root` is now `clickable="true"`, which merges Easy Home's non-actionable text into one TalkBack item (needs TalkBack check)
- view_baby_home.xml:9. A clickable view with no listener is reported to accessibility as actionable ("Double-tap to activate"). TalkBack does not give separate focus to non-actionable text nodes under a focusable/actionable ancestor; it speaks them as part of that ancestor. Headings, the status badge and section text of Easy Home become one long utterance on the root, and the root itself is an action that does nothing.
- Fix: keep the touch consumption but hide the root from accessibility: `android:importantForAccessibility="no"` on `baby_home_root` (children stay exposed), or drop `clickable` and consume touches with an `OnTouchListener` returning true on the root (the terminal is INVISIBLE now, so this is only defense in depth anyway).

### MEDIUM-6. (Integration P1 M3 partial) Pro terminal and Baby runs still race for the apt/dpkg lock
- The serialization gate (`BabyCommandExecutor.Gate`, 454-509) is in-process and only covers Baby runs. PTY sessions (manual `pkg`, "Open in Pro", agent launch via `switchToProMode(cmd)` 1500-1531) bypass it. The generated `APT_CONFIG` (BabyCommandExecutor ~884-895) has no lock timeout, so a Baby install that meets a Pro-held lock fails at once with LOCK_HELD, and a Pro `pkg` during a Baby install prints raw "Could not get lock".
- Fix: (1) add `DPkg::Lock::Timeout "300";` to the generated APT_CONFIG (apt ≥ 1.9.11; Termux ships 2.x) so Baby runs wait instead of failing; (2) in `switchToProMode(cmd)` / "Open in Pro" / agent launch, if `executor.isBusy()` warn ("An install is running in Easy mode, wait or open anyway"); (3) optionally prefix app-started Pro command sessions with `-o DPkg::Lock::Timeout=300` via the same APT_CONFIG env.

### MEDIUM-7. (Integration P2 M4 partial) English UI still shows Japanese placeholders on the Easy Home grid and in the input dialog
- `BabyActionCatalog.getDisplayCommandPreview` returns e.g. `mkdir -p -- 名前` (BabyActionCatalog 776) and `buildDisplayCommand` uses `式`. Controller call sites not wrapped in `localizePlaceholders`: BabyModeController 657-660 and 671-674 (input dialog preview), 1014 (card command line; also feeds the card `contentDescription` at ~1097, so TalkBack reads Japanese).
- Fix: wrap each in `BabyActionCatalog.localizePlaceholders(activity, …)`.

### LOW-1. (Integration P2 L10) `BabyToolInstallerSheet.setInstallingChecker` is never called
- BabyModeController 324-383 constructs the sheet but never sets the checker, so a running install shows a normal enabled "Install" row after the sheet is reopened. A second tap does not double-run (`startRunSession` dedups on `install:`/`agent:` source id), but the label is wrong.
- Fix: after construction `sheet.setInstallingChecker(src -> findRunningSessionForSource(src) != null);` keep a reference to the open installer sheet and call `setInstallingChecker` again (it repopulates) from `registryListener`.

### LOW-2. Close-then-recreate leaves a killed session in the bar
- `watchSessionExitThenRemove` 999-1016 posts on `mSessionBarHandler`; `onDestroy` 513 removes all callbacks. With uiMode/fontScale now recreating the activity, closing a running chip and then changing dark mode / font size within the 5 s window leaves the SIGKILLed session (exit 137, not auto-removed) as a "failed" chip that the user must close again.
- Fix: on `onServiceConnected`/`onResume`, remove sessions recorded in a small "close requested" set (by `mHandle`, saved in `onSaveInstanceState`) once they are no longer running.

### LOW-3. (Integration P1) Stale lint exemption
- app/lint.xml ignores `NewApi` for `BabyCommandExecutor.java` because of `destroyForcibly`; P1 removed it (line 207 now uses `destroy()`). The exemption now hides any future API-24+ call in the executor. Fix: delete the `<issue id="NewApi">` block.

### LOW-4. Defense-in-depth key guard returns the wrong value (latent)
- `TermuxTerminalViewClient.onKeyDown` 253 returns `false` in Baby mode. In `TerminalView.onKeyDown` (terminal-view 778-803) `false` means "not handled": Enter, Tab, arrows, Esc and Ctrl combos are then written to the session by `handleKeyCode`, and `ACTION_MULTIPLE` text is written directly. Not reachable today (the view is INVISIBLE and unfocusable), but the guard does not do what its comment says if focus ever lands there.
- Fix: return `!e.isSystem()` (swallow non-system keys, let volume/back through).

---

## 3. Integration status (what remains, how to finish)

| Item | Status | To finish |
|---|---|---|
| P2 M4 `localizePlaceholders` | 3 controller call sites missing | MEDIUM-7 |
| P2 L10 `setInstallingChecker` | not wired | LOW-1 |
| P1 repair / stop warning UI | no UI at all | HIGH-2 |
| P1 Pro-terminal pkg serialization / LOCK_HELD | Baby side classified only | MEDIUM-6 |
| P3 M2 cold-start RUN_COMMAND | covers only live instances | MEDIUM-2 (needs a `TermuxService` extra) |
| D-M2 | order-dependent, ineffective | MEDIUM-1 |
| P1 lint exemption | stale | LOW-3 |

## 4. Checked and OK
- Hidden terminal: tap, long-press, selection toolbar, paste (extra key, middle click, context menu), hardware keys, IME open at switch, TalkBack, mouse/stylus/wheel, extra-keys row, drawer: all unreachable in Easy (C1 row above).
- Recreation: dark mode / font scale / locale now recreate; `restoreState` re-opens sheets only when Easy Home is visible; `canShowUi()` blocks late dialogs; tracked dialogs dismissed in `onDestroy`; bootstrap guard is process-wide.
- `onNewIntent`: no loops (`showRequestedSessionInPro` only switches mode; re-shown onboarding cannot recurse). Notification taps keep the mode when no session changed.
- Last-session close: confirmation shown; with Baby runs active the service stays alive (`TermuxService` 934-937).
- `pruneViewedFinishedSessions` removal notifies the drawer adapter through `onTermuxSessionExited` (no ListView "adapter changed without notify" crash); re-entrancy guarded.
- `removeIf` in `BabyPreferences.removeCustomCommand` is safe on minSdk 21 (core library desugaring enabled).
- Rapid mode / chip switching: `switchToBabyMode`/`switchToProMode` idempotent, animation restarts cleanly, live mode write is `apply()`.

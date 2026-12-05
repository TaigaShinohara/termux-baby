# Review C: BabyModeController / BabyPreferences / TermuxActivity fork diff (+ app/manifest/layout/settings)

Scope: BabyModeController.java, BabyPreferences.java, and the fork diff (8629e63..HEAD) of TermuxActivity, TermuxApplication,
TermuxTerminalViewClient, TermuxTerminalExtraKeys, TermuxTerminalSessionActivityClient (the fork changed this file;
TermuxSessionsListViewController is unchanged), SettingsActivity, AndroidManifest.xml, activity_termux.xml, view_baby_home.xml.
I verified every finding below by reading the code. Line numbers are HEAD.

Summary: CRITICAL 1 · HIGH 3 · MEDIUM 8 · LOW 9

---

## CRITICAL

### C1. Touches fall through Baby Home onto the hidden live TerminalView, so typing, paste and mouse clicks go into an invisible shell
- `activity_termux.xml` (fork diff): `view_baby_home` is `<include>`d as a sibling ABOVE `terminal_view` inside `termux_content_container` (FrameLayout). In Baby mode the TerminalView stays `VISIBLE`, focusable and attached to the current session (`TermuxActivity.applyModeUi` 1188-1221 only hides the IME and calls `clearFocus()`).
- `view_baby_home.xml`: the root `LinearLayout` (`baby_home_root`) is not clickable. The bottom `FrameLayout` around `baby_home_find_action_button` (lines ~137-156: paddings of 8dp top, 16dp bottom and 20dp on each side) is not clickable either. FrameLayout dispatch therefore passes any touch in those strips to the next child down, which is `TerminalView`.
- Steps: Baby mode with the default shell running. Tap the 16dp strip under "Find a command" → `TerminalView.onSingleTapUp` (terminal-view TerminalView.java:157) calls `requestFocus()` and then `TermuxTerminalViewClient.onSingleTapUp` (186-206), which calls `KeyboardUtils.showSoftKeyboard` directly and is NOT behind the `isBabyModeActive()` guard the fork added only to `setSoftKeyboardState` and the show runnable. The keyboard opens over Baby Home and every keystroke, Enter included, runs in the invisible shell. The danger gate does not see these commands.
  Long-press in the same strip → `startTextSelectionMode` on the hidden terminal → the floating Copy/Paste toolbar appears over Baby Home, and Paste writes the clipboard into the shell (a trailing newline executes it). If a mouse-tracking TUI is running (htop, vim with `set mouse=a`, tmux), the tap is delivered to it as a click.
- Related: with a hardware keyboard (not touch mode), `clearFocus()` hands focus back to the first focusable view, which is the TerminalView, and Tab/arrow focus search also lands there. TalkBack can still explore the hidden terminal's nodes.
- Fix: in Baby mode, make the terminal non-interactive: `mTerminalView.setVisibility(INVISIBLE)` (or GONE), or `setFocusable(false)` + `setImportantForAccessibility(NO_HIDE_DESCENDANTS)` + `stopTextSelectionMode()`. Restore it in Pro mode. Also give `baby_home_root` `android:clickable="true" android:focusable="true"` so it consumes all touches. Guard `TermuxTerminalViewClient.onSingleTapUp` with `isBabyModeActive()` as defense in depth.

## HIGH

### H1. The session-bar X on a RUNNING terminal session does nothing, after a confirmation dialog that says it will close it
- `TermuxActivity.refreshSessionBar` 1116-1118: running session → `confirmCloseTerminalSession`. The positive button (796) calls `mTermuxService.removeTermuxSession(terminalSession)`.
- `TermuxService.removeTermuxSession` 646-653 only calls `TermuxSession.finish()`, and `finish()` (termux-shared TermuxSession.java:177-179) starts with `if (mTerminalSession.isRunning()) return;`. Nothing is killed or removed. The bar is rebuilt and shows the same chip with the "running" pulse.
- Steps: launch an agent (Claude/Gemini) → its chip shows "running" → X → confirm "Close" → the agent keeps running and keeps using CPU and API calls. The user believes it stopped. On the last session the dialog also promises "the app will exit" (787-790), which never happens.
- Fix: kill first with `terminalSession.finishIfRunning()` (SIGKILL, the same as the drawer's "Kill process"), then remove it when `onSessionFinished` fires, through the same path as `removeFinishedSession` (with current-session reassignment and the last-session finish). Or call `mTermuxTerminalSessionActivityClient.removeFinishedSession` once the session is dead. Refresh the bar from the session-list notify instead of relying on the 2.5s poll.

### H2. Closing a finished chip for a non-current session silently switches the visible Pro terminal, so keystrokes go to the wrong session
- `TermuxActivity` 1118 calls `removeFinishedSession(terminalSession)` for any finished chip. `TermuxTerminalSessionActivityClient.removeFinishedSession` 444-462 was written for "Enter pressed on the CURRENT finished session". After removal it always calls `setCurrentSession(getTermuxSession(min(index, size-1)))`.
- Steps: in Pro mode the user is in session A (index 0). Retained command session B (index 1, e.g. a finished agent or "Open in Pro" run) and shell C (index 2) also exist. Tap X on B's chip → B is removed → `setCurrentSession(C)` → the terminal now shows C. The next command the user types, meant for A, runs in C.
- Fix: add a `removeSession(TerminalSession)` that reassigns the current session only when the removed session IS the current one (`finishedSession == mActivity.getCurrentSession()`), and otherwise just removes it and notifies the list and the bar.

### H3. `uiMode|fontScale` added to `configChanges` without an `onConfigurationChanged`, so dark/light and font-size changes leave the UI stale and mismatched
- `AndroidManifest.xml:55` (commit d0c7a69 added it to avoid losing sheets on recreation). `TermuxActivity` has no `onConfigurationChanged` override (grep: none in app/).
- Steps: open Baby Home in light mode → switch the system to dark (Quick Settings, or scheduled at sunset while the app is in the background) → return. The Activity is not recreated, so all inflated Baby views keep their light `@color/baby_*` values. The next `updateBabySystemBarsAppearance(true)` (onResume, 386-389) reads the NEW night flag and sets light status-bar icons on the old light background, so the icons become invisible. The Pro drawer and the theme from `setActivityTheme()` are also stuck. A font-scale change leaves every XML `sp` size in the top bar, sheets and chips at the old scale.
- Fix: remove `uiMode|fontScale` and keep sheet and run state across recreation instead (the run registry is already app-scoped, so only the open sheet's session id needs saving in `onSaveInstanceState` and rebinding). Or implement `onConfigurationChanged` to re-inflate and re-theme the Baby views, call `buildGrid()` and re-apply the system bars.

## MEDIUM

### M1. A mode-switch fling fires during terminal text selection and inside mouse-tracking TUIs
- `dispatchTouchEvent` 950-965 feeds every unblocked gesture to the fling detector. Blocking (`isModeSwipeBlockedStart`) only covers the drawer edge, the chip bar and the toolbar pager. It ignores `mTerminalView.isSelectingText()` and `mEmulator.isMouseTrackingActive()`.
- Steps: (a) Long-press to select text in Pro, then a quick horizontal drag to extend the selection → the mode switches to Easy and the selection ActionMode stays alive over Baby Home (its Paste then writes into the hidden shell, see C1). (b) In tmux/vim with the mouse on, a horizontal drag is sent to the app as mouse events AND flips the mode.
- Fix: at ACTION_DOWN, also block when `mTerminalView.isSelectingText()` or the current emulator has mouse tracking active. Call `mTerminalView.stopTextSelectionMode()` in `applyModeUi(true)`.

### M2. RUN_COMMAND, the launcher "New session" shortcut and the failsafe session open hidden behind Baby Home
- `TermuxService.handleSessionAction` 701-708 (default `SWITCH_TO_NEW_SESSION_AND_OPEN_ACTIVITY`) and `onServiceConnected` 516-519 (`ACTION_RUN`) make the new session current. Nothing switches the UI to Pro, so `applyModeUi(BabyPreferences.isBabyMode())` keeps Baby Home on top.
- Steps: with Baby mode as the last-used mode, a plugin (Tasker or Termux:Widget) runs an interactive script that waits for input, or the user launches the failsafe shortcut to repair a broken `.bashrc` → they see the Baby grid and the session is invisible.
- Fix: when the activity is opened for a specific session (ACTION_RUN, failsafe extra, session action 0/open-activity, notification tap), call `switchToProMode(null)` after `setCurrentSession`. Add an `onNewIntent` override, because the activity is `singleTask`.

### M3. No in-flight or double-tap guard on the shortcut run paths
- `BabyModeController.runGridItemDirect` 947-962 / `runGridItemDirectUngated` 964-979 start a new session on every tap. A mastered card's tap (913-915) and the re-run button (901) never check `isSourceRunning(item.id)`. `confirmCommand` (401-417) creates a new dialog on each tap.
- Steps: double-tap a mastered card → two concurrent runs of the same command (run count +2, two chips). Double-tap a custom card → two stacked confirm dialogs → confirm both → a side-effecting custom command such as `git pull && make install` or `echo >> log` runs twice.
- Fix: ignore the tap when `isSourceRunning(id)` and open that run's sheet instead. Debounce card clicks and keep at most one pending confirm dialog per item.

### M4. The Settings "default mode" switch writes the same key as the live mode, so the setting is meaningless and changes the current mode
- `SettingsActivity.configureTermuxBabyPreferences` → `BabyPreferences.setBabyMode` (KEY_BABY_MODE_ENABLED). Every tab tap or swipe also writes that key (`switchToBabyMode`/`switchToProMode` 1130-1137), and `onResume` 382-390 forces the UI to match it.
- Steps: in Pro, open Settings and set default = Easy → back → the app jumps to Easy immediately. Set default = Pro, then switch to Easy once → the "default" is now Easy. The UI label says "default" but the value is really "last used".
- Fix: either rename the setting to "Current mode" or split it into `default_mode` (read only at cold start) and `current_mode` (runtime).

### M5. Retained "command" sessions are never auto-removed and pile up to MAX_SESSIONS
- `TermuxTerminalSessionActivityClient.addNewSession(executable…)` sets `setRetainTranscriptOnExit()` for every `addCommandSession`. `onSessionFinished` 155-158 returns early for these, so even exit 0 never auto-removes them. Every "Open in Pro", agent launch (`onLaunchAgent` → `switchToProMode(cmd)`) and Pro hand-off creates one.
- Steps: launch agents or "Open in Pro" about 8 times → "max terminals reached" dialog. Pro's `+` and the next agent launch both fail until the user hunts down X buttons. Combined with H1, running ones cannot be closed from the bar at all.
- Fix: cap or recycle retained sessions (e.g. replace the oldest finished retained session), or auto-remove a retained session once it has been viewed and the user leaves it.

### M6. The X on a finished chip exits the whole app without asking when it is the last session
- `TermuxActivity` 1118 → `removeFinishedSession` → `size == 0` → `finishActivityIfNotFinishing()` (452-454). The "this exits the app" warning exists only in the running-session dialog (`confirmCloseTerminalSession` 787-790), which is a no-op anyway (H1).
- Steps: the user's only remaining session is a finished agent or command session (the shell was exited earlier). In Baby mode they tap X on that chip to tidy the bar → Baby Home disappears and the app closes, while Baby runs may still be in progress.
- Fix: in Baby mode, treat removing the last terminal session as "remove and immediately start a fresh shell", or show the same last-session confirmation on this path.

### M7. Stale terminal chips (up to 2.5s) can attach a removed or dead session to the TerminalView
- Terminal session list changes (`termuxSessionListNotifyUpdated` 1634) do not refresh the bar. Only the 2.5s poll and some explicit calls do. The chip click (1108-1114) calls `setCurrentSession(terminalSession)` without checking that the service still holds it (`setCurrentSession` 297-309 attaches anything).
- Steps: a session exits with code 0 (auto-removed) or is removed from the drawer → tap its chip within the poll window → the view attaches a session that is not in the service list. Pro shows it, Enter calls `removeFinishedSession` with index -1, and the current session jumps to whatever is at index `size-1`.
- Fix: call `refreshSessionBar()` from `termuxSessionListNotifyUpdated()`. In the chip handlers, check `mTermuxService.getIndexOfSession(s) >= 0` before acting.

### M8. Activity recreation (locale change, process restore) silently drops the open runner sheet and any in-progress input
- `BabyModeController.destroy()` 422-426 dismisses the active sheet and dialogs. Nothing records which run session or sheet was open (`onSaveInstanceState` 471-479 only saves the onboarding flag). With `locale` not in `configChanges`, a language change recreates the activity.
- Steps: start a long install in the runner sheet → change the system language (or return after the process was trimmed) → the sheet is gone and the custom-command text the user was typing is lost. Only the chip remains.
- Fix: save `activeSheet` type + `BabyRunSession.id` (and dialog input text) in `onSaveInstanceState`, and re-open with `openRunSession(registry.find(id))` after creation. This also makes the H3 `configChanges` workaround unnecessary.

## LOW

### L1. Dialogs from TermuxActivity are untracked
`confirmCloseTerminalSession` (801), `confirmCloseRunSession` (816) and the `typeCommandInProTerminal` preview (1162) are `.show()`n untracked. On recreation they cause a WindowLeaked, and their lambdas hold the old Activity. Fix: dismiss them in `onDestroy` (track them as the controller does).

### L2. The infinite chip-dot pulse animator keeps running while the activity is stopped
`startSessionDotPulse` (1098) cancels only on detach. The chip views stay attached while the activity sits in the background behind a foreground service, so `ValueAnimator.INFINITE` keeps requesting frames (battery drain). Fix: pause the animators in `onStop` and resume them in `onStart`, or drive the pulse from a drawable animation that stops when the view is invisible.

### L3. The `isCurrent` flag in the chip click closure is stale
It is captured at build time (1105/1109), and the signature only changes on poll. After switching sessions via the drawer or swipe, tapping the now-current chip re-attaches it, while tapping the previously current one does nothing for up to 2.5s. Fix: compute it at click time (`terminalSession == getCurrentSession()`).

### L4. Shells that exited non-zero are hidden from the bar
The filter at 1017 drops non-retained, not-running sessions. Such sessions still exist (upstream keeps them for "press Enter"), count toward MAX_SESSIONS and are unreachable in Baby mode. Fix: show them with a "failed" chip.

### L5. `switchToProMode(cmd)` drops the command when the service is not bound yet
1139-1142: the mode is switched first, then the command is discarded with a "preparing" toast. This happens briefly after recreation, before `onServiceConnected`. Fix: queue it as a pending command and run it in `onServiceConnected`.

### L6. Custom-command salvage regex breaks on braces
`BabyPreferences.salvageCustomCommands` 319-334 uses `\{[^{}]*\}`. Any command containing `{`/`}` (`awk '{print $1}'`, `${HOME}`, `find -exec {} \;`) cannot be recovered from a corrupt save. Separately, once `recovered` is empty the live copy stays corrupt, and the next add overwrites it with a single-item list. The raw text survives only in `custom_commands_corrupt_backup`, and only for the first corruption. Fix: parse with a tolerant JSON tokenizer, or store commands one per key (or per line with escaping), and never overwrite live data that is still unrecovered.

### L7. Deleting a custom command leaves its per-item prefs behind
`showCardMenu` delete (1081-1091) does not remove `run_count_<id>`, `last_result_<id>` or `last_result_ok_<id>`. The keys pile up forever. Fix: remove the per-item keys in the same `commit()`.

### L8. Synchronous `commit()` on the main thread for every tab tap, swipe and run completion
BabyPreferences (e.g. `setBabyMode` 74, `incrementRunCount` 204, `setLastResult` 233), plus repeated JSON parses in `resolvePinnedItems` → `findCustomCommand` per pinned custom id on every `buildGrid()` (onResume, every registry change). Rapid Easy/Pro toggling performs fsyncs on the UI thread. Fix: use `apply()` for the hot, non-critical keys (mode, counts, results), and parse the custom commands once per `buildGrid`.

### L9. Bootstrap re-entry on recreation during install (pre-existing upstream, still present)
`ensureBootstrapAndInitialSession` (1309) guards only per Activity instance with `mIsBootstrapSetupRunning`. A recreation during the first install (locale change) starts a second `setupBootstrapIfNeeded` on the same staging directory. Fix: use a process-wide static/AtomicBoolean "install in progress" in TermuxInstaller.

---

## Checked and found OK (no finding)
- Danger gate: all controller paths (`runCommandInSheet`, `runCustomCommand`, `runGridItemDirect`, runner re-run and "Open in Pro" through `setRunConfirmation`) check `dangerMatch`. Installer and agent paths skip it on purpose, for fixed catalog commands. No bypass found inside the controller (the touch fall-through in C1 is the real bypass).
- Registry callbacks run on the main thread (the executor posts to `Looper.getMainLooper()`). The controller unregisters its listener in `destroy()`. The session-bar poll is removed in `onStop` and `onDestroy`.
- `getCurrentSession()` null-safety in the new code (`refreshSessionBar`, `updateBabySystemBarsAppearance`, `addNewSession`) is fine.
- `BabyPreferences` key types are consistent across the fork's history (no String/Set/Int type flip found), so there is no ClassCastException on upgrade. Onboarding goal and preset values are normalized.
- `showCardMenu` and `movePinned` index handling is bounds-checked.

## Cross-cutting notes for other reviewers
- `BabyModeController.dismissRunSession` → `session.cancel()` then `registry.remove()`. Whether the child process really dies is up to the executor (`ExecutionHandle.cancel`).
- `TermuxService.onDestroy` cancels all Baby runs. That is correct for "Exit" from the notification, but the runs are app-scoped, so a service restart by the system would silently cancel them.

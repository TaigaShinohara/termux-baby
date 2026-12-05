# Round 2 review A: execution core (after the merge of the four R1 fix branches)

- Branch: `claude/gallant-keller-o1knkz` at `98d018a`. Round-1 changes reviewed with `git diff f5181e3 HEAD`.
- Paths below are relative to `app/src/main/java/com/termux/app/` unless stated.

**Counts: CRITICAL 0, HIGH 1, MEDIUM 6, LOW 6.**

---

## Round-1 status check

| Round-1 ID | Verdict |
|---|---|
| A-C1 | **Fixed.** `destroyForcibly`, `waitFor(long,TimeUnit)`, `computeIfAbsent` and `String.join` are all gone. Teardown catches `Throwable`. `Callback.onStarted` is a default interface method, which D8 desugars for minSdk 21. Core-library desugaring is enabled (`desugar_jdk_libs:1.1.5`). I found no unguarded API 24+ calls in scope. See L-4 for the stale lint ignore. |
| A-H1 | **Fixed.** `ExecutionHandle.cancel()` only sets a flag. The sheet, controller and service paths do no blocking work. See M-6 for a side effect in `TermuxService.onDestroy`. |
| A-H2 / B-M1 | **Fixed**, with one gap: `dpkg` called directly by the repair command does not get the conffile policy (M-3). |
| A-H3 / B-H1 | **Half-fixed.** The graceful-stop backend and the marker exist, but nothing in the UI uses them (H-1). The stop warning is also not shown. The escalation logic leaks processes (M-1), and the marker bookkeeping has holes (M-4, M-5). |
| A-H4 / B-M11 | **Fixed.** The head+tail buffer is correct, collapses `\r`, and evicts whole lines only. |
| A-M1 | **Fixed.** The wake lock has a timeout and is refreshed on every registry change. The Wi-Fi lock is released when idle and in `onDestroy`. No leak found. One early release is described in M-4. |
| A-M2 | **Fixed, but ordered wrong** (M-2). |
| A-M3 / B-H2 | **Fixed.** QUEUED is rendered. Queue order is not FIFO (L-2). |
| A-M4, A-M5, A-M6, A-M7, A-M8 | **Fixed.** M7 checked: `onComplete` is delivered on every path, including an executor rejection and a quitting looper. |
| A-L1 to A-L6 | **Fixed.** L6 introduced a small regression (L-1). |

---

## HIGH

### H-1. The interrupted-install repair flow is not connected to any UI, and the error message tells the user to "Tap Repair" on a button that does not exist

**What is missing**
- None of these has a caller anywhere in `app/src/main`:
  - `BabyRunSessions.getPendingRepair()` (`baby/BabyRunSessions.java:51`)
  - `startRepair()` (`:66`)
  - `dismissRepair()` (`:56`)
  - `TranslatedError.hasRepairAction()` and `repairCommand` (`baby/BabyErrorTranslator.java:93-116`)
- These strings have zero references: `baby_p1_repair_banner_*`, `baby_p1_repair_action`, `baby_p1_repair_dismiss`, `baby_p1_stop_install_warning`.
- `BabyCommandRunnerSheet.showErrorState` (`baby/BabyCommandRunnerSheet.java:577-584`) only shows the recovery button for `hasInstallAction()`.
- The runner's Stop button (`:217-224`) cancels an install immediately, with no confirmation. B-H1 asked for that confirmation.

**Failure scenario**
1. The user taps Stop during "Install Python", or the app is swiped away and killed mid-install.
2. The next install fails with `E: dpkg was interrupted…`.
3. The translator maps this to `DPKG_INTERRUPTED`, and the sheet shows `baby_p1_error_dpkg_interrupted`: "…Tap Repair, then try again." The Japanese string says the same.
4. There is no Repair button and no repair banner. The beginner is stuck exactly as in round 1.
5. Nothing ever reads the persisted repair offer.

**Fix direction**
- In `showErrorState`, show the recovery button when `error.hasRepairAction()`. It should start `runSessions.startRepair()`, or a run of `error.repairCommand` for `PACKAGE_NOT_FOUND` ("pkg update").
- Render a Home banner from `getPendingRepair()`, with Repair and Not now (`dismissRepair()`).
- Show `baby_p1_stop_install_warning` before cancelling an `OutputFormat.INSTALL` or `UPDATE` session.
- Fix M-3, M-4 and M-5 at the same time. Wiring the banner makes their false or missing offers visible.

---

## MEDIUM

### M-1. Stop and timeout escalation leaks any process that outlives the root shell (verified with dash)

**Where**
- `baby/BabyCommandExecutor.java:232-247` (`stopProcessTree`), `:251-258` (`signalTree`), `:177-202` (`destroyProcessTree`).

**What goes wrong**
1. Phase 1 sends SIGINT to the root `sh` and every descendant.
2. `$PREFIX/bin/sh` is dash. Its foreground child dies of SIGINT, so dash re-raises SIGINT and dies too.
3. Any descendant that ignores or survives SIGINT is reparented to PPID 1. This includes every `cmd &` background job, which POSIX makes SIGINT-immune in a non-interactive shell, and any program that handles SIGINT and keeps going.
4. Phase 2 calls `signalTree(root, SIGTERM)`, which re-scans `/proc` for descendants of the now-dead root. It finds none, so it signals only `[root]`.
5. `awaitGone(process, [root])` is then immediately true, and `stopProcessTree` returns. SIGTERM and SIGKILL never reach the survivors.
6. Even if the code fell through, `destroyProcessTree` skips all killing when `!isProcessRunning(process)` (`:180`). An orphan is also no longer findable by parent pid.

**Reproduced here**
- Command: `dash -c 'exec </dev/null; sleep 300 & sleep 200'`, launched with default signal dispositions.
- After SIGINT to the tree, the root exits with -2, `sleep 300` is left with PPID 1, and a descendant scan of the root returns `[]`.

**Scenario**
1. A learner's custom command `python3 -m http.server 8000 & sleep 15`, or any script with a background job, hits the 20 s timeout or is stopped.
2. The server keeps running forever, holding the port and the CPU, with no wake lock.
3. The next run fails with "Address already in use".
4. The same applies to a package-manager child that survives SIGINT: it keeps holding the dpkg lock after the run is reported as stopped and the gate is released, so the next queued install fails with `LOCK_HELD`.

**Fix direction**
- Keep the set of every pid seen in any phase. Snapshot the tree once before the first signal, then rescan each pid's own children and union them in.
- Escalate SIGTERM and then SIGKILL on every pid in that set that `isPidAlive`, whether or not the root is still alive.
- Better: run the command as `setsid`, or use `exec setsid sh -c …` when available, and signal the negative pgid. Orphans then stay addressable.

### M-2. Exit 137/143 (phantom-process or low-memory kill) is classified after the text heuristics, so it is usually misreported

**Where**
- `baby/BabyErrorTranslator.java:241-243`. The signal check runs after the network, permission, `no such file or directory` and similar checks at `:189-236`.

**What goes wrong**
- The 8 KB head of the output is always kept.
- Any early warning containing "No such file or directory", "Permission denied", "cannot access", "does not exist" or "command not found" wins over the exit code. These are common: npm `ENOENT` warnings, proot binding warnings, and `ls` of a missing optional path inside a script.

**Scenario**
1. The Android 12+ phantom-process killer SIGKILLs `node` during an agent install (exit 137). The log contains an earlier `npm WARN … ENOENT: no such file or directory`.
2. The user is told a file was not found, instead of `baby_p1_error_killed` ("keep the app open…").
3. `BabyInterruptedRunStore.end` (`baby/BabyInterruptedRunStore.java:123-130`) uses the same `classify`, so the KILLED_BY_SYSTEM repair offer is not set either.

**Fix direction**
- Check `exitCode == 137 || exitCode == 143` (for runs not cancelled or timed out) right after the `DPKG_INTERRUPTED` and `LOCK_HELD` checks, before any substring heuristics.

### M-3. The repair command runs `dpkg --configure -a` without the conffile policy, so it fails in the exact case it exists for

**Where**
- `baby/BabyInterruptedRunStore.java:59-60`: `REPAIR_COMMAND = "dpkg --configure -a; apt-get -y --fix-broken install"`.

**What goes wrong**
- The conffile policy is set only through `APT_CONFIG` `Dpkg::Options` (`baby/BabyCommandExecutor.java:887-901`). apt passes those options when it calls dpkg. A direct `dpkg` invocation never reads `APT_CONFIG`.
- stdin is now `/dev/null`.

**Scenario**
1. An install was interrupted while configuring `bash`, `apt` or `openssl` after the user (or `termux-change-repo`) modified a conffile. This is the round-1 H2/H3 scenario.
2. In the repair run, `dpkg --configure -a` reaches the conffile question and reads EOF. dpkg reports "end of file on stdin at conffile prompt" and leaves the package half-configured.
3. `apt-get --fix-broken` then fails the same way, or with "dpkg was interrupted".
4. The repair can never succeed from Baby.

**Fix direction**
- Use `dpkg --force-confdef --force-confold --configure -a; apt-get -y --fix-broken install`, or export `DPKG_FORCE=confdef,confold` for Baby runs.

### M-4. Closing a running session from the session bar detaches it before it finishes: no marker end, early lock release, lost bookkeeping

**Where**
- `baby/BabyModeController.java:885-890` (`dismissRunSession`): `session.cancel(); runSessionRegistry.remove(session);`.
- Called from `TermuxActivity.java:1373` and `:1077-1088`, the chip close button and its confirm dialog.

**What goes wrong**
- `cancel()` is now asynchronous. The session stays STOPPING for up to about 8 s (package grace period) plus the teardown.
- `remove()` immediately detaches `sessionForwarder` (`baby/BabyRunSessionRegistry.java:84-94`), so the session's final `onStateChanged` never reaches the registry listeners. As a result:
  - The `BabyRunSessions` completion listener (`baby/BabyRunSessions.java:25-41`) never runs `BabyInterruptedRunStore.end`. `K_IN_PROGRESS` stays true, so the CANCELLED repair offer is missed, and on the next cold start `recoverAfterProcessDeath` raises a false "the app closed during an install".
  - `recordCompletion` is skipped even if the command finished by itself during STOPPING.
  - `TermuxService.babyRunListener` (`TermuxService.java:123-135`) sees `hasRunning() == false` and releases the wake lock and Wi-Fi lock. If nothing else is open, it can also stop the service, all while dpkg is still in its SIGINT/SIGTERM grace window.
  - A run queued behind it shows the generic "Waiting in line…", because `findBlocker` can no longer see it.

**Fix direction**
- Mark the session "dismissed" (hidden from the bar) but keep it in the registry until `finish()`, then remove it.
- Alternatively, call `BabyInterruptedRunStore.end` from `BabyRunSession.finish` through a session-level hook, so it does not depend on registry membership.

### M-5. Interrupted-run marker bookkeeping is wrong in common sequences

**Where**
- `baby/BabyRunSessions.java:25-41`, `baby/BabyInterruptedRunStore.java:106-135`.

**Case (a): the "in progress" flag gets stuck**
1. Start "Install Python" (a package command), then tap "See files" (`ls`, queued).
2. The install succeeds. `end(install, otherRunsActive = registry.hasRunning() == true)` keeps `K_IN_PROGRESS = true` because `ls` is active.
3. `ls` finishes. `end(ls)` returns at `:109` (`!isPackageCommand`), so nothing ever clears the flag.
4. On the next cold start, `recoverAfterProcessDeath` (`:138-148`) records `PROCESS_DIED` and offers a repair for an install that succeeded.

**Case (b): cancelling a run that never started**
1. Cancel an install that is still QUEUED and never started.
2. `hasStarted()` is already true (it is set in `start()`, `baby/BabyRunSession.java:206`), so `end()` runs. The state is CANCELLED, so `setRepair(CANCELLED)` runs: "You stopped an install half-way" for a command that never executed.
3. `begin()` correctly did not run for it, because the state was never RUNNING.

**Case (c): queued sessions count as active**
- `otherRunsActive` also counts QUEUED sessions, which have not touched dpkg.

These cases are invisible today only because of H-1. They surface as soon as the banner is connected.

**Fix direction**
- Only call `end()` when `session.markerBegun` is true.
- Pass "other package runs that have begun", not `hasRunning()`.
- Alternatively, keep a per-session-id set instead of one boolean.

### M-6. `TermuxService.onDestroy` wipes `$PREFIX/tmp` while the asynchronous stop is still running, which deletes the pid file the teardown needs

**Where**
- `TermuxService.java:204-206`: `cancelRunning()` (now flag-only) is followed immediately by `TermuxShellUtils.clearTermuxTMPDIR(true)`, which empties the whole TMPDIR.
- Before round 1, the cancel was synchronous, so the tree was dead before TMPDIR was cleared.

**What gets deleted**
- `baby-cmd-*.pid`, which is the root-pid fallback (`baby/BabyCommandExecutor.java:315-320`).
- `baby-apt.conf`.
- dpkg/apt/npm temp files of the run being stopped.

**Scenario**
1. The user taps "Exit" in the notification during an install.
2. The worker wakes up within 50 ms, but the pid file is already gone.
3. On devices where the reflective `Process.pid` lookup is refused (hidden-API policy), `rootPid` returns -1.
4. `stopProcessTree` then skips the whole SIGINT/SIGTERM phase, and `destroyProcessTree` skips the tree kill. Only `process.destroy()` on `sh` happens.
5. apt/dpkg are orphaned and keep running without a wake lock, with their tmp files deleted underneath them.

**Fix direction**
- In `onDestroy`, wait a bounded time for active Baby runs to reach a terminal state before clearing TMPDIR, or skip clearing while `registry.hasRunning()`.
- Read and cache the root pid in the handle as soon as the pid file appears, rather than re-reading the file at teardown.
- Store the pid file outside TMPDIR, for example in the app cache dir.

---

## LOW

### L-1. Shell defaults are written asynchronously and race with the first terminal session
- `baby/BabyShellDefaults.java:129-140` now returns immediately.
- `TermuxActivity.onBootstrapReady` (`TermuxActivity.java:1776`) creates the first session right after that call. `onServiceConnected` (`:645`) does the same when sessions exist.
- On a fresh install, the first bash can source `~/.bashrc` before the background thread has written it, so that session lacks the Baby prompt and aliases.
- Fix: run the I/O off the main thread but create the first session from the completion callback. Alternatively, write synchronously in the bootstrap-installer thread.

### L-2. The queue is not FIFO despite the javadoc
- `baby/BabyCommandExecutor.java:627` polls `tryLock(100ms)` on a fair lock.
- Every timeout drops the thread out of the wait queue, and it re-enters at the tail. With two or more queued runs, the order is effectively the order of their last re-poll.
- Example: "Install Python" then "Install git" queued behind an install can run git first.
- Fix: use a ticket counter (`AtomicLong next/serving` plus a condition), or a single-thread executor per gate, with a cancel check while waiting.

### L-3. Run-state rendering gaps outside the runner
- Session bar (`TermuxActivity.java:1352-1361`): QUEUED and STOPPING chips say "Running", and a CANCELLED chip says "Failed" with a warning icon.
- Runner: the Stop button calls `cancel()` and then `dismiss()` (`baby/BabyCommandRunnerSheet.java:217-224`), so the new "Stopping safely…" headline is never seen at the moment of stopping.
- A cancelled run re-opened later shows the generic error title and message (`BabyErrorTranslator.java:314-317`).

### L-4. Stale lint suppression on the most API-sensitive file
- `app/lint.xml` ignores `NewApi` for `BabyCommandExecutor.java` "until destroyForcibly is guarded". It is gone now.
- The ignore hides any future API 24+/26+ regression in exactly the file that crashed in round 1 (C1).
- Fix: delete the entry.

### L-5. The expanded live log re-lays out about 64 K chars every 120 ms on the main thread
- `baby/BabyCommandRunnerSheet.java:122` calls `setText(getOutputText())` on every flush. Each flush rebuilds the full head+tail string, about 64 KB.
- Before round 1 the text froze at 64 K. Now the tail changes constantly, so a long install with the raw view open keeps the UI thread busy for the whole run. This causes jank and battery drain on low-end phones.
- Fix: append only the delta, or throttle raw updates (for example to 1 s) and cap the live view to the tail.

### L-6. `isPackageCommand` has false positives
- `baby/BabyInterruptedRunStore.java:74-75` matches `apt`, `pkg`, `pip` and similar as any word delimited by non-`[a-z0-9_-]` characters.
- So `cat apt.txt`, `ls ~/pkg`, `echo npm` and `mkdir -p -- 'pip'` count as package commands. They get the 8 s stop grace and, once H-1 is wired, a repair offer after Stop or timeout.
- Fix: match only in command position (the start of the command or after `;`, `&&`, `||` or `|`, optionally after `sudo`/`env`), not anywhere in the string.

---

## Checked and found OK
- **Merged enums:** every switch over `ErrorCategory` handles the new values or has a `default`. There are no switches over `BabyRunSession.State`. All `isRunning()` callers correctly include QUEUED and STOPPING. en/ja string parity holds for `strings_baby_p1..p4`.
- **Cancel races:** double cancel, cancel while queued (no process started, lock released), cancel versus natural exit (the natural result wins), and `start()` re-entry are all handled. `onComplete` is always delivered exactly once and on main, and output never arrives after it.
- **Shutdown:** `shutdownNow` from the onboarding executor interrupts the worker. The `InterruptedException` path still kills the tree and releases the gate.
- **Output pipeline:** the reader threads are daemon threads with bounded joins, and stdin is closed. A full disk does not break a run: the pid write is redirected to `/dev/null`, and failures to write the APT config or prefs are swallowed.
- **Environment:** `TermuxShellEnvironment` is merged correctly, then PATH, TERM and LD_PRELOAD are overridden. `APT_CONFIG` is read by apt in addition to its normal configuration, not instead of it.

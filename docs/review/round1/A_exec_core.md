# Review A: Baby execution core (executor, run sessions, registry, shell defaults, translator, formatter, service/PTY integration)

Base: 8629e63..HEAD. All paths below are relative to app/src/main/java/com/termux/app/ unless stated.

## Architecture fact the brief gets wrong
Baby card runs do **not** use terminal sessions. `BabyCommandExecutor` starts `$PREFIX/bin/sh -c "echo $$ > <pidfile>; <command>"` through `ProcessBuilder`. There is no PTY. stdout and stderr go through pipes. The only PTY path is "Open in Pro" or an agent launch: `TermuxActivity.switchToProMode` calls `TermuxTerminalSessionActivityClient.addCommandSession`, which runs `sh -c` in a new session. Baby never writes to an existing session's input. So "a card sends input to a busy python, nano or less shell" and "the user types while a command is in flight" cannot cause cross-talk. There is also no marker or sentinel to parse or spoof. The pid file is the only sentinel (see L2).

Counts: CRITICAL 1, HIGH 4, MEDIUM 8, LOW 8.

---

## CRITICAL

### C1. Any cancel or timeout crashes the app on Android 5.0–7.1 (API 21–25; minSdk is 21)
- `baby/BabyCommandExecutor.java:189` calls `process.destroyForcibly()`. `:266` calls `killer.waitFor(1, TimeUnit.SECONDS)`. On Android both of these `java.lang.Process` methods exist only from **API 26**. Desugaring cannot backport instance methods of `Process`, and lint `NewApi` is not run by lintVital.
- On API < 26 the calls throw `NoSuchMethodError`, which is an `Error`. The surrounding `catch (Exception ignored)` blocks (`:186`, `:190`, `:267`) do not catch it, so it escapes `destroyProcessTree`. Note that `waitForProcess` was written to be "API 21-compatible" (`:695`), but this helper was not.
- Failure scenarios:
  - On an Android 7.1 phone, the user starts "pkg update" and taps Cancel. Cancel runs `ExecutionHandle.cancel` → `destroyProcessTree` → `sigkill` → `waitFor(long, TimeUnit)` on the **main thread**, and the app crashes.
  - Any timeout, for example a 20 s custom command, hits the same code at `:536` on the worker thread. The exception is uncaught, `onComplete` is never posted, and the crash handler kills the process.
- Fix:
  - Use only API-21 APIs: `process.destroy()`, and poll `exitValue()` as `waitForProcess` already does.
  - Drop the `kill` subprocess, because `android.os.Process.sendSignal` already sent SIGKILL.
  - Catch `Throwable` around best-effort cleanup.
  - Add a JVM or Robolectric test running at `@Config(sdk=24)`, and enable `NewApi` as fatal in lint.

---

## HIGH

### H1. Cancel does seconds of blocking work on the UI thread (ANR risk)
- `ExecutionHandle.cancel()` (`BabyCommandExecutor.java:134-141`) calls `destroyProcessTree` synchronously. That method does all of the following:
  - Up to 3 full `/proc` scans, with a 30 ms sleep between them.
  - For **every** descendant, a fork/exec of `kill -9` with `waitFor` up to 1 s (`:265-266`). This is redundant after `sendSignal`.
  - A busy-wait of up to 300 ms for the root to die (`:195-208`).
- Callers on the main thread:
  - `BabyCommandRunnerSheet.java:183, :201`: the Cancel, Close and "type myself" buttons.
  - `BabyModeController.dismissRunSession` (`:702-707`).
  - `BabyRunSessions.cancelRunning` from `TermuxService.onDestroy` (`TermuxService.java:188`).
- Scenario: an npm agent install has about 15–30 descendants (node, sh, make, clang). The user taps Cancel. 15–30 fork/execs from the app process plus the sleeps block input for several seconds on a low-end phone, which can trigger an ANR or "app not responding" dialog. A double-tap on Cancel queues a second blocking pass.
- Also, the worker already polls `isCancelled()` every 50 ms (`:708`) and does the tree kill itself (`:536`), so the UI-thread kill is duplicated work.
- Fix:
  - `cancel()` should only set the flag. At most it should `sendSignal(rootPid, SIGTERM)`, which is one syscall.
  - Let the worker do the tree teardown.
  - Better still, start the command in its own process group or session (`setsid sh -c …` or `exec setsid …`) and kill `-pgid` once, instead of scanning `/proc`.

### H2. stdin is never closed, so any prompt hangs for the whole timeout (up to 30 min)
- `ProcessBuilder` leaves stdin as an open pipe (`BabyCommandExecutor.java:496-516`). Nothing calls `process.getOutputStream().close()` and nothing redirects from `/dev/null`. No `DEBIAN_FRONTEND`, `CI` or `npm_config_yes` is set (`:501-507`).
- Scenarios:
  - **"pkg update -y"** (`BabyActionCatalog.java:366`, `INSTALL_TIMEOUT_SECONDS` = 1800) upgrades a package whose conffile the user or a script modified, for example `$PREFIX/etc/bash.bashrc` or `motd`. dpkg asks `*** bash.bashrc (Y/I/N/O/D/Z) [default=N] ?`, and `-y` does not answer conffile prompts. The read blocks on the never-closed pipe, the spinner runs for **30 minutes**, and then the timeout SIGKILLs dpkg mid-configure (see H3).
  - The same happens with `npx`/npm "Ok to proceed? (y)", with `proot-distro` or `apt` questions, and with custom commands such as `python3`, `cat` or `read x`. Custom commands at least die after 20 s, but they are reported as "timeout" rather than "this command waits for typing".
- Fix:
  - Call `process.getOutputStream().close()` immediately after `start()`.
  - Export `DEBIAN_FRONTEND=noninteractive`.
  - Pass `-o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold` for pkg/apt, or set them via `APT_CONFIG`.
  - Set `npm_config_yes=true` and `CI=1`.
  - Detect commands that read stdin and route them to Pro (PTY) instead.

### H3. Cancel, timeout or process death SIGKILLs apt/dpkg mid-transaction, with no recovery path
- `destroyProcessTree` sends SIGKILL (`:173`, `:184`) to every descendant immediately. There is no SIGTERM or SIGINT first and no grace period. Cancelling an install while apt is unpacking or dpkg is configuring leaves `$PREFIX/var/lib/dpkg/lock*` or a half-configured package.
- The same thing happens when Android kills the app process group (low-memory kill, "force stop", OEM killers), because the `sh` tree is a child of the app process.
- `BabyRunSessions` and the registry live only in memory (`TermuxApplication.java:25-29`). After a process death, nothing records that an install was in flight.
- Scenario:
  1. The user starts "Install Python", then gets impatient and taps Cancel, or switches apps and the OS kills Termux Baby.
  2. Every later install fails with `E: dpkg was interrupted, you must manually run 'dpkg --configure -a'` or `Could not get lock`.
  3. `BabyErrorTranslator.classify` has no category for this (`BabyErrorTranslator.java:127-172`), so it returns UNKNOWN and the generic "something went wrong". The beginner has no way to recover.
- Fix:
  - Send SIGINT or SIGTERM to the process group first, wait about 3–5 s, then SIGKILL.
  - Show a "stopping safely…" state, and warn before cancelling an INSTALL or UPDATE run.
  - Persist an in-flight marker (sourceId, command, start time) in SharedPreferences, and on next launch report the run as "interrupted".
  - Add a translator category for `dpkg was interrupted`, `Could not get lock` and `Unable to acquire the dpkg frontend lock`, with a one-tap `dpkg --configure -a` recovery.

### H4. Output buffers keep the head and drop the tail, so the real error is lost and the live log freezes
- Executor: `readStream` appends only while `out.length() < 65536` (`BabyCommandExecutor.java:730-733`). Session: `onOutputChunk` does the same (`BabyRunSession.java:165-168`). After 64 K chars, all new output is discarded.
- Scenario:
  1. An agent install (`AGY_INSTALL_COMMAND`: proot-distro downloads Debian with curl progress meters on stderr, then apt-get inside), or a big `pkg update`, or `npm install`, produces more than 64 K of progress text.
  2. The run fails at the end, for example with a sha256 mismatch, `npm ERR!` or `E: Failed to fetch`.
  3. That line is not in `result.stderr` or `result.stdout`. `classify()` returns UNKNOWN or misclassifies, and the raw output shown in `renderResult` stops tens of minutes before the failure.
  4. While the run is in progress, `getOutputText()` stops growing but `lastLine` keeps moving, so the expanded log looks frozen.
- The FILES summary is also silently undercounted for large folders, because `parseFiles` runs on the truncated head.
- Fix:
  - Use a bounded head+tail buffer, for example the first 8 K plus a 56 K ring buffer of the latest output, with an explicit "… N lines omitted …" marker.
  - Run classification on the tail.
  - Collapse `\r`-overwritten progress lines before storing.

---

## MEDIUM

### M1. No wake lock while a Baby run is active
- `TermuxService` keeps the process in the foreground while `babyRunsActive` (`TermuxService.java:113-120, 873-874`) but never acquires a partial WakeLock or WifiLock.
- Scenario: the user starts a 10–20 minute agent install and turns the screen off. The CPU suspends and Wi-Fi may power-save, so the download stalls and apt or curl report `Connection timed out` or `Failed to fetch`. The run is shown as a network problem.
- Fix: acquire a partial WakeLock and WifiLock while `babyRunsActive` (the service already has `actionAcquireWakeLock`), and release it when the last run ends.

### M2. Signal-killed runs (exit 137) get the generic message
- Android 12+ "phantom process" killing and low-memory kills SIGKILL child processes of apps that use a lot of CPU in the background, which is the classic Termux problem with heavy `npm` or `clang` builds. The exit code becomes 128+9.
- `classify()` has no `exitCode > 128` branch, so the user sees "something went wrong" with no hint to keep the app open or disable the phantom-process limit.
- Fix: map 137 and 143 (or any signal exit that was not `cancelled` or `timedOut`) to a "the phone stopped this task" category with guidance.

### M3. Queued runs look identical to running ones, and serialization is only partial
- `executionLock` (`:327`, `:412-419`) correctly serializes Baby runs, but `BabyRunSession.State` has no QUEUED state.
- Scenario: a 20 s "See files" tapped during a 30-minute install shows a spinner for up to 30 minutes with no explanation. The user thinks the app hung and cancels or force-stops it, which leads to H3.
- The lock is per executor instance:
  - `BabyOnboardingActivity.java:287` creates its own `BabyCommandExecutor`, which has a separate lock.
  - The Pro terminal (`pkg install` typed by the user) is never serialized against Baby runs.
  - Concurrent apt runs produce `Could not get lock`, which is classified UNKNOWN.
- Fix:
  - Add a QUEUED state and a "waiting for <title> to finish" message.
  - Share a single executor through `TermuxApplication`.
  - Classify the apt lock message (see H3).

### M4. The Baby command environment differs from the terminal's
- `executeBlockingLocked` builds the environment by hand (`:501-507`): PREFIX, HOME, TMPDIR, PATH, LANG and TERM on top of the app process's own environment. It skips `TermuxShellEnvironment`, so the TERMUX_* app variables, COLORTERM and others are missing.
- `LD_PRELOAD` (termux-exec) is set only by Termux's `login` script. Neither the Baby executor nor `addCommandSession` (non-login `sh -c`, `TermuxActivity.java:1144`) has it.
- Scripts with `#!/usr/bin/env node` or `#!/bin/bash` shebangs then fail with "No such file or directory". This includes npm-installed CLIs such as the `claude` and `gemini` agent launch commands and user scripts, and the error is classified as FILE_NOT_FOUND. This needs verification on a device with current termux-exec.
- `TERM=xterm-256color` without a tty is also inconsistent.
- Fix: start from `new TermuxShellEnvironment().getEnvironment(context, false)` and add `LD_PRELOAD=$PREFIX/lib/libtermux-exec.so` when that file exists. Apply the same to `addCommandSession`.

### M5. The failure preview shows the first lines, not the error lines
- `BabyOutputFormatter.parse` (`:150-159`) builds the FAILED preview from `extractFirstLines(stderr, 2)`.
- With stdout piped, apt always prints `WARNING: apt does not have a stable CLI interface. Use with caution in scripts.` first. That warning appears in every `pkg` failure card, and the real error (usually the last `E:` line, or the end of `npm ERR!`) is cut off in multi-line failures.
- Fix: prefer the last non-blank lines, and in particular lines matching `^(E|error|ERR!|fatal):`. Filter the known apt CLI warning.

### M6. Missing translator categories for common phone failures
- `classify()` (`BabyErrorTranslator.java:127-172`) has nothing for:
  - Storage full: `No space left on device`. This is a very common cause on phones and is classified UNKNOWN.
  - The dpkg lock or interrupted state (H3).
  - `Unable to locate package`.
  - Signal kills (M2).
- Fix: add these categories with friendly messages and recovery actions.

### M7. A worker exception leaves a session stuck in RUNNING forever
- `executeAsync` (`:389-392`) does not wrap `executeBlocking` in try/catch. Any RuntimeException or Error skips `dispatchToMain(onComplete)`. Examples are C1, or a `SecurityException` or `IllegalArgumentException` from `ProcessBuilder`.
- Consequences:
  - `BabyRunSession.state` stays RUNNING.
  - `TermuxService.babyRunsActive` stays true, so the notification shows "1 task" forever and the service never stops.
  - The chip spinner never ends.
- Fix: `try { … } catch (Throwable t) { result = failed(t) } finally { dispatchToMain(onComplete) }`.

### M8. Retained Pro command sessions pile up until the session limit
- `addNewSession` marks every command session `setRetainTranscriptOnExit()` (`TermuxTerminalSessionActivityClient.java:396`). `onSessionFinished` returns early for them (`:155-158`), so they are never auto-removed, even on exit 0.
- Each "Open in Pro" or agent launch uses one of `MAX_SESSIONS = 8` (`:45`, `:386`).
- Scenario: a learner taps "Open in Pro" eight times. On the ninth, `switchToProMode` has already switched the UI to Pro (`TermuxActivity.java:1135-1136`) and then shows "max terminals reached", and the command does not run.
- Fix: auto-remove the oldest finished retained session when at the limit, or check the limit before switching modes.

---

## LOW

### L1. Live output can contain broken escape sequences and odd characters
- Each 120 ms batch is passed through `stripAnsi` separately (`:690`). An escape sequence split across two batches, such as `ESC[3` | `1m`, leaves `1m` visible.
- `pending.delete(0, excess)` (`:663`) can cut through an escape sequence or a UTF-16 surrogate pair.
- stdout and stderr readers interleave into the same `pending` buffer.
- `\r` progress lines are not collapsed.
- Fix: strip on the reader side, keeping any trailing partial escape sequence for the next chunk, and trim the buffer at line boundaries.

### L2. Pid-file handling
- `rootPid` trusts the pid file over the real `Process` pid (`:216-221`). The file lives in a world-predictable location under `$PREFIX/tmp`, and the command itself can overwrite it.
- If the `echo $$ >` fails, for example on ENOSPC, the shell error lands in stderr and is shown in the result.
- Cancel can arrive after the root has exited. The handle is cleared only when `onComplete` runs on main, which can be up to about 2.5 s later because of `joinReaders`. In that window `sigkill(staleOrReusedPid)` can run. The risk is small but nonzero, and the target could be the user's own terminal shell.
- Fix:
  - Prefer the `Process` pid.
  - Skip killing if `exitValue()` already succeeds.
  - Use `2>/dev/null` on the pid write, or use process groups (H1) and drop the pid file.

### L3. Cancel/finish race reports a successful run as cancelled
- `:560` sets `cancelled = handle.isCancelled()` even when the process exited normally with code 0.
- Scenario: the user taps Cancel just as the command finishes. A complete, successful result is shown as "cancelled" and `recordCompletion` is skipped.
- Fix: only report cancelled if the run was actually killed.

### L4. Late output after completion on the error paths
- The IOException and InterruptedException paths (`:564-589`) never call `dispatcher.finish()`.
- An already-scheduled `postDelayed` flush can call `onOutputChunk` after `onComplete`, so the listeners see output after the state change.

### L5. The registry prune cap is dead code, and unseen results are never bounded
- In `pruneLocked` (`BabyRunSessionRegistry.java:317-342`), the first loop already removes every seen finished session. That makes `seenFinishedCount` always 0, so the cap loop never runs.
- Unseen finished sessions are never pruned. Each one holds up to roughly 3 × 64 K chars (session buffer + result stdout + stderr).
- A user who fires many background runs and never opens them grows memory and chips without bound for the life of the process.
- Fix: cap unseen finished sessions too (for example keep the newest N), or drop their output once they are summarized.

### L6. `BabyShellDefaults` does disk I/O on the main thread and cannot be opted out of
- `ensureDefaultShellFiles` runs on every `onServiceConnected` (`TermuxActivity.java:510`, `:1316`) on the main thread and includes an `fsync` (`BabyShellDefaults.java:311`).
- A user who deletes `~/.bashrc` to get rid of the Baby prompt gets it recreated on the next launch (`:140-145`).
- The atomic rename also drops the original file mode.
- Fix: move the work off the main thread and store an "opted out" flag.

### L7. Latent injection in `buildSafeCommand` (cross-cutting)
- `BabyActionCatalog.buildSafeCommand` (`:764-769`) substitutes `{arg}` first and then `{glob_arg}` across the **whole** string.
- If a template ever contains both placeholders, user input containing the literal text `{glob_arg}` gets a second substitution inside the already-quoted argument, which breaks the quoting.
- No current template has both placeholders, so this is not reachable today. The fix is a single-pass tokenizer or substitution.

### L8. Onboarding executor (cross-cutting, onboarding reviewer)
- `BabyOnboardingActivity.java:286-288` creates a private `BabyCommandExecutor`. Its cached thread pool and callback (which holds the Activity) live until the run finishes, and it is not serialized with the app executor (M3).

---

## Checked and found OK
- Shell quoting of user arguments (`shellQuote`, `buildSafeCommand`, `pythonCalcTeachingCommand`) is correct POSIX single-quoting. The calculator passes its expression as `sys.argv[1]`.
- Double `start()` is guarded by `AtomicBoolean` (`BabyRunSession.java:160`).
- Cancel while queued is honoured within about 100 ms (`:412-419`).
- The timeout clock starts only after the lock is acquired, and all waits are bounded, so the lock is always released (on API 26+).
- Rotation and Activity recreation: runs are owned by `TermuxApplication`. The sheet removes its session listener on dismiss (`BabyCommandRunnerSheet.java:206`, `:529-533`). `BabyModeController.destroy` unregisters the registry listener. No static references to an Activity or View were found in scope.
- `setRetainTranscriptOnExit()` is set after the process starts, but the exit is delivered later through the main looper, so there is no race.
- Main-thread delivery of `onComplete` and of output, and the order flush-then-complete on the normal and timeout paths, are correct.

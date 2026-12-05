# Round 3 review A: execution core and sheets/catalog

- Branch: `claude/gallant-keller-o1knkz` at `e3c352b` (rounds 1 and 2 merged). Round-2 changes reviewed with `git diff 1cf36cc HEAD`, together with the bodies of PR #14 (exec core) and PR #16 (sheets).
- Paths below are relative to `app/src/main/java/com/termux/app/` unless stated.

**Method**
- The real `BabyActionCatalog` and `BabyAction` were compiled with javac against small stubs (Context, R, androidx annotations, executor constants).
- A harness ran about 150 commands through `assessDanger`, with both the default pattern list and an empty one.
- All catalog, recipe, tool and agent commands were run through the gate, plus `REPAIR_COMMAND`.
- The real `BabyProcessTree` was compiled and run on Linux against `dash -c 'sleep 300 & sleep 200 & wait'`. Test: kill the root, then check that the orphans are still found (by the remembered set and by the env token) and are killed.
- Shell behaviour was checked with dash, mawk and GNU sed 4.9.
- Termux's `pkg` semantics were read from `termux-tools/scripts/pkg.in` (master).

**Counts: CRITICAL 0, HIGH 1, MEDIUM 1, LOW 3.**

---

## Round-2 status check

### Round-2 A (exec core)

| R2 ID | Verdict |
|---|---|
| H-1 (repair not wired) | **Fixed for catalog installs.** The runner failure screen shows **Repair** for `DPKG_INTERRUPTED`, and for any INSTALL/UPDATE run while a repair is pending (`baby/BabyCommandRunnerSheet.java:724-734`). Home has a banner with Repair and Not now (`baby/BabyModeController.java:1609-1662`). A confirmed Stop of a started INSTALL/UPDATE run warns first (`:247-286`). The chip close button warns too (`TermuxActivity.java:1121-1133`). Listener order is correct: the registry forwarder (and so `BabyInterruptedRunStore.end`) runs before the sheet renders, so `getPendingRepair()` is already set when the failure screen is built. **Gaps:** custom commands (HIGH-1) and the banner refresh after closing a chip (LOW-1). |
| M-1 (orphans survive stop) | **Fixed, verified.** The `BabyProcessTree` harness found and killed both re-parented `sleep` processes after the root was SIGKILLed, from the remembered set and from a fresh token scan. **Kill safety:** pids ≤ 1 and the app's own pid are never signalled (`baby/BabyCommandExecutor.java:372-373`, `BabyProcessTree.java:116,126`). Every pid is checked against its recorded start time, so a recycled pid is not killed. A process is only added if it descends from the run, or if its `/proc/pid/environ` holds this run's unique token. Other-uid processes cannot be read or signalled. I found no path that signals the app or an unrelated process. |
| M-2 (137/143 ordering) | Fixed (`baby/BabyErrorTranslator.java:181-183`). |
| M-3 (repair conffile policy) | **Fixed.** `REPAIR_COMMAND` passes `--force-confdef --force-confold`. stdin is `/dev/null` (`exec </dev/null`), `DEBIAN_FRONTEND=noninteractive` is set, and `apt-get -y --fix-broken install` reads the generated `APT_CONFIG` (apt reads that file and then its normal config). Nothing in it can prompt. The danger gate does not flag it. |
| M-4 (chip close detaches run) | **Fixed.** Closed runs stay registered, hidden, until they finish. Side effect: LOW-1. |
| M-5 (marker bookkeeping) | **Fixed.** `markerBegun` is set per run, and the "other runs" check counts only other package runs that really began. |
| M-6 (tmp wipe during stop) | **Fixed.** The pid file and apt config now live in `<cacheDir>/baby-run`, and the root pid is cached when the run starts. Side effect: LOW-3. |
| L-1, L-2, L-4, L-6 | Fixed. The `lint.xml` ignore is gone. The ticket FIFO is correct for cancel-while-queued, rejection and interrupt. |
| L-3 (state rendering) | Partial, as the PR says. Chips use per-state labels, but the runner's non-package Stop still cancels and dismisses at once, so "Stopping safely…" is never seen. Not re-raised. |
| L-5 (64 K setText per flush) | **Still open.** `baby/BabyCommandRunnerSheet.java:147` still calls `setText(getOutputText())` on every flush while the raw view is expanded. `getOutputTail` / `getOutputRevision` exist but are unused. Not re-raised. |

### Round-2 B (sheets/catalog)

| R2 ID | Verdict |
|---|---|
| H1 (calculator crash) | **Fixed.** `isBlankInput` normalizes first. `buildSafeCommand` is wrapped in a try/catch. `submitted[0]` is set only after the command is built (`baby/BabyModeController.java:749-770`). |
| H2 (no Repair button / Stop warning) | Fixed. See A H-1 above. |
| M1 (danger bypasses) | **Every row of the R2 table is fixed (re-run in the harness):** `\| env sh`, `\| command bash`, `\| nohup sh`, `\| xargs -0 sh -c`, `\|& sh`, `bash <(…)`, `source <(…)`, `. <(…)`, `\| python3 -`, `\| node`, `\| perl`, `${x}m`, `r$a`, `alias`, `termux-reset`, `proot-distro remove`. **New bypasses: MEDIUM-1.** |
| M2 (placeholders on Home) | Controller area; not re-checked here. |
| M3 (TalkBack spam) | Fixed. The live regions are gone, and state changes are announced once (`announceState`). |
| M4 (note scroll) | Fixed in code (the EditText requests disallow-intercept on DOWN/MOVE). Needs a device check. |
| L1 (`>>` false positive) | Fixed. `echo hi >> log.txt` and `python3 script.py > result.txt` no longer ask. Dotfiles, `$PREFIX`, `~/storage` and `/sdcard` targets still do. |
| L2 (Installing… row) | Fixed and wired (`baby/BabyModeController.java:416,1603`). |
| L3 (localizing user text) | Fixed. Only exact placeholder tokens are replaced. |

**Catalog vs gate:** every home action, recipe (with hostile input `my folder; rm -rf ~`), tool install, try command, agent install and agent launch command passes without a false positive.

---

## HIGH

### HIGH-1. Custom commands run with a 20 s timeout and as "GENERIC", so the app's own suggested custom command (`pkg upgrade -y`) is killed in the middle of dpkg every time. There is no stop warning, no Repair button on the failure screen, and the message invites a retry.

**Where**
- `baby/BabyModeController.java:473-478` (`runCustomCommand`) always uses `BabyAction.OutputFormat.GENERIC` and `BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS` (20 s). The Home grid shortcut path (`:1272-1276`) goes through the same method.
- `res/values/baby_strings.xml:297`: `baby_custom_command_hint` = "Command (e.g. **pkg upgrade -y**)". Japanese: `res/values-ja/baby_strings.xml:291`.
- `baby/BabyCommandRunnerSheet.java:264-267` (`isPackageRun`) decides "package run" by output format only. That decision drives the stop warning (`:247-252`) and the pending-repair button (`:726-733`).
- `TermuxActivity.java:1125`: the chip-close warning also checks only `OutputFormat.INSTALL`.

**Scenario**
1. A beginner adds the custom command the hint suggests: "Update everything" = `pkg upgrade -y`.
2. Per `pkg.in` (`up|upg*) select_mirror; apt update; apt full-upgrade "$@"`), this probes mirrors, updates lists, downloads and unpacks. On a phone this takes well over 20 s.
3. At 20 s the executor times out. `stopProcessTree` sends SIGINT and then SIGTERM to apt and dpkg mid-unpack, which leaves the database "dpkg was interrupted".
4. The failure screen says "This took too long and was stopped safely. You can try again." (`baby_error_timeout`). Because the run is GENERIC, it shows no Repair button. Every later `pkg install` fails until the user finds the Home banner.
5. "Run again" and the shortcut repeat the same 20 s kill.

The same applies to any custom `pkg install …`, `apt …`, `npm i -g …` or `pip install …` (all of them are `isPackageCommand`).

**Fix direction**
- In `runCustomCommand`, when `BabyInterruptedRunStore.isPackageCommand(custom.command)`, use `INSTALL_TIMEOUT_SECONDS` and `OutputFormat.INSTALL`. More generally, choose timeout and format from the command, not the entry point.
- Make `isPackageRun` (runner) and the chip-close warning use `isPackageCommand(session.command)` as well as the format, so the warning and the Repair button follow the command.
- Change the hint example to a non-package command, or keep it only once the line above is in place.

---

## MEDIUM

### MEDIUM-1. Danger gate: new bypasses through variables filled by command substitution, download-then-execute, and interpreter or awk/sed code that builds the command

All rows were verified in the harness. Each returns `null` (no dialog) with the default patterns and with an empty list. The shell behaviour was confirmed with dash, mawk and GNU sed by running `echo` in place of `rm`.

| Command | Why it slips |
|---|---|
| `x=$(printf '\162m'); $x -rf ~` (also `` x=`…` ``, `x=$(echo cm0= \| base64 -d); $x -rf ~/`) | The assignment tracking (`BabyActionCatalog.java:1418-1431`) arms a variable only when its literal value matches a pattern. A value from `$(…)` is treated as harmless, and a whole-word `$x` is explicitly exempt from "command from variable" (`:1608-1611`). dash: `x=$(printf "\145cho"); $x RAN` runs `echo`. |
| `trap "$(printf '\162m') -rf ~" EXIT` | `trap` evaluates its string like `eval`, but it is not in `SHELL_LIKE`. dash ran it. |
| `curl -fsSLo i.sh URL && chmod +x i.sh && ./i.sh` (and the `;` form) | "Download, then run" only fires when a shell or interpreter runs the file (`:1673-1676`). Running the file directly, the most common install idiom, is missed. `wget … && bash i.sh` is caught. |
| `awk 'BEGIN{system("r" "m -rf ~")}'`, `echo r \| sed 's/$/m -rf ~/e'` | awk `system()` and GNU sed `s///e` execute commands. Neither is treated as an interpreter. gawk and GNU sed are in the Termux bootstrap. Both ran here. |
| `perl -e 'system("r"."m -rf ~")'`, `ruby -e 'system("r"+"m …")'`, `php -r 'system(…)'` | `RISKY_INTERPRETER_CODE` (`:1021-1024`) has `\.system` (Python's `os.system`) but not a bare `system(`. PHP's code flag is `-r`, and the code-flag test only accepts options containing `c` or `e` (`:1641-1643`). |
| `node -e "require('fs').rmSync(process.env.HOME,{recursive:true})"` | The pattern `fs\.` does not match `require(fs).rmsync` after quotes are removed. `rmSync` and `rmdirSync` are missing. |

The class javadoc (`:1366-1375`) promises that "a command built by substitution" is always asked about. Users will rely on that for pasted one-liners.

**Fix direction**
- Arm any variable whose assigned value contains `$(`, a backtick or `$` with a generic label, and flag its later expansion in command position. `$HOME`, `$EDITOR` and other unassigned variables stay calm.
- Add `trap`, `awk`/`gawk`/`mawk`, and `sed` with an `e` flag or `s///e` to the "runs text" set.
- After a downloader in the same line, flag any command word containing `/` (or equal to the `-o` target).
- Extend `RISKY_INTERPRETER_CODE` with `system\s*\(`, `rmsync`, `rmdirsync`, `exec\s`, and treat `-r` as a code flag for `php`.

---

## LOW

### LOW-1. After closing a running install from the session bar, the Home repair banner does not appear until the next resume
- `baby/BabyModeController.java:207-219`: the registry listener rebuilds and calls `updateRepairBanner()` only when the snapshot of **visible** sessions changes.
- `dismissRunSession` → `registry.remove` → `dismiss` hides the run. Its later RUNNING/STOPPING → CANCELLED transition and the `removeNow` therefore do not change the snapshot.
- `BabyInterruptedRunStore.end` sets the CANCELLED repair offer, but nothing re-evaluates the banner. While the run was stopping, the banner was hidden because `hasRunning()` was true.
- The 2.5 s session-bar poll does not touch the banner. Only `refreshState()` from `onResume` / `showBabyHome` does.
- Scenario: the user closes the "Install Python" chip, confirms Stop, stays on Home and taps another install. It fails with "dpkg was interrupted" even though a Repair banner should have been showing.
- Fix: include dismissed sessions (or `hasRunning()` plus the pending-repair state) in the snapshot key, or always call `updateRepairBanner()` from the listener (it is cheap).

### LOW-2. Danger gate false positives with misleading labels: quoted `; | &` are treated as real separators
- `dequote` deletes quote characters (`BabyActionCatalog.java:1146`) before `segments()` splits on `; | &`. Text inside quotes therefore becomes new "commands":

| Command | Label shown |
|---|---|
| `python3 -c "import sys; print(sys.argv[0])"`, `python3 -c "import os; print(os.environ['HOME'])"` | "wildcard command" (from `:1549-1550`) |
| `git commit -m "wip; [skip ci]"` | "wildcard command" |
| `grep -E "zsh\|bash" /etc/shells` | "\| bash" |

- These are harmless commands that ask with a label the beginner cannot connect to anything, which trains people to tap "Run anyway".
- Fix: split segments on the quote-aware text, tracking quote state and blanking quoted spans, and dequote only the words afterwards.

### LOW-3. The deferred TMPDIR wipe can delete files of a NEW run or a new terminal session after a quick reopen
- `TermuxService.java:347-368`: when Baby runs are still active in `onDestroy`, a daemon thread waits while `registry.hasRunning()`, but at most 20 s, then clears `$PREFIX/tmp` unconditionally.
- The registry is application-scoped. If the user taps notification **Exit** during an install and reopens Termux within 20 s (the process is still alive), they may start a new run or terminal session.
- At the 20 s deadline, the wipe hits the new work:
  - the opencode installer's `$PREFIX/tmp/opencode_*.deb` between `curl` and `pkg install`;
  - npm/pip temp files;
  - a tmux socket created by a new Pro session.
- Upstream Termux cleared tmp only synchronously in `onDestroy`, before anything new could start.
- Fix: snapshot the set of runs active at `onDestroy` and wait only for those. Skip the wipe if a new service instance was created meanwhile (a static generation counter), or if any session or run started after `onDestroy`.

---

## Checked and found OK
- **Repair end-to-end:** the button is reachable from the runner failure screen and the Home banner, and double taps are guarded (`recoveryGuard`, and the banner reuses a running repair). A run started from the runner (host path, `REPAIR_SOURCE_ID`) gets `markerBegun` and clears the offer on success. A failed repair keeps it. A queued repair waits in the FIFO gate. The controller never calls `setRepairStarter`, but the host fallback runs the same command, title and source id, so this does not matter.
- **Stop warning:** shown only for started, unqueued INSTALL/UPDATE runs. If the run finishes while the dialog is open, it is not cancelled. Queued runs stop without a warning, which is correct because nothing touched dpkg.
- **Gate:** tickets are released on every path (cancel while waiting, executor rejection, `shutdownNow` interrupt, exceptions). `isBusy()` counts dismissed runs that are still stopping, so P4's bootstrap repair refuses correctly.
- **Process death:** `recoverAfterProcessDeath` runs in the application-scoped `BabyRunSessions` constructor. A marker begun by a run that was never launched (cancelled while queued) is not possible.
- **`pkg update` repair (PACKAGE_NOT_FOUND):** in current Termux it is `apt update` only, so it cannot prompt.
- **Offline:** `dpkg --configure -a` works without network. `apt-get -f install` with nothing to fix exits 0. A network failure keeps the offer.
- **Storage full:** the pid file, apt config and prefs writes fail silently without breaking a run.
- **TalkBack:** no output-line announcements. State changes are announced once.

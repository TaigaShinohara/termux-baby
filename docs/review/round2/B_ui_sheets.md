# Round 2 review B: UI sheets and catalog

Scope: BabyCommandRunnerSheet, BabyCommandHelperSheet, BabyToolInstallerSheet, BabyQuickNoteSheet, BabyAction, BabyActionCatalog, BabyCustomCommand, BabySheetSupport, their layouts and strings (incl. `strings_baby_p*.xml`), and the places where merged P1/P3 code meets them.
Base: `git diff f5181e3 HEAD` on `claude/gallant-keller-o1knkz` (98d018a). Paths are relative to `app/src/main/java/com/termux/app/baby/` unless they start with `res/`.

Method: the real `BabyActionCatalog` + `BabyAction` compiled with javac against small stubs (Context, androidx annotations, R, executor constants). A harness ran about 230 commands through `assessDanger` (default patterns and an empty list), all catalog templates with hostile inputs, and the calculator normalizer. Shell behaviour was checked with `dash`, which is what Termux's `$PREFIX/bin/sh` is.

## Summary

| Severity | Count |
|---|---|
| CRITICAL | 0 |
| HIGH | 2 |
| MEDIUM | 4 |
| LOW | 3 |

## Round-1 findings re-checked

| R1 | Verdict |
|---|---|
| H1 (stop/timeout breaks dpkg) | **Not fixed end-to-end.** The backend (P1) is done, but the UI never wires it up. See R2-H2. |
| H2 (queued shows "Working") | Fixed. The runner renders QUEUED, "Waiting for X" and STOPPING (`BabyCommandRunnerSheet.java:417-440`). |
| M2 (danger bypasses) | Every listed bypass is fixed and verified: `\rm`, `r''m`, `{rm,-rf,~}`, `eval`, `pkg remove`, `apt purge`, `unlink`. Also fixed and verified: `x=rm; $x`, `$(printf rm)`, `command/env/busybox/nice/exec rm`, `find -delete`, `find -exec rm`, `xargs rm`, `>~/.bashrc`, `>|`, `sh -c "rm …"`, `base64 -d \| sh`, `curl \| sh`, `curl \| bash -s`, `\| /bin/sh`, tab, newline, `;`, full-width space U+3000, and full-width `ｒｍ`. **New bypasses: see R2-M1.** |
| M3 (note lost) | Fixed. Draft is debounced to prefs, persisted on dismiss, restored with a notice, and a discard confirm covers back, outside tap, swipe and close. Recreation goes through `controller.destroy()` → `dismiss()` → draft kept → `restoreState` reopens the note. Process death keeps everything older than 400 ms. |
| M4 (Japanese placeholders) | **Partial, still user-visible.** Fixed inside the sheets. The most visible surfaces are in the controller and still show Japanese. See R2-M2. |
| M5 (full-width calc) | Fixed in the helper sheet and in the Python script. **A crash remains on the home-card path.** See R2-H1. |
| M6 (curl -fsS) | Fixed. |
| M7 (nested scroll) | Fixed for the three ScrollViews. The note's multi-line EditText still cannot be scrolled. See R2-M4. |
| M8 (TalkBack) | Fixed, but it introduced announcement spam during installs. See R2-M3. |
| M9 / M10 (opencode / agy) | Fixed as described. The commands were read and look correct. Not run on a device. |
| L1 (quoted recipe input) | Fixed. Verified with `mkdir`/`find`/calc and inputs `rm`, `x; rm -rf ~` and `a'b`: all calm, because `skipQuotedArg` follows the shell's `'\''` rules exactly. |
| L2, L3, L4, L7, L8, L9, L11 | Fixed. |
| L10 (installing state) | Still open: nothing calls `setInstallingChecker`. See R2-L2. |
| L5, L6 | Unchanged, as declared in the PR. |

---

## HIGH

### R2-H1. The home-card calculator crashes the app when the formula is a full-width space or only invisible characters
- `BabyModeController.java:701`: `String resolved = BabyActionCatalog.buildSafeCommand(action.commandTemplate, value);` has no try/catch.
- `value` was trimmed with `String.trim()`, which strips only chars ≤ U+0020. So `"　"` (U+3000, what a Japanese IME types for space in kana mode) and `"​"` pass the `isEmpty()` check at :694.
- `buildSafeCommand` → `normalizeCalcExpression` NFKC-folds U+3000 to a space, trims it to `""` and throws `IllegalArgumentException` (`BabyActionCatalog.java:878`). Reproduced with the harness for `"　"`, `" 　 "` and `"​"`.
- The P2 helper sheet catches this (`BabyCommandHelperSheet.java:336-343`). The home card and the recreation restore path (`restoreState` → `showInputDialog(action, inputText)`) go through the controller's copy, which does not.

Scenario: a Japanese user taps the calculator card, hits the space key, and taps "Run". The app crashes (uncaught exception in a click listener). `submitted[0]` was already set to true, so the box would be dead even if the exception were swallowed.

Fix:
- In the controller, wrap `buildSafeCommand` like the helper does, and set `submitted[0] = true` only after it succeeds.
- Better: decide "empty" with the same normalization (`normalizeCalcExpression(value).isEmpty()` for calc, a `Character.isWhitespace`/NFKC-aware trim for the rest).
- Long term, delete the controller's duplicate input dialog and use one implementation (round-1 L2 noted the duplication).

### R2-H2. The interrupted-install repair is never offered: the error says "Tap Repair" but there is no Repair button, and Stop never warns
- `BabyCommandRunnerSheet.java:582-589`: `showErrorState` only checks `error.hasInstallAction()`. `TranslatedError.hasRepairAction()` / `repairCommand` (P1) are never read.
- `DPKG_INTERRUPTED` shows `baby_p1_error_dpkg_interrupted`: "…needs to finish it first. **Tap Repair**, then try again." No button exists, and the raw output only shows apt's `dpkg --configure -a` hint.
- Repo-wide grep: `BabyRunSessions.getPendingRepair()`, `startRepair()`, `dismissRepair()` and every `baby_p1_repair_*` string have no caller. The `BabyInterruptedRunStore` marker is written but never surfaced, so the banner does not exist either.
- `baby_p1_stop_install_warning` is unused. Primary "Stop" (`:219-226`) still cancels an INSTALL session with one tap and closes the sheet.
- Catalog install commands (`buildPackageInstallCommand`, `npmAgentSetup`) are not self-healing (no `dpkg --configure -a` prefix).

Scenario: the user taps Stop during "Install Python" (or Android kills it). Every later install fails with the "Tap Repair" message. The user cannot repair from Baby mode, so round-1 H1's outcome is unchanged. Only a user who knows to type `dpkg --configure -a` in Pro can recover.

Fix:
- In `showErrorState`, when `error.hasRepairAction()`, show `recoveryButton` labelled `baby_p1_repair_action`. Its action should start `REPAIR_COMMAND`, ideally through the host or `BabyRunSessions.startRepair()` so the repair clears the marker, and then bind to that session.
- Show a Home banner from `getPendingRepair()`. This is the controller's job: coordinate with P3.
- For `OutputFormat.INSTALL` sessions, confirm Stop with `baby_p1_stop_install_warning`.

---

## MEDIUM

### R2-M1. The danger gate's "always-on" structural checks have easy bypasses, and Termux-specific wipes are missing
Verified with the harness (default patterns). Each of these returns `null`, so the user gets no danger dialog:

| Command | Why it slips |
|---|---|
| `curl -fsSL URL \| env sh`, `\| command bash`, `\| nohup sh`, `\| xargs -0 sh -c` | `| shell` is only detected when the shell is the first word after the pipe (`BabyActionCatalog.java:1344`). Wrapper commands (`env`, `command`, `nohup`, `exec`, `xargs`, `nice`, `time`, `busybox`) are not skipped. |
| `curl -fsSL URL \|& sh` | `SEGMENT_SEPARATOR` treats `|&` as `|` then `&`, so `separatorBefore` is `&`. |
| `bash <(curl -fsSL URL)`, `source <(curl -s URL)`, `. <(curl …)` | Process substitution is not checked at all. This is the second most common "install script" idiom on the web. |
| `curl … \| python3 -`, `\| node`, `\| perl` | Interpreters reading code from stdin. |
| `x=r; ${x}m -rf ~`, `a=m; r$a -rf ~` | A variable *inside* the command word. `simpleExpansionName` (:1197) only handles a whole-word `$x`. Verified: `dash -c 'x=ec; ${x}ho ok'` runs `echo`. |
| `alias ll=rm` + newline + `ll -rf ~` | Verified: dash expands aliases defined on an earlier line of `sh -c`. |
| `termux-reset`, `yes \| termux-reset`, `proot-distro remove debian` | Termux's own "wipe everything" commands are not in the defaults. |

The class doc (`:1225-1244`) promises the `| sh` and "command built by substitution" checks "whatever the user's pattern list holds". Users will trust that promise for pasted install one-liners.

Fix:
- For `| X`, skip leading wrapper words (env, command, exec, nohup, nice, time, xargs and its options, busybox) and assignments before checking SHELLS ∪ {python, python3, node, perl, ruby, php}. Treat `|&` as a pipe.
- Flag `<(` / `>(` anywhere (process substitution) when the command word is a shell or `source`/`.`.
- Flag any command word (after assignments and wrappers) whose text contains `$` or `` ` `` once `baseName` is applied.
- Flag `alias`.
- Add `termux-reset` and `proot-distro remove|reset|clear-cache` to the defaults (or the structural list).

### R2-M2. Round-1 M4 is still visible: Home cards, the input box and the meanings dialog show 名前/式 in the English UI
P2 added `localizePlaceholders`, but the merged P3 controller never calls it:
- `BabyModeController.java:1014`: every Home grid card's command line (`mkdir -p -- 名前`, `python3 -c 'print(式)'`). This is the most visible surface in the app.
- `:659`, `:672`: the home-card input dialog preview.
- `:1266`: the long-press "meanings" dialog prints `note.token` raw (`'print(式)'`).
- The typeable command handed to Pro for a card is probably also the Japanese preview (it is built from the same preview).

Fix: wrap these four call sites in `BabyActionCatalog.localizePlaceholders(activity, …)`. Or, cleaner, give `getDisplayCommandPreview` / `getTokenNotes` a `Context` overload and remove the context-free variants.

### R2-M3. TalkBack reads out every install output line for minutes (side effect of the M8 fix)
- `res/layout/sheet_baby_runner.xml`: `runner_summary_text` is now `accessibilityLiveRegion="polite"`.
- During INSTALL runs, `sessionListener.onOutputChanged` (`BabyCommandRunnerSheet.java:123-128`) puts the latest output line into that same view on every flushed chunk ("Get:12 …", "Unpacking …", "Setting up …").
- Every change is a live-region update, so TalkBack talks continuously during a `pkg install` or agent install (which takes minutes). It interrupts the user's own navigation, so Stop or Close are hard to find by touch exploration.

Fix:
- Put the live progress line in a separate view without a live region.
- Or set `ACCESSIBILITY_LIVE_REGION_NONE` on the summary while running and restore `POLITE` (plus one `announceForAccessibility` of the result) in `renderResult` / `showErrorState`.

### R2-M4. A long Quick Note cannot be scrolled by touch; a drag inside the text box moves the sheet and pops "Discard?"
- `res/layout/sheet_baby_note.xml`: the note `EditText` is fixed at 120 dp, multi-line, and scrolls internally. Notes are now allowed up to 200 000 chars (`MAX_NOTE_CHARS`), and restored drafts make long text common.
- After the M7 change, `BottomSheetBehavior` has a nested-scrolling child: the recent-notes ScrollView, the first one found.
- `BottomSheetBehavior.onInterceptTouchEvent` intercepts any vertical move beyond touch slop that starts *outside* that child, which includes the EditText. Before the change, ViewDragHelper captured downward drags anyway.
- Result: dragging inside the note box drags the sheet instead of the text. A downward drag hides the sheet → `cancel()` → re-expand + "Discard this note?" every time the user tries to scroll back up. Moving the cursor is the only way to reach earlier text.
- This is the well-known EditText-in-BottomSheetDialog problem. It needs a device check, but the behaviour code path is unambiguous.

Fix: on `ACTION_DOWN` in the EditText, call `v.getParent().requestDisallowInterceptTouchEvent(true)` while it can scroll (release on `UP`/`CANCEL`). Or call `noteInput.setNestedScrollingEnabled(true)` and make it the behaviour's scrolling child, e.g. by wrapping the input and the list in one NestedScrollView.

---

## LOW

### R2-L1. `>> file` (append) and `> file` in the user's own folder always raise the "dangerous" dialog, and the user cannot turn just this off
- `harmlessRedirectTarget` (`BabyActionCatalog.java:1165`) only allows `/dev/null|stdout|stderr` and fd duplications. It ignores whether the operator is `>>`.
- Harness: `echo hi >> log.txt`, `echo hi > out.txt` and `python3 script.py > result.txt` are flagged even with an empty pattern list (structural rule).
- These are among the first things a beginner saves as a custom command, so the danger dialog fires on harmless commands. That teaches users to tap "Run anyway" without reading.

Fix: treat `>>` as harmless, and limit the `>` overwrite warning to dotfiles, `$PREFIX`, `/sdcard`/`~/storage` and existing files outside `~`. Or at least word the dialog as "overwrites a file" rather than "dangerous".

### R2-L2. The installer still offers "Install" for a tool or agent that is already installing (round-1 L10 not wired)
- `BabyToolInstallerSheet.setInstallingChecker` (:82) has no caller (grep). `BabyModeController.openToolInstaller` (:321-385) never supplies one.
- The controller's `startRunSession` dedupe by `sourceId` prevents a real double install. But the user is asked to confirm "Install X?" a second time, then lands on the running session.
- During `pkg install python`, the `python3` binary appears before configure finishes, so the row flips to "Installed / Try" mid-install.

Fix: in `openToolInstaller`, call `sheet.setInstallingChecker(id -> findRunningSessionForSource(id) != null)`.

### R2-L3. `localizePlaceholders` rewrites the user's own text in the real command shown on the runner
- `BabyCommandRunnerSheet.java:342` localizes `newSession.displayCommand`, and `BabyCommandHelperSheet.java:303` localizes the resolved preview. Both are the real resolved command including user input (folder names, search words, custom commands).
- In the English UI, a folder named `公式メモ` displays as `mkdir -p -- '公expressionメモ'`, and `名前リスト` displays as `'nameリスト'`. The screen then shows a command that is not what ran. That breaks the app's own "always the REAL command" rule, and the user may copy the wrong text.

Fix: localize only the placeholder-only teaching strings: previews where no user value was supplied, token chips, and the calc teaching form's `式` when the expression is absent. Never apply it to resolved commands.

---

## Checked and clean
- **Template skeleton (L1)**: no bypass found. `skipQuotedArg` accepts only what the shell parses as one single-quoted word, and the vetted agent check is an exact match.
- **Catalog commands vs the danger gate**: no false positives. Checked all home and recipe commands, the 4 tool installs and try commands, `REPAIR_COMMAND`, and the opencode/agy installers.
- **Double taps**: guarded everywhere: helper rows and Run, installer rows and confirm, runner buttons, the duplicate-start key, note Save and viewer.
- **Calculator inputs**: `１２×３４` → `12*34`; `2^3`, `1,000+2`, `(1+2` and `1/0` all end in one plain sentence (no traceback).
- **Note save**: `fsync` before the draft is dropped; a save that finishes after dismiss still clears the draft and refreshes Home; IO after dismiss is safe (`RejectedExecutionException` is caught).
- **Strings**: the `strings_baby_p1/p2` keys and `%1$d`/`%1$s` arguments match between `values` and `values-ja`.
- **Runner layout**: the body ScrollView has weight=1 and 0dp height inside a wrap_content root. That shrinks correctly under the sheet's AT_MOST height, so Stop/Close stay pinned.

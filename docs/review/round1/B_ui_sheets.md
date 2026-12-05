# Review B: Baby UI sheets and catalog

Scope: BabyCommandRunnerSheet, BabyCommandHelperSheet, BabyToolInstallerSheet, BabyQuickNoteSheet, BabyAction, BabyActionCatalog, BabyCustomCommand, and the layouts and strings they use.
Base: `git diff 8629e63 HEAD`. All paths below are relative to `app/src/main/`.

## Summary

| Severity | Count |
|---|---|
| CRITICAL | 0 |
| HIGH | 2 |
| MEDIUM | 11 |
| LOW | 11 |

Checks that came back clean:
- **values vs values-ja**: 358 vs 357 keys. No `baby_*` key is missing in ja. Every format argument count matches (checked with a script).
- **Error translator package names**: `buildPackageInstallCommand` cannot crash on `suggestedPackage`. The translator only takes names from a fixed map.
- **Pinned ids**: `getPinnedIds` returns a mutable `ArrayList`.
- **Listener and dialog lifetime**: the runner and quick-note dismiss listeners are not overridden by the controller. `controller.destroy()` dismisses `activeSheet` and the dialogs it tracks, so the session listener does not leak the Activity, and confirm callbacks cannot run after the Activity is destroyed.
- **Rotation and dark mode**: neither recreates the Activity (`configChanges` includes `orientation|uiMode`). A locale change or process death still does.
- **Shell quoting of user input**: `shellQuote` and `buildSafeCommand` hold up. `$()`, backticks, `'`, newlines and emoji all stay inside one argument. `extractCalcExpression` cannot be fooled, because any `)' ` in user input gets escaped.

---

## HIGH

### H1. "Stop" or the timeout during an install SIGKILLs apt/dpkg, and every later install then fails with no recovery path
- `java/com/termux/app/baby/BabyCommandRunnerSheet.java:198-204`: while a run is in progress the primary button reads "Stop" / 「とめる」. It calls `current.cancel()` and closes the sheet. Lines 182-184 ("type it myself") also cancel.
- The cancel and timeout path is `BabyCommandExecutor.destroyProcessTree`, which calls `sigkill` on every descendant (`BabyCommandExecutor.java:160-190`).
- The catalog commands it can kill this way:
  - `pkg install -y …` (`BabyActionCatalog.java:782`)
  - `NPM_AGENT_SETUP` (`:484`)
  - opencode `dpkg -i` (`:549`)
  - agy `proot-distro install` / `apt-get` (`:496-507`)
- Timeouts are 1800 s (`BabyCommandExecutor.java:37,39`). On a slow mobile link, a clang + nodejs agent install can run past that.

Scenario: a beginner taps "Stop" during "Install Python" (or an agent install times out). dpkg dies between unpack and configure. Every later Baby install then fails with `E: dpkg was interrupted, you must manually run 'dpkg --configure -a'`, or with a stale lock. Nothing in the app explains this or repairs it. No file contains `dpkg --configure`, and the translator has no category for this error. The beginner is stuck and the package database stays half-configured.

Fix:
- For `OutputFormat.INSTALL` sessions, confirm before stopping ("Stopping now can leave the install half done").
- Send SIGINT/SIGTERM to the tree first and only SIGKILL after a grace period.
- Make install commands self-healing: `dpkg --configure -a; apt-get -y --fix-broken install; pkg install -y X`.
- Add an error category for "dpkg was interrupted" / "Could not get lock" with a one-tap repair action.

### H2. A queued run shows "Working on it…" for up to 30 minutes, because the runner has no "waiting" state
- `BabyCommandExecutor.executeBlocking` (`:405-431`) serializes every Baby run behind one fair lock. The timeout clock only starts once the run gets the lock (`executeBlockingLocked`).
- `BabyRunSession` has no QUEUED state. `BabyCommandRunnerSheet.renderRunningState` (`:388-398`) shows the spinner and "Working on it…" / 「いま動かしています…」 whether the command is running or still waiting in line.

Scenario: the user starts "Install Claude Code" (up to 1800 s) and closes the sheet, which keeps the install running by design. They then tap "See files" or "Check you are online". The new sheet spins with "Working on it…" for many minutes, even though `ls` has a 20 s timeout. It looks hung. Pressing Stop works, but nothing tells the user why it was waiting. Switching tabs and coming back shows the same thing.

Fix:
- Add `State.QUEUED` (set until the lock is acquired, via a callback from the executor) and render "Waiting for <install title> to finish…" with Stop available.
- Better still, only serialize package-manager commands (pkg/apt/dpkg/npm/proot-distro). Let read-only catalog commands (`ls`, `pwd`, `date`, `df`, `ping`, `curl`) run concurrently.

---

## MEDIUM

### M1. Package commands run with stdin open and no dpkg conffile policy, so a prompt silently blocks the install for 30 minutes
- `BabyCommandExecutor.java:509-520`: `ProcessBuilder` never redirects or closes stdin, so the child gets an open pipe that nobody writes to.
- The catalog's install commands (`BabyActionCatalog.java:782`, `:484`, `:559`, `:569`) pass only `-y`. They set no `-o Dpkg::Options::=--force-confdef/--force-confold`, and the Termux side has no `DEBIAN_FRONTEND=noninteractive`. Only the agy Debian `apt-get` sets it (`:500`).

Scenario: the user once ran `termux-change-repo`, which modifies `$PREFIX/etc/apt/sources.list`, a conffile. `pkg install -y git` then pulls an upgraded `apt` as a dependency. dpkg asks "Configuration file … modified … [default=N] ?" and blocks reading stdin. The UI spins until the 1800 s timeout, which then SIGKILLs dpkg mid-configure and feeds into H1.

Fix:
- `pb.redirectInput(new File("/dev/null"))` (or close `process.getOutputStream()`).
- Build install commands as `pkg install -y -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold <pkg>`.
- Export `DEBIAN_FRONTEND=noninteractive` for Baby runs.

### M2. The danger gate is easy to bypass and misses common destructive commands
`BabyActionCatalog.assessDanger` / `normalizedTokens` (`:808-828`, `:948-994`). I ran a harness on the real code with the default patterns. Each of these returns `null` (no warning):
- `\rm -rf ~` (the backslash is never stripped)
- `r''m -rf ~` (empty quotes inside a word)
- `{rm,-rf,~}` (brace expansion)
- `eval 'r''m -rf ~'`
- `pkg remove python` and `apt purge python` (only `pkg uninstall` is listed, although pkg also accepts `remove`/`rem`/`del`)
- `unlink $HOME/x`

Impact: custom commands (`BabyModeController.runCustomCommand`) are the path where beginners paste commands from the web. `\rm -rf ~` gets only the generic "Run this saved command?" dialog and not the "dangerous word" warning.

Fix:
- In normalization, drop backslashes and empty `''`/`""` pairs, and expand simple `{a,b}` lists.
- Flag `eval`, `sh -c` and `bash -c` when the joined argument matches a pattern.
- Add `pkg remove|rem|del|rm`, `apt remove|purge|autoremove`, `dpkg -r|-P|--remove|--purge`, `unlink`, `rmdir`, `shred`, `truncate`.
- Document that this is a mistake-catcher, not a sandbox.

### M3. Quick Note text is lost on an accidental outside tap, swipe-down, back press or Activity recreation
- `BabyQuickNoteSheet.java:299-324` is a plain `BottomSheetDialog`. It keeps the default cancel-on-outside-touch and draggable behaviour, has no "discard?" confirm and saves no draft.
- `controller.destroy()` dismisses it whenever the Activity is recreated: a locale change (`locale` is not in `configChanges`) or process death while in the background.

Scenario: the user writes a long memo, taps just above the sheet or swipes down on the drag handle, and the text is gone with no undo.

Fix:
- Persist a draft to SharedPreferences on each text change (debounced) or on dismiss, and restore it in the constructor.
- Or, when the input is non-empty, use `setCanceledOnTouchOutside(false)` and confirm before discarding.

### M4. Hard-coded Japanese placeholders appear in the English (default) UI
`values/` is English and `values-ja/` is Japanese, but `BabyActionCatalog` hard-codes Japanese text into strings the UI shows:
- "名前" at lines 258, 264, 661, 668 and 669 (catalog previews `mkdir -p -- 名前`, `'*名前*'`).
- "'print(式)'" at 250, 606 and 620, and "式" at 694 and 712. These are the runner token chips and the display command `python3 -c 'print(式)'`.

An English user sees Japanese characters in commands they are told to learn and type.

Fix: move the placeholder words to string resources (`baby_placeholder_name`, `baby_placeholder_expr`) and resolve them with a `Context`. The catalog methods are static, so pass the resolved word in, or substitute it at render time.

### M5. The Python calculator rejects Japanese IME input with a raw Python traceback
`SAFE_PYTHON_CALC_TEMPLATE` (`BabyActionCatalog.java:34-49`). I ran the real script on inputs a Japanese IME produces:
- `１２×３４` gives `SyntaxError: invalid character '１' (U+FF11)`.
- `12 × 34` gives `SyntaxError: invalid character '×'`.

`ast.parse` raises `SyntaxError` before the friendly `ValueError` path, so the user sees a traceback. The input boxes (`BabyCommandHelperSheet.java:216`, and the controller's copy) do no normalization. In this Japanese-first app, full-width digits and ×/÷ are common.

Fix:
- In Java, before `buildSafeCommand`: `Normalizer.normalize(value, NFKC)`, then map `×`→`*`, `÷`→`/` and `−`/`ー`→`-`.
- In the script, catch `SyntaxError` too and print the friendly message.

### M6. "What's my IP" (`curl -s`) misreports offline as a generic error and can show a captive-portal page as success
- `BabyActionCatalog.java:353`: `curl -s --max-time 8 https://ifconfig.me`.
- Offline: `-s` suppresses "Could not resolve host", so the output is empty with exit 6. `BabyErrorTranslator` looks for that text and so never picks the network category; the user gets a generic error.
- On hotel or captive-portal Wi-Fi, or on an HTTP 4xx/5xx, there is no `-f`. curl exits 0 and the HTML page is shown as "your IP".

Fix: `curl -fsS --max-time 8 https://ifconfig.me`, and optionally classify curl exit codes 6, 7 and 28 as network.

### M7. A platform ScrollView inside a BottomSheet cannot be scrolled back up; dragging down moves the sheet instead
- `res/layout/sheet_baby_runner.xml:215` (raw output, fixed 150 dp)
- `res/layout/sheet_baby_note.xml` (recent notes `ScrollView`, 160 dp)
- `res/layout/sheet_baby_installer.xml:58` (the list of 4 tools + 4 agents, taller than most screens)

`android.widget.ScrollView` has nested scrolling disabled, so `BottomSheetBehavior` finds no scrolling child. Its `ViewDragHelper` captures downward drags, which collapses or dismisses the sheet instead of scrolling the content up. The runner's raw output is auto-expanded on failure, exactly when the user needs to scroll it.

Fix: replace these with `androidx.core.widget.NestedScrollView`, or call `setNestedScrollingEnabled(true)`. The helper sheet's RecyclerView already works.

### M8. Result and save feedback is never announced to TalkBack
`runner_status_headline`, `runner_summary_text` (`sheet_baby_runner.xml:155-171`) and `note_feedback_text` (`sheet_baby_note.xml`) have no `accessibilityLiveRegion`. Nothing calls `announceForAccessibility` in `renderResult`, `showErrorState` or `saveCurrentNote`.

A blind user taps Run or Save and hears nothing when the result, an error or "Saved" appears. Commands run for seconds to minutes, so the user cannot tell when to explore.

Fix: add `android:accessibilityLiveRegion="polite"` to the headline and the feedback TextView, or announce the headline plus summary when the state changes.

### M9. The OpenCode install uses `dpkg -i`, which does not resolve dependencies and can break every later `pkg install`
`BabyActionCatalog.java:545-550`.
- If the community `.deb` declares a `Depends:` that is not already installed, `dpkg -i` unpacks it but leaves it "unconfigured". From then on apt refuses every install with "unmet dependencies… Try 'apt --fix-broken install'", which breaks all Baby tool installs.
- The binary is unpacked anyway, so the installer row shows "Open" (`BabyToolInstallerSheet.java:153`) for a broken tool.
- On a checksum or dpkg failure the downloaded `.deb` is left in `$PREFIX/tmp`, because `unlink` only runs on success.
- I could not check the package's actual Depends offline. The failure mode is inherent to using `dpkg -i` this way.

Fix: install it with `apt install -y "$PREFIX/tmp/opencode_2.3.2_aarch64.deb"`, which resolves dependencies. Clean up in a `trap`. Add a post-install smoke test (`opencode --version`).

### M10. The agy install's `(proot-distro install debian || true)` hides a broken Debian rootfs, so retries never repair it
`BabyActionCatalog.java:497`. If the first rootfs install is interrupted (offline mid-download, Stop, or the timeout from H1), the distro directory can be left partial. Every retry then hits "already installed", which `|| true` swallows, and fails later in `login` with an opaque error. The user cannot recover from the app.

Fix: `proot-distro login debian -- true || { proot-distro remove debian 2>/dev/null; proot-distro install debian; }`. Only tolerate the specific "already installed and working" case.

### M11. Output keeps the first 64 KB, so the error at the end of a long install is dropped (cross-cutting, executor)
- `BabyCommandExecutor.readStream` (`:729-733`) and `BabyRunSession` (`:165-168`) append until 64 KB and then drop everything after, with no truncation marker.
- `renderResult` and `showErrorState` classify and display this buffer.
- For long `pkg`/`npm`/`apt` runs the decisive lines come last ("E: …", "dpkg was interrupted", npm `ERR!`). Those lines are lost, so the error is misclassified and the auto-expanded raw view shows irrelevant download lines.

Fix: keep the head plus a ring buffer of the tail (e.g. 16 KB head + 48 KB tail), with an "… (N lines omitted) …" marker.

---

## LOW

### L1. Danger false positives on user-typed names in vetted recipes
I confirmed these with the harness:
- `mkdir -p -- 'rm' && ls` matches "rm".
- `mkdir -p -- 'a > b'` matches `"> b'"`.

A folder called `rm`, `dd` or `reboot` triggers the scary "contains a dangerous word" dialog, even though the quoted argument cannot run anything.

Fix: for `COMMAND_WITH_INPUT` catalog actions, assess the template only, because the user argument is always `shellQuote`d.

### L2. The helper sheet's input dialog is not tied to the sheet or the controller
- `BabyCommandHelperSheet.java:263-282` creates an `AlertDialog` that is not tracked. The installer tracks its confirm dialog (`confirmDialog`, `:225-232`); this dialog has no such handling.
- If the helper is dismissed by `hideBabyHome()` (mode switch) the dialog survives, and "Run" then opens a runner over Pro mode.
- On recreation the dialog causes WindowLeaked, and typed text is lost.
- It also duplicates `BabyModeController.showInputDialog`.

Fix: track it and dismiss it in an overridden `dismiss()`, or delegate to the controller's tracked dialog.

### L3. Note viewer issues
- `BabyQuickNoteSheet.java:472-483`: the viewer `AlertDialog` is not tracked, and double-tapping a row opens two viewers.
- `readWholeFileCapped` and `readFirstLine` (`:500-532`) use `readLine()`, which reads a whole line before the cap applies. A large single-line `.txt` placed in `~/notes` (any `.txt` there is listed) is loaded fully, risking OOM or jank. The same applies to the ten first-line previews.

Fix: read with a bounded `char[]` (stop at `MAX_VIEWER_CHARS` or 200 chars for previews), and ignore clicks while a viewer is open.

### L4. Input boxes have no length cap and no IME action
- `BabyCommandHelperSheet.java:216-224` (and the controller's copy) set single-line with no `imeOptions`, so the keyboard Enter key does nothing.
- There is no `maxLength`. A huge paste ends in exec `E2BIG` ("Argument list too long") shown as a generic error.

Fix: add `setImeOptions(IME_ACTION_GO)` with an editor-action listener that clicks Run, and an `InputFilter.LengthFilter(~500)`.

### L5. The agy wrapper starts in Debian's `/root`, not the user's Termux folder
`BabyActionCatalog.java:509-510`: `exec proot-distro login debian -- /root/.local/bin/agy "$@"` starts in the distro home, so the agent does not open on the user's current project. This needs a device check against the installed proot-distro version.

Fix: pass the caller's directory, e.g. `--termux-home` / `--work-dir "$PWD"` (both depend on the proot-distro version), or bind `$HOME`.

### L6. Pinned URLs and hashes will rot and fail with a generic error
- opencode `2.3.2` URL and SHA (`:545-548`) and the Google `install.sh` SHA (`:504`): any upstream change produces `sha256sum: WARNING … did NOT match` or curl 404, which the user sees as a generic failure.

Fix: add a translator category with a friendly "this installer is out of date; update the app" message.

### L7. The runner's "Install now" button skips the install confirmation the installer requires
`BabyCommandRunnerSheet.java:368-378` and `:505-517` start a multi-minute, data-consuming `pkg install` with one tap. The installer's own comment (`BabyToolInstallerSheet.java:189-193`) says installs must always be confirmed first.

Fix: route this button through the same confirm dialog.

### L8. The agent setup can silently replace the user's Node.js
`NPM_AGENT_SETUP` (`:484`) runs `pkg install -y nodejs-lts`. I recall that Termux's `nodejs-lts` conflicts with `nodejs`; I did not verify this here. If so, `-y` removes a user's existing `nodejs` (current) without asking.

Fix: skip `nodejs-lts` when `node` is already present (`command -v node || pkg install -y nodejs-lts`).

### L9. TalkBack never reads a recipe's command
`BabyCommandHelperSheet.java:324` sets `itemView.setContentDescription(title + ". " + sub)`. That replaces the card's aggregated child text, so the command preview, the main learning content, is never read.

Fix: include the preview in the description, or drop the override.

### L10. The installer does not show installs that are already running
Reopening the installer while "Install Python" is running still shows "Install". A second tap queues a duplicate run, which spins per H2.

Fix: ask `BabyRunSessionRegistry` for a running session with `sourceId == "install:"+pkg` (or `"agent:"+id`) and show "Installing…" that opens it.

### L11. Saving a note right before closing skips the first-action progress update
`BabyQuickNoteSheet.java:370-383`: if the sheet is dismissed while the save IO is in flight, the success branch returns early on `dismissed`. `setFirstActionCompleted` and `onNoteSaved` (home refresh) are skipped even though the file was written.

Fix: do the preference and listener work regardless of `dismissed`, and only skip the view updates.

---

## Worth checking on a device (not counted above)
- **Stop button below the fold**: no sheet calls `getBehavior().setState(STATE_EXPANDED)` or sets skip-collapsed. On short screens or in landscape the runner's bottom row ("Stop"/"Close") may sit below the collapsed peek height.
- **Stale colours after a dark-mode toggle**: `uiMode` is in `configChanges`, so an open sheet keeps the colours it resolved (`ContextCompat.getColor` at render time) until it is reopened.

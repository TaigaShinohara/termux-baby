# Round 2, Review D: Onboarding, bootstrap install, CI, tests, resources

Branch `claude/gallant-keller-o1knkz` @ 98d018a, diffed against f5181e3.

Files: `baby/onboarding/*`, `TermuxInstaller.java`, `BootstrapInstallCoordinator.java`, `.github/workflows/*`, `app/build.gradle`, `app/lint.xml`, and the new or changed tests. I also read the `TermuxActivity` and `AndroidManifest` parts that drive the installer and onboarding, because the merged result depends on them.

CI on HEAD is green: testing, release-build-and-lint, build x2, and Validation all passed. That means string parity, lint and R8 currently pass on the merged tree.

**Severity count: CRITICAL 0, HIGH 0, MEDIUM 2, LOW 5.**

---

## 1. Round-1 D findings: verification

| R1 | Verdict | Notes |
|---|---|---|
| M1 try result under the wrong command | **Fixed** | `ranActionId` + `syncToAction()` in `bindTryPageContent()`; a goal change while running cancels via `mTryRunToken` (`BabyOnboardingActivity.java:353-355, 429`). Order on restore is safe: `setSelectedGoal()` sets the goal before it calls `bindTryPageContent()` (`PagerAdapter:89-94`). |
| M2 singleTask kills onboarding | Fixed by another package (`TermuxActivity.onNewIntent:571-574`). | Not re-reviewed in depth. |
| M3 broken prefix | **Partially fixed**: see **D2-M2** | Detection, the two-step confirm and the swap-with-rollback are correct. **It never auto-deletes data:** "Keep as is" touches nothing; a failed repair keeps the old prefix (`wasRepair`, `:458`); the old prefix is deleted only after the new one is in place (`:426`). The gaps: the check runs only on a cold start with zero sessions; after "Keep as is" there is no way back; onboarding is still hard-gated on `sh`. |
| M4 replay not transactional | **Fixed** | The goal is written only in `completeOnboarding()` (`:526-528`). Back at page 0 writes nothing. A test covers it. |
| M5 CI release and lint | **Fixed** | PR job `:app:lintDebug :app:assembleRelease`. `abortOnError` is the default (true) and there is no baseline, so lint errors fail the job; it is green on HEAD. The release job `needs: verify`. `--clobber` added. See D2-L4 and D2-L5 for what is left. |
| L1 auto-rerun after restore | **Fixed** | `running` is no longer saved. Credits are staged and written once at completion. |
| L2 delayed finish lost | **Fixed** | Finish is synchronous. A `STATE_FINISHING` guard is in place. |
| L3 praise/Next on restore | **Fixed** | |
| L4 Bundle size | **Fixed** | Output is capped at 300 chars and the summary at 600. |
| L5 notReady not saved / no recheck | **Fixed** | Saved. Re-checked on resume and every 1.5 s, with no auto-run. |
| L6 bootstrap race on recreation | **Fixed in the installer, but bypassed by TermuxActivity**: see **D2-M1** | `BootstrapInstallCoordinator` is correct on its own. Its lock is released in every path (`finish()` runs after a `catch (Throwable)`). It holds no stale state after process death, because it is in-memory only and an orphaned staging dir is deleted at the next install. No deadlock: there is a single short `synchronized` block and no callbacks run under the lock. |
| L10b versionCode | **Fixed** | Env value validated (`/[1-9][0-9]{0,8}/`). Release uses `118 + GITHUB_RUN_NUMBER`. See D2-L4. |

### "What if the user taps repair while sessions run?"

That cannot happen with terminal sessions. `setupBootstrapIfNeeded` is only reached from `ensureBootstrapAndInitialSession`, which only runs when `mTermuxService.isTermuxSessionsEmpty()` (`TermuxActivity.java:636-638`).

It can still happen with background AppShell tasks and Baby runs (D2-L3).

---

## 2. Findings

### D2-M1 (MEDIUM): A TermuxActivity recreated during the install never joins the installer, so the error and repair dialogs bind to the destroyed instance. Result: first run stuck on "Getting ready…" with no dialog and no retry
- **Where:**
  - `TermuxActivity.java:1750-1756`: the recreated instance returns early when `installInFlight && sBootstrapOwner != this`.
  - `TermuxInstaller.java:288-291`: on failure, only the *latest coordinator waiter* gets the dialog.
  - `TermuxInstaller.java:196-215`: the repair dialog is bound to the activity that asked.
  - `AndroidManifest.xml:55`: the merge removed `uiMode|fontScale` from TermuxActivity's `configChanges`, so recreation is now more likely.
- **Cause:** two single-flight guards came from two branches and were merged:
  - TermuxActivity's own static `sBootstrapStartedAt`/`sBootstrapOwner`, with a 10-minute stale window.
  - The installer's `BootstrapInstallCoordinator`.

  The recreated activity is stopped by the first guard, so it is never registered as a waiter in the second.
- **Scenario A (failure):**
  1. First launch. While the bootstrap is extracting, the system switches to dark mode on its auto schedule, or the user changes font size or language. TermuxActivity is recreated.
  2. The old ProgressDialog leaks (WindowLeaked), and the new instance shows no progress.
  3. Extraction then fails, for example with ENOSPC (the case P4 added the "not enough storage" text for).
  4. `showBootstrapErrorDialog(latest.activity, …)` targets the destroyed instance. The `BadTokenException` is swallowed.
  5. The new instance keeps `mIsBootstrapSetupRunning=true`, which also blocks `runPendingProCommand`. `whenDone` never runs, so `sBootstrapStartedAt` stays set.
  6. The user sees Easy Home "Getting ready…" with no session and no retry. Re-opening the app reuses the singleTask instance, and `onServiceConnected` does not run again. The only way out is to force-stop the app. The out-of-space hint is never shown; there is only a crash notification.
- **Scenario B (repair):**
  1. A broken prefix shows the repair dialog.
  2. A dark-mode, font or language change recreates the activity.
  3. The dialog is gone, and the new instance returns early at `:1750` because "install in flight" is true for 10 minutes.
  4. Nothing is shown, and no shell is offered.
- **Fix direction:**
  - Keep one mechanism. Remove the activity-level early return and always call `setupBootstrapIfNeeded`; the coordinator already turns that into a join.
  - Deliver failures to the *live* activity (the newest waiter whose activity is not destroyed, or `sLiveInstance`) and not to `waiters.get(last)`.
  - Re-show the repair dialog from the new instance by recording "repair pending" process-wide.
  - Show a progress dialog on the joining instance.
  - Test it with Robolectric: recreate TermuxActivity mid-install with a fake installer, fail the install, and assert the error dialog is shown on the live instance.

### D2-M2 (MEDIUM): After "Keep as is", or when `bin/sh` breaks while the service is alive, there is no route to repair; Easy Home and first-run onboarding wait on "Getting ready…" forever (R1-M3 residual)
- **Where:**
  - `TermuxInstaller.java:207-210`: "Keep as is" goes to `whenDone`, then `onBootstrapReady`, which creates a session on the broken prefix.
  - `TermuxActivity.java:642-661`: when sessions exist, the installer and the prefix check are skipped completely.
  - `TermuxActivity.java:1817-1826`: `mIsBabyEnvironmentReady` requires `bin/sh`, and `showOnboardingWhenReady` returns while it is false.
  - `BabyModeController.java:1425`: shows `baby_home_status_preparing`.
- **Scenario:**
  1. The user picks "Keep as is". This is the safe-sounding button, and a beginner will pick it.
  2. A terminal session is created, so every later start has sessions and the repair dialog is never offered again while the service lives.
  3. Baby Mode (the default view) shows "Getting ready…" with no explanation. First-run onboarding is never shown.
  4. The same happens when `sh` is lost during a `pkg upgrade` in a live session, which is the round-1 scenario.
  5. Recovery requires exiting every session or killing the process, and the user is never told this.
- **Fix direction:**
  - When `markBabyEnvironmentReady()` computes false with no install running, show a "broken" state instead of "preparing". It should have a "Repair…" action that goes through the same two-step confirm (gated on no running sessions and tasks; see D2-L3).
  - Let onboarding start without `sh`, and only disable the try step.

### D2-L1 (LOW): A TOCTOU between `isRunning()` and `join()` can start a second install that deletes a freshly installed prefix
- **Where:** `TermuxInstaller.java:164-166`, then `startInstall:243-251`, then `performInstall:306-311` (`replaceExisting=false` deletes `TERMUX_PREFIX_DIR_PATH`).
- **Scenario:** a caller passes the activity guard (the old owner finished, or the 10-minute stale window elapsed). It sees `isRunning()==true` and blocks on `ProgressDialog.show`. Meanwhile the install thread calls `finish()`. `join()` then returns true, and a new thread wipes the prefix that was just installed, while the first `whenDone` is creating a session on it.
- **Window:** milliseconds, so this is LOW.
- **Fix:** make "join if running, else report not running" one atomic call (`joinIfRunning()`). When it reports not running, re-enter `setupBootstrapIfNeeded` so the prefix is re-checked instead of starting an install blindly.

### D2-L2 (LOW): The repair leaves large orphans on disk in exactly the storage-full case
- **Where:** `TermuxInstaller.java:408-423` and `:303`.
- **Problems:**
  - (a) Process death between `rename(prefix→usr-replaced-old)` and `rename(staging→prefix)`, or a failed move-back, means the next start sees no prefix. It does a fresh install, and `usr-replaced-old` (the user's whole old `$PREFIX`, which can be GBs) is never cleaned up or mentioned, because cleanup only runs inside a later repair.
  - (b) A failed install or repair leaves the partial `usr-staging` until the next attempt. After "Abort" (`:452`), that space stays used.
  - (c) The repair needs the old prefix and a full staging copy at the same time, so on a full device it will predictably fail.
- **Fix:**
  - On startup, if `usr-replaced-old` exists and the prefix is usable, delete it. If the prefix is missing, restore it.
  - Delete staging in the failure path.
  - Check free space before extraction and say how much is needed.

### D2-L3 (LOW): The repair gate only looks at terminal sessions; background tasks and Baby runs can be running from the prefix that gets swapped and deleted
- **Where:** `TermuxActivity.java:636` (`isTermuxSessionsEmpty()` counts only `mTermuxSessions`), `TermuxInstaller.java:426`.
- **Scenario:**
  1. `bin/sh` is gone but `bash` still works.
  2. A Termux:Boot or RUN_COMMAND background AppShell (for example `sshd`) is running.
  3. The user opens the app and confirms Replace.
  4. The prefix is moved and then recursively deleted under the running process.
- **Fix:** also require `mTermuxService.getTermuxTasks().isEmpty()` and no Baby runs in flight, or offer to stop them first.

### D2-L4 (LOW): Release ordering and versionCode source
- **Where:** `.github/workflows/attach_debug_apks_to_release.yml:4-25, 70`.
- **Problems:**
  - (a) The trigger is `release: published`, so `verify` runs *after* the release is public. A red verify leaves a published, notified release with no APKs.
  - (b) `118 + GITHUB_RUN_NUMBER` is per workflow file. Renaming or recreating the workflow resets it, which would make versionCode go down (refused as a downgrade). It also does not follow tag order (a hotfix tag gets the highest code).
- **Fix:**
  - Trigger on a tag push. Build and verify, then create a draft release, and publish it last.
  - Derive versionCode from the tag (for example MAJOR*10000+MINOR*100+PATCH) and assert it is greater than the last published one.

### D2-L5 (LOW): The `lint.xml` NewApi ignore is stale and blinds the most API-sensitive file
- **Where:** `app/lint.xml:9-11`. The reason it gives (`destroyForcibly`) no longer exists: `BabyCommandExecutor.java:207` now uses `destroy()`.
- **Risk:** `Process.isAlive()`, `waitFor(long, TimeUnit)` and `destroyForcibly()` are API 26 and are not desugared. Re-adding any of them to this file would crash on API 21-25 with `NoSuchMethodError`, and lint would stay silent.
- **Fix:** delete the ignore now.

---

## 3. Tests

### Quality of what was added
- **`BabyOnboardingCompletionTest`: good.** It drives the real activity with a fake runner and asserts preference side effects, not mocks. It covers replay/back (M4), counting once (L1), failure not counted, not-ready, the stale callback after a goal change (M1, via token), and synchronous finish (L2).
  - Weakness: `FakeRunner.run()` returns `null`, so `ExecutionHandle.cancel()` on goal change is never exercised.
  - Not flaky: only `idleMainLooper()` is used, and no delayed tasks are relied on.
- **`BabyOnboardingRotationTest`: OK.** It saves and restores a real Bundle, and checks that `running` is not saved and that staged credits survive.
  - It does not complete onboarding after the restore and assert `run_count==1`. That end-to-end check is the actual L1 guarantee.
- **`BabyOnboardingTryStateTest`: fine.** These are pure unit tests of the state rules.
- **`BootstrapInstallCoordinatorTest`: correct but low value.** It tests only the 60-line list wrapper. The 16-thread test uses real threads, but its outcome does not depend on scheduling, so it is not flaky.
  - Nothing tests what was actually broken: the activity/installer interplay (D2-M1), failure delivery, and the swap.
- **`TermuxInstallerPrefixTest`:**
  - `nonExecutableShellIsNotUsable` passes vacuously when run as root (Docker CI).
  - There is no case for a dangling `bin/sh` symlink (`sh -> dash`, with dash missing), which is the realistic broken state.
- **`StringResourceParityTest`: good and strict.** It covers keys, format specs, positional args and apostrophes over all `values*/*strings*.xml`.
  - A minor gap: string-array item counts are not compared.
  - It passes on HEAD, and parity for `strings_baby_p1..p4` holds.

### Most important missing tests (concrete)
1. **TermuxActivity recreated mid-install (D2-M1):** Robolectric with an injectable installer seam.
   - Start the install and recreate the activity.
   - (a) Success: exactly one session, and `onBootstrapReady` runs on the live instance.
   - (b) Failure: the error dialog is shown on the live instance, and `mIsBootstrapSetupRunning` is cleared after "Try again" or "Abort".
2. **Swap and rollback** (refactor `swapStagingIntoPlace(File prefix, File staging, File old)` to take paths) on TemporaryFolder:
   - Success: the old prefix is deleted only after the new one is in place.
   - Staging rename fails: the old prefix is restored byte for byte.
   - A non-repair install never deletes a non-empty prefix that has `bin/sh` (a guard for D2-L1).
3. **Repair dialog flow:**
   - "Keep as is" leaves the prefix tree unchanged (compare a file listing before and after).
   - "Replace", then "Go back", deletes nothing.
   - After a failed repair, "Try again" does not delete the prefix (`wasRepair`).
4. **Process-death end-to-end:** a Bundle with `done` + pendingCredits, then recreate, then tap Start, then `run_count==1`. Also a Bundle saved while running, then recreate, then run and complete, then `run_count==1`.
5. **`STATE_FINISHING` restore:** an instance recreated with it finishes immediately and does not re-run `completeOnboarding()` side effects.
6. **notReady recheck:** with a paused looper, `runner.ready=false`, tap Run, then flip ready, then `ShadowLooper.idleFor(1500ms)`. Expect the note cleared, no auto-run (`runs==0`), and no recheck after `onPause`.
7. **Gradle guards** (TestKit or a `./gradlew help` smoke step in CI):
   - `TERMUX_APP_VERSION_CODE=0`, `abc` or `0123` fails.
   - 1 to 3 of the 4 signing vars set fails.

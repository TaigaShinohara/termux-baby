# Review D: Onboarding, install/bootstrap path, strings, tests, CI

Scope: `app/src/main/java/com/termux/app/baby/onboarding/*` (4 files); fork diffs of TermuxInstaller, TermuxService, RunCommandService, TermuxOpenReceiver, FileReceiverActivity; onboarding layouts and strings (values and values-ja); unit tests; `.github/workflows`; `app/build.gradle`. I also read the TermuxActivity onboarding gating, because the onboarding lifecycle depends on it.

Fork-diff facts:
- **No fork changes:** `TermuxInstaller.java`, `RunCommandService.java`, `TermuxOpenReceiver.java`, `api/file/FileReceiverActivity.java`.
- **Small change:** `TermuxService.java` (Baby run listener, notification count, `cancelRunning` in onDestroy).
- **String parity:** values and values-ja match. `strings.xml` has 105 strings in both. `baby_strings.xml` has 253 vs 252; the extra one is `translatable="false"`. No key is missing in ja. No format specifier differs between the two (all format args are positional and identical). No unescaped apostrophes.

Severity count: CRITICAL 0, HIGH 1, MEDIUM 5, LOW 10.

---

## HIGH

### H1. The release build ships as `com.termux` + `sharedUserId=com.termux`, signed with a private key. Users cannot install it over an existing Termux, and installing it means wiping their data (cross-cutting, release)
- **Where:** `app/build.gradle:57` (`TERMUX_PACKAGE_NAME = "com.termux"`), `AndroidManifest.xml:5` (`android:sharedUserId="${TERMUX_PACKAGE_NAME}"`), `app/build.gradle:83-112` (new private release signingConfig), `.github/workflows/attach_debug_apks_to_release.yml` (refuses the public test key).
- **Failure scenario:**
  - A user who already has Termux from F-Droid or GitHub tries to install a Termux Baby release APK. The install fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, because the package is the same and the signature differs.
  - The only path forward is to uninstall Termux. That deletes `/data/data/com.termux` (all of `$HOME` and `$PREFIX`) with no warning from this app.
  - After that, the official Termux:API, Boot, Widget and similar plugins are signed with a different key, so they fail with `INSTALL_FAILED_SHARED_USER_INCOMPATIBLE`. The Settings screen still links to them.
- **Context:** keeping `com.termux` is needed because the bootstrap hard-codes `/data/data/com.termux`. Even so, nothing in the release flow or the app tells the user about this.
- **Fix direction:**
  - State this prominently in the release notes and README.
  - Hide or relabel the plugin preferences in Settings for builds signed with the private key.
  - Longer term, use a distinct applicationId with a rebuilt bootstrap, so the app can install side by side.
  - Add a CI check that release notes contain the warning.

---

## MEDIUM

### M1. The try page can show one command next to a different command's result (and the result is credited to the wrong item)
- **Where:**
  - `BabyOnboardingPagerAdapter.java:251-282`: a goal tap calls `bindTryPageContent()`, which rewrites the command and tokens for the *new* goal.
  - `:409-413`: if `mTryState.done`, it still renders the *old* summary and hides the Run button.
  - `BabyOnboardingActivity.java:285-330`: `action` is captured when the run starts, and the result is credited to that action.
- **Scenario:**
  1. The user picks "Not sure", so the try command is `pwd`.
  2. They run it. On success the state becomes `done`.
  3. They press Back to the choice page and tap "Check my files".
  4. The try page now shows `ls -la --color=never` with its token meanings, under the `pwd` output and "That is what running a command means".
  5. There is no Run button left to run the command that is now shown.
- **Same problem while running:** the user starts the run, goes back and re-picks a goal. The new command is shown and the old command's result lands under it.
- **Why it matters:** this breaks the app's core teaching loop of "command, then its own output".
- **Fix direction:** store the action id that was run in `BabyOnboardingTryState` (`ranActionId`).
  - In `bindTryPageContent`, if `ranActionId` differs from `getTryAction().id`, either reset `done/failed/summary/rawOutput` (a new try for the new command) or keep rendering the command that was actually run.
  - Alternatively, disable goal re-pick (or the choice page swipe) while `running`.

### M2. Tapping the persistent Termux notification (or any intent to TermuxActivity) during onboarding silently destroys onboarding
- **Where:**
  - `AndroidManifest.xml:58`: TermuxActivity is `launchMode="singleTask"`.
  - `TermuxService.java:803-804`: the content intent is `TermuxActivity.newInstance()`.
  - Onboarding is a standard activity above it in the same task (`TermuxActivity.java:1367`).
- **Scenario:**
  1. On first run, onboarding is on top.
  2. The user pulls down the shade and taps the "Termux Baby: 1 session" notification. App shortcuts and Widget shortcuts do the same.
  3. `singleTask` clears every activity above TermuxActivity. Onboarding is destroyed with RESULT_CANCELED, and an in-flight try run is killed by `onDestroy -> mTryExecutor.shutdown()`.
  4. `onActivityResult` clears `mIsOnboardingInProgress`. Because `mIsOnboardingRequested` is only computed in `onCreate` (`TermuxActivity.java:337`), onboarding does not come back until the activity is next recreated.
  5. The user is now in Easy Home with no goal chosen and onboarding not completed.
- **Fix direction:** pick one of:
  - In `onActivityResult`, if the result is CANCELED and `!isOnboardingCompleted`, set `mIsOnboardingRequested = true` and call `showOnboardingWhenReady()`.
  - Or make onboarding a child state of TermuxActivity (a fragment or overlay), so `singleTask` cannot clear it.

### M3. A dead or partially broken `$PREFIX` (non-empty, but `bin/sh` missing) means onboarding is never shown and Baby Mode stays "preparing" forever with no recovery path (cross-cutting)
- **Where:**
  - `TermuxInstaller.java:104-111` (upstream): any non-empty prefix counts as installed, so `whenDone` runs.
  - `TermuxActivity.java:1355-1359`: `markBabyEnvironmentReady()` requires `$PREFIX/bin/sh` to be executable.
  - `TermuxActivity.java:1361-1363`: `showOnboardingWhenReady` returns early while it is not ready.
  - `BabyOnboardingActivity.java:294-297`: during a replay, the try step shows "preparing" indefinitely.
- **Scenario:** an interrupted `pkg upgrade` of `dash`/`bash` (low memory kill, storage full during dpkg unpack) or a user `rm` removes `bin/sh`. Then:
  - TermuxInstaller never reinstalls.
  - `mIsBabyEnvironmentReady` stays false, so first-run onboarding never appears.
  - The Easy Home cards and the onboarding try say "preparing" forever. A beginner has no way out.
- **Fix direction:** separate "installing" from "broken". If the prefix is non-empty and no bootstrap is running but `sh` is missing, show a "Repair environment" action: delete the prefix and re-run `setupBootstrapIfNeeded`, after confirming. Onboarding should also not be hard-gated on `sh`; it can be shown and only the try step disabled.

### M4. Back (or cancel) during a Settings replay still changes the saved goal; the replay is not transactional
- **Where:** `BabyOnboardingActivity.java:243-246` persists the goal on tap (`BabyPreferences.setOnboardingGoal`). Its `onBackPressed` at page 0 (`:237-239`) finishes without completing.
- **Scenario:**
  1. An experienced user opens Settings, then "Replay onboarding".
  2. They tap "Try Python" out of curiosity, then press Back twice to leave.
  3. Their goal is now `tools_python`. The curriculum and suggestions (`BabyPreferences.java:173`) change, even though they cancelled.
  4. Pins are snapshotted, so the grid survives, but the goal-driven suggestions do not.
- **Fix direction:** keep the pick in memory and in instance state only. Write it in `completeOnboarding()`. That method already does this for `mHasUserSelectedGoal`, so the write at `:246` can simply be removed. First-run pin derivation would still work, because completion writes it before Home shows.

### M5. CI never builds the release variant or runs lint, and the release workflow signs and publishes untested code
- **Where:**
  - `.github/workflows/run_tests.yml` (only `./gradlew test`) and `debug_build.yml` (only `assembleDebug`).
  - `attach_debug_apks_to_release.yml`: `assembleRelease` with `minifyEnabled true` runs for the first time at release time, with no `test` or `lint` step.
- **Failure scenario:** an R8/ProGuard problem (for example a reflectively used class in the new baby code or preferences) only shows up when a release is published. The release then has no assets, or a broken signed APK is uploaded. `MissingTranslation` and format-string lint is never run, so string parity is not enforced in CI; it holds today only by accident.
- **Fix direction:**
  - Add a PR job that runs `./gradlew lintDebug assembleRelease` with signing unset (unsigned is fine).
  - Make the release job depend on `test` and `lint`.
  - Add `--clobber` to `gh release upload`, or make it idempotent, so a re-run does not fail on assets that already exist.

---

## LOW

### L1. An in-flight try is auto-re-run after process death from a stale saved state, which can count it twice
- **Where:** `BabyOnboardingActivity.java:127, 203-205, 214, 315-324`.
- **Scenario:**
  1. The user taps Run and immediately presses Home. `onSaveInstanceState` runs at `onStop` with `running=true`.
  2. The run finishes in the background. The activity is stopped but not destroyed, so `incrementRunCount` and `setLastResult` are committed.
  3. The process is killed later.
  4. On return, the bundle still says `running`. The command runs again with no tap from the user, and `incrementRunCount("recipe_pwd")` makes the count 2.
- **Fix direction:** persist try completion durably in BabyPreferences (for example `onboarding_try_done_action`) and check it before auto-rerun. Or do not auto-rerun: restore the state as "not run yet" and let the user tap.

### L2. A config change that is not in `configChanges` (dark mode, language, font scale, density) during the 180 ms completion pulse leaves onboarding open even though it is marked complete
- **Where:** `BabyOnboardingActivity.java:375, 384-386, 222-224` (`onDestroy` removes all callbacks). Manifest `:93`: there is no `uiMode|locale|fontScale|density`.
- **Scenario:** the user taps Start, and within 180 ms the system switches to dark mode (auto schedule). The pending `finishIntoBabyHome` is dropped. The recreated activity shows onboarding again, already marked complete, and the user has to finish it a second time.
- **Fix direction:** call `finish()` synchronously (or use a guard flag in saved state that finishes in `onCreate` when completion is set). The animation is cosmetic; do not delay a state transition on it. Consider adding `uiMode` to `configChanges`, as was done for TermuxActivity, and re-applying colors manually.

### L3. Restored choice page loses the praise and the pending auto-advance
- **Where:** `BabyOnboardingPagerAdapter.java:301-306`: on restore, the praise is never set back to VISIBLE and the text is not rebound. The 950 ms runnable is not restored, and Next is hidden on the choice page (`BabyOnboardingActivity.java:350-352`).
- **Scenario:** the user picks a goal and the activity is recreated (language or dark-mode change). The card shows as checked, but there is no praise, no auto-advance and no Next button. The user has to swipe or re-tap.
- **Fix direction:** in `updateChoicePageSelectionState`, if `mHasUserSelectedGoal`, set the praise text and VISIBLE. When on PAGE_CHOICE with a goal already selected, show Next.

### L4. Full raw output (up to 2 x 64K chars) is put into the instance-state Bundle
- **Where:** `BabyOnboardingActivity.java:218`. `MAX_OUTPUT_CHARS = 65536` per stream (`BabyCommandExecutor.java:40`); only 300 chars are ever displayed (`PagerAdapter:441`).
- **Risk:** about 256 KB in a parcel. Together with the ViewPager and other state this can approach the `TransactionTooLargeException` limit on `onStop` (Android 7+ crashes). This happens with a large `ls -la` home directory or during a Settings replay.
- **Fix direction:** store only the 300-char truncated raw output (and summary) in the Bundle.

### L5. "not ready" state is not saved, and there is no automatic retry when the bootstrap becomes ready
- **Where:** `BabyOnboardingTryState.notReady` is never written in `onSaveInstanceState` (`:211-218`). Nothing observes bootstrap completion.
- **Effect:** after recreation, the "preparing" message disappears. The user must keep tapping.
- **Fix:** save it, and re-check `isBootstrapReady()` in `onResume`.

### L6. The bootstrap install races with itself when TermuxActivity is recreated mid-extraction (upstream behavior; the fork narrowed but did not close it)
- **Where:** `TermuxActivity.java:1325-1328` (`mIsBootstrapSetupRunning` is an instance field) and `TermuxInstaller.java:120-136`. The new thread deletes the staging dir that the old thread is still writing.
- **Scenario:** a language change (`locale` is not in `configChanges`) during the first-run extraction recreates TermuxActivity. The new instance runs `setupBootstrapIfNeeded` again, deletes `$PREFIX/../usr-staging` under the running extractor, and both threads fail or corrupt the install. The old ProgressDialog also leaks.
- **Fix:** make the in-progress flag process-wide (a static or application-level `AtomicBoolean`, plus a callback list), and attach the new activity's `whenDone` to the existing run.

### L7. Synchronous `commit()` SharedPreferences writes on the main thread during onboarding interaction
- **Where:** `BabyOnboardingActivity.java:246` (each goal tap) and `:315-324` (3 to 4 commits in the success callback). `BabyPreferences` uses `commit()` throughout.
- **Effect:** jank or StrictMode disk violations on slow eMMC. Very likely not ANR-level.
- **Fix:** batch them into one editor and commit once. A single `commit()` keeps the durability guarantee.

### L8. The replay CTA says "Open Easy Home" but intentionally leaves Pro users in Pro mode
- **Where:** `BabyOnboardingActivity.java:357, 378-380`.
- **Fix:** when `mWasAlreadyCompleted && !isBabyMode`, use a neutral label ("Done").

### L9. Screenshot goldens are never verified in CI
- **Where:** `app/build.gradle` sets `roborazzi.test.verify/compare/record` to `false` unless env vars are set. `run_tests.yml` sets none of them, so `captureRoboImage` is a no-op and the PNGs in `app/src/test/screenshots` are decorative.
- **Fix:** set `ROBORAZZI_VERIFY=true` in `run_tests.yml`, and pin the Robolectric/Roborazzi font and graphics settings so results are deterministic.

### L10. Build hygiene in `app/build.gradle`
- (a) Applying `org.jetbrains.kotlin.android` to the app module adds `kotlin-stdlib` to the *runtime* classpath (`kotlin.stdlib.default.dependency` defaults to true), although main sources are Java-only. The debug APK grows; R8 strips it in release. Fix: set `kotlin.stdlib.default.dependency=false` in `gradle.properties` and add `testImplementation kotlin-stdlib`. Or put the Kotlin tests in a separate test-only module.
- (b) `versionCode 118` is fixed and never derived from the tag, so every release has the same versionCode. This blocks staged rollouts and store channels, and you cannot tell builds apart. Fix: derive it from the tag (for example from `GITHUB_RUN_NUMBER`) or bump it per release.
- (c) `TERMUX_APP_NAME = "Termux Baby"` leaks into identifiers: `FileReceiverActivity.java:53` `API_TAG` becomes "Termux BabyFileReceiver", and the wakelock tag becomes "termux baby:service-wakelock". This is cosmetic only.

---

## Verified OK (no issue)
- **Onboarding flag timing:** `completeOnboarding` commits `onboarding_completed` synchronously before `finish()`. TermuxActivity requests onboarding only when it is not completed, `mIsOnboardingRequested` is cleared before launch, and `ARG_ONBOARDING_IN_PROGRESS` survives recreation. I found no double-show path.
- **Rotation:** handled through `configChanges`. The pager position and try state are saved and restored. The ViewPager's own state agrees with `mCurrentPage`.
- **Try run killed on destroy:** `shutdownNow()` interrupts the run and kills the process tree. The callback checks `isFinishing() || isDestroyed()` before writing prefs.
- **Release signing workflow:** `umask 077`, mktemp keystore, `trap` cleanup, `persist-credentials: false`, the token only in the upload step, a gradle check that all four signing env vars are present, and an explicit refusal of the public test certificate. All fine.
- **Secondary users:** TermuxInstaller still exits through `bootstrap_error_not_primary_user_message`. Onboarding is unreachable there, and the activity is `exported=false`.
- **TermuxService diff:** the listener is removed in onDestroy. `updateNotification` is synchronized, and registry callbacks run on the main thread.

---

## Most important missing unit tests (concrete)
1. **TermuxActivity onboarding gating** (Robolectric): onboarding is not launched while `$PREFIX/bin/sh` is absent; it is launched exactly once after `markBabyEnvironmentReady()` with visible=true; it is not relaunched after recreation with `ARG_ONBOARDING_IN_PROGRESS=true`; `onActivityResult(REQUEST_CODE_ONBOARDING, CANCELED)` leaves `onboarding_completed=false` (and, after the M2 fix, requests it again).
2. **`completeOnboarding` semantics:** on first run `setBabyMode(true)` is set; on replay with Pro mode it stays Pro; skip without a pick does not overwrite a saved goal; Back at page 0 leaves `onboarding_completed=false` (and, after M4, the goal is unchanged).
3. **Try success and failure accounting:** inject a fake executor. Success means `done=true`, `run_count_recipe_pwd==1`, `last_result` set and `first_action_completed=true`. Failure means a retry is shown with no count. Running and then destroying the activity means no prefs are written.
4. **Goal change after or during a try (M1):** after `done`, re-picking a goal must not show the new command with the old result.
5. **Process-death restore with a run that already completed (L1):** with `run_count` already 1 and a bundle that has `running=true`, the count must not become 2.
6. **Resource parity test:** walk `values` and `values-ja` (`baby_strings.xml`, `strings.xml`). Check the key sets are equal and the format-specifier multisets are equal. This is cheap and catches the crash class the task asked about.
7. **Gradle signing guard:** a buildSrc or functional test that 1 to 3 of the 4 `TERMUX_RELEASE_*` vars set fails configuration, and that 0 set produces an unsigned release.

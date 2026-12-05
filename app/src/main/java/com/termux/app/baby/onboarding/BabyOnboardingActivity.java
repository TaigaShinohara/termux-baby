package com.termux.app.baby.onboarding;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.viewpager.widget.ViewPager;

import com.google.android.material.button.MaterialButton;
import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.app.baby.BabyAction;
import com.termux.app.baby.BabyCommandExecutor;
import com.termux.app.baby.BabyPreferences;
import com.termux.shared.activity.media.AppCompatActivityUtils;
import com.termux.shared.theme.NightMode;

import java.util.ArrayList;
import java.util.Map;

/**
 * 3-page first-run onboarding for Termux Baby: the concept ("commands are
 * shown, not hidden"), a 3-choice goal selector with immediate tactile +
 * praise response and a 950ms linger, then a try page where the user runs
 * one real command before reaching Home. Neutral skip/back navigation,
 * clean finish into Baby Mode.
 */
public class BabyOnboardingActivity extends AppCompatActivity
    implements BabyOnboardingPagerAdapter.OnboardingInteractionListener {

    /** Recommended request code when launching from TermuxActivity via startActivityForResult. */
    public static final int REQUEST_CODE_ONBOARDING = 4101;

    /**
     * Boolean extra in the result intent: true when the user deliberately
     * backed out of onboarding (as opposed to completing it or the system
     * tearing the screen down), so the caller does not show it again at once.
     */
    public static final String EXTRA_ONBOARDING_USER_EXITED = "com.termux.app.baby.onboarding.extra.USER_EXITED";
    /** Optional boolean extra: when true, explicitly starts TermuxActivity upon completion. */
    public static final String EXTRA_LAUNCH_TERMUX_ON_FINISH = "com.termux.baby.LAUNCH_TERMUX_ON_FINISH";

    private static final String STATE_CURRENT_PAGE = "state_current_page";
    private static final String STATE_SELECTED_GOAL = "state_selected_goal";
    private static final String STATE_HAS_SELECTED_GOAL = "state_has_selected_goal";
    private static final String STATE_TRY_DONE = "state_try_done";
    private static final String STATE_TRY_FAILED = "state_try_failed";
    private static final String STATE_TRY_NOT_READY = "state_try_not_ready";
    private static final String STATE_TRY_SUMMARY = "state_try_summary";
    private static final String STATE_TRY_RAW = "state_try_raw";
    private static final String STATE_TRY_RAN_ACTION = "state_try_ran_action";
    private static final String STATE_TRY_CREDIT_IDS = "state_try_credit_ids";
    private static final String STATE_TRY_CREDIT_LINES = "state_try_credit_lines";
    private static final String STATE_FINISHING = "state_finishing";

    private static final long CHOICE_LINGER_BEFORE_ADVANCE_MS = 950L;
    private static final long NOT_READY_RECHECK_MS = 1500L;

    /**
     * What runs the try page's command. A seam so the accounting rules can be
     * tested without a real shell; production uses {@link ExecutorTryRunner}.
     */
    public interface TryRunner {
        /** True once the environment has a shell to run the command in. */
        boolean isReady();

        /** Starts the command; the callback is invoked on the main thread. */
        @Nullable
        BabyCommandExecutor.ExecutionHandle run(
            @NonNull String command, int timeoutSeconds, @NonNull BabyCommandExecutor.Callback callback);

        void shutdown();
    }

    private static final class ExecutorTryRunner implements TryRunner {
        private final BabyCommandExecutor mExecutor = new BabyCommandExecutor();

        @Override
        public boolean isReady() {
            return mExecutor.isBootstrapReady();
        }

        @Nullable
        @Override
        public BabyCommandExecutor.ExecutionHandle run(
            @NonNull String command, int timeoutSeconds, @NonNull BabyCommandExecutor.Callback callback) {
            return mExecutor.executeAsync(command, timeoutSeconds, callback);
        }

        @Override
        public void shutdown() {
            mExecutor.shutdown();
        }
    }

    private ViewPager mPager;
    private BabyOnboardingPagerAdapter mAdapter;
    private WindowDotsIndicatorView mDotsIndicator;
    private MaterialButton mBackButton;
    private MaterialButton mSkipButton;
    private MaterialButton mNextButton;

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private Runnable mPendingAutoAdvanceRunnable;

    @Nullable
    private TryRunner mTryRunner;

    /** Cancel handle of the run in flight, if any. */
    @Nullable
    private BabyCommandExecutor.ExecutionHandle mTryHandle;

    /**
     * Identifies the current run. A callback that arrives for an older token
     * (the run was cancelled because the goal changed) is ignored.
     */
    private int mTryRunToken = 0;

    private boolean mNotReadyRecheckScheduled = false;

    /**
     * Try-run state, held here (not in the adapter) so it survives
     * adapter/activity recreation; saved/restored with the instance state.
     */
    private final BabyOnboardingTryState mTryState = new BabyOnboardingTryState();

    private int mCurrentPage = BabyOnboardingPagerAdapter.PAGE_HOOK;
    @NonNull
    private String mSelectedGoal = BabyPreferences.GOAL_EXPLORE;
    private boolean mHasUserSelectedGoal = false;
    private boolean mWasAlreadyCompleted = false;
    private boolean mIsFinishingOnboarding = false;
    private boolean mLaunchTermuxOnFinish = false;

    /** Returns true if first-run onboarding has not yet been completed or skipped. */
    public static boolean shouldShowOnboarding(@NonNull Context context) {
        return !BabyPreferences.isOnboardingCompleted(context);
    }

    /** Creates an intent to show onboarding (returns to caller via finish() + RESULT_OK). */
    @NonNull
    public static Intent createIntent(@NonNull Context context) {
        return createIntent(context, false);
    }

    /**
     * Creates an intent to show onboarding.
     *
     * @param launchTermuxOnFinish If true (e.g. when opened from Settings), brings TermuxActivity
     *                             to front in Baby Mode when onboarding completes.
     */
    @NonNull
    public static Intent createIntent(@NonNull Context context, boolean launchTermuxOnFinish) {
        Intent intent = new Intent(context, BabyOnboardingActivity.class);
        intent.putExtra(EXTRA_LAUNCH_TERMUX_ON_FINISH, launchTermuxOnFinish);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AppCompatActivityUtils.setNightMode(this, NightMode.getAppNightMode().getName(), true);
        setContentView(R.layout.activity_baby_onboarding);
        configureSystemBarsAppearance();

        mLaunchTermuxOnFinish = getIntent().getBooleanExtra(EXTRA_LAUNCH_TERMUX_ON_FINISH, false);
        mWasAlreadyCompleted = BabyPreferences.isOnboardingCompleted(this);

        if (savedInstanceState != null) {
            mCurrentPage = savedInstanceState.getInt(STATE_CURRENT_PAGE, BabyOnboardingPagerAdapter.PAGE_HOOK);
            String savedGoal = savedInstanceState.getString(STATE_SELECTED_GOAL, BabyPreferences.GOAL_EXPLORE);
            mSelectedGoal = savedGoal != null ? savedGoal : BabyPreferences.GOAL_EXPLORE;
            mHasUserSelectedGoal = savedInstanceState.getBoolean(STATE_HAS_SELECTED_GOAL, false);
            // A run that was in flight when the state was saved is NOT started
            // again: it may have finished meanwhile, and re-running it on its
            // own would count it twice. The user simply taps Run again.
            mTryState.done = savedInstanceState.getBoolean(STATE_TRY_DONE, false);
            mTryState.failed = savedInstanceState.getBoolean(STATE_TRY_FAILED, false);
            mTryState.notReady = savedInstanceState.getBoolean(STATE_TRY_NOT_READY, false);
            mTryState.summary = savedInstanceState.getString(STATE_TRY_SUMMARY, null);
            mTryState.rawOutput = savedInstanceState.getString(STATE_TRY_RAW, null);
            mTryState.ranActionId = savedInstanceState.getString(STATE_TRY_RAN_ACTION, null);
            ArrayList<String> creditIds = savedInstanceState.getStringArrayList(STATE_TRY_CREDIT_IDS);
            ArrayList<String> creditLines = savedInstanceState.getStringArrayList(STATE_TRY_CREDIT_LINES);
            if (creditIds != null && creditLines != null && creditIds.size() == creditLines.size()) {
                for (int i = 0; i < creditIds.size(); i++) {
                    mTryState.pendingCredits.put(creditIds.get(i), creditLines.get(i));
                }
            }
            mIsFinishingOnboarding = savedInstanceState.getBoolean(STATE_FINISHING, false);
        }

        mPager = findViewById(R.id.baby_onboarding_pager);
        mDotsIndicator = findViewById(R.id.baby_onboarding_dots);
        mBackButton = findViewById(R.id.baby_onboarding_back_button);
        mSkipButton = findViewById(R.id.baby_onboarding_skip_button);
        mNextButton = findViewById(R.id.baby_onboarding_next_button);

        mAdapter = new BabyOnboardingPagerAdapter(this, this, mTryState);
        mAdapter.setSelectedGoal(mSelectedGoal, mHasUserSelectedGoal);

        mPager.setAdapter(mAdapter);
        mPager.setOffscreenPageLimit(2);
        mPager.setCurrentItem(mCurrentPage, false);

        mDotsIndicator.setPageCount(BabyOnboardingPagerAdapter.PAGE_COUNT);
        mDotsIndicator.setCurrentPage(mCurrentPage, false);

        mPager.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
            @Override
            public void onPageSelected(int position) {
                cancelPendingAutoAdvance();
                int previous = mCurrentPage;
                mCurrentPage = position;
                mAdapter.onPageLeft(previous);
                mDotsIndicator.setCurrentPage(position, true);
                updateChromeForPage(position);
                mAdapter.onPageBecameVisible(position);
                announceCurrentPageHeadline(position);
            }

            @Override
            public void onPageScrollStateChanged(int state) {
                if (state == ViewPager.SCROLL_STATE_DRAGGING) {
                    // Respect user gesture immediately during choice linger
                    cancelPendingAutoAdvance();
                    updateChromeForPage(mCurrentPage);
                }
            }
        });

        // Neutral Back button (no praise, no confirm haptic)
        mBackButton.setOnClickListener(v -> {
            cancelPendingAutoAdvance();
            if (mCurrentPage > 0) {
                mPager.setCurrentItem(mCurrentPage - 1, BabyPreferences.areAnimationsEnabled(this));
            }
        });

        // Neutral Skip button (no praise, no guilt, marks onboarding completed)
        mSkipButton.setOnClickListener(v -> {
            cancelPendingAutoAdvance();
            completeOnboarding(false);
        });

        // Primary Next / Start button
        mNextButton.setOnClickListener(v -> {
            if (mIsFinishingOnboarding) return;
            cancelPendingAutoAdvance();
            if (mCurrentPage < BabyOnboardingPagerAdapter.PAGE_COUNT - 1) {
                BabyOnboardingPagerAdapter.performGentleHaptic(v);
                pulseButtonLightly(v);
                mPager.setCurrentItem(mCurrentPage + 1, BabyPreferences.areAnimationsEnabled(this));
            } else {
                // Final CTA: celebratory confirm haptic + gentle pulse + launch Baby Home
                BabyOnboardingPagerAdapter.performConfirmHaptic(v);
                completeOnboarding(true);
            }
        });

        updateChromeForPage(mCurrentPage);
        mPager.post(() -> mAdapter.onPageBecameVisible(mCurrentPage));

        if (mIsFinishingOnboarding) {
            // Completion was already committed before this instance was
            // recreated: finish now instead of showing onboarding again.
            setResult(RESULT_OK);
            finishIntoBabyHome();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The environment may have become ready while the "preparing" note
        // was showing (or while the screen was away).
        scheduleNotReadyRecheck(0L);
    }

    @Override
    protected void onPause() {
        mMainHandler.removeCallbacks(mNotReadyRecheck);
        mNotReadyRecheckScheduled = false;
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_CURRENT_PAGE, mCurrentPage);
        outState.putString(STATE_SELECTED_GOAL, mSelectedGoal);
        outState.putBoolean(STATE_HAS_SELECTED_GOAL, mHasUserSelectedGoal);
        // Only the bounded (truncated) texts go in: the Bundle is a binder
        // parcel and must stay small. A run in flight is deliberately not
        // saved (see onCreate).
        outState.putBoolean(STATE_TRY_DONE, mTryState.done);
        outState.putBoolean(STATE_TRY_FAILED, mTryState.failed);
        outState.putBoolean(STATE_TRY_NOT_READY, mTryState.notReady);
        outState.putString(STATE_TRY_SUMMARY, mTryState.summary);
        outState.putString(STATE_TRY_RAW, mTryState.rawOutput);
        outState.putString(STATE_TRY_RAN_ACTION, mTryState.ranActionId);
        ArrayList<String> creditIds = new ArrayList<>(mTryState.pendingCredits.keySet());
        ArrayList<String> creditLines = new ArrayList<>(mTryState.pendingCredits.values());
        outState.putStringArrayList(STATE_TRY_CREDIT_IDS, creditIds);
        outState.putStringArrayList(STATE_TRY_CREDIT_LINES, creditLines);
        outState.putBoolean(STATE_FINISHING, mIsFinishingOnboarding);
    }

    @Override
    protected void onDestroy() {
        cancelPendingAutoAdvance();
        mMainHandler.removeCallbacksAndMessages(null);
        mTryRunToken++;
        if (mTryHandle != null) {
            mTryHandle.cancel();
            mTryHandle = null;
        }
        if (mTryRunner != null) {
            mTryRunner.shutdown();
            mTryRunner = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        cancelPendingAutoAdvance();
        if (mCurrentPage > 0) {
            mPager.setCurrentItem(mCurrentPage - 1, BabyPreferences.areAnimationsEnabled(this));
        } else {
            setResult(RESULT_CANCELED, new Intent().putExtra(EXTRA_ONBOARDING_USER_EXITED, true));
            super.onBackPressed();
        }
    }

    @Override
    public void onGoalChoiceSelected(@NonNull String goal) {
        mSelectedGoal = goal;
        mHasUserSelectedGoal = true;
        // The pick is NOT written to preferences here: it stays in memory
        // (and instance state) and is committed once, in completeOnboarding().
        // Backing out of a replay therefore never changes the saved goal.

        // A run that is still going belongs to the previous command; do not
        // let its result land under the command that is shown now.
        if (mTryState.running && !mAdapter.getTryAction().id.equals(mTryState.runningActionId)) {
            cancelTryRun();
        }
        mAdapter.bindTryPageContent();

        // Cancel any previous timer to prevent double-advance on rapid taps
        cancelPendingAutoAdvance();

        // Linger 950ms so the user reads the specific praise before advancing
        // to the try-it page, where they run their first real command.
        mPendingAutoAdvanceRunnable = () -> {
            mPendingAutoAdvanceRunnable = null;
            if (!isFinishing() && mCurrentPage == BabyOnboardingPagerAdapter.PAGE_CHOICE) {
                mPager.setCurrentItem(
                    BabyOnboardingPagerAdapter.PAGE_TRY,
                    BabyPreferences.areAnimationsEnabled(BabyOnboardingActivity.this)
                );
            }
        };
        mMainHandler.postDelayed(mPendingAutoAdvanceRunnable, CHOICE_LINGER_BEFORE_ADVANCE_MS);
    }

    @Override
    public void onPraiseTappedToAdvance() {
        if (mPendingAutoAdvanceRunnable != null && mCurrentPage == BabyOnboardingPagerAdapter.PAGE_CHOICE) {
            cancelPendingAutoAdvance();
            mPager.setCurrentItem(
                BabyOnboardingPagerAdapter.PAGE_TRY,
                BabyPreferences.areAnimationsEnabled(this)
            );
        }
    }

    /** Test seam: replaces the runner that executes the try command. */
    @VisibleForTesting
    public void setTryRunnerForTesting(@Nullable TryRunner runner) {
        if (mTryRunner != null) mTryRunner.shutdown();
        mTryRunner = runner;
    }

    @NonNull
    private TryRunner getTryRunner() {
        if (mTryRunner == null) mTryRunner = new ExecutorTryRunner();
        return mTryRunner;
    }

    /**
     * Runs the try page's real command on a background thread and shows the
     * outcome: friendly summary + the raw output, exactly like the runner
     * sheet on Home. A success is only staged here; it is written to the
     * Home card (run count, first result) when onboarding completes.
     */
    @Override
    public void onTryRunRequested() {
        if (mTryState.done) return;
        final BabyAction action = mAdapter.getTryAction();
        final String command = mAdapter.getTryCommand();
        final TryRunner runner = getTryRunner();
        // Gate on the environment: while the bootstrap is still being
        // extracted there is no shell to run, and the attempt would only
        // fail. Say it is still preparing instead and keep the retry.
        if (!runner.isReady()) {
            mAdapter.showTryNotReady();
            scheduleNotReadyRecheck(NOT_READY_RECHECK_MS);
            return;
        }
        final int token = ++mTryRunToken;
        mTryHandle = runner.run(command, action.timeoutSeconds, new BabyCommandExecutor.Callback() {
            @Override
            public void onOutputChunk(@NonNull String output) {
            }

            @Override
            public void onComplete(@NonNull BabyCommandExecutor.ExecutionResult result) {
                if (isFinishing() || isDestroyed()) return;
                // Cancelled (goal changed) or superseded: not this screen's result any more.
                if (token != mTryRunToken) return;
                mTryHandle = null;
                String summary;
                if (result.isSuccess()) {
                    com.termux.app.baby.BabyOutputFormatter.ParsedSummary parsed =
                        com.termux.app.baby.BabyOutputFormatter.parse(
                            action.outputFormat, result.stdout, result.stderr, result.exitCode);
                    summary = com.termux.app.baby.BabyOutputFormatter.formatForDisplay(
                        BabyOnboardingActivity.this, parsed, getString(action.titleResId));
                } else {
                    summary = com.termux.app.baby.BabyErrorTranslator.getFriendlyMessage(
                        BabyOnboardingActivity.this,
                        com.termux.app.baby.BabyErrorTranslator.classify(result));
                }
                mAdapter.showTryResult(action.id, summary, result.getCombinedOutput(), result.isSuccess());
            }
        });
    }

    /** Abandons the run in flight without recording anything. */
    private void cancelTryRun() {
        mTryRunToken++;
        if (mTryHandle != null) {
            mTryHandle.cancel();
            mTryHandle = null;
        }
        mTryState.cancelRun();
    }

    private final Runnable mNotReadyRecheck = new Runnable() {
        @Override
        public void run() {
            mNotReadyRecheckScheduled = false;
            if (isFinishing() || isDestroyed() || !mTryState.notReady) return;
            if (getTryRunner().isReady()) {
                // Ready now: drop the "preparing" note; the user taps Run.
                mTryState.notReady = false;
                mAdapter.bindTryPageContent();
            } else {
                scheduleNotReadyRecheck(NOT_READY_RECHECK_MS);
            }
        }
    };

    private void scheduleNotReadyRecheck(long delayMs) {
        if (!mTryState.notReady || mNotReadyRecheckScheduled) return;
        mNotReadyRecheckScheduled = true;
        mMainHandler.postDelayed(mNotReadyRecheck, delayMs);
    }

    private void cancelPendingAutoAdvance() {
        if (mPendingAutoAdvanceRunnable != null) {
            mMainHandler.removeCallbacks(mPendingAutoAdvanceRunnable);
            mPendingAutoAdvanceRunnable = null;
        }
    }

    private void updateChromeForPage(int position) {
        // Back button: hidden on Page 1, visible on Pages 2..7
        mBackButton.setVisibility(position == BabyOnboardingPagerAdapter.PAGE_HOOK ? View.INVISIBLE : View.VISIBLE);

        // Skip button: always visible on Pages 1..6, hidden on final CTA page
        mSkipButton.setVisibility(position == BabyOnboardingPagerAdapter.PAGE_CTA ? View.INVISIBLE : View.VISIBLE);

        // Next / Start button: hidden on the 3-choice page while the tap itself is the forward
        // action. Once a goal is picked and no auto-advance is pending (e.g. the screen was
        // rebuilt after the pick), Next is shown so the user is never stuck on this page.
        boolean choicePending = position == BabyOnboardingPagerAdapter.PAGE_CHOICE
            && !(mHasUserSelectedGoal && mPendingAutoAdvanceRunnable == null);
        if (choicePending) {
            mNextButton.setVisibility(View.INVISIBLE);
            mNextButton.setEnabled(false);
        } else {
            mNextButton.setVisibility(View.VISIBLE);
            mNextButton.setEnabled(true);
            if (position == BabyOnboardingPagerAdapter.PAGE_CTA) {
                // A replay opened from Settings in Terminal mode does not open Easy Home.
                boolean staysInProMode = mWasAlreadyCompleted && !BabyPreferences.isBabyMode(this);
                mNextButton.setText(staysInProMode
                    ? R.string.baby_p4_onboarding_done : R.string.baby_onboarding_start);
            } else {
                mNextButton.setText(R.string.baby_onboarding_next);
            }
        }
    }

    private void completeOnboarding(boolean celebratedFinish) {
        if (mIsFinishingOnboarding) return;
        mIsFinishingOnboarding = true;
        cancelTryRun();

        // Everything the user did in this run is committed here, once. Backing
        // out earlier (Back at the first page, Home, process death) leaves the
        // saved goal and the run counts exactly as they were.
        //
        // The goal first: while onboarding is not yet completed it leads the
        // default pin set; during a replay the current pins get snapshotted.
        if (mHasUserSelectedGoal) {
            BabyPreferences.setOnboardingGoal(this, mSelectedGoal);
        }
        persistTryCredits();
        BabyPreferences.setOnboardingCompleted(this, true);
        // First run lands in Baby Mode; a replay from Settings must not
        // force a Pro-mode user back into Baby Mode.
        if (!mWasAlreadyCompleted) {
            BabyPreferences.setBabyMode(this, true);
        }

        setResult(RESULT_OK);

        // Finish right away: the state change must not wait for an animation
        // (a configuration change in between would drop the delayed finish and
        // show an already completed onboarding again).
        if (celebratedFinish) {
            pulseButtonLightly(mNextButton);
        }
        finishIntoBabyHome();
    }

    /** Writes the staged successful try runs to the Home cards, once each. */
    private void persistTryCredits() {
        if (mTryState.pendingCredits.isEmpty()) return;
        for (Map.Entry<String, String> credit : mTryState.pendingCredits.entrySet()) {
            BabyPreferences.incrementRunCount(this, credit.getKey());
            String line = credit.getValue();
            BabyPreferences.setLastResult(this, credit.getKey(), true,
                line == null || line.isEmpty() ? null : line);
        }
        BabyPreferences.setFirstActionCompleted(this, true);
        mTryState.pendingCredits.clear();
    }

    private void finishIntoBabyHome() {
        if (mLaunchTermuxOnFinish || isTaskRoot()) {
            Intent intent = new Intent(this, TermuxActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        }
        finish();
    }

    private void pulseButtonLightly(@NonNull View view) {
        if (!BabyPreferences.areAnimationsEnabled(this)) return;
        view.animate().cancel();
        view.animate()
            .scaleX(0.97f)
            .scaleY(0.97f)
            .setDuration(90L)
            .setInterpolator(new DecelerateInterpolator())
            .withEndAction(() -> view.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(120L)
                .setInterpolator(new DecelerateInterpolator())
                .start())
            .start();
    }

    private void announceCurrentPageHeadline(int position) {
        CharSequence headline = mAdapter.getPageHeadline(position);
        mPager.announceForAccessibility(headline);
    }

    private void configureSystemBarsAppearance() {
        Window window = getWindow();
        if (window == null) return;
        int nightMask = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        boolean isNight = (nightMask == Configuration.UI_MODE_NIGHT_YES);
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(window, window.getDecorView());
        controller.setAppearanceLightStatusBars(!isNight);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            controller.setAppearanceLightNavigationBars(!isNight);
        }
    }
}

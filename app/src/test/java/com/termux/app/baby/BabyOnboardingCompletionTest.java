package com.termux.app.baby;

import android.app.Application;
import android.view.View;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.core.app.ApplicationProvider;
import androidx.viewpager.widget.ViewPager;

import com.termux.R;
import com.termux.app.baby.onboarding.BabyOnboardingActivity;
import com.termux.app.baby.onboarding.BabyOnboardingPagerAdapter;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Persistence rules of onboarding: nothing is written until it completes
 * (M4), the try run is counted exactly once (L1), a result is never shown
 * under another command (M1), and completion is committed synchronously (L2).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyOnboardingCompletionTest {

    private Application app;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        // Fresh preferences for every test.
        app.getSharedPreferences("termux_baby_prefs", 0).edit().clear().commit();
    }

    /** Fake runner: records the run and lets the test finish it. */
    private static final class FakeRunner implements BabyOnboardingActivity.TryRunner {
        boolean ready = true;
        int runs = 0;
        @Nullable BabyCommandExecutor.Callback callback;
        String lastCommand;

        @Override
        public boolean isReady() {
            return ready;
        }

        @Nullable
        @Override
        public BabyCommandExecutor.ExecutionHandle run(@NonNull String command, int timeoutSeconds,
                                                       @NonNull BabyCommandExecutor.Callback cb) {
            runs++;
            lastCommand = command;
            callback = cb;
            return null;
        }

        @Override
        public void shutdown() {
        }

        void complete(int exitCode, String stdout) {
            BabyCommandExecutor.Callback cb = callback;
            callback = null;
            cb.onComplete(new BabyCommandExecutor.ExecutionResult(
                lastCommand, exitCode, stdout, "", false, false, false, 5L));
        }
    }

    private BabyOnboardingActivity start(FakeRunner runner, boolean replayFromSettings) {
        if (replayFromSettings) {
            BabyPreferences.setOnboardingCompleted(app, true);
        }
        ActivityController<BabyOnboardingActivity> controller =
            Robolectric.buildActivity(BabyOnboardingActivity.class,
                BabyOnboardingActivity.createIntent(app, replayFromSettings)).setup();
        BabyOnboardingActivity activity = controller.get();
        activity.setTryRunnerForTesting(runner);
        return activity;
    }

    private static void goToPage(BabyOnboardingActivity activity, int page) {
        ViewPager pager = activity.findViewById(R.id.baby_onboarding_pager);
        pager.setCurrentItem(page, false);
        ShadowLooper.idleMainLooper();
    }

    private static void tapRun(BabyOnboardingActivity activity) {
        goToPage(activity, BabyOnboardingPagerAdapter.PAGE_TRY);
        Button run = activity.findViewById(R.id.onboarding_try_run_button);
        run.performClick();
        ShadowLooper.idleMainLooper();
    }

    private static void tap(BabyOnboardingActivity activity, int id) {
        activity.findViewById(id).performClick();
        ShadowLooper.idleMainLooper();
    }

    @Test
    public void pickingAGoalDuringReplayWritesNothingUntilCompletion() {
        BabyPreferences.setOnboardingGoal(app, BabyPreferences.GOAL_EXPLORE);
        FakeRunner runner = new FakeRunner();
        BabyOnboardingActivity activity = start(runner, true);

        activity.onGoalChoiceSelected(BabyPreferences.GOAL_TOOLS_PYTHON);
        assertEquals(BabyPreferences.GOAL_EXPLORE, BabyPreferences.getOnboardingGoal(app));

        // Back out of the replay: the goal stays what it was.
        goToPage(activity, BabyOnboardingPagerAdapter.PAGE_HOOK);
        activity.onBackPressed();
        ShadowLooper.idleMainLooper();
        assertEquals(BabyPreferences.GOAL_EXPLORE, BabyPreferences.getOnboardingGoal(app));
        assertTrue(BabyPreferences.isOnboardingCompleted(app));
    }

    @Test
    public void backAtFirstPageOnFirstRunLeavesOnboardingNotCompleted() {
        FakeRunner runner = new FakeRunner();
        BabyOnboardingActivity activity = start(runner, false);
        activity.onGoalChoiceSelected(BabyPreferences.GOAL_FILES_DEVICE);
        goToPage(activity, BabyOnboardingPagerAdapter.PAGE_HOOK);
        activity.onBackPressed();
        ShadowLooper.idleMainLooper();
        assertFalse(BabyPreferences.isOnboardingCompleted(app));
        assertEquals(BabyPreferences.GOAL_EXPLORE, BabyPreferences.getOnboardingGoal(app));
    }

    @Test
    public void completionCommitsGoalAndBabyModeOnFirstRun() {
        FakeRunner runner = new FakeRunner();
        BabyPreferences.setBabyMode(app, false);
        BabyOnboardingActivity activity = start(runner, false);
        activity.onGoalChoiceSelected(BabyPreferences.GOAL_TOOLS_PYTHON);
        tap(activity, R.id.baby_onboarding_skip_button);

        assertTrue(BabyPreferences.isOnboardingCompleted(app));
        assertEquals(BabyPreferences.GOAL_TOOLS_PYTHON, BabyPreferences.getOnboardingGoal(app));
        assertTrue(BabyPreferences.isBabyMode(app));
        assertTrue(activity.isFinishing());
    }

    @Test
    public void replayKeepsProModeAndSkipWithoutPickKeepsSavedGoal() {
        BabyPreferences.setOnboardingGoal(app, BabyPreferences.GOAL_FILES_DEVICE);
        BabyPreferences.setBabyMode(app, false);
        FakeRunner runner = new FakeRunner();
        BabyOnboardingActivity activity = start(runner, true);
        tap(activity, R.id.baby_onboarding_skip_button);

        assertFalse(BabyPreferences.isBabyMode(app));
        assertEquals(BabyPreferences.GOAL_FILES_DEVICE, BabyPreferences.getOnboardingGoal(app));
    }

    @Test
    public void successfulTryIsCountedOnceAtCompletionAndNotBefore() {
        FakeRunner runner = new FakeRunner();
        BabyOnboardingActivity activity = start(runner, false);
        tapRun(activity);
        assertEquals(1, runner.runs);
        runner.complete(0, "/data/data/com.termux/files/home\n");
        ShadowLooper.idleMainLooper();

        // Staged only: nothing on the Home card yet.
        assertEquals(0, BabyPreferences.getRunCount(app, "recipe_pwd"));
        assertFalse(BabyPreferences.hasCompletedFirstAction(app));

        tap(activity, R.id.baby_onboarding_next_button);
        assertEquals(1, BabyPreferences.getRunCount(app, "recipe_pwd"));
        assertTrue(BabyPreferences.hasCompletedFirstAction(app));
        assertTrue(BabyPreferences.getLastResultOk(app, "recipe_pwd"));
    }

    @Test
    public void tryRunsOnlyOnceEvenIfTheButtonIsTappedAgain() {
        FakeRunner runner = new FakeRunner();
        BabyOnboardingActivity activity = start(runner, false);
        tapRun(activity);
        Button run = activity.findViewById(R.id.onboarding_try_run_button);
        run.performClick();
        assertEquals(1, runner.runs);
        runner.complete(0, "ok\n");
        ShadowLooper.idleMainLooper();
        run.performClick();
        assertEquals(1, runner.runs);
    }

    @Test
    public void failedTryIsRetryableAndNotCounted() {
        FakeRunner runner = new FakeRunner();
        BabyOnboardingActivity activity = start(runner, false);
        tapRun(activity);
        runner.complete(1, "");
        ShadowLooper.idleMainLooper();

        Button run = activity.findViewById(R.id.onboarding_try_run_button);
        assertEquals(View.VISIBLE, run.getVisibility());
        assertTrue(run.isEnabled());
        tap(activity, R.id.baby_onboarding_skip_button);
        assertEquals(0, BabyPreferences.getRunCount(app, "recipe_pwd"));
        assertFalse(BabyPreferences.hasCompletedFirstAction(app));
    }

    @Test
    public void notReadyEnvironmentSkipsTheRunAndKeepsTheButton() {
        FakeRunner runner = new FakeRunner();
        runner.ready = false;
        BabyOnboardingActivity activity = start(runner, false);
        tapRun(activity);
        assertEquals(0, runner.runs);
        Button run = activity.findViewById(R.id.onboarding_try_run_button);
        assertEquals(View.VISIBLE, run.getVisibility());
        assertTrue(run.isEnabled());
    }

    @Test
    public void changingTheGoalWhileRunningDropsTheOldResult() {
        FakeRunner runner = new FakeRunner();
        BabyOnboardingActivity activity = start(runner, false);
        // Goal "explore" tries pwd; start it.
        tapRun(activity);
        String first = runner.lastCommand;
        BabyCommandExecutor.Callback oldCallback = runner.callback;

        // Back to the choice page, pick the files goal: another command.
        goToPage(activity, BabyOnboardingPagerAdapter.PAGE_CHOICE);
        activity.findViewById(R.id.onboarding_choice_card_2).performClick();
        ShadowLooper.idleMainLooper();

        // The old run finishes late: it must not land under the new command.
        oldCallback.onComplete(new BabyCommandExecutor.ExecutionResult(
            first, 0, "old output\n", "", false, false, false, 5L));
        ShadowLooper.idleMainLooper();

        goToPage(activity, BabyOnboardingPagerAdapter.PAGE_TRY);
        Button run = activity.findViewById(R.id.onboarding_try_run_button);
        assertEquals(View.VISIBLE, run.getVisibility());
        assertTrue(run.isEnabled());
        View result = activity.findViewById(R.id.onboarding_try_result);
        assertEquals(View.GONE, result.getVisibility());
        tap(activity, R.id.baby_onboarding_skip_button);
        assertEquals(0, BabyPreferences.getRunCount(app, "recipe_pwd"));
    }

    @Test
    public void newCommandIsOfferedAfterADoneTryWhenTheGoalChanges() {
        FakeRunner runner = new FakeRunner();
        BabyOnboardingActivity activity = start(runner, false);
        tapRun(activity);
        runner.complete(0, "/home\n");
        ShadowLooper.idleMainLooper();
        Button run = activity.findViewById(R.id.onboarding_try_run_button);
        assertEquals(View.GONE, run.getVisibility());

        goToPage(activity, BabyOnboardingPagerAdapter.PAGE_CHOICE);
        activity.findViewById(R.id.onboarding_choice_card_2).performClick();
        ShadowLooper.idleMainLooper();
        goToPage(activity, BabyOnboardingPagerAdapter.PAGE_TRY);

        assertEquals(View.VISIBLE, run.getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.onboarding_try_result).getVisibility());
    }

    @Test
    public void completionIsSynchronousSoNoDelayedFinishCanBeLost() {
        FakeRunner runner = new FakeRunner();
        BabyOnboardingActivity activity = start(runner, false);
        goToPage(activity, BabyOnboardingPagerAdapter.PAGE_TRY);
        activity.findViewById(R.id.baby_onboarding_next_button).performClick();
        // No looper idling: finish must already have happened.
        assertTrue(activity.isFinishing());
        assertTrue(BabyPreferences.isOnboardingCompleted(app));
    }
}

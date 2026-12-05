package com.termux.app.baby;

import android.app.Application;
import android.os.Bundle;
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
 * The system kills the process while onboarding is up and later restores it
 * from the saved Bundle. Whatever state it was in, the try run is counted
 * exactly once (D2 test gap 4, round-1 L1 end to end).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyOnboardingProcessDeathTest {

    private Application app;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        app.getSharedPreferences("termux_baby_prefs", 0).edit().clear().commit();
    }

    private static final class FakeRunner implements BabyOnboardingActivity.TryRunner {
        int runs = 0;
        @Nullable BabyCommandExecutor.Callback callback;
        String lastCommand;

        @Override
        public boolean isReady() {
            return true;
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

    private ActivityController<BabyOnboardingActivity> launch(FakeRunner runner, @Nullable Bundle saved) {
        ActivityController<BabyOnboardingActivity> controller =
            Robolectric.buildActivity(BabyOnboardingActivity.class, BabyOnboardingActivity.createIntent(app, false));
        if (saved == null) controller.setup(); else controller.setup(saved);
        controller.get().setTryRunnerForTesting(runner);
        return controller;
    }

    private static void tapRun(BabyOnboardingActivity activity) {
        ViewPager pager = activity.findViewById(R.id.baby_onboarding_pager);
        pager.setCurrentItem(BabyOnboardingPagerAdapter.PAGE_TRY, false);
        ShadowLooper.idleMainLooper();
        Button run = activity.findViewById(R.id.onboarding_try_run_button);
        run.performClick();
        ShadowLooper.idleMainLooper();
    }

    private static void tap(BabyOnboardingActivity activity, int id) {
        activity.findViewById(id).performClick();
        ShadowLooper.idleMainLooper();
    }

    @Test
    public void finishedTryRestoredAfterProcessDeathIsCountedExactlyOnce() {
        FakeRunner firstRunner = new FakeRunner();
        ActivityController<BabyOnboardingActivity> first = launch(firstRunner, null);
        tapRun(first.get());
        firstRunner.complete(0, "/home\n");
        ShadowLooper.idleMainLooper();
        assertEquals("staged only, nothing counted yet", 0, BabyPreferences.getRunCount(app, "recipe_pwd"));

        Bundle saved = new Bundle();
        first.saveInstanceState(saved);
        first.pause().stop().destroy(); // process death

        FakeRunner secondRunner = new FakeRunner();
        ActivityController<BabyOnboardingActivity> second = launch(secondRunner, saved);
        assertEquals("still not counted by restoring", 0, BabyPreferences.getRunCount(app, "recipe_pwd"));
        assertEquals("a restored, finished try is not run again", 0, secondRunner.runs);

        tap(second.get(), R.id.baby_onboarding_next_button);
        assertEquals(1, BabyPreferences.getRunCount(app, "recipe_pwd"));
        assertTrue(BabyPreferences.hasCompletedFirstAction(app));
    }

    @Test
    public void tryThatWasRunningWhenTheProcessDiedIsRunAgainAndCountedOnce() {
        FakeRunner firstRunner = new FakeRunner();
        ActivityController<BabyOnboardingActivity> first = launch(firstRunner, null);
        tapRun(first.get());
        assertEquals(1, firstRunner.runs);

        Bundle saved = new Bundle();
        first.saveInstanceState(saved);
        first.pause().stop().destroy(); // killed mid-run

        assertEquals("the lost run was never counted", 0, BabyPreferences.getRunCount(app, "recipe_pwd"));

        FakeRunner secondRunner = new FakeRunner();
        ActivityController<BabyOnboardingActivity> second = launch(secondRunner, saved);
        assertEquals("the restored screen does not start a run by itself", 0, secondRunner.runs);
        assertFalse(BabyPreferences.hasCompletedFirstAction(app));

        tapRun(second.get());
        assertEquals(1, secondRunner.runs);
        secondRunner.complete(0, "/home\n");
        ShadowLooper.idleMainLooper();
        tap(second.get(), R.id.baby_onboarding_next_button);

        assertEquals("the user's single successful try counts once", 1, BabyPreferences.getRunCount(app, "recipe_pwd"));
    }
}

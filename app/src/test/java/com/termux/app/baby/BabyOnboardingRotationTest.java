package com.termux.app.baby;

import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;

import androidx.test.core.app.ApplicationProvider;

import com.termux.app.baby.onboarding.BabyOnboardingActivity;
import com.termux.app.baby.onboarding.BabyOnboardingTryState;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The try-it step must survive a turn of the phone: rotation does not
 * rebuild the screen, and a try that was still running when the screen had
 * to be rebuilt is NOT started again on its own (it may have finished and
 * been counted already); the user just taps Run again.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyOnboardingRotationTest {

    @Test
    public void onboardingDeclaresRotationAsAConfigChange() throws Exception {
        PackageManager pm = ApplicationProvider.getApplicationContext().getPackageManager();
        ActivityInfo info = pm.getActivityInfo(
            new ComponentName(
                ApplicationProvider.getApplicationContext(),
                BabyOnboardingActivity.class),
            PackageManager.GET_META_DATA);
        assertTrue((info.configChanges & ActivityInfo.CONFIG_ORIENTATION) != 0);
        assertTrue((info.configChanges & ActivityInfo.CONFIG_SCREEN_SIZE) != 0);
        assertTrue((info.configChanges & ActivityInfo.CONFIG_SCREEN_LAYOUT) != 0);
    }

    @Test
    public void inFlightTryIsNeitherSavedNorRestartedAfterTheScreenIsRebuilt() throws Exception {
        ActivityController<BabyOnboardingActivity> first =
            Robolectric.buildActivity(BabyOnboardingActivity.class).setup();
        tryState(first.get()).running = true;
        Bundle saved = new Bundle();
        first.saveInstanceState(saved);
        assertFalse(saved.containsKey("state_try_running"));
        first.pause().stop().destroy();

        ActivityController<BabyOnboardingActivity> second =
            Robolectric.buildActivity(BabyOnboardingActivity.class).setup(saved);
        ShadowLooper.idleMainLooper();
        BabyOnboardingTryState restored = tryState(second.get());
        assertFalse(restored.running);
        assertFalse(restored.done);
        assertFalse(restored.notReady);
        assertEquals(0, BabyPreferences.getRunCount(second.get(), "recipe_pwd"));
        second.pause().stop().destroy();
    }

    @Test
    public void finishedTryAndItsStagedCreditSurviveARebuild() throws Exception {
        ActivityController<BabyOnboardingActivity> first =
            Robolectric.buildActivity(BabyOnboardingActivity.class).setup();
        BabyOnboardingTryState state = tryState(first.get());
        state.finishRun("recipe_pwd", "You are here", "/home", true, "You are here");
        Bundle saved = new Bundle();
        first.saveInstanceState(saved);
        first.pause().stop().destroy();

        ActivityController<BabyOnboardingActivity> second =
            Robolectric.buildActivity(BabyOnboardingActivity.class).setup(saved);
        BabyOnboardingTryState restored = tryState(second.get());
        assertTrue(restored.done);
        assertEquals("recipe_pwd", restored.ranActionId);
        assertEquals("You are here", restored.pendingCredits.get("recipe_pwd"));
        second.pause().stop().destroy();
    }

    private static BabyOnboardingTryState tryState(BabyOnboardingActivity activity) throws Exception {
        Field field = BabyOnboardingActivity.class.getDeclaredField("mTryState");
        field.setAccessible(true);
        return (BabyOnboardingTryState) field.get(activity);
    }
}

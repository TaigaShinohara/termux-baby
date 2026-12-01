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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The try-it step must survive a turn of the phone: rotation does not
 * rebuild the screen, and a try that was still running is started again
 * if the screen does have to be rebuilt.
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
    public void inProgressTryIsStartedAgainAfterTheScreenIsRebuilt() throws Exception {
        ActivityController<BabyOnboardingActivity> first =
            Robolectric.buildActivity(BabyOnboardingActivity.class).setup();
        BabyOnboardingTryState running = tryState(first.get());
        running.running = true;
        Bundle saved = new Bundle();
        first.saveInstanceState(saved);
        assertTrue(saved.getBoolean("state_try_running"));
        first.pause().stop().destroy();

        ActivityController<BabyOnboardingActivity> second =
            Robolectric.buildActivity(BabyOnboardingActivity.class).setup(saved);
        ShadowLooper.idleMainLooper();
        BabyOnboardingTryState restored = tryState(second.get());
        // There is no shell in this test, so the resumed try reports that
        // the environment is still preparing instead of forgetting the run.
        assertTrue(restored.notReady);
        assertFalse(restored.running);
        second.pause().stop().destroy();
    }

    private static BabyOnboardingTryState tryState(BabyOnboardingActivity activity) throws Exception {
        Field field = BabyOnboardingActivity.class.getDeclaredField("mTryState");
        field.setAccessible(true);
        return (BabyOnboardingTryState) field.get(activity);
    }
}

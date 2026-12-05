package com.termux.app;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;

import com.termux.app.baby.onboarding.BabyOnboardingActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Wiring of the real {@link TermuxActivity} to the bootstrap installer, with the
 * extraction replaced by a fake and the service created by Robolectric (no
 * terminal session is ever started: the fake install fails, so the activity
 * never reaches its "create the first session" step).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TermuxActivityBootstrapWiringTest {

    @Before
    public void setUp() {
        TermuxInstaller.resetForTesting();
        ShadowDialog.reset();
    }

    @After
    public void tearDown() {
        TermuxInstaller.resetForTesting();
    }

    /**
     * Idles the main looper. A posted task that throws is rethrown with its frames
     * re-labelled as test-class frames, because the CI log only prints those.
     */
    private static void idle() {
        try {
            ShadowLooper.idleMainLooper();
        } catch (RuntimeException e) {
            Throwable root = e;
            while (root.getCause() != null) root = root.getCause();
            StackTraceElement[] original = root.getStackTrace();
            int n = Math.min(original.length, 25);
            StackTraceElement[] relabelled = new StackTraceElement[n];
            for (int i = 0; i < n; i++) {
                relabelled[i] = new StackTraceElement(
                    TermuxActivityBootstrapWiringTest.class.getName(),
                    original[i].getMethodName(),
                    original[i].getClassName().replace('.', '_') + ".java",
                    original[i].getLineNumber());
            }
            AssertionError error = new AssertionError("posted task threw " + root);
            error.setStackTrace(relabelled);
            throw error;
        }
    }

    private static void awaitMain(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        throw new AssertionError("condition not reached in time");
    }

    private static android.app.Activity dialogActivity(AlertDialog dialog) {
        android.content.Context context = dialog.getContext();
        while (context instanceof android.content.ContextWrapper && !(context instanceof android.app.Activity)) {
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return (android.app.Activity) context;
    }

    private static boolean getBooleanField(Object target, String name) throws Exception {
        Field f = TermuxActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.getBoolean(target);
    }

    /**
     * setupBootstrapIfNeeded -> joinIfRunning on recreation: an install started
     * by an earlier (now destroyed) instance is joined by the new TermuxActivity
     * when its service connects, and the failure is reported in that activity.
     */
    @Test
    public void recreatedTermuxActivityJoinsTheRunningInstallAndShowsItsFailure() throws Exception {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicInteger workCalls = new java.util.concurrent.atomic.AtomicInteger();
        TermuxInstaller.setInstallWorkForTesting((context, replaceExisting) -> {
            workCalls.incrementAndGet();
            started.countDown();
            release.await(10, TimeUnit.SECONDS);
            throw new java.io.IOException("write failed: ENOSPC (No space left on device)");
        });

        // The earlier instance starts the install and is destroyed (recreation).
        ActivityController<BabyOnboardingActivity> first =
            Robolectric.buildActivity(BabyOnboardingActivity.class).setup();
        TermuxInstaller.startInstall(first.get(), () -> { }, false);
        assertTrue(started.await(5, TimeUnit.SECONDS));
        first.pause().stop().destroy();

        // The service's own onCreate (foreground notification, wake locks) is not
        // what is under test: build it without it and give it the shell manager,
        // which is all onServiceConnected reads for an empty session list.
        TermuxService service = new TermuxService();
        Field shellManager = TermuxService.class.getDeclaredField("mShellManager");
        shellManager.setAccessible(true);
        shellManager.set(service, com.termux.shared.termux.shell.TermuxShellManager.init(
            androidx.test.core.app.ApplicationProvider.getApplicationContext()));
        // bindService() in onCreate delivers onServiceConnected through the main
        // looper; hand it this service instead of Robolectric's null binder.
        android.app.Application app = androidx.test.core.app.ApplicationProvider.getApplicationContext();
        org.robolectric.Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
            new ComponentName(app, TermuxService.class),
            service.onBind(new Intent(app, TermuxService.class)));

        // onStart/onResume need a connected service (the client callbacks use
        // it), so only create() runs; the "visible" flag onStart would set is
        // set directly, which is the state onServiceConnected checks.
        ActivityController<TermuxActivity> controller =
            Robolectric.buildActivity(TermuxActivity.class).create();
        TermuxActivity activity = controller.get();
        Field visible = TermuxActivity.class.getDeclaredField("mIsVisible");
        visible.setAccessible(true);
        visible.setBoolean(activity, true);
        idle(); // onServiceConnected arrives here, as it does on a real recreation

        assertTrue("the activity waits for the install", getBooleanField(activity, "mIsBootstrapSetupRunning"));
        assertEquals("it joined instead of starting a second install", 1, workCalls.get());

        release.countDown();
        awaitMain(() -> {
            AlertDialog latest = ShadowAlertDialog.getLatestAlertDialog();
            return latest != null && latest.isShowing() && !(latest instanceof android.app.ProgressDialog);
        });
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("the failure belongs to the live TermuxActivity", activity, dialogActivity(dialog));
        assertTrue(dialog.isShowing());
    }

    /**
     * L-2: a deliberate onboarding exit survives a recreation (saved state) but
     * is not remembered by a fresh activity instance.
     */
    @Test
    public void deliberateOnboardingExitSurvivesRecreationButNotAFreshStart() throws Exception {
        ActivityController<TermuxActivity> first = Robolectric.buildActivity(TermuxActivity.class).create();
        assertTrue("onboarding is requested on a first start", getBooleanField(first.get(), "mIsOnboardingRequested"));

        Intent exited = new Intent()
            .putExtra(TermuxActivity.EXTRA_ONBOARDING_USER_DISMISSED, true);
        first.get().onActivityResult(BabyOnboardingActivity.REQUEST_CODE_ONBOARDING,
            android.app.Activity.RESULT_CANCELED, exited);
        Bundle saved = new Bundle();
        first.saveInstanceState(saved);

        ActivityController<TermuxActivity> recreated =
            Robolectric.buildActivity(TermuxActivity.class).create(saved);
        assertFalse("a recreation must not bring onboarding back",
            getBooleanField(recreated.get(), "mIsOnboardingRequested"));

        ActivityController<TermuxActivity> fresh = Robolectric.buildActivity(TermuxActivity.class).create();
        assertTrue("a fresh launcher start shows it again",
            getBooleanField(fresh.get(), "mIsOnboardingRequested"));
    }
}

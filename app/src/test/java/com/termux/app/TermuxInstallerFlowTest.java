package com.termux.app;

import android.app.AlertDialog;
import android.app.Dialog;
import android.widget.TextView;

import com.termux.R;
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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * D2-M1 / D2-M2 / D2-L1 on the installer's real threading and dialog code, with
 * the extraction itself replaced by a fake. The "recreated activity" is a
 * second activity instance that asks for the install after the first one was
 * destroyed, exactly what a language, dark-mode or font-size change does.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TermuxInstallerFlowTest {

    private final AtomicInteger workCalls = new AtomicInteger();
    private final AtomicBoolean lastWorkWasRepair = new AtomicBoolean();

    @Before
    public void setUp() {
        TermuxInstaller.resetForTesting();
        ShadowDialog.reset();
    }

    @After
    public void tearDown() {
        TermuxInstaller.resetForTesting();
    }

    private static ActivityController<BabyOnboardingActivity> host() {
        return Robolectric.buildActivity(BabyOnboardingActivity.class).setup();
    }

    private static void awaitMain(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        throw new AssertionError("condition not reached in time");
    }

    /** A fake install that blocks until released and then succeeds or fails like a full disk. */
    private CountDownLatch fakeInstall(final boolean failWithNoSpace) {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        TermuxInstaller.setInstallWorkForTesting((context, replaceExisting) -> {
            workCalls.incrementAndGet();
            lastWorkWasRepair.set(replaceExisting);
            started.countDown();
            release.await(10, TimeUnit.SECONDS);
            if (failWithNoSpace) throw new java.io.IOException("write failed: ENOSPC (No space left on device)");
        });
        return new CountDownLatch(1) {
            @Override
            public void countDown() {
                release.countDown();
            }

            @Override
            public boolean await(long timeout, TimeUnit unit) throws InterruptedException {
                return started.await(timeout, unit);
            }
        };
    }

    /** Dialog buttons deliver their listener through a Handler message: run the looper. */
    private static void click(AlertDialog dialog, int which) {
        dialog.getButton(which).performClick();
        ShadowLooper.idleMainLooper();
    }

    private static boolean anyDialogShowing() {
        for (Dialog dialog : ShadowDialog.getShownDialogs()) {
            if (dialog.isShowing()) return true;
        }
        return false;
    }

    private static String messageOf(AlertDialog dialog) {
        TextView message = dialog.findViewById(android.R.id.message);
        return message.getText().toString();
    }

    @Test
    public void recreatedActivityJoinsTheRunningInstallAndGetsTheSuccess() throws Exception {
        CountDownLatch work = fakeInstall(false);
        AtomicInteger firstDone = new AtomicInteger();
        AtomicInteger secondDone = new AtomicInteger();

        ActivityController<BabyOnboardingActivity> first = host();
        TermuxInstaller.startInstall(first.get(), firstDone::incrementAndGet, false);
        assertTrue(work.await(5, TimeUnit.SECONDS));

        // Dark mode / language change: the first instance dies, a new one asks again.
        first.pause().stop().destroy();
        ActivityController<BabyOnboardingActivity> second = host();
        TermuxInstaller.startInstall(second.get(), secondDone::incrementAndGet, false);

        work.countDown();
        awaitMain(() -> secondDone.get() > 0);
        awaitMain(() -> !anyDialogShowing());

        assertEquals("exactly one extraction, never a second thread", 1, workCalls.get());
        assertEquals("the destroyed instance is not called back", 0, firstDone.get());
        assertEquals(1, secondDone.get());
    }

    @Test
    public void recreatedActivityGetsTheFailureDialogWithTheStorageHint() throws Exception {
        CountDownLatch work = fakeInstall(true);
        AtomicInteger firstDone = new AtomicInteger();
        AtomicInteger secondDone = new AtomicInteger();

        ActivityController<BabyOnboardingActivity> first = host();
        TermuxInstaller.startInstall(first.get(), firstDone::incrementAndGet, false);
        assertTrue(work.await(5, TimeUnit.SECONDS));
        first.pause().stop().destroy();
        ActivityController<BabyOnboardingActivity> second = host();
        TermuxInstaller.startInstall(second.get(), secondDone::incrementAndGet, false);

        work.countDown();
        // ProgressDialog is an AlertDialog too: wait for the real error dialog.
        awaitMain(() -> {
            AlertDialog latest = ShadowAlertDialog.getLatestAlertDialog();
            return latest != null && latest.isShowing() && !(latest instanceof android.app.ProgressDialog);
        });

        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        assertEquals("the dialog belongs to the live instance", second.get(), dialogActivity(dialog));
        String body = messageOf(dialog);
        assertTrue(body.contains(second.get().getString(R.string.bootstrap_error_body)));
        assertTrue("the out-of-space hint is shown", body.contains(second.get().getString(R.string.baby_p4_bootstrap_no_space)));
        assertEquals(0, firstDone.get());
        assertEquals(0, secondDone.get());

        // "Abort" leaves the app; it does not leave a stuck "Getting ready…".
        click(dialog, AlertDialog.BUTTON_NEGATIVE);
        assertTrue(second.get().isFinishing());
    }

    private static android.app.Activity dialogActivity(AlertDialog dialog) {
        android.content.Context context = dialog.getContext();
        while (context instanceof android.content.ContextWrapper && !(context instanceof android.app.Activity)) {
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return (android.app.Activity) context;
    }

    @Test
    public void failureWithoutAnyLiveActivityIsShownToTheNextOne() throws Exception {
        CountDownLatch work = fakeInstall(true);
        ActivityController<BabyOnboardingActivity> first = host();
        TermuxInstaller.startInstall(first.get(), () -> { }, false);
        assertTrue(work.await(5, TimeUnit.SECONDS));
        first.pause().stop().destroy();

        // The install fails while nothing is on screen (recreation in progress).
        work.countDown();
        ActivityController<BabyOnboardingActivity> second = host();
        AtomicInteger secondDone = new AtomicInteger();
        awaitMain(() -> TermuxInstaller.consumePendingFailure(second.get(), secondDone::incrementAndGet));
        ShadowLooper.idleMainLooper();

        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        assertTrue(messageOf(dialog).contains(second.get().getString(R.string.baby_p4_bootstrap_no_space)));
        assertFalse("the failure is reported once", TermuxInstaller.consumePendingFailure(second.get(), () -> { }));
    }

    @Test
    public void keepAsIsAtStartupContinuesWithoutTouchingAnything() throws Exception {
        fakeInstall(false);
        ActivityController<BabyOnboardingActivity> host = host();
        AtomicInteger done = new AtomicInteger();

        TermuxInstaller.showRepairDialog(host.get(), done::incrementAndGet, false);
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        click(dialog, AlertDialog.BUTTON_NEGATIVE); // Keep as is

        assertEquals("the app carries on with what is there", 1, done.get());
        assertEquals("no install, so the prefix was not touched", 0, workCalls.get());
    }

    @Test
    public void userRepairKeepAndGoBackNeverStartAnInstall() throws Exception {
        fakeInstall(false);
        ActivityController<BabyOnboardingActivity> host = host();
        AtomicInteger done = new AtomicInteger();
        AtomicInteger notStarted = new AtomicInteger();

        TermuxInstaller.startUserRepair(host.get(), 0, false, 2, done::incrementAndGet, notStarted::incrementAndGet);
        AlertDialog explain = ShadowAlertDialog.getLatestAlertDialog();
        click(explain, AlertDialog.BUTTON_POSITIVE); // Reinstall…

        AlertDialog confirm = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue("the second step warns about open terminal windows",
            messageOf(confirm).contains(host.get().getString(R.string.baby_p4_repair_sessions_warning)));
        click(confirm, AlertDialog.BUTTON_NEGATIVE); // Go back

        AlertDialog again = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("going back shows the first explanation again",
            host.get().getString(R.string.baby_p4_repair_body), messageOf(again));
        click(again, AlertDialog.BUTTON_NEGATIVE); // Keep as is

        assertEquals(0, workCalls.get());
        assertEquals("keeping from the in-app entry resumes nothing", 0, done.get());
        assertEquals(1, notStarted.get());
    }

    @Test
    public void confirmedUserRepairRunsTheReplaceInstallAndReportsBack() throws Exception {
        fakeInstall(false).countDown();
        ActivityController<BabyOnboardingActivity> host = host();
        AtomicInteger done = new AtomicInteger();

        TermuxInstaller.startUserRepair(host.get(), 0, false, 0, done::incrementAndGet, () -> { });
        click(ShadowAlertDialog.getLatestAlertDialog(), AlertDialog.BUTTON_POSITIVE);
        click(ShadowAlertDialog.getLatestAlertDialog(), AlertDialog.BUTTON_POSITIVE); // Replace

        awaitMain(() -> done.get() > 0);
        assertEquals(1, workCalls.get());
        assertTrue("a repair replaces, a first install does not", lastWorkWasRepair.get());
    }

    @Test
    public void repairIsRefusedWhileABackgroundTaskRuns() throws Exception {
        fakeInstall(false);
        ActivityController<BabyOnboardingActivity> host = host();
        AtomicInteger notStarted = new AtomicInteger();

        TermuxInstaller.startUserRepair(host.get(), 1, false, 0, () -> { }, notStarted::incrementAndGet);
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(host.get().getString(R.string.baby_p4_repair_blocked_tasks), messageOf(dialog));
        click(dialog, AlertDialog.BUTTON_POSITIVE);

        assertEquals(1, notStarted.get());
        assertEquals(0, workCalls.get());
    }

    // --- Round 3 M-1: an in-app repair is joined by a recreated activity, whatever the session count ---

    @Test
    public void recreatedActivityJoinsARunningRepairAndGetsTheSuccess() throws Exception {
        CountDownLatch work = fakeInstall(false);
        ActivityController<BabyOnboardingActivity> first = host();
        AtomicInteger firstDone = new AtomicInteger();
        TermuxInstaller.startUserRepair(first.get(), 0, false, 2, firstDone::incrementAndGet, () -> { });
        click(ShadowAlertDialog.getLatestAlertDialog(), AlertDialog.BUTTON_POSITIVE);
        click(ShadowAlertDialog.getLatestAlertDialog(), AlertDialog.BUTTON_POSITIVE); // Replace
        assertTrue(work.await(5, TimeUnit.SECONDS));
        assertTrue(TermuxInstaller.isInstallRunning());

        first.pause().stop().destroy();
        ActivityController<BabyOnboardingActivity> second = host();
        AtomicInteger secondDone = new AtomicInteger();
        assertTrue(TermuxInstaller.joinRunningInstallOrReportFailure(second.get(), secondDone::incrementAndGet));

        work.countDown();
        awaitMain(() -> secondDone.get() > 0);
        assertEquals(1, workCalls.get());
        assertEquals(0, firstDone.get());
    }

    @Test
    public void failedRepairWithNoLiveActivityIsShownInContextAndKeepAsIsDoesNotCloseTheApp() throws Exception {
        CountDownLatch work = fakeInstall(true);
        ActivityController<BabyOnboardingActivity> first = host();
        TermuxInstaller.startUserRepair(first.get(), 0, false, 0, () -> { }, () -> { });
        click(ShadowAlertDialog.getLatestAlertDialog(), AlertDialog.BUTTON_POSITIVE);
        click(ShadowAlertDialog.getLatestAlertDialog(), AlertDialog.BUTTON_POSITIVE);
        assertTrue(work.await(5, TimeUnit.SECONDS));
        first.pause().stop().destroy();
        work.countDown();

        // Deterministic: the install thread must have finished (and parked its
        // failure) before the second activity exists, so the parked-failure path
        // is the one under test and no ProgressDialog join can interleave.
        awaitMain(() -> !TermuxInstaller.isInstallRunning());

        ActivityController<BabyOnboardingActivity> second = host();
        AtomicInteger secondDone = new AtomicInteger();
        // Nothing runs any more, so this can only consume the parked failure
        // (it returns false until the failure has been parked).
        awaitMain(() -> TermuxInstaller.joinRunningInstallOrReportFailure(second.get(), secondDone::incrementAndGet));
        // ProgressDialog is an AlertDialog too: wait for the real error dialog.
        awaitMain(() -> {
            AlertDialog latest = ShadowAlertDialog.getLatestAlertDialog();
            return latest != null && latest.isShowing() && !(latest instanceof android.app.ProgressDialog);
        });

        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        assertEquals(second.get().getString(R.string.baby_p4_repair_keep),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).getText().toString());
        click(dialog, AlertDialog.BUTTON_NEGATIVE);
        assertEquals("the app stays open", false, second.get().isFinishing());
        assertEquals(1, secondDone.get());
    }

    @Test
    public void joiningWithNothingRunningDoesNothing() {
        AtomicInteger done = new AtomicInteger();
        assertFalse(TermuxInstaller.joinRunningInstallOrReportFailure(host().get(), done::incrementAndGet));
        assertEquals(0, done.get());
        assertFalse(TermuxInstaller.isInstallRunning());
    }
}

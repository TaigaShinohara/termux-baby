package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.termux.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

/**
 * Round-3 review A (HIGH-1 runner side, round-2 L-3): "package run" is
 * decided by the command that really runs, so a custom {@code pkg upgrade -y}
 * gets the stop warning and the Repair button even though its output format
 * is GENERIC; and a plain Stop shows "Stopping safely…" until the run ends.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyRunnerRound3Test {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private ActivityController<AppCompatActivity> activityController;
    private AppCompatActivity activity;
    private BabyCommandExecutor executor;
    private final BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
    private final List<String> startedCommands = new ArrayList<>();
    private final List<String> startedSources = new ArrayList<>();

    private final BabyCommandRunnerSheet.RunSessionHost host =
        new BabyCommandRunnerSheet.RunSessionHost() {
            @NonNull
            @Override
            public BabyRunSession startRunSession(
                @NonNull String title, int iconResId, @NonNull String command,
                @NonNull BabyAction.OutputFormat outputFormat, int timeoutSeconds,
                @Nullable String displayName, @Nullable String sourceId) {
                startedCommands.add(command);
                startedSources.add(sourceId);
                // Created but not started: the test only checks what was asked for.
                return registry.create(
                    title, iconResId, command, outputFormat, timeoutSeconds, displayName, sourceId);
            }
        };

    @Before
    public void setUp() throws Exception {
        activityController = Robolectric.buildActivity(AppCompatActivity.class);
        activity = activityController.get();
        activity.setTheme(R.style.Theme_TermuxBaby_Onboarding);
        activityController.setup();
        File prefix = tempFolder.newFolder("prefix");
        File home = tempFolder.newFolder("home");
        executor = new BabyCommandExecutor(Executors.newCachedThreadPool(), null, prefix, home);
    }

    @After
    public void tearDown() {
        executor.shutdown();
        activityController.close();
    }

    private BabyRunSession run(BabyAction.OutputFormat format, String command) {
        return run(format, command, 60);
    }

    private BabyRunSession run(BabyAction.OutputFormat format, String command, int timeout) {
        BabyRunSession session = registry.create(
            "Test", R.drawable.ic_baby_sparkle, command, format, timeout, "Test", "custom:1");
        session.start(executor);
        return session;
    }

    private static void waitFor(BabyRunSession session, BabyRunSession.State state) throws Exception {
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            if (session.getState() == state) return;
            Thread.sleep(50);
        }
        throw new AssertionError("expected " + state + " but was " + session.getState());
    }

    private BabyCommandRunnerSheet newSheet() {
        return new BabyCommandRunnerSheet(activity, host, null);
    }

    private static MaterialButton button(Dialog sheet, int id) {
        return sheet.findViewById(id);
    }

    /** A package manager in command position, then a busy loop. */
    private static final String PKG_THEN_BUSY = "apt-get --version install >/dev/null 2>&1; while :; do :; done";

    @Test
    public void isPackageRun_followsTheCommand_notOnlyTheFormat() {
        assertTrue(BabyCommandRunnerSheet.isPackageRun(registry.create(
            "T", R.drawable.ic_baby_sparkle, "pkg upgrade -y", BabyAction.OutputFormat.GENERIC,
            20, null, null)));
        assertTrue(BabyCommandRunnerSheet.isPackageRun(registry.create(
            "T", R.drawable.ic_baby_sparkle, "echo hi", BabyAction.OutputFormat.INSTALL,
            20, null, null)));
        assertTrue(!BabyCommandRunnerSheet.isPackageRun(registry.create(
            "T", R.drawable.ic_baby_sparkle, "ls ~/pkg", BabyAction.OutputFormat.GENERIC,
            20, null, null)));
    }

    @Test
    public void stopOfCustomPackageCommand_asksFirst() throws Exception {
        BabyRunSession install = run(BabyAction.OutputFormat.GENERIC, PKG_THEN_BUSY);
        waitFor(install, BabyRunSession.State.RUNNING);

        BabyCommandRunnerSheet sheet = newSheet();
        sheet.bindSession(install);
        button(sheet, R.id.runner_primary_button).performClick();

        Dialog latest = ShadowDialog.getLatestDialog();
        assertTrue("a GENERIC package command must warn before Stop", latest instanceof AlertDialog);
        assertTrue(install.isRunning() && !install.isStopping());

        ((AlertDialog) latest).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        install.cancel();
        waitFor(install, BabyRunSession.State.CANCELLED);
        sheet.dismiss();
    }

    @Test
    public void timeoutOfCustomPackageCommand_offersRepair_andDoesNotSayJustTryAgain() throws Exception {
        BabyRunSession timedOut = run(BabyAction.OutputFormat.GENERIC, PKG_THEN_BUSY, 1);
        waitFor(timedOut, BabyRunSession.State.FAILED);

        BabyCommandRunnerSheet sheet = newSheet();
        sheet.bindSession(timedOut);

        MaterialButton repair = button(sheet, R.id.runner_recovery_button);
        assertEquals(View.VISIBLE, repair.getVisibility());
        assertEquals(activity.getString(R.string.baby_p1_repair_action), repair.getText().toString());
        TextView summary = sheet.findViewById(R.id.runner_summary_text);
        assertEquals(activity.getString(R.string.baby_p2_error_timeout_package),
            summary.getText().toString());
        repair.performClick();
        assertEquals(BabyInterruptedRunStore.REPAIR_COMMAND, startedCommands.get(0));
        sheet.dismiss();
    }

    @Test
    public void timeoutOfPlainCommand_keepsTheOrdinaryCopyAndNoRepair() throws Exception {
        BabyRunSession timedOut = run(BabyAction.OutputFormat.GENERIC, "while :; do :; done", 1);
        waitFor(timedOut, BabyRunSession.State.FAILED);

        BabyCommandRunnerSheet sheet = newSheet();
        sheet.bindSession(timedOut);

        assertEquals(View.GONE, button(sheet, R.id.runner_recovery_button).getVisibility());
        TextView summary = sheet.findViewById(R.id.runner_summary_text);
        assertEquals(activity.getString(R.string.baby_error_timeout), summary.getText().toString());
        sheet.dismiss();
    }

    @Test
    public void plainStop_showsStoppingUntilTheRunHasEnded() throws Exception {
        BabyRunSession plain = run(BabyAction.OutputFormat.GENERIC, "while :; do :; done");
        waitFor(plain, BabyRunSession.State.RUNNING);

        BabyCommandRunnerSheet sheet = newSheet();
        sheet.bindSession(plain);
        button(sheet, R.id.runner_primary_button).performClick();

        TextView headline = sheet.findViewById(R.id.runner_status_headline);
        if (plain.isRunning()) {
            assertTrue("the sheet stays open while the run is stopping", sheet.isShowing());
            assertEquals(activity.getString(R.string.baby_p1_runner_stopping),
                headline.getText().toString());
            assertTrue(!button(sheet, R.id.runner_primary_button).isEnabled());
        }
        waitFor(plain, BabyRunSession.State.CANCELLED);
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertTrue("the button works again once the run has ended",
            button(sheet, R.id.runner_primary_button).isEnabled());
        sheet.dismiss();
    }
}

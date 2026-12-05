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
 * Round-2 review B (H2) / A (H-1) / C (HIGH-2), sheet side: the failure
 * screen of an interrupted install offers Repair (and starts the repair
 * run), and Stop during a package install asks first.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyRunnerSheetRepairTest {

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
        BabyRunSession session = registry.create(
            "Test", R.drawable.ic_baby_sparkle, command, format, 60, "Test", "install:python");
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

    @Test
    public void dpkgInterruptedFailure_showsRepairButtonThatStartsTheRepairRun() throws Exception {
        BabyRunSession failed = run(
            BabyAction.OutputFormat.INSTALL,
            "echo \"E: dpkg was interrupted, you must manually run 'dpkg --configure -a'\" >&2; exit 100");
        waitFor(failed, BabyRunSession.State.FAILED);

        BabyCommandRunnerSheet sheet = newSheet();
        sheet.bindSession(failed);

        MaterialButton repair = button(sheet, R.id.runner_recovery_button);
        assertEquals(View.VISIBLE, repair.getVisibility());
        assertEquals(activity.getString(R.string.baby_p1_repair_action), repair.getText().toString());
        assertEquals(View.VISIBLE, button(sheet, R.id.runner_repair_dismiss_button).getVisibility());

        repair.performClick();
        assertEquals(1, startedCommands.size());
        assertEquals(BabyInterruptedRunStore.REPAIR_COMMAND, startedCommands.get(0));
        assertEquals(BabyInterruptedRunStore.REPAIR_SOURCE_ID, startedSources.get(0));
        sheet.dismiss();
    }

    @Test
    public void repairStarterFromTheController_isUsedWhenSupplied() throws Exception {
        BabyRunSession failed = run(
            BabyAction.OutputFormat.INSTALL,
            "echo 'dpkg was interrupted' >&2; exit 100");
        waitFor(failed, BabyRunSession.State.FAILED);

        final int[] calls = {0};
        BabyCommandRunnerSheet sheet = newSheet();
        sheet.setRepairStarter(() -> {
            calls[0]++;
            return registry.create("Repair", R.drawable.ic_baby_sparkle, "true",
                BabyAction.OutputFormat.INSTALL, 60, null, BabyInterruptedRunStore.REPAIR_SOURCE_ID);
        });
        sheet.bindSession(failed);
        button(sheet, R.id.runner_recovery_button).performClick();
        assertEquals(1, calls[0]);
        assertTrue("host is not asked when the starter is set", startedCommands.isEmpty());
        sheet.dismiss();
    }

    @Test
    public void ordinaryFailure_hasNoRepairButton() throws Exception {
        BabyRunSession failed = run(BabyAction.OutputFormat.GENERIC, "exit 3");
        waitFor(failed, BabyRunSession.State.FAILED);
        BabyCommandRunnerSheet sheet = newSheet();
        sheet.bindSession(failed);
        assertEquals(View.GONE, button(sheet, R.id.runner_recovery_button).getVisibility());
        assertEquals(View.GONE, button(sheet, R.id.runner_repair_dismiss_button).getVisibility());
        sheet.dismiss();
    }

    @Test
    public void stopDuringInstall_asksFirst_andKeepGoingDoesNotStop() throws Exception {
        BabyRunSession install = run(BabyAction.OutputFormat.INSTALL, "while :; do :; done");
        waitFor(install, BabyRunSession.State.RUNNING);

        BabyCommandRunnerSheet sheet = newSheet();
        sheet.bindSession(install);
        button(sheet, R.id.runner_primary_button).performClick();

        Dialog latest = ShadowDialog.getLatestDialog();
        assertTrue(latest instanceof AlertDialog);
        AlertDialog dialog = (AlertDialog) latest;
        assertTrue(dialog.isShowing());
        TextView message = dialog.findViewById(android.R.id.message);
        assertNotNull(message);
        assertEquals(activity.getString(R.string.baby_p1_stop_install_warning),
            message.getText().toString());
        // Nothing was stopped yet.
        assertTrue(install.isRunning() && !install.isStopping());

        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertTrue("Keep installing leaves the run alone", install.isRunning() && !install.isStopping());
        assertTrue(sheet.isShowing());

        // Clean up the busy loop.
        install.cancel();
        waitFor(install, BabyRunSession.State.CANCELLED);
        sheet.dismiss();
    }

    @Test
    public void stopDuringInstall_confirmedStopsTheRun() throws Exception {
        BabyRunSession install = run(BabyAction.OutputFormat.INSTALL, "while :; do :; done");
        waitFor(install, BabyRunSession.State.RUNNING);

        BabyCommandRunnerSheet sheet = newSheet();
        sheet.bindSession(install);
        button(sheet, R.id.runner_primary_button).performClick();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        // Dialog button clicks are delivered through the main looper.
        org.robolectric.shadows.ShadowLooper.idleMainLooper();

        waitFor(install, BabyRunSession.State.CANCELLED);
        assertTrue(!sheet.isShowing());
    }

    @Test
    public void stopOfAnOrdinaryRun_hasNoWarning() throws Exception {
        BabyRunSession plain = run(BabyAction.OutputFormat.GENERIC, "while :; do :; done");
        waitFor(plain, BabyRunSession.State.RUNNING);
        BabyCommandRunnerSheet sheet = newSheet();
        sheet.bindSession(plain);
        Dialog before = ShadowDialog.getLatestDialog();
        button(sheet, R.id.runner_primary_button).performClick();
        waitFor(plain, BabyRunSession.State.CANCELLED);
        Dialog after = ShadowDialog.getLatestDialog();
        // The only dialog around is the sheet itself.
        assertTrue(before == after || !(after instanceof AlertDialog));
    }
}

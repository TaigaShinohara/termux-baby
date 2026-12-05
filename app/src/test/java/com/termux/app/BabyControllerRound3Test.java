package com.termux.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.termux.R;
import com.termux.app.baby.BabyAction;
import com.termux.app.baby.BabyCommandExecutor;
import com.termux.app.baby.BabyCustomCommand;
import com.termux.app.baby.BabyModeController;
import com.termux.app.baby.BabyRunSession;
import com.termux.app.baby.BabyRunSessions;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.atomic.AtomicInteger;

/** Round-3 P1: custom package commands, "needs repair" status, hidden-run banner refresh. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyControllerRound3Test {

    private ActivityController<AppCompatActivity> activityController;
    private AppCompatActivity activity;
    private View root;
    private BabyModeController controller;
    private final AtomicInteger repairRequests = new AtomicInteger();

    @Before
    public void setUp() {
        activityController = Robolectric.buildActivity(AppCompatActivity.class);
        activity = activityController.get();
        activity.setTheme(R.style.Theme_TermuxBaby_Onboarding);
        activityController.setup();
        activity.getSharedPreferences("termux_baby_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        activity.getSharedPreferences("baby_p1_run_marker", Context.MODE_PRIVATE).edit().clear().commit();
        root = LayoutInflater.from(activity).inflate(R.layout.view_baby_home, null, false);
        activity.setContentView(root);
        controller = new BabyModeController(activity, root, new BabyModeController.HostCallbacks() {
            @Override
            public void onSwitchToProMode(String optionalCommandToRun) {
            }

            @Override
            public void onOpenSettings() {
            }

            @Override
            public void onRepairRequested() {
                repairRequests.incrementAndGet();
            }
        }, new BabyRunSessions(activity.getApplicationContext()));
    }

    @After
    public void tearDown() {
        if (controller != null) controller.destroy();
        if (activityController != null) activityController.close();
    }

    @Test
    public void customPackageCommand_getsInstallTimeoutButKeepsGenericFormat() {
        controller.showBabyHome();
        controller.runCustomCommand(new BabyCustomCommand("custom_1", "Update everything", "pkg upgrade -y"));
        androidx.appcompat.app.AlertDialog confirm =
            (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        confirm.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();

        BabyRunSession session = controller.getRunSessionRegistry().getSessions().get(0);
        // GENERIC keeps the command's own output visible (round-4 M-1).
        assertEquals(BabyAction.OutputFormat.GENERIC, session.outputFormat);
        assertEquals(BabyCommandExecutor.INSTALL_TIMEOUT_SECONDS, session.timeoutSeconds);
    }

    @Test
    public void customPlainCommand_keepsTheShortTimeout() {
        controller.showBabyHome();
        controller.runCustomCommand(new BabyCustomCommand("custom_2", "Where am I", "pwd"));
        androidx.appcompat.app.AlertDialog confirm =
            (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        confirm.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();

        BabyRunSession session = controller.getRunSessionRegistry().getSessions().get(0);
        assertEquals(BabyAction.OutputFormat.GENERIC, session.outputFormat);
        assertEquals(BabyCommandExecutor.DEFAULT_TIMEOUT_SECONDS, session.timeoutSeconds);
    }

    @Test
    public void brokenEnvironment_showsNeedsRepairAndTheTapLeadsToRepair() {
        controller.showBabyHome();
        controller.setEnvironmentReady(false);
        TextView status = root.findViewById(R.id.baby_home_status_text);
        assertEquals(activity.getString(R.string.baby_home_status_preparing), status.getText().toString());

        controller.setNeedsRepair(true);
        assertEquals(activity.getString(R.string.baby_r3_status_needs_repair), status.getText().toString());
        View badge = root.findViewById(R.id.baby_home_status_badge);
        float dp = activity.getResources().getDisplayMetrics().density;
        assertTrue("touch target >= 48dp", badge.getMinimumHeight() >= Math.round(48 * dp));
        assertEquals(activity.getString(R.string.baby_r4_status_needs_repair_desc),
            badge.getContentDescription().toString());
        badge.performClick();
        assertEquals(1, repairRequests.get());

        // Back to "preparing" (an install started): the badge is not a button any more.
        controller.setNeedsRepair(false);
        assertEquals(activity.getString(R.string.baby_home_status_preparing), status.getText().toString());
        root.findViewById(R.id.baby_home_status_badge).performClick();
        assertEquals(1, repairRequests.get());

        controller.setNeedsRepair(true);
        controller.setEnvironmentReady(true);
        assertTrue(!root.findViewById(R.id.baby_home_status_badge).isClickable());
    }
}

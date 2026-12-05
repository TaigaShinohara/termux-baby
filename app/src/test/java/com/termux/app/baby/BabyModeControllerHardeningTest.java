package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.os.Bundle;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;

import com.termux.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

/**
 * Robolectric tests for the controller hardening pass: Easy Home consumes
 * every touch (nothing falls through to the hidden terminal), a double tap
 * can not start a command twice, and a recreation keeps the typed draft.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyModeControllerHardeningTest {

    private ActivityController<AppCompatActivity> activityController;
    private AppCompatActivity activity;
    private View root;
    private BabyRunSessions runSessions;
    private BabyModeController controller;

    @Before
    public void setUp() {
        activityController = Robolectric.buildActivity(AppCompatActivity.class);
        activity = activityController.get();
        activity.setTheme(R.style.Theme_TermuxBaby_Onboarding);
        activityController.setup();
        activity.getSharedPreferences("termux_baby_prefs", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit();

        root = LayoutInflater.from(activity).inflate(R.layout.view_baby_home, null, false);
        activity.setContentView(root);
        runSessions = new BabyRunSessions(activity.getApplicationContext());
        controller = newController(root);
    }

    private BabyModeController newController(View homeRoot) {
        return new BabyModeController(activity, homeRoot, new BabyModeController.HostCallbacks() {
            @Override
            public void onSwitchToProMode(String optionalCommandToRun) {
            }

            @Override
            public void onOpenSettings() {
            }
        }, runSessions);
    }

    @After
    public void tearDown() {
        if (controller != null) controller.destroy();
        if (activityController != null) activityController.close();
    }

    // --- C1: nothing falls through Easy Home ---

    @Test
    public void homeRoot_isClickableSoTouchesNeverReachTheTerminalBelow() {
        assertTrue(root.isClickable());
    }

    @Test
    public void touchInTheBottomStripBelowFindAction_isConsumedByHome() {
        int width = 1080;
        int height = 1920;
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);

        // The 16dp padding under the find-action button and the 20dp side
        // gutters were the uncovered strips in the original layout.
        long now = android.os.SystemClock.uptimeMillis();
        float[][] points = {{width / 2f, height - 2f}, {4f, height - 120f}, {width - 4f, height - 120f}};
        for (float[] p : points) {
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, p[0], p[1], 0);
            assertTrue("touch at " + p[0] + "," + p[1] + " must be consumed", root.dispatchTouchEvent(down));
            MotionEvent up = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, p[0], p[1], 0);
            root.dispatchTouchEvent(up);
            down.recycle();
            up.recycle();
        }
    }

    // --- M3: no double run ---

    @Test
    public void startRunSession_returnsTheRunningSessionForTheSameSourceAndCommand() {
        BabyRunSession running = runSessions.registry.create(
            "Files", R.drawable.ic_baby_sparkle, "ls -la",
            BabyAction.OutputFormat.GENERIC, 30, "Files", "see_files");

        BabyRunSession again = controller.startRunSession(
            "Files", R.drawable.ic_baby_sparkle, "ls -la",
            BabyAction.OutputFormat.GENERIC, 30, "Files", "see_files");

        assertSame(running, again);
        assertEquals(1, runSessions.registry.getSessions().size());
        running.cancel();
    }

    @Test
    public void doubleTapOnCustomCommand_showsOneConfirmDialog() {
        BabyCustomCommand custom = new BabyCustomCommand("custom_t1", "Log", "echo hi >> log");
        controller.runCustomCommand(custom);
        controller.runCustomCommand(custom);
        assertEquals(1, ShadowDialog.getShownDialogs().size());
    }

    @Test
    public void hidingHome_dismissesOpenConfirmDialogs() {
        controller.runCustomCommand(new BabyCustomCommand("custom_t2", "Log", "echo hi"));
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        controller.hideBabyHome();
        assertFalse("a confirm left up would start a run behind the terminal", dialog.isShowing());
    }

    // --- M8: drafts survive recreation ---

    @Test
    public void addCustomDraft_roundTripsThroughSaveAndRestoreState() {
        root.findViewById(R.id.baby_add_custom_button).performClick();
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        List<EditText> fields = new ArrayList<>();
        collectEditTexts(dialog.getWindow().getDecorView(), fields);
        assertEquals(2, fields.size());
        fields.get(0).setText("My label");
        fields.get(1).setText("awk '{print $1}' file");

        Bundle saved = new Bundle();
        controller.saveState(saved);
        controller.destroy(); // recreation tears the old controller down
        assertFalse(dialog.isShowing());

        controller = newController(root);
        controller.restoreState(saved);
        shadowOf(Looper.getMainLooper()).idle();

        Dialog restored = ShadowDialog.getLatestDialog();
        assertNotNull(restored);
        assertTrue(restored.isShowing());
        List<EditText> restoredFields = new ArrayList<>();
        collectEditTexts(restored.getWindow().getDecorView(), restoredFields);
        assertEquals(2, restoredFields.size());
        assertEquals("My label", restoredFields.get(0).getText().toString());
        assertEquals("awk '{print $1}' file", restoredFields.get(1).getText().toString());
    }

    private static void collectEditTexts(View view, List<EditText> out) {
        if (view instanceof EditText) {
            out.add((EditText) view);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectEditTexts(group.getChildAt(i), out);
            }
        }
    }
}

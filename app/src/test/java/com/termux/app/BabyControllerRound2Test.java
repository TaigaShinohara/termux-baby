package com.termux.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.termux.R;
import com.termux.app.baby.BabyAction;
import com.termux.app.baby.BabyActionCatalog;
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
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

/** Round-2 P3: calculator input, entry-point gating, repair banner, chip states, session killer parsing. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyControllerRound2Test {

    private ActivityController<AppCompatActivity> activityController;
    private AppCompatActivity activity;
    private View root;
    private BabyModeController controller;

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
        controller = newController();
    }

    private BabyModeController newController() {
        return new BabyModeController(activity, root, new BabyModeController.HostCallbacks() {
            @Override
            public void onSwitchToProMode(String optionalCommandToRun) {
            }

            @Override
            public void onOpenSettings() {
            }
        }, new BabyRunSessions(activity.getApplicationContext()));
    }

    @After
    public void tearDown() {
        if (controller != null) controller.destroy();
        if (activityController != null) activityController.close();
    }

    // --- B H1: invalid calculator input never reaches buildSafeCommand ---

    @Test
    public void blankText_coversFullWidthSpaceAndInvisibleCharacters() {
        assertTrue(BabyModeController.isBlankText(null));
        assertTrue(BabyModeController.isBlankText(""));
        assertTrue(BabyModeController.isBlankText("　"));
        assertTrue(BabyModeController.isBlankText(" 　 "));
        assertTrue(BabyModeController.isBlankText("​"));
        assertTrue(BabyModeController.isBlankText("﻿⁠‍"));
        assertTrue(BabyModeController.isBlankText("\t\n"));
        assertFalse(BabyModeController.isBlankText("1+2"));
        assertFalse(BabyModeController.isBlankText("　x"));
    }

    @Test
    public void calculatorInput_thatNormalisesToNothingIsBlank() {
        BabyAction calc = BabyActionCatalog.findById("recipe_python_calc");
        assertNotNull(calc);
        assertTrue(BabyModeController.isBlankInput(calc, "　"));
        assertTrue(BabyModeController.isBlankInput(calc, "​"));
        assertFalse(BabyModeController.isBlankInput(calc, "１＋２"));
        // The helper agrees with what would otherwise be thrown.
        boolean threw = false;
        try {
            BabyActionCatalog.buildSafeCommand(calc.commandTemplate, "　");
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        assertTrue(threw);
    }

    // --- C HIGH-1: entry points do nothing unless Easy Home is visible ---

    @Test
    public void entryPoints_doNothingWhileEasyHomeIsHidden() {
        controller.hideBabyHome();
        int before = ShadowDialog.getShownDialogs().size();
        controller.openCommandHelper();
        controller.openToolInstaller();
        controller.openQuickNote();
        controller.runAction(BabyActionCatalog.getHomeActions().get(0));
        assertEquals(before, ShadowDialog.getShownDialogs().size());
    }

    @Test
    public void entryPoints_openWhileEasyHomeIsVisible() {
        controller.showBabyHome();
        controller.openCommandHelper();
        assertNotNull(ShadowDialog.getLatestDialog());
    }

    // --- C HIGH-2: repair banner ---

    @Test
    public void repairBanner_hiddenWhenNothingPending_shownWhenPending() {
        View banner = root.findViewById(R.id.baby_home_repair_banner);
        controller.showBabyHome();
        assertEquals(View.GONE, banner.getVisibility());

        activity.getSharedPreferences("baby_p1_run_marker", Context.MODE_PRIVATE).edit()
            .putBoolean("repair_needed", true).putString("repair_reason", "CANCELLED").commit();
        controller.refreshState();
        assertEquals(View.VISIBLE, banner.getVisibility());
        android.widget.TextView text = root.findViewById(R.id.baby_home_repair_text);
        assertEquals(activity.getString(R.string.baby_p1_repair_banner_cancelled), text.getText().toString());

        root.findViewById(R.id.baby_home_repair_dismiss).performClick();
        assertEquals(View.GONE, banner.getVisibility());
    }

    @Test
    public void repairBannerText_existsForEveryReason() {
        for (com.termux.app.baby.BabyInterruptedRunStore.Reason r
            : com.termux.app.baby.BabyInterruptedRunStore.Reason.values()) {
            assertTrue(BabyModeController.repairBannerTextRes(r) != 0);
        }
    }

    // --- chip states ---

    @Test
    public void chipStates_queuedStoppingCancelledAreNotRunningOrFailed() {
        assertEquals(R.string.baby_p3_bar_queued, TermuxActivity.runChipStateRes(BabyRunSession.State.QUEUED));
        assertEquals(R.string.baby_p3_bar_stopping, TermuxActivity.runChipStateRes(BabyRunSession.State.STOPPING));
        assertEquals(R.string.baby_session_bar_running, TermuxActivity.runChipStateRes(BabyRunSession.State.RUNNING));
        assertEquals(R.string.baby_session_bar_done, TermuxActivity.runChipStateRes(BabyRunSession.State.SUCCESS));
        assertEquals(R.string.baby_session_bar_failed, TermuxActivity.runChipStateRes(BabyRunSession.State.CANCELLED));
        assertEquals(R.string.baby_session_bar_failed, TermuxActivity.runChipStateRes(BabyRunSession.State.FAILED));
    }

    // --- MEDIUM-4: the process tree of a session ---

    @Test
    public void parseStat_handlesCommandNamesWithSpacesAndParens() {
        String line = "4242 (my (weird) cmd) S 4000 4100 4000 34816 4100 4194560 100 0 0 0 1 2 0 0 20 0 1 0 987654 1000 100";
        TerminalSessionKiller.Proc p = TerminalSessionKiller.parseStat(line);
        assertNotNull(p);
        assertEquals(4242, p.pid);
        assertEquals(4000, p.ppid);
        assertEquals(4100, p.pgrp);
        assertEquals(4000, p.sid);
        assertEquals(987654L, p.startTime);
        assertNull(TerminalSessionKiller.parseStat("garbage"));
        assertNull(TerminalSessionKiller.parseStat("12 (x) S 1"));
        assertNull(TerminalSessionKiller.parseStat(null));
    }

    @Test
    public void collectTree_findsSessionMembersAndDetachedDescendants_butNotStrangers() {
        List<TerminalSessionKiller.Proc> all = new ArrayList<>();
        all.add(new TerminalSessionKiller.Proc(100, 1, 100, 100, 1));   // the shell
        all.add(new TerminalSessionKiller.Proc(101, 100, 101, 100, 2)); // background job (own pgrp)
        all.add(new TerminalSessionKiller.Proc(102, 101, 102, 100, 3)); // its child
        all.add(new TerminalSessionKiller.Proc(103, 100, 103, 103, 4)); // setsid'd daemon via parent chain
        all.add(new TerminalSessionKiller.Proc(104, 103, 103, 103, 5)); // the daemon's child
        all.add(new TerminalSessionKiller.Proc(200, 1, 200, 200, 6));   // unrelated
        all.add(new TerminalSessionKiller.Proc(201, 200, 200, 200, 7)); // unrelated child
        List<TerminalSessionKiller.Proc> tree = TerminalSessionKiller.collectTree(100, all);
        List<Integer> pids = new ArrayList<>();
        for (TerminalSessionKiller.Proc p : tree) pids.add(p.pid);
        assertTrue(pids.containsAll(java.util.Arrays.asList(101, 102, 103, 104)));
        assertFalse(pids.contains(100));
        assertFalse(pids.contains(200));
        assertFalse(pids.contains(201));
    }

    @Test
    public void collectTree_orphanedMembersAreFoundBySessionId() {
        List<TerminalSessionKiller.Proc> all = new ArrayList<>();
        all.add(new TerminalSessionKiller.Proc(300, 1, 300, 100, 9)); // reparented to init, still sid 100
        List<TerminalSessionKiller.Proc> tree = TerminalSessionKiller.collectTree(100, all);
        assertEquals(1, tree.size());
    }
}

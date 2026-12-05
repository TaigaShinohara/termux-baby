package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

/**
 * Guards the BabyPreferences changes of the controller hardening pass: the
 * Settings "default mode" is separate from the live mode, per-item state is
 * removed together with a custom command, and custom commands containing
 * braces survive a corrupt save.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BabyPreferencesModeTest {

    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        prefs = context.getSharedPreferences("termux_baby_prefs", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    // --- M4: default mode vs live mode ---

    @Test
    public void changingDefaultMode_doesNotChangeLiveMode() {
        BabyPreferences.setBabyMode(context, false); // user is in Pro right now
        BabyPreferences.setDefaultBabyMode(context, true);
        assertFalse("live mode must not follow the default", BabyPreferences.isBabyMode(context));
        assertTrue(BabyPreferences.isDefaultBabyMode(context));
    }

    @Test
    public void switchingLiveMode_doesNotChangeDefaultMode() {
        BabyPreferences.setDefaultBabyMode(context, false);
        BabyPreferences.setBabyMode(context, true);
        assertFalse("the default is not 'last used'", BabyPreferences.isDefaultBabyMode(context));
    }

    @Test
    public void coldStart_seedsLiveModeFromDefault() {
        BabyPreferences.setDefaultBabyMode(context, false);
        BabyPreferences.setBabyMode(context, true);
        BabyPreferences.applyDefaultModeAtColdStart(context);
        assertFalse(BabyPreferences.isBabyMode(context));
    }

    @Test
    public void upgrade_keepsPreviousStartModeAsDefault() {
        // Before the split only the live key existed and doubled as "default".
        prefs.edit().putBoolean("baby_mode_enabled", false).commit();
        assertFalse(BabyPreferences.isDefaultBabyMode(context));
        BabyPreferences.applyDefaultModeAtColdStart(context);
        assertFalse(BabyPreferences.isBabyMode(context));
        // Now pinned: later live switches no longer leak into the default.
        BabyPreferences.setBabyMode(context, true);
        assertFalse(BabyPreferences.isDefaultBabyMode(context));
    }

    @Test
    public void freshInstall_defaultsToEasyMode() {
        assertTrue(BabyPreferences.isDefaultBabyMode(context));
        BabyPreferences.applyDefaultModeAtColdStart(context);
        assertTrue(BabyPreferences.isBabyMode(context));
    }

    // --- L7: deleting a custom command removes its state ---

    @Test
    public void removeCustomCommand_removesPinAndPerItemKeys() {
        List<BabyCustomCommand> customs = new ArrayList<>();
        customs.add(new BabyCustomCommand("custom_1", "One", "echo 1"));
        customs.add(new BabyCustomCommand("custom_2", "Two", "echo 2"));
        BabyPreferences.setCustomCommands(context, customs);
        BabyPreferences.setPinnedIds(context, new ArrayList<>(java.util.Arrays.asList("see_files", "custom_1", "custom_2")));
        BabyPreferences.incrementRunCount(context, "custom_1");
        BabyPreferences.setLastResult(context, "custom_1", true, "ok");

        BabyPreferences.removeCustomCommand(context, "custom_1");

        assertNull(BabyPreferences.findCustomCommand(context, "custom_1"));
        assertNotNull(BabyPreferences.findCustomCommand(context, "custom_2"));
        assertEquals(java.util.Arrays.asList("see_files", "custom_2"), BabyPreferences.getPinnedIds(context));
        assertEquals(0, BabyPreferences.getRunCount(context, "custom_1"));
        assertNull(BabyPreferences.getLastResultSummary(context, "custom_1"));
        assertFalse(prefs.contains("last_result_ok_custom_1"));
    }

    // --- L6: salvage with braces / never destroy an unrecovered live copy ---

    @Test
    public void salvage_keepsCommandsContainingBraces() {
        String raw = "[{\"id\":\"a\",\"label\":\"Awk\",\"command\":\"awk '{print $1}' f\"},"
            + "{\"id\":\"b\",\"label\":\"Home\",\"command\":\"echo ${HOME}\"},"
            + "{\"id\":\"c\",\"label\":\"Cut\",\"command\":\"ec"; // cut off mid-write
        List<BabyCustomCommand> salvaged = BabyPreferences.salvageCustomCommands(raw);
        assertEquals(2, salvaged.size());
        assertEquals("awk '{print $1}' f", salvaged.get(0).command);
        assertEquals("echo ${HOME}", salvaged.get(1).command);
    }

    @Test
    public void salvage_handlesEscapedQuotesAndFindExec() {
        String raw = "[{\"id\":\"a\",\"label\":\"Find\",\"command\":\"find . -exec {} \\\\;\"},"
            + "{\"id\":\"b\",\"label\":\"Say\",\"command\":\"echo \\\"}\\\"\"}";
        List<BabyCustomCommand> salvaged = BabyPreferences.salvageCustomCommands(raw);
        assertEquals(2, salvaged.size());
        assertEquals("echo \"}\"", salvaged.get(1).command);
    }

    @Test
    public void writingNewList_archivesAnUnrecoverableLiveCopy() {
        String corrupt = "{{{ not json at all";
        prefs.edit().putString("custom_commands", corrupt).commit();
        assertTrue(BabyPreferences.getCustomCommands(context).isEmpty());

        List<BabyCustomCommand> customs = new ArrayList<>();
        customs.add(new BabyCustomCommand("custom_9", "New", "echo new"));
        BabyPreferences.setCustomCommands(context, customs);

        assertEquals("the raw broken text must survive the overwrite",
            corrupt, prefs.getString("custom_commands_corrupt_backup", null));
        assertEquals(1, BabyPreferences.getCustomCommands(context).size());
    }
}

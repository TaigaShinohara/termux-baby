package com.termux.app.baby;

import android.content.Context;

import com.termux.app.terminal.io.TermuxTerminalExtraKeys;
import com.termux.shared.termux.extrakeys.ExtraKeyButton;
import com.termux.shared.termux.extrakeys.ExtraKeysConstants;
import com.termux.shared.termux.extrakeys.ExtraKeysInfo;
import com.termux.shared.termux.settings.properties.TermuxPropertyConstants;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
public class BabyExtraKeysPresetTest {

    @Test
    public void simplePreset_parsesAs2x7PlainControlPanel() throws Exception {
        String json = TermuxTerminalExtraKeys.getExtraKeysJsonForPreset(BabyPreferences.EXTRA_KEYS_PRESET_SIMPLE);
        ExtraKeysInfo info = new ExtraKeysInfo(
            json,
            TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS_STYLE,
            ExtraKeysConstants.CONTROL_CHARS_ALIASES
        );

        ExtraKeyButton[][] matrix = info.getMatrix();
        assertEquals(2, matrix.length);
        assertEquals(7, matrix[0].length);
        assertEquals(7, matrix[1].length);

        // Plain control panel: one label per key, no popups anywhere.
        // Row 1: ESC, TAB, SHIFT, CTRL, ALT, UP, /
        // Row 2: HOME, END, PGUP, LEFT, DOWN, RIGHT, PGDN (DOWN below UP = inverted-T)
        String[] row1 = {"ESC", "TAB", "SHIFT", "CTRL", "ALT", "UP", "/"};
        String[] row2 = {"HOME", "END", "PGUP", "LEFT", "DOWN", "RIGHT", "PGDN"};
        for (int col = 0; col < 7; col++) {
            assertKeyAndPopup(matrix[0][col], row1[col], null, null);
            assertKeyAndPopup(matrix[1][col], row2[col], null, null);
        }
    }

    @Test
    public void balancedPreset_parsesAs2x6WithInvertedTArrows() throws Exception {
        String json = TermuxTerminalExtraKeys.getExtraKeysJsonForPreset(BabyPreferences.EXTRA_KEYS_PRESET_BALANCED);
        ExtraKeysInfo info = new ExtraKeysInfo(
            json,
            TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS_STYLE,
            ExtraKeysConstants.CONTROL_CHARS_ALIASES
        );

        ExtraKeyButton[][] matrix = info.getMatrix();
        assertEquals(2, matrix.length);
        assertEquals(6, matrix[0].length);
        assertEquals(6, matrix[1].length);

        // Row 1: ESC, TAB, CTRL_C, PASTE, UP, SHIFT
        assertEquals("ESC", matrix[0][0].getKey());
        assertEquals("TAB", matrix[0][1].getKey());
        assertEquals(TermuxTerminalExtraKeys.KEY_CTRL_C, matrix[0][2].getKey());
        assertEquals("^C", matrix[0][2].getDisplay());
        assertEquals("PASTE", matrix[0][3].getKey());
        assertEquals("Paste", matrix[0][3].getDisplay());
        assertEquals("UP", matrix[0][4].getKey());
        assertEquals("SHIFT", matrix[0][5].getKey());

        // Row 2: CTRL, ALT, /, LEFT, DOWN, RIGHT
        assertEquals("CTRL", matrix[1][0].getKey());
        assertEquals("ALT", matrix[1][1].getKey());
        assertEquals("/", matrix[1][2].getKey());
        assertEquals("LEFT", matrix[1][3].getKey());
        assertEquals("DOWN", matrix[1][4].getKey());
        assertEquals("RIGHT", matrix[1][5].getKey());

        // No key in this preset hides a popup key either.
        for (ExtraKeyButton[] row : matrix) {
            for (ExtraKeyButton button : row) {
                assertNull(button.getPopup());
            }
        }
    }

    @Test
    public void classicPreset_parsesAsOriginal2x7TermuxLayout() throws Exception {
        String json = TermuxTerminalExtraKeys.getExtraKeysJsonForPreset(BabyPreferences.EXTRA_KEYS_PRESET_CLASSIC);
        assertEquals(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS, json);

        ExtraKeysInfo info = new ExtraKeysInfo(
            json,
            TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS_STYLE,
            ExtraKeysConstants.CONTROL_CHARS_ALIASES
        );

        ExtraKeyButton[][] matrix = info.getMatrix();
        assertEquals(2, matrix.length);
        assertEquals(7, matrix[0].length);
        assertEquals(7, matrix[1].length);
    }

    @Test
    public void classicPreset_isUnchangedAndUserLayoutsCanAddShift() throws Exception {
        // Classic keeps the original Termux layout; users add SHIFT via termux.properties.
        assertEquals(false, TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS.contains("SHIFT"));
        ExtraKeysInfo info = new ExtraKeysInfo("[['ESC', 'SHIFT', 'TAB']]",
            TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS_STYLE, ExtraKeysConstants.CONTROL_CHARS_ALIASES);
        assertEquals("SHIFT", info.getMatrix()[0][1].getKey());
        // The "SHFT" alias also resolves to SHIFT.
        ExtraKeysInfo alias = new ExtraKeysInfo("[['SHFT']]",
            TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS_STYLE, ExtraKeysConstants.CONTROL_CHARS_ALIASES);
        assertEquals("SHIFT", alias.getMatrix()[0][0].getKey());
    }

    @Test
    public void unknownPreset_fallsBackToSimple() {
        assertEquals(
            TermuxTerminalExtraKeys.PRESET_SIMPLE_EXTRA_KEYS,
            TermuxTerminalExtraKeys.getExtraKeysJsonForPreset(null)
        );
        assertEquals(
            TermuxTerminalExtraKeys.PRESET_SIMPLE_EXTRA_KEYS,
            TermuxTerminalExtraKeys.getExtraKeysJsonForPreset("unknown_value")
        );
    }

    @Test
    public void babyPreferences_extraKeysPresetDefaultsAndPersists() {
        Context context = RuntimeEnvironment.getApplication();

        assertEquals(BabyPreferences.EXTRA_KEYS_PRESET_SIMPLE, BabyPreferences.getExtraKeysPreset(context));

        BabyPreferences.setExtraKeysPreset(context, BabyPreferences.EXTRA_KEYS_PRESET_BALANCED);
        assertEquals(BabyPreferences.EXTRA_KEYS_PRESET_BALANCED, BabyPreferences.getExtraKeysPreset(context));

        BabyPreferences.setExtraKeysPreset(context, BabyPreferences.EXTRA_KEYS_PRESET_CLASSIC);
        assertEquals(BabyPreferences.EXTRA_KEYS_PRESET_CLASSIC, BabyPreferences.getExtraKeysPreset(context));

        BabyPreferences.setExtraKeysPreset(context, "invalid");
        assertEquals(BabyPreferences.EXTRA_KEYS_PRESET_SIMPLE, BabyPreferences.getExtraKeysPreset(context));

        BabyPreferences.setExtraKeysPreset(context, null);
        assertEquals(BabyPreferences.EXTRA_KEYS_PRESET_SIMPLE, BabyPreferences.getExtraKeysPreset(context));
    }

    private static void assertKeyAndPopup(ExtraKeyButton button, String expectedKey, String expectedDisplay, String expectedPopupKey) {
        assertNotNull(button);
        assertEquals(expectedKey, button.getKey());
        if (expectedDisplay != null) {
            assertEquals(expectedDisplay, button.getDisplay());
        }
        if (expectedPopupKey == null) {
            assertNull(button.getPopup());
        } else {
            assertNotNull("Expected popup for key " + expectedKey, button.getPopup());
            assertEquals(expectedPopupKey, button.getPopup().getKey());
        }
    }
}

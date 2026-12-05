package com.termux.app.baby.onboarding;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The rules that keep a command and its own result together (M1) and uncounted twice (L1/L4). */
public class BabyOnboardingTryStateTest {

    @Test
    public void resultOfOneActionIsDroppedWhenAnotherCommandIsShown() {
        BabyOnboardingTryState state = new BabyOnboardingTryState();
        state.startRun("recipe_pwd");
        state.finishRun("recipe_pwd", "You are here", "/home", true, "You are here");
        assertTrue(state.done);
        assertTrue(state.hasResultFor("recipe_pwd"));

        // The user went back and picked a goal that shows another command.
        state.syncToAction("see_files");

        assertFalse(state.done);
        assertFalse(state.failed);
        assertNull(state.summary);
        assertNull(state.rawOutput);
        assertFalse(state.hasResultFor("recipe_pwd"));
    }

    @Test
    public void resultStaysWhenTheSameCommandIsStillShown() {
        BabyOnboardingTryState state = new BabyOnboardingTryState();
        state.finishRun("recipe_pwd", "ok", "out", true, "ok");
        state.syncToAction("recipe_pwd");
        assertTrue(state.done);
        assertEquals("ok", state.summary);
    }

    @Test
    public void successIsStagedOncePerActionEvenIfRunTwice() {
        BabyOnboardingTryState state = new BabyOnboardingTryState();
        state.finishRun("recipe_pwd", "first", "a", true, "first");
        state.syncToAction("see_files");
        state.finishRun("see_files", "files", "b", true, "files");
        state.syncToAction("recipe_pwd");
        state.finishRun("recipe_pwd", "again", "c", true, "again");

        assertEquals(2, state.pendingCredits.size());
        assertEquals("first", state.pendingCredits.get("recipe_pwd"));
    }

    @Test
    public void failureIsNotCredited() {
        BabyOnboardingTryState state = new BabyOnboardingTryState();
        state.startRun("recipe_pwd");
        state.finishRun("recipe_pwd", "Something went wrong", "err", false, "x");
        assertTrue(state.failed);
        assertFalse(state.done);
        assertTrue(state.pendingCredits.isEmpty());
        assertFalse(state.running);
    }

    @Test
    public void cancelRunClearsRunningWithoutAResult() {
        BabyOnboardingTryState state = new BabyOnboardingTryState();
        state.startRun("recipe_pwd");
        assertTrue(state.running);
        state.cancelRun();
        assertFalse(state.running);
        assertNull(state.runningActionId);
        assertFalse(state.done);
    }

    @Test
    public void storedTextsAreBounded() {
        BabyOnboardingTryState state = new BabyOnboardingTryState();
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 70000; i++) huge.append('x');
        state.finishRun("recipe_pwd", huge.toString(), huge.toString(), true, "x");
        assertTrue(state.rawOutput.length() <= BabyOnboardingTryState.MAX_RAW_CHARS + 1);
        assertTrue(state.summary.length() <= BabyOnboardingTryState.MAX_SUMMARY_CHARS + 1);
    }

    @Test
    public void firstLineTakesOnlyTheFirstLine() {
        assertEquals("a b", BabyOnboardingTryState.firstLine("  a b \nsecond"));
        assertEquals("", BabyOnboardingTryState.firstLine("\nonly second"));
    }

    @Test
    public void notReadyIsNotAFailureAndNotRunning() {
        BabyOnboardingTryState state = new BabyOnboardingTryState();
        state.startRun("recipe_pwd");
        state.markNotReady();
        assertTrue(state.notReady);
        assertFalse(state.running);
        assertFalse(state.failed);
    }
}

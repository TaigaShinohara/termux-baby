package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BabyFirstCommandTrackerTest {

    private static void type(BabyFirstCommandTracker t, Object s, String text) {
        text.codePoints().forEach(cp -> t.onCodePoint(s, cp));
    }

    @Test
    public void capturesTypedLineOnEnter() {
        BabyFirstCommandTracker t = new BabyFirstCommandTracker();
        Object s = new Object();
        type(t, s, "git status");
        assertEquals("git status", t.onEnter(s));
    }

    @Test
    public void backspaceAndDiscard() {
        BabyFirstCommandTracker t = new BabyFirstCommandTracker();
        Object s = new Object();
        type(t, s, "lss");
        t.onBackspace(s);
        assertEquals("ls", t.onEnter(s));

        type(t, s, "oops");
        t.onLineDiscarded(s);
        type(t, s, "pwd");
        assertEquals("pwd", t.onEnter(s));
    }

    @Test
    public void emptyEnterYieldsNothingAndKeepsWaiting() {
        BabyFirstCommandTracker t = new BabyFirstCommandTracker();
        Object s = new Object();
        assertNull(t.onEnter(s));
        type(t, s, "   ");
        assertNull(t.onEnter(s));
        type(t, s, "ls");
        assertEquals("ls", t.onEnter(s));
    }

    @Test
    public void finishedSessionIsIgnoredAndSessionsAreIndependent() {
        BabyFirstCommandTracker t = new BabyFirstCommandTracker();
        Object a = new Object();
        Object b = new Object();
        type(t, a, "ls");
        t.markFinished(a);
        type(t, a, "pwd");
        assertNull(t.onEnter(a));
        assertTrue(t.isFinished(a));
        type(t, b, "date");
        assertEquals("date", t.onEnter(b));
    }

    @Test
    public void handlesSurrogatePairsOnBackspace() {
        BabyFirstCommandTracker t = new BabyFirstCommandTracker();
        Object s = new Object();
        type(t, s, "echo 😀");
        t.onBackspace(s);
        assertEquals("echo", t.onEnter(s));
    }
}

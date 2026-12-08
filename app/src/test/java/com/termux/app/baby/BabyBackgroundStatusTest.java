package com.termux.app.baby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/** Pure decisions behind the background "working" and "finished" notifications. */
public class BabyBackgroundStatusTest {

    @Test
    public void completionNotifiesOnlyForFinishedRunsWhileAppIsHidden() {
        BabyRunSession.State ok = BabyRunSession.State.SUCCESS;
        assertTrue(BabyBackgroundStatus.shouldNotifyCompletion(ok, true, false, false));
        assertTrue(BabyBackgroundStatus.shouldNotifyCompletion(BabyRunSession.State.FAILED, true, false, false));
        // User is looking at the app, already announced, or never started: quiet.
        assertFalse(BabyBackgroundStatus.shouldNotifyCompletion(ok, true, true, false));
        assertFalse(BabyBackgroundStatus.shouldNotifyCompletion(ok, true, false, true));
        assertFalse(BabyBackgroundStatus.shouldNotifyCompletion(ok, false, false, false));
    }

    @Test
    public void stoppedAndActiveRunsNeverNotify() {
        assertFalse(BabyBackgroundStatus.shouldNotifyCompletion(BabyRunSession.State.CANCELLED, true, false, false));
        assertFalse(BabyBackgroundStatus.shouldNotifyCompletion(BabyRunSession.State.RUNNING, true, false, false));
        assertFalse(BabyBackgroundStatus.shouldNotifyCompletion(BabyRunSession.State.QUEUED, true, false, false));
        assertFalse(BabyBackgroundStatus.shouldNotifyCompletion(BabyRunSession.State.STOPPING, true, false, false));
    }

    @Test
    public void shortLineTrimsAndShortens() {
        assertNull(BabyBackgroundStatus.shortLine(null));
        assertNull(BabyBackgroundStatus.shortLine("   \n"));
        assertEquals("added 12 packages", BabyBackgroundStatus.shortLine("  added 12 packages \n"));
        StringBuilder longLine = new StringBuilder();
        for (int i = 0; i < 200; i++) longLine.append('a');
        String cut = BabyBackgroundStatus.shortLine(longLine.toString());
        assertEquals(BabyBackgroundStatus.MAX_LINE_CHARS, cut.length());
        assertTrue(cut.endsWith("…"));
    }

    @Test
    public void shortLineDoesNotSplitSurrogatePair() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < BabyBackgroundStatus.MAX_LINE_CHARS - 2; i++) sb.append('a');
        sb.append("😀😀😀");
        String cut = BabyBackgroundStatus.shortLine(sb.toString());
        assertFalse(Character.isHighSurrogate(cut.charAt(cut.length() - 2)));
    }

    @Test
    public void refreshIsRateLimited() {
        long interval = BabyBackgroundStatus.OUTPUT_REFRESH_MIN_INTERVAL_MS;
        assertTrue(BabyBackgroundStatus.refreshAllowed(5000, 0));
        assertFalse(BabyBackgroundStatus.refreshAllowed(5000 + interval - 1, 5000));
        assertTrue(BabyBackgroundStatus.refreshAllowed(5000 + interval, 5000));
        // Clock went backwards: do not stall the refresh.
        assertTrue(BabyBackgroundStatus.refreshAllowed(100, 5000));
    }

    @Test
    public void claimOnlyOncePerRun() {
        BabyRunSessionRegistry registry = new BabyRunSessionRegistry();
        BabyRunSession running = registry.create(
            "T", 0, "true", BabyAction.OutputFormat.GENERIC, 30, "T", "src");
        Set<Long> notified = new HashSet<>();
        // Still active: never claimed, and not remembered.
        assertFalse(BabyBackgroundStatus.claimCompletion(running, false, notified));
        assertTrue(notified.isEmpty());
    }

    @Test
    public void doneNotificationIdsStayInsideTheClearableRange() {
        for (long id : new long[]{0, 1, 999, 1000, 123456789L}) {
            assertTrue(BabyBackgroundStatus.isDoneNotificationId(BabyBackgroundStatus.doneNotificationId(id)));
        }
        assertFalse(BabyBackgroundStatus.isDoneNotificationId(1337));
        assertFalse(BabyBackgroundStatus.isDoneNotificationId(BabyBackgroundStatus.DONE_NOTIFICATION_ID_BASE - 1));
        assertFalse(BabyBackgroundStatus.isDoneNotificationId(
            BabyBackgroundStatus.DONE_NOTIFICATION_ID_BASE + BabyBackgroundStatus.DONE_NOTIFICATION_ID_COUNT));
    }
}
